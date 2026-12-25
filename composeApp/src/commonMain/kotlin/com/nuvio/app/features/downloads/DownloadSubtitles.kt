package com.nuvio.app.features.downloads

import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSubtitleCueParser
import com.nuvio.app.features.player.SubtitleLanguageMatching
import com.nuvio.app.features.player.SubtitleLanguageOption
import com.nuvio.app.features.player.SubtitleRequestExtras
import com.nuvio.app.features.player.UploadedSubtitles
import com.nuvio.app.features.player.addonSubtitleRequests
import com.nuvio.app.features.player.computeLocalVideoHash
import com.nuvio.app.features.player.loadAddonSubtitles
import com.nuvio.app.features.player.normalizeLanguageCode
import com.nuvio.app.features.player.sourceFilenameFromUrl
import com.nuvio.app.features.player.withSubtitleExtras
import com.nuvio.app.features.streams.StreamSubtitle
import com.nuvio.app.features.simkl.SimklPkceCrypto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object DownloadSubtitles {
    private const val HashSubtitleLimit = 4
    private val json = Json { ignoreUnknownKeys = true }
    private val prepareMutexGuard = Mutex()
    private val prepareMutexes = mutableMapOf<String, Mutex>()

    suspend fun prepare(item: DownloadItem, localVideoUri: String) {
        prepareMutexFor(localVideoUri).withLock {
            prepareLocked(item, localVideoUri, verifyHash = false)
        }
    }

    /**
     * Re-checks a finished download using its exact OpenSubtitles video hash. This gives
     * subtitle providers the release fingerprint instead of only the show id and filename.
     */
    suspend fun prepareCompleted(item: DownloadItem, localVideoUri: String) {
        prepareMutexFor(localVideoUri).withLock {
            prepareLocked(item, localVideoUri, verifyHash = true)
        }
    }

    suspend fun addUserSubtitle(
        localVideoUri: String,
        name: String,
        language: String,
        text: String,
    ) {
        prepareMutexFor(localVideoUri).withLock {
            withContext(Dispatchers.Default) {
                require(text.isNotBlank() && PlayerSubtitleCueParser.parse(text, name).isNotEmpty())
                val storage = DownloadSubtitleStorage(localVideoUri)
                val manifest = readManifest(storage)
                val saved = manifest.tracks
                    .filter { storage.localFileUri(it.fileName) != null }
                    .toMutableList()
                val nextIndex = (saved.maxOfOrNull {
                    it.fileName.substringBefore('.').toIntOrNull() ?: -1
                } ?: -1) + 1
                storeUserSubtitle(
                    storage = storage,
                    saved = saved,
                    name = name,
                    language = language,
                    text = text,
                    nextIndex = nextIndex,
                )
                storage.write(
                    "manifest.json",
                    json.encodeToString(
                        SubtitleManifest(
                            complete = true,
                            videoHash = manifest.videoHash,
                            tracks = saved,
                        ),
                    ),
                )
            }
        }
    }

    private suspend fun prepareMutexFor(localVideoUri: String): Mutex =
        prepareMutexGuard.withLock {
            prepareMutexes.getOrPut(localVideoUri) { Mutex() }
        }

    private suspend fun prepareLocked(
        item: DownloadItem,
        localVideoUri: String,
        verifyHash: Boolean,
    ) = withContext(Dispatchers.Default) {
        val storage = DownloadSubtitleStorage(localVideoUri)
        val initialManifest = readManifest(storage)
        val saved = initialManifest.tracks
            .filter { storage.localFileUri(it.fileName) != null }
            .toMutableList()
        var nextFileIndex = (saved.maxOfOrNull {
            it.fileName.substringBefore('.').toIntOrNull() ?: -1
        } ?: -1) + 1

        if (!(initialManifest.complete && saved.size == initialManifest.tracks.size)) {
            val addonSubtitles = loadAddonSubtitles(item.subtitleRequests).map {
                StreamSubtitle(url = it.url, language = it.language, name = it.display)
            }
            val pending = (item.sourceSubtitles + addonSubtitles)
                .distinctBy { it.url }
                .filter { subtitle ->
                    subtitle.isRemoteHttp() && saved.none { it.sourceUrl == subtitle.url }
                }
            nextFileIndex = fetchAndStore(
                subtitles = pending,
                storage = storage,
                saved = saved,
                startIndex = nextFileIndex,
                persistComplete = false,
                persistedHash = initialManifest.videoHash,
                hashMatched = false,
            )
            currentCoroutineContext().ensureActive()
            storage.write(
                "manifest.json",
                json.encodeToString(
                    SubtitleManifest(
                        complete = true,
                        videoHash = initialManifest.videoHash,
                        tracks = saved.toList(),
                    ),
                ),
            )
        }

        val savedBeforeUploads = saved.size
        nextFileIndex = copyUploadedSubtitles(
            item = item,
            storage = storage,
            saved = saved,
            startIndex = nextFileIndex,
        )
        if (saved.size != savedBeforeUploads) {
            storage.write(
                "manifest.json",
                json.encodeToString(
                    SubtitleManifest(
                        complete = true,
                        videoHash = initialManifest.videoHash,
                        tracks = saved.toList(),
                    ),
                ),
            )
        }
        if (!verifyHash) return@withContext
        if (item.subtitleRequests.isEmpty() && item.sourceSubtitles.isEmpty()) return@withContext

        val (videoHash, fileSize) = computeLocalVideoHash(localVideoUri) ?: return@withContext
        val manifestAfterGeneric = readManifest(storage)
        if (manifestAfterGeneric.videoHash == videoHash) return@withContext

        val extras = SubtitleRequestExtras(
            filename = sourceFilenameFromUrl(item.sourceUrl) ?: item.fileName,
            videoSize = fileSize,
            videoHash = videoHash,
        )
        val hashRequests = item.subtitleRequests
            .ifEmpty {
                addonSubtitleRequests(
                    type = item.contentType,
                    videoId = item.videoId,
                    extras = extras,
                )
            }
            .map { it.withSubtitleExtras(extras) }

        if (hashRequests.isNotEmpty()) {
            val hashCandidates = loadAddonSubtitles(hashRequests).map {
                StreamSubtitle(url = it.url, language = it.language, name = it.display)
            }
            val prioritized = prioritizeHashSubtitles(hashCandidates, saved)
            nextFileIndex = fetchAndStore(
                subtitles = prioritized,
                storage = storage,
                saved = saved,
                startIndex = nextFileIndex,
                persistComplete = true,
                persistedHash = manifestAfterGeneric.videoHash,
                hashMatched = true,
            )
        }

        currentCoroutineContext().ensureActive()
        storage.write(
            "manifest.json",
            json.encodeToString(
                SubtitleManifest(
                    complete = true,
                    videoHash = videoHash,
                    tracks = saved.toList(),
                ),
            ),
        )
    }

    fun localSubtitles(localVideoUri: String): List<StreamSubtitle> {
        if (
            !localVideoUri.startsWith("file:", ignoreCase = true) &&
            !localVideoUri.startsWith("content:", ignoreCase = true)
        ) return emptyList()
        val storage = DownloadSubtitleStorage(localVideoUri)
        val preferredLanguage = preferredSubtitleLanguage()
        return readManifest(storage).tracks
            .sortedWith(
                compareBy<DownloadedSubtitle> { track ->
                    when {
                        preferredLanguage != null &&
                            SubtitleLanguageMatching.matchesLanguageCode(track.language, preferredLanguage) -> 0
                        SubtitleLanguageMatching.matchesLanguageCode(track.language, "ar") -> 1
                        else -> 2
                    }
                }.thenBy { track ->
                    when {
                        track.userUploaded -> 0
                        track.hashMatched -> 1
                        else -> 2
                    }
                },
            )
            .mapNotNull { track ->
                val uri = storage.localFileUri(track.fileName) ?: return@mapNotNull null
                StreamSubtitle(url = uri, language = track.language, name = track.name)
            }
    }

    private suspend fun fetchAndStore(
        subtitles: List<StreamSubtitle>,
        storage: DownloadSubtitleStorage,
        saved: MutableList<DownloadedSubtitle>,
        startIndex: Int,
        persistComplete: Boolean,
        persistedHash: String?,
        hashMatched: Boolean,
    ): Int {
        var nextFileIndex = startIndex
        for (batch in subtitles.chunked(4)) {
            val fetched = coroutineScope {
                batch.map { subtitle ->
                    async {
                        val body = try {
                            withTimeoutOrNull(15_000L) {
                                httpGetTextWithHeaders(subtitle.url, subtitle.headers.orEmpty())
                            }?.takeIf {
                                it.isNotBlank() &&
                                    PlayerSubtitleCueParser.parse(it, subtitle.url).isNotEmpty()
                            }
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            null
                        }
                        subtitle to body
                    }
                }.awaitAll()
            }
            for ((subtitle, body) in fetched) {
                currentCoroutineContext().ensureActive()
                if (body == null) continue
                val extension = PlayerSubtitleCueParser.fileExtension(body, subtitle.url)
                val fileName = "${nextFileIndex++}.$extension"
                try {
                    storage.write(fileName, body)
                    saved += DownloadedSubtitle(
                        sourceUrl = subtitle.url,
                        fileName = fileName,
                        language = subtitle.language,
                        name = subtitle.name,
                        hashMatched = hashMatched,
                    )
                    storage.write(
                        "manifest.json",
                        json.encodeToString(
                            SubtitleManifest(
                                complete = persistComplete,
                                videoHash = persistedHash,
                                tracks = saved.toList(),
                            ),
                        ),
                    )
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
        }
        return nextFileIndex
    }

    private suspend fun copyUploadedSubtitles(
        item: DownloadItem,
        storage: DownloadSubtitleStorage,
        saved: MutableList<DownloadedSubtitle>,
        startIndex: Int,
    ): Int {
        val contentKey = UploadedSubtitles.contentKey(
            type = item.contentType,
            parentMetaId = item.parentMetaId,
            videoId = item.videoId,
            season = item.seasonNumber,
            episode = item.episodeNumber,
        )
        var nextFileIndex = startIndex
        for (record in UploadedSubtitles.list(contentKey)) {
            val sourceUrl = "uploaded:${record.id}"
            if (saved.any { it.sourceUrl == sourceUrl }) continue
            val text = UploadedSubtitles.read(contentKey, record)
                ?.decodeToString()
                ?.takeIf {
                    it.isNotBlank() &&
                        PlayerSubtitleCueParser.parse(it, record.name).isNotEmpty()
                }
                ?: continue
            nextFileIndex = storeUserSubtitle(
                storage = storage,
                saved = saved,
                name = record.name,
                language = record.language,
                text = text,
                nextIndex = nextFileIndex,
            )
        }
        return nextFileIndex
    }

    private fun storeUserSubtitle(
        storage: DownloadSubtitleStorage,
        saved: MutableList<DownloadedSubtitle>,
        name: String,
        language: String,
        text: String,
        nextIndex: Int,
    ): Int {
        val id = SimklPkceCrypto.sha256(text.encodeToByteArray())
            .take(8)
            .joinToString("") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }
        val sourceUrl = "uploaded:$id"
        if (saved.any { it.sourceUrl == sourceUrl }) return nextIndex
        val extension = PlayerSubtitleCueParser.fileExtension(text, name)
        val fileName = "user_${id}.$extension"
        storage.write(fileName, text)
        saved.removeAll { it.name == name && it.language == language }
        saved += DownloadedSubtitle(
            sourceUrl = sourceUrl,
            fileName = fileName,
            language = language,
            name = name,
            userUploaded = true,
        )
        return nextIndex
    }

    private fun prioritizeHashSubtitles(
        candidates: List<StreamSubtitle>,
        saved: List<DownloadedSubtitle>,
    ): List<StreamSubtitle> {
        val available = candidates
            .distinctBy { it.url }
            .filter { subtitle ->
                subtitle.isRemoteHttp() && saved.none { it.sourceUrl == subtitle.url }
            }
        val targets = buildList {
            add("ar")
            preferredSubtitleLanguage()?.let(::add)
        }.distinct()
        val chosen = mutableListOf<StreamSubtitle>()
        for ((index, target) in targets.withIndex()) {
            val limit = if (index == 0) 3 else 1
            chosen += available
                .filter { SubtitleLanguageMatching.matchesLanguageCode(it.language, target) }
                .take(limit)
            if (chosen.size >= HashSubtitleLimit) break
        }
        return chosen.distinctBy { it.url }.take(HashSubtitleLimit)
    }

    private fun preferredSubtitleLanguage(): String? =
        normalizeLanguageCode(PlayerSettingsRepository.uiState.value.preferredSubtitleLanguage)
            ?.takeUnless {
                it == SubtitleLanguageOption.NONE ||
                    it == SubtitleLanguageOption.FORCED ||
                    it == SubtitleLanguageOption.DEVICE
            }

    private fun StreamSubtitle.isRemoteHttp(): Boolean =
        url.startsWith("https://", ignoreCase = true) ||
            url.startsWith("http://", ignoreCase = true)

    private fun readManifest(storage: DownloadSubtitleStorage): SubtitleManifest =
        runCatching {
            storage.read("manifest.json")?.let { json.decodeFromString<SubtitleManifest>(it) }
        }.getOrNull() ?: SubtitleManifest()
}

@Serializable
private data class SubtitleManifest(
    val complete: Boolean = false,
    val videoHash: String? = null,
    val tracks: List<DownloadedSubtitle> = emptyList(),
)

@Serializable
private data class DownloadedSubtitle(
    val sourceUrl: String,
    val fileName: String,
    val language: String,
    val name: String? = null,
    val hashMatched: Boolean = false,
    val userUploaded: Boolean = false,
)

internal expect class DownloadSubtitleStorage(localVideoUri: String) {
    fun read(fileName: String): String?
    fun write(fileName: String, text: String)
    fun localFileUri(fileName: String): String?
    fun remove()
}
