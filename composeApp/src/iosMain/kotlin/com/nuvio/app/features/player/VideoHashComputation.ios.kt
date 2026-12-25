package com.nuvio.app.features.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.posix.memcpy

private const val HashChunkSize = 65_536
private const val HashRequestTimeoutSeconds = 8.0

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun computeVideoHash(
    url: String,
    headers: Map<String, String>,
): Pair<String, Long>? = withContext(Dispatchers.Default) {
    if (
        !url.startsWith("http://", ignoreCase = true) &&
        !url.startsWith("https://", ignoreCase = true)
    ) return@withContext null

    var fileSize: Long? = null
    var headBytes: ByteArray? = null

    val headProbe = awaitHashRequest(
        url = url,
        method = "HEAD",
        headers = headers,
        range = null,
    )
    if (headProbe != null && headProbe.statusCode in 200..299) {
        val acceptsRanges = !headProbe.acceptRanges.equals("none", ignoreCase = true)
        val candidateSize = headProbe.contentLength
            ?: headProbe.expectedLength?.takeIf { it > 0L }
        if (acceptsRanges && candidateSize != null && candidateSize >= HashChunkSize * 2L) {
            fileSize = candidateSize
        }
    }

    if (fileSize == null) {
        val firstRange = awaitHashRequest(
            url = url,
            method = "GET",
            headers = headers,
            range = "bytes=0-${HashChunkSize - 1}",
        ) ?: return@withContext null
        if (firstRange.statusCode != 206) return@withContext null
        val totalSize = parseContentRangeTotal(firstRange.contentRange) ?: return@withContext null
        if (totalSize < HashChunkSize * 2L) return@withContext null
        headBytes = firstRange.bytes?.takeIf { it.size == HashChunkSize }
            ?: return@withContext null
        fileSize = totalSize
    }

    val resolvedSize = fileSize ?: return@withContext null
    val head = headBytes ?: awaitHashRequest(
        url = url,
        method = "GET",
        headers = headers,
        range = "bytes=0-${HashChunkSize - 1}",
    )?.let { response ->
        if (response.statusCode != 206) return@let null
        response.bytes?.takeIf { it.size == HashChunkSize }
    } ?: return@withContext null
    val tail = awaitHashRequest(
        url = url,
        method = "GET",
        headers = headers,
        range = "bytes=${resolvedSize - HashChunkSize}-${resolvedSize - 1}",
    )?.let { response ->
        if (response.statusCode != 206) return@let null
        response.bytes?.takeIf { it.size == HashChunkSize }
    } ?: return@withContext null

    val hash = (
        resolvedSize.toULong() +
            head.sumAsUnsignedLongs() +
            tail.sumAsUnsignedLongs()
        ).toString(16).padStart(16, '0')
    hash to resolvedSize
}

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun computeLocalVideoHash(
    localVideoUri: String,
): Pair<String, Long>? = withContext(Dispatchers.Default) {
    if (!localVideoUri.startsWith("file:", ignoreCase = true)) return@withContext null
    val path = NSURL(string = localVideoUri).path ?: return@withContext null
    val fileSize = (NSFileManager.defaultManager.attributesOfItemAtPath(path, null)
        ?.get(NSFileSize) as? NSNumber)?.longLongValue ?: return@withContext null
    if (fileSize < HashChunkSize * 2L) return@withContext null

    val handle = NSFileHandle.fileHandleForReadingAtPath(path) ?: return@withContext null
    try {
        val head = handle.readDataOfLength(HashChunkSize.toULong()).toByteArrayOrNull()
            ?: return@withContext null
        handle.seekToFileOffset((fileSize - HashChunkSize).toULong())
        val tail = handle.readDataOfLength(HashChunkSize.toULong()).toByteArrayOrNull()
            ?: return@withContext null
        if (head.size != HashChunkSize || tail.size != HashChunkSize) return@withContext null
        val hash = (fileSize.toULong() + head.sumAsUnsignedLongs() + tail.sumAsUnsignedLongs())
            .toString(16)
            .padStart(16, '0')
        hash to fileSize
    } finally {
        handle.closeFile()
    }
}

private data class HashHttpResponse(
    val statusCode: Int,
    val contentLength: Long?,
    val expectedLength: Long?,
    val acceptRanges: String?,
    val contentRange: String?,
    val bytes: ByteArray?,
)

@OptIn(ExperimentalForeignApi::class)
private suspend fun awaitHashRequest(
    url: String,
    method: String,
    headers: Map<String, String>,
    range: String?,
): HashHttpResponse? {
    val nativeRequest = NSMutableURLRequest(
        uRL = NSURL(string = url),
        cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
        timeoutInterval = HashRequestTimeoutSeconds,
    )
    nativeRequest.setHTTPMethod(method)
    nativeRequest.setValue("identity", forHTTPHeaderField = "Accept-Encoding")
    headers.forEach { (key, value) ->
        nativeRequest.setValue(value, forHTTPHeaderField = key)
    }
    if (range != null) {
        nativeRequest.setValue(range, forHTTPHeaderField = "Range")
    }

    val result = suspendCancellableCoroutine { continuation ->
        val task = NSURLSession.sharedSession.dataTaskWithRequest(
            nativeRequest,
        ) { data: NSData?, response: NSURLResponse?, error: NSError? ->
            if (continuation.isActive) {
                continuation.resume(Triple(data, response, error))
            }
        }
        continuation.invokeOnCancellation { task.cancel() }
        task.resume()
    }
    if (result.third != null) return null
    val httpResponse = result.second as? NSHTTPURLResponse ?: return null
    return HashHttpResponse(
        statusCode = httpResponse.statusCode.toInt(),
        contentLength = httpResponse
            .valueForHTTPHeaderField("Content-Length")
            ?.toLongOrNull()
            ?.takeIf { it > 0L },
        expectedLength = httpResponse.expectedContentLength.takeIf { it > 0L },
        acceptRanges = httpResponse.valueForHTTPHeaderField("Accept-Ranges"),
        contentRange = httpResponse.valueForHTTPHeaderField("Content-Range"),
        bytes = result.first?.toByteArrayOrNull(),
    )
}

private fun parseContentRangeTotal(value: String?): Long? =
    value
        ?.substringAfterLast('/', missingDelimiterValue = "")
        ?.trim()
        ?.takeIf { it.isNotBlank() && it != "*" }
        ?.toLongOrNull()

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArrayOrNull(): ByteArray? {
    val size = length.toInt()
    if (size <= 0) return null
    val result = ByteArray(size)
    result.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    return result
}

private fun ByteArray.sumAsUnsignedLongs(): ULong {
    var total = 0UL
    var offset = 0
    while (offset + 8 <= size) {
        var value = 0UL
        for (index in 0 until 8) {
            value = value or ((this[offset + index].toUByte().toULong()) shl (index * 8))
        }
        total += value
        offset += 8
    }
    return total
}
