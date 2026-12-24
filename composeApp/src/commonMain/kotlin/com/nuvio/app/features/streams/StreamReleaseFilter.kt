package com.nuvio.app.features.streams

import com.nuvio.app.features.details.MetaDetails

/**
 * The title metadata a source list belongs to. Turkish titles use it to keep original-audio
 * releases and hide dubs or similarly named shows returned for the same id.
 */
data class StreamReleaseContext(
    val title: String,
    val originalTitle: String? = null,
    val originalLanguage: String? = null,
    val country: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val isSeries: Boolean = true,
) {
    val isTurkishContent: Boolean
        get() {
            val language = originalLanguage?.trim()?.substringBefore('-')?.lowercase()
            if (language == "tr" || language == "tur") return true
            val countryValue = country?.lowercase().orEmpty()
            return TURKISH_COUNTRY_MARKERS.any { countryValue.contains(it) }
        }

    private companion object {
        val TURKISH_COUNTRY_MARKERS = listOf("turkey", "turkiye", "türkiye")
    }

    val isTurkishSeries: Boolean
        get() = isTurkishContent && isSeries
}

internal fun MetaDetails.toStreamReleaseContext(): StreamReleaseContext =
    StreamReleaseContext(
        title = name,
        originalTitle = originalTitle,
        originalLanguage = language,
        country = country,
        isSeries = type.equals("series", ignoreCase = true),
    )

internal fun StreamReleaseContext?.forEpisode(season: Int?, episode: Int?): StreamReleaseContext? =
    this?.copy(seasonNumber = season, episodeNumber = episode)

internal fun StreamReleaseContext?.allowsTurkishSeriesAutomation(): Boolean =
    this?.isTurkishSeries == true

/**
 * Shared source gate for Turkish titles.
 *
 * It applies only to Turkish series, so movies and every other show keep their normal sources.
 * For those Turkish series it removes:
 * - Russian-only audio releases (for example `rus.profes` or `Rus.Eng`);
 * - wrong-show matches returned under the same id (for example The Pitt for The Pit / Cukur);
 * - SHAHID's offset episode numbering (for example S01E101 when S01E01 was requested).
 */
internal fun StreamItem.isHiddenByOriginalAudioFilter(
    context: StreamReleaseContext?,
    enabled: Boolean,
): Boolean {
    if (!enabled || context?.isTurkishSeries != true) return false
    if (isShahidCutRelease()) return true
    return isRussianOnlyAudioRelease() ||
        isShahidOffsetEpisodeRelease(context) ||
        isDifferentShowRelease(context)
}

internal fun StreamItem.isShahidCutRelease(): Boolean =
    "shahid" in releaseMatchTokens()

private fun StreamItem.isRussianOnlyAudioRelease(): Boolean {
    val tokens = audioIdentityTexts().flatMap { it.matchTokens() }
    if (tokens.any { it in TURKISH_AUDIO_TOKENS }) return false
    if (tokens.any { it in RUSSIAN_AUDIO_TOKENS }) return true
    return audioIdentityTexts().any { text -> text.any { it in '\u0400'..'\u04FF' } }
}

private fun StreamItem.isShahidOffsetEpisodeRelease(context: StreamReleaseContext): Boolean {
    val requestedEpisode = context.episodeNumber?.takeIf { it > 0 } ?: return false
    val marker = releaseTitleSource()
        ?.let(::extractEpisodeMarker)
        ?: return false
    if (marker.episode == requestedEpisode) return false
    val markerSeason = marker.season ?: context.seasonNumber
    val offsetEpisode = markerSeason?.let { it * 100 + requestedEpisode } ?: (100 + requestedEpisode)
    return marker.episode == offsetEpisode || marker.episode == 100 + requestedEpisode
}

private fun StreamItem.isDifferentShowRelease(context: StreamReleaseContext): Boolean {
    val candidate = releaseTitleSource()?.extractLeadTokens().orEmpty()
    if (candidate.isEmpty()) return false

    val aliases = context.titleAliases()
    if (aliases.isEmpty()) return false
    if (aliases.any { alias -> candidate.containsSequence(alias) }) return false

    val authoritativeLatinTitle = context.originalTitle
        ?.matchTokens()
        ?.let { tokens -> tokens.isLatinAlias() }
        == true
    if (authoritativeLatinTitle) return true

    // Without TMDB's original title, only reject a near-identical spelling such as
    // "The Pitt" for "The Pit". Alternate-language titles such as "Cukur" must stay visible.
    val candidateText = candidate.joinToString("")
    return aliases.any { alias ->
        val aliasText = alias.joinToString("")
        val shorter = minOf(aliasText.length, candidateText.length)
        shorter >= 5 && levenshtein(aliasText, candidateText) <= 1
    }
}

