package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.darwin.NSObject
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
internal actual object UploadedSubtitleStorage {
    private val safeKey = Regex("[A-Za-z0-9._-]+")

    private fun directory(contentKey: String): String {
        require(safeKey.matches(contentKey))
        return "${NSHomeDirectory()}/Library/Application Support/uploaded-subtitles/$contentKey"
    }

    private fun path(contentKey: String, fileName: String): String {
        require(
            fileName.isNotBlank() &&
                '/' !in fileName &&
                '\\' !in fileName &&
                fileName != "." &&
                fileName != "..",
        )
        return "${directory(contentKey)}/$fileName"
    }

    actual fun listFileNames(contentKey: String): List<String> =
        NSFileManager.defaultManager
            .contentsOfDirectoryAtPath(directory(contentKey), null)
            .orEmpty()
            .mapNotNull { it as? String }

    actual fun read(contentKey: String, fileName: String): ByteArray? =
        NSData.dataWithContentsOfFile(path(contentKey, fileName))?.toUploadedBytes()

    actual fun write(contentKey: String, fileName: String, bytes: ByteArray) {
        check(
            NSFileManager.defaultManager.createDirectoryAtPath(
                directory(contentKey),
                true,
                null,
                null,
            ),
        )
        val data = bytes.usePinned { pinned ->
            NSData.create(
                bytes = pinned.addressOf(0),
                length = bytes.size.toULong(),
            )
        }
        check(data.writeToFile(path(contentKey, fileName), atomically = true))
    }

    actual fun fileUri(contentKey: String, fileName: String): String? {
        val filePath = path(contentKey, fileName)
        return filePath
            .takeIf { NSFileManager.defaultManager.fileExistsAtPath(it) }
            ?.let { NSURL.fileURLWithPath(it).absoluteString }
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberSubtitleFilePicker(
    onResult: (Result<UploadedSubtitleFile>) -> Unit,
): () -> Unit {
    val presenter = LocalUIViewController.current
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val delegate = remember {
        object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(
                controller: UIDocumentPickerViewController,
                didPickDocumentsAtURLs: List<*>,
            ) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
                scope.launch {
                    val result = withContext(Dispatchers.Default) {
                        val accessed = url.startAccessingSecurityScopedResource()
                        try {
                            runCatching {
                                val path = requireNotNull(url.path)
                                val data = requireNotNull(NSData.dataWithContentsOfFile(path))
                                require(data.length.toLong() in 1..MaxUploadedSubtitleBytes.toLong())
                                UploadedSubtitleFile(
                                    name = url.lastPathComponent ?: "subtitle.srt",
                                    bytes = requireNotNull(data.toUploadedBytes()),
                                )
                            }
                        } finally {
                            if (accessed) url.stopAccessingSecurityScopedResource()
                        }
                    }
                    latestResult.value(result)
                }
            }
        }
    }
    return {
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.text", "public.data"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeImport,
        )
        picker.delegate = delegate
        picker.allowsMultipleSelection = false
        presenter.presentViewController(picker, true, null)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toUploadedBytes(): ByteArray? {
    val size = length.toInt()
    if (size <= 0) return null
    val result = ByteArray(size)
    result.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    return result
}
