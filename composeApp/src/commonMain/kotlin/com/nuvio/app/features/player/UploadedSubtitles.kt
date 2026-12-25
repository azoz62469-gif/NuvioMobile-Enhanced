package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import com.nuvio.app.features.autosync.SubtitleCharsetDetector
import com.nuvio.app.features.simkl.SimklPkceCrypto

internal const val MaxUploadedSubtitleBytes = 5 * 1024 * 1024

internal data class UploadedSubtitleFile(
    val name: String,
    val bytes: ByteArray,
)

internal data class UploadedSubtitleRecord(
    val id: String,
    val name: String,
    val language: String,
    val fileName: String,
    val url: String,
)

internal object UploadedSubtitles {
    private val invalidFileNameChars = Regex("""[\\/:*?"<>|\u0000]""")
    private val languageTokens = Regex("""[^a-z0-9]+""")

    fun contentKey(
        type: String?,
        parentMetaId: String,
        videoId: String?,
        season: Int?,
        episode: Int?,
    ): String {
        val raw = listOf(
            type.orEmpty(),
            parentMetaId,
            season?.toString().orEmpty(),
            episode?.toString().orEmpty(),
            videoId.orEmpty(),
        ).joinToString("|")
        return raw
            .map { char -> if (char.isLetterOrDigit() || char in "._-") char else '_' }
            .joinToString("")
            .take(160)
            .ifBlank { "unknown" }
    }

    fun import(contentKey: String, file: UploadedSubtitleFile): UploadedSubtitleRecord {
        require(file.bytes.isNotEmpty() && file.bytes.size <= MaxUploadedSubtitleBytes)
        val language = inferLanguage(file.name)
        val text = SubtitleCharsetDetector.decode(file.bytes, languageHint = language)
        require(text.isNotBlank() && PlayerSubtitleCueParser.parse(text, file.name).isNotEmpty())
        val extension = PlayerSubtitleCueParser.fileExtension(text, file.name)
        val id = SimklPkceCrypto.sha256(text.encodeToByteArray())
            .take(8)
            .joinToString("") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }
        val displayName = sanitizeDisplayName(file.name, extension)
        val fileName = "${id}__$displayName"
        UploadedSubtitleStorage.write(contentKey, fileName, text.encodeToByteArray())
        val url = UploadedSubtitleStorage.fileUri(contentKey, fileName)
            ?: error("Uploaded subtitle file was not created")
        return UploadedSubtitleRecord(
            id = id,
            name = displayName,
            language = language,
            fileName = fileName,
            url = url,
        )
    }

    fun list(contentKey: String): List<UploadedSubtitleRecord> =
        UploadedSubtitleStorage.listFileNames(contentKey).mapNotNull { fileName ->
            val id = fileName.substringBefore("__", "").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val displayName = fileName.substringAfter("__", fileName)
            val url = UploadedSubtitleStorage.fileUri(contentKey, fileName) ?: return@mapNotNull null
            UploadedSubtitleRecord(
                id = id,
                name = displayName,
                language = inferLanguage(displayName),
                fileName = fileName,
                url = url,
            )
        }

    fun read(contentKey: String, record: UploadedSubtitleRecord): ByteArray? =
        UploadedSubtitleStorage.read(contentKey, record.fileName)

    fun toAddonSubtitle(record: UploadedSubtitleRecord): AddonSubtitle = AddonSubtitle(
        id = "uploaded:${record.id}",
        url = record.url,
        language = record.language,
        display = record.name,
        addonName = null,
        title = record.name,
    )

    fun inferLanguage(name: String): String {
        val stem = name.substringBeforeLast('.').lowercase()
        if (
            stem.contains("عرب") ||
            stem.contains("عربي") ||
            stem.contains("عربية")
        ) return "ar"
        val tokens = stem.split(languageTokens).filter { it.isNotBlank() }
        return when {
            tokens.any { it in setOf("ar", "ara", "arabic") } -> "ar"
            tokens.any { it in setOf("tr", "tur", "turkish", "turkce", "türkçe") } -> "tr"
            tokens.any { it in setOf("en", "eng", "english") } -> "en"
            tokens.any { it in setOf("fr", "fre", "fra", "french") } -> "fr"
            tokens.any { it in setOf("es", "spa", "spanish") } -> "es"
            tokens.any { it in setOf("de", "ger", "deu", "german") } -> "de"
            else -> "und"
        }
    }

    private fun sanitizeDisplayName(rawName: String, extension: String): String {
        val baseName = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .ifBlank { "subtitle" }
            .replace(invalidFileNameChars, "_")
            .take(90)
        return if (baseName.lowercase().endsWith(".$extension")) {
            baseName
        } else {
            "$baseName.$extension"
        }
    }
}

internal expect object UploadedSubtitleStorage {
    fun listFileNames(contentKey: String): List<String>
    fun read(contentKey: String, fileName: String): ByteArray?
    fun write(contentKey: String, fileName: String, bytes: ByteArray)
    fun fileUri(contentKey: String, fileName: String): String?
}

@Composable
internal expect fun rememberSubtitleFilePicker(
    onResult: (Result<UploadedSubtitleFile>) -> Unit,
): () -> Unit