private fun StreamReleaseContext.titleAliases(): List<List<String>> = buildList {
    listOf(title, originalTitle).forEach { raw ->
        if (raw.isNullOrBlank()) return@forEach
        val tokens = raw.matchTokens()
        if (!tokens.isLatinAlias()) return@forEach
        add(tokens)
        if (tokens.size > 1 && tokens.first() in LEADING_ARTICLES) {
            add(tokens.drop(1))
        }
        if (tokens.size > 1 && tokens.last().length == 4 && tokens.last().all { it.isDigit() }) {
            add(tokens.dropLast(1))
        }
    }
}.distinct()

private fun List<String>.isLatinAlias(): Boolean =
    isNotEmpty() &&
        sumOf { it.length } >= 3 &&
        any { token -> token.any { it in 'a'..'z' } }

private fun List<String>.containsSequence(sequence: List<String>): Boolean {
    if (sequence.isEmpty() || sequence.size > size) return false
    return indices.any { start ->
        start + sequence.size <= size &&
            sequence.indices.all { offset -> this[start + offset] == sequence[offset] }
    }
}

private fun StreamItem.releaseMatchTokens(): List<String> =
    StreamBadgeMatcher.badgeMatchCandidates(this).flatMap { it.matchTokens() }

private fun StreamItem.audioIdentityTexts(): List<String> = buildList {
    clientResolve?.stream?.raw?.filename?.takeIf { it.isNotBlank() }?.let { add(it) }
    clientResolve?.filename?.takeIf { it.isNotBlank() }?.let { add(it) }
    behaviorHints.filename?.takeIf { it.isNotBlank() }?.let { add(it) }
    debridCacheStatus?.cachedName?.takeIf { it.isNotBlank() }?.let { add(it) }
    title?.takeIf { it.isNotBlank() }?.let { add(it) }
    name?.takeIf { it.isNotBlank() }?.let { add(it) }
    description?.takeIf { it.isNotBlank() }?.let { it.descriptionReleaseInfo() }?.let { add(it) }
}

private fun StreamItem.releaseTitleSource(): String? = sequenceOf(
    clientResolve?.stream?.raw?.filename,
    clientResolve?.filename,
    behaviorHints.filename,
    debridCacheStatus?.cachedName,
    title,
    description?.let(::descriptionReleaseInfo),
    name,
).firstOrNull { value -> !value.isNullOrBlank() && looksLikeReleaseName(value) }

private fun looksLikeReleaseName(value: String): Boolean =
    RELEASE_CUTOFFS.any { it.containsMatchIn(value) } ||
        (value.length >= 8 && value.contains('.'))

private fun String.descriptionReleaseInfo(): String {
    val info = substringAfter(DESCRIPTION_INFO_MARKER, missingDelimiterValue = "")
    val raw = if (info.isNotBlank()) info else lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
    return raw
        .substringBefore("📦")
        .substringBefore("⛿")
        .substringBefore("SUB (")
        .substringBefore("SUB(", ignoreCase = true)
        .trim()
}

private data class EpisodeMarker(val season: Int?, val episode: Int)

private fun extractEpisodeMarker(value: String): EpisodeMarker? {
    SXXEYY_MARKER.find(value)?.let { match ->
        val episode = match.groupValues[2].toIntOrNull()
        if (episode != null) {
            return EpisodeMarker(
                season = match.groupValues[1].toIntOrNull(),
                episode = episode,
            )
        }
    }
    NXYY_MARKER.find(value)?.let { match ->
        val episode = match.groupValues[2].toIntOrNull()
        if (episode != null) {
            return EpisodeMarker(
                season = match.groupValues[1].toIntOrNull(),
                episode = episode,
            )
        }
    }
    EPISODE_ONLY_MARKER.find(value)?.let { match ->
        val episode = match.groupValues[1].toIntOrNull()
        if (episode != null) return EpisodeMarker(season = null, episode = episode)
    }
    return null
}

private fun String.extractLeadTokens(): List<String> {
    val basename = substringAfterLast('/').substringAfterLast('\\').trim()
    val withoutExtension = MEDIA_EXTENSION.replace(basename, "")
    val end = RELEASE_CUTOFFS
        .mapNotNull { regex -> regex.find(withoutExtension)?.range?.first }
        .minOrNull()
        ?: withoutExtension.length
    return withoutExtension.substring(0, end).matchTokens()
}

