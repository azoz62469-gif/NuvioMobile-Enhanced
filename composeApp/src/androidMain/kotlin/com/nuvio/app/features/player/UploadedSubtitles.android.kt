package com.nuvio.app.features.player

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

internal actual object UploadedSubtitleStorage {
    private val safeKey = Regex("[A-Za-z0-9._-]+")

    private fun directory(contentKey: String): File {
        require(safeKey.matches(contentKey))
        val context = requireNotNull(PlayerSettingsStorage.applicationContext())
        return File(File(context.filesDir, "uploaded-subtitles"), contentKey)
    }

    private fun file(contentKey: String, fileName: String): File {
        require(
            fileName.isNotBlank() &&
                '/' !in fileName &&
                '\\' !in fileName &&
                fileName != "." &&
                fileName != "..",
        )
        return File(directory(contentKey), fileName)
    }

    actual fun listFileNames(contentKey: String): List<String> =
        directory(contentKey)
            .takeIf { it.isDirectory }
            ?.listFiles()
            ?.filter { it.isFile }
            ?.map { it.name }
            .orEmpty()

    actual fun read(contentKey: String, fileName: String): ByteArray? =
        file(contentKey, fileName).takeIf { it.isFile }?.readBytes()

    actual fun write(contentKey: String, fileName: String, bytes: ByteArray) {
        val target = file(contentKey, fileName)
        check(target.parentFile?.isDirectory == true || target.parentFile?.mkdirs() == true)
        val temporary = File(target.path + ".tmp")
        temporary.writeBytes(bytes)
        if (target.exists()) target.delete()
        check(temporary.renameTo(target))
    }

    actual fun fileUri(contentKey: String, fileName: String): String? =
        file(contentKey, fileName).takeIf { it.isFile }?.toURI()?.toString()
}

@Composable
internal actual fun rememberSubtitleFilePicker(
    onResult: (Result<UploadedSubtitleFile>) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    val name = resolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "subtitle.srt"
                    val bytes = requireNotNull(resolver.openInputStream(uri)).use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(output.size() + count <= MaxUploadedSubtitleBytes)
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    UploadedSubtitleFile(name = name, bytes = bytes)
                }
            }
            latestResult.value(result)
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}
