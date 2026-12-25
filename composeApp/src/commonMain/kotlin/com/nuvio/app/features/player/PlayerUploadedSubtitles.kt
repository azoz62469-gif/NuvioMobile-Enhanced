package com.nuvio.app.features.player

import com.nuvio.app.features.downloads.DownloadSubtitles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        UploadedSubtitles.list(contentKey).map(UploadedSubtitles::toAddonSubtitle)
    }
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
