package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamSubtitle

internal fun String.isLocalSubtitleUri(): Boolean {
    val trimmed = trim()
    val scheme = trimmed.substringBefore(':', missingDelimiterValue = "")
        .lowercase()
    return when {
        scheme == "file" || scheme == "content" || scheme == "android.resource" -> true
        ':' !in trimmed && trimmed.startsWith("/") -> true
        else -> false
    }
}

internal fun StreamSubtitle.toAddonSubtitle(): AddonSubtitle = AddonSubtitle(
    id = url,
    url = url,
    language = language,
    display = name?.takeIf { it.isNotBlank() } ?: language,
    addonName = name,
)

private fun PlayerScreenRuntime.hasLocalDownloadSubtitles(): Boolean =
    activeSourceUrl.isLocalSubtitleUri() &&
        externalSubtitles.any { it.url.isLocalSubtitleUri() }

private fun PlayerScreenRuntime.hasLocalDownloadedArabicSubtitle(): Boolean =
    hasLocalDownloadSubtitles() &&
        externalSubtitles.any { subtitle ->
            subtitle.url.isLocalSubtitleUri() &&
                (
                    SubtitleLanguageMatching.matchesLanguageCode(subtitle.language, "ar") ||
                        SubtitleLanguageMatching.matchesLanguageCode(subtitle.name, "ar")
                    )
        }

private fun PlayerScreenRuntime.hasAvailableSubtitleLanguage(target: String): Boolean {
    if (hasLocalDownloadSubtitles()) {
        return externalSubtitles.any {
            it.url.isLocalSubtitleUri() &&
                SubtitleLanguageMatching.matchesLanguageCode(it.language, target)
        }
    }
    return subtitleTracks.any { subtitleTrackMatchesLanguage(it, target) } ||
        addonSubtitles.any { SubtitleLanguageMatching.matchesLanguageCode(it.language, target) } ||
        externalSubtitles.any { SubtitleLanguageMatching.matchesLanguageCode(it.language, target) }
}

/**
 * Downloaded files carry their subtitles as local sidecars. When no explicit subtitle language
 * is configured, prefer Arabic for those local files so the bundled subtitle is selected
 * automatically without changing normal streaming behavior.
 */
internal fun PlayerScreenRuntime.effectivePreferredSubtitleTargetsForPlayback(): List<String> {
    val preferred = playerSettingsUiState.preferredSubtitleLanguage
    val secondary = playerSettingsUiState.secondaryPreferredSubtitleLanguage
    val configured = resolvePreferredSubtitleLanguageTargets(
        preferredSubtitleLanguage = preferred,
        secondaryPreferredSubtitleLanguage = secondary,
        deviceLanguages = DeviceLanguagePreferences.preferredLanguageCodes(),
    )
    val normalizedPreferred = normalizeLanguageCode(preferred) ?: SubtitleLanguageOption.NONE
    if (normalizedPreferred == SubtitleLanguageOption.FORCED) return configured
    if (!hasLocalDownloadedArabicSubtitle()) return configured
    val configuredAvailable = configured.any(::hasAvailableSubtitleLanguage)
    if (configured.isNotEmpty() && configuredAvailable) return configured
    return (listOf("ar") + configured).distinct()
}

internal fun mergeStreamAndAddonSubtitles(
    addonSubtitles: List<AddonSubtitle>,
    streamSubtitles: List<StreamSubtitle>,
): List<AddonSubtitle> {
    val remoteStreamSubtitles = streamSubtitles.filterNot { it.url.isLocalSubtitleUri() }
    if (remoteStreamSubtitles.isEmpty()) return addonSubtitles
    return (remoteStreamSubtitles.map { it.toAddonSubtitle() } + addonSubtitles)
        .distinctBy { "${it.id}|${it.url}" }
}
