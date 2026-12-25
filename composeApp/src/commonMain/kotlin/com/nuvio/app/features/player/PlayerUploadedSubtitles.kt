package com.nuvio.app.features.player

import com.nuvio.app.features.downloads.DownloadSubtitles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res

internal const val BundledCukurS01E23AddonId = "bundled:cukur-s01e23-ar-original"
private const val CukurS01E23ResourcePath = "files/subtitles/tt7431994-s01e23-ar.srt"
private const val CukurS01E23StoredFileName = "bundled_cukur_s01e23_ar.srt"

internal fun PlayerScreenRuntime.uploadedSubtitleContentKey(): String =
    UploadedSubtitles.contentKey(
        type = activeAddonSubtitleType,
        parentMetaId = parentMetaId,
        videoId = activeVideoId,
        season = activeSeasonNumber,
        episode = activeEpisodeNumber,
    )

internal suspend fun PlayerScreenRuntime.refreshUploadedSubtitlesForActiveItem() {
    val contentKey = uploadedSubtitleContentKey()
    uploadedSubtitles = withContext(Dispatchers.Default) {
        val stored = UploadedSubtitles.list(contentKey).map(UploadedSubtitles::toAddonSubtitle)
        val bundled = bundledSubtitleForActiveItem(contentKey)
        (listOfNotNull(bundled) + stored).distinctBy { it.url }
    }
}

private suspend fun PlayerScreenRuntime.bundledSubtitleForActiveItem(
    contentKey: String,
): AddonSubtitle? {
    val parentId = parentMetaId.trim().substringBefore(':')
    val videoBaseId = activeVideoId?.trim()?.substringBefore(':')
    val matchesShow = parentId == "tt7431994" || videoBaseId == "tt7431994"
    if (!matchesShow || activeSeasonNumber != 1 || activeEpisodeNumber != 23) return null

    val bytes = runCatching { Res.readBytes(CukurS01E23ResourcePath) }.getOrNull()
        ?.takeIf { it.isNotEmpty() }
        ?: return null
    val written = runCatching {
        UploadedSubtitleStorage.write(contentKey, CukurS01E23StoredFileName, bytes)
        UploadedSubtitleStorage.fileUri(contentKey, CukurS01E23StoredFileName)
    }.getOrNull() ?: return null
    return AddonSubtitle(
        id = BundledCukurS01E23AddonId,
        url = written,
        language = "ar",
        display = "\u0627\u0644\u0639\u0631\u0628\u064a\u0629 - \u0627\u0644\u062d\u0641\u0631\u0629 S01E23 (\u0627\u0644\u0646\u0633\u062e\u0629 \u0627\u0644\u0623\u0635\u0644\u064a\u0629)",
        addonName = null,
        title = "\u0627\u0644\u062d\u0641\u0631\u0629 S01E23 - \u0627\u0644\u0646\u0633\u062e\u0629 \u0627\u0644\u0623\u0635\u0644\u064a\u0629 2\u0633 18\u062f",
    )
}

internal fun PlayerScreenRuntime.mergedAddonSubtitles(
    repositorySubtitles: List<AddonSubtitle>,
): List<AddonSubtitle> {
    val base = mergeStreamAndAddonSubtitles(repositorySubtitles, externalSubtitles)
    val localSidecars = externalSubtitles.filter { it.url.isLocalSubtitleUri() }
    val uploadsWithoutSidecarDuplicates = uploadedSubtitles.filterNot { uploaded ->
        localSidecars.any { local ->
            local.name == uploaded.display &&
                SubtitleLanguageMatching.matchesLanguageCode(uploaded.language, local.language)
        }
    }
    return (uploadsWithoutSidecarDuplicates + base)
        .distinctBy { "${it.id}|${it.url}" }
}

/**
 * Imports a user-selected subtitle file, keeps it with this episode across launches, and selects
 * it immediately. For downloaded videos it is also copied into the download's sidecar folder.
 */
internal fun PlayerScreenRuntime.importUploadedSubtitle(
    file: UploadedSubtitleFile,
): Boolean {
    val contentKey = uploadedSubtitleContentKey()
    val record = runCatching { UploadedSubtitles.import(contentKey, file) }.getOrNull()
        ?: return false
    val addon = UploadedSubtitles.toAddonSubtitle(record)
    uploadedSubtitles = (listOf(addon) + uploadedSubtitles.filterNot { it.url == addon.url })
        .distinctBy { it.url }

    if (activeSourceUrl.isLocalSubtitleUri()) {
        val localVideoUri = activeSourceUrl
        scope.launch {
            val bytes = UploadedSubtitles.read(contentKey, record) ?: return@launch
            runCatching {
                DownloadSubtitles.addUserSubtitle(
                    localVideoUri = localVideoUri,
                    name = record.name,
                    language = record.language,
                    text = bytes.decodeToString(),
                )
            }
        }
    }

    clearAutoSubtitleState()
    isUserExplicitSubtitleSelection = true
    selectedAddonSubtitleId = addon.selectionKey
    selectedSubtitleIndex = -1
    useCustomSubtitles = true
    preferredSubtitleSelectionApplied = true
    persistAddonSubtitlePreference(addon)
    attachSelectedAddonSubtitleWithAutoSync(addon.url)
    if (hasBurnedInServerSubtitle) clearServerSubtitleTrack()
    return true
}
