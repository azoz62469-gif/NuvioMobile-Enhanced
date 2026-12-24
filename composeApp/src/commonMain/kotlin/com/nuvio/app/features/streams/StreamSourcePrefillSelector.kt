package com.nuvio.app.features.streams

import com.nuvio.app.features.debrid.DebridStreamFacts
import com.nuvio.app.features.debrid.DebridStreamMetadata
import com.nuvio.app.features.debrid.DebridStreamPreferences
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.downloads.DownloadPreferredResolution
import com.nuvio.app.features.downloads.isSupportedDownloadUrl
import com.nuvio.app.features.downloads.isDownloadableDirectUrl

internal data class StreamSelectionResult(
    val stream: StreamItem,
    val facts: DebridStreamFacts,
    val sizeBytes: Long?,
)

/**
 * Picks the source to download for each episode of a batch download.
 *
 * Only download-capable streams are considered. When Smart sorting is on, it picks the highest
 * ranked stream in the Smart Streams order the stream list shows (what playback auto-play
 * would choose), so batch downloads start from the same source people stream from. The
 * download preferred resolution is used as a floor when a better-ranked stream meets it.
 *
 * Otherwise (Smart sorting off or nothing ranks) it prefers, in order:
 * 1. the smallest stream at or above the preferred resolution;
 * 2. otherwise the highest lower resolution, smallest first;
 * 3. otherwise, when no resolution is known, the smallest stream.
 * A known size beats an unknown one, and ties keep the input order.
 */
internal object StreamSourcePrefillSelector {

    private const val MIN_VALID_FILE_SIZE_BYTES = 10_000_000L
    private const val MAX_VALID_FILE_SIZE_BYTES = 250_000_000_000L

    private val smallestFirst = compareBy<Candidate> { it.size == null }
        .thenBy { it.size ?: Long.MAX_VALUE }
        .thenBy { it.index }

    /** Debrid links count as eligible because they are resolved when the download is queued. */
    fun selectForBatch(
        streams: List<StreamItem>,
        preferredResolution: DownloadPreferredResolution = DownloadPreferredResolution.DEFAULT,
        isEpisode: Boolean = true,
        smartSettings: SmartStreamSettings? = SmartStreamSettingsRepository.state.value,
        device: SmartDeviceProfile = currentSmartDeviceProfile(),
        releaseContext: StreamReleaseContext? = null,
    ): StreamSelectionResult? {
        val candidates = streams
            .filter(::isDownloadCapable)
            .filterNot {
                it.isHiddenByOriginalAudioFilter(
                    context = releaseContext,
                    enabled = smartSettings?.hideNonOriginalReleases == true,
                )
            }
            .mapIndexed { index, stream ->
                Candidate(
                    index = index,
                    stream = stream,
                    facts = DebridStreamMetadata.facts(stream, DebridStreamPreferences()),
                    size = sizeBytes(stream),
                )
            }
        if (candidates.isEmpty()) return null

        val preferred = preferredResolution.resolution
        if (smartSettings != null && smartSettings.smartSorting) {
            selectBySmartRanking(
                candidates = candidates,
                preferredResolution = preferred,
                isEpisode = isEpisode,
                settings = smartSettings,
                device = device,
                releaseContext = releaseContext,
            )?.let { return it }
        }

        val selected = candidates.filter { it.resolution >= preferred }.minWithOrNull(smallestFirst)
            ?: candidates.filter { it.resolution in 1 until preferred }
                .minWithOrNull(compareByDescending<Candidate> { it.resolution }.then(smallestFirst))
            ?: candidates.minWithOrNull(smallestFirst)
            ?: return null
        return StreamSelectionResult(stream = selected.stream, facts = selected.facts, sizeBytes = selected.size)
    }

    /**
     * Ranks the download-capable candidates the same way the Smart Streams list does and keeps
     * the first one at or above [preferredResolution], or the very first one when none reaches it.
     */
    private fun selectBySmartRanking(
        candidates: List<Candidate>,
        preferredResolution: Int,
        isEpisode: Boolean,
        settings: SmartStreamSettings,
        device: SmartDeviceProfile,
        releaseContext: StreamReleaseContext?,
    ): StreamSelectionResult? {
        val debridEnabled = runCatching {
            DebridSettingsRepository.snapshot().canResolvePlayableLinks
        }.getOrDefault(false)
        val ranked = runCatching {
            SmartStreamRanking.rankForAutoPlay(
                streams = candidates.map { it.stream },
                settings = settings,
                device = device,
                debridEnabled = debridEnabled,
                isEpisode = isEpisode,
                releaseContext = releaseContext,
            ).ranked
        }.getOrNull().orEmpty()
        if (ranked.isEmpty()) return null
        val candidateByStream = candidates.associateBy { it.stream }
        val rankedCandidates = ranked.mapNotNull { candidateByStream[it.stream] }
        if (rankedCandidates.isEmpty()) return null
        val selected = rankedCandidates.firstOrNull { it.resolution >= preferredResolution }
            ?: rankedCandidates.first()
        return StreamSelectionResult(stream = selected.stream, facts = selected.facts, sizeBytes = selected.size)
    }

    private fun isDownloadCapable(stream: StreamItem): Boolean {
        return isDownloadableDirectUrl(stream.playableDirectUrl) ||
            DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream)
    }

    private data class Candidate(
        val index: Int,
        val stream: StreamItem,
        val facts: DebridStreamFacts,
        val size: Long?,
    ) {
        val resolution: Int get() = facts.resolution.value
    }

    private fun isPlausibleFileSize(size: Long): Boolean =
        size in MIN_VALID_FILE_SIZE_BYTES..MAX_VALID_FILE_SIZE_BYTES

    fun sizeBytes(stream: StreamItem): Long? =
        stream.clientResolve?.stream?.raw?.size?.takeIf(::isPlausibleFileSize)
            ?: stream.behaviorHints.videoSize?.takeIf(::isPlausibleFileSize)
}

fun StreamItem.isResolverDependent(): Boolean =
    isDirectDebridStream || needsLocalDebridResolve