private fun String.matchTokens(): List<String> {
    val folded = lowercase()
        .replace("\u0307", "")
    val tokens = mutableListOf<String>()
    val word = StringBuilder()
    for (character in folded) {
        if (character.isLetterOrDigit()) {
            word.append(foldLatinCharacter(character))
        } else if (word.isNotEmpty()) {
            tokens += word.toString()
            word.clear()
        }
    }
    if (word.isNotEmpty()) tokens += word.toString()
    return tokens
}

private fun foldLatinCharacter(character: Char): Char = when (character) {
    'á', 'à', 'â', 'ä', 'ã', 'å', 'ā' -> 'a'
    'ç' -> 'c'
    'é', 'è', 'ê', 'ë', 'ē' -> 'e'
    'ğ' -> 'g'
    'í', 'ì', 'î', 'ï', 'ī', 'ı' -> 'i'
    'ñ' -> 'n'
    'ó', 'ò', 'ô', 'ö', 'õ', 'ø', 'ō' -> 'o'
    'ş' -> 's'
    'ú', 'ù', 'û', 'ü', 'ū' -> 'u'
    'ý', 'ÿ' -> 'y'
    'ž' -> 'z'
    'ß' -> 's'
    else -> character
}

private fun levenshtein(left: String, right: String): Int {
    if (left == right) return 0
    if (left.isEmpty()) return right.length
    if (right.isEmpty()) return left.length
    var previous = IntArray(right.length + 1) { it }
    var current = IntArray(right.length + 1)
    left.forEachIndexed { leftIndex, leftChar ->
        current[0] = leftIndex + 1
        right.forEachIndexed { rightIndex, rightChar ->
            val cost = if (leftChar == rightChar) 0 else 1
            current[rightIndex + 1] = minOf(
                current[rightIndex] + 1,
                previous[rightIndex + 1] + 1,
                previous[rightIndex] + cost,
            )
        }
        val swap = previous
        previous = current
        current = swap
    }
    return previous[right.length]
}

private val TURKISH_AUDIO_TOKENS = setOf("tr", "tur", "turkish", "turkce", "türkçe")
private val RUSSIAN_AUDIO_TOKENS = setOf(
    "ru",
    "rus",
    "russian",
    "russkiy",
    "рус",
    "русский",
)
private val LEADING_ARTICLES = setOf("the", "a", "an")
private const val DESCRIPTION_INFO_MARKER = "المعلومات:"

private val MEDIA_EXTENSION = Regex("(?i)\\.(mkv|mp4|avi|mov|m4v|webm|ts|m2ts)$")
private val RELEASE_CUTOFFS = listOf(
    Regex("""(?i)(?<![a-z0-9])s\d{1,3}[ ._-]*e(?:p)?[ ._-]*\d{1,4}(?![a-z0-9])"""),
    Regex("""(?i)(?<![a-z0-9])\d{1,2}x\d{1,4}(?![a-z0-9])"""),
    Regex("""(?i)(?<![a-z0-9])\d{1,4}[ ._-]+(?:ser|sez|sezon|season)(?![a-z0-9])"""),
    Regex("""(?i)(?<![a-z0-9])(?:season|sezon|sezonu)[ ._-]*\d{1,3}(?![a-z0-9])"""),
    Regex("""(?i)(?<![a-z0-9])(?:episode|bolum|bölüm)[ ._-]*\d{1,4}(?![a-z0-9])"""),
    Regex("""(?i)(?<![a-z0-9])ep[ ._-]*\d{1,4}(?![a-z0-9])"""),
    Regex(
        """(?i)(?<![a-z0-9])(?:480p|576p|720p|1080p|1080i|2160p|4k|uhd|webrip|web dl|webdl|web-dl|""" +
            """bluray|blu ray|bdrip|brrip|hdtv|dvdrip|x264|x265|h264|h265|hevc|av1|aac|ddp|remux)(?![a-z0-9])""",
    ),
    Regex("""(?<![a-z0-9])(?:19|20)\d{2}(?![a-z0-9])"""),
)
private val SXXEYY_MARKER = Regex(
    """(?i)(?<![a-z0-9])s(\d{1,3})[ ._-]*e(?:p)?[ ._-]*(\d{1,4})(?![a-z0-9])""",
)
private val NXYY_MARKER = Regex(
    """(?i)(?<![a-z0-9])(\d{1,2})x(\d{1,4})(?![a-z0-9])""",
)
private val EPISODE_ONLY_MARKER = Regex(
    """(?i)(?<![a-z0-9])e(?:p)?[ ._-]*(\d{1,4})(?![a-z0-9])""",
)
