package com.nuvio.app.features.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLConnection
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.valueForHTTPHeaderField
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.rewind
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
    val file = fopen(path, "rb") ?: return@withContext null
    try {
        if (fseek(file, 0L, SEEK_END) != 0) return@withContext null
        val fileSize = ftell(file)
        if (fileSize < HashChunkSize * 2L) return@withContext null
        rewind(file)
        val head = ByteArray(HashChunkSize)
        val headRead = head.usePinned { pinned ->
            fread(pinned.addressOf(0), 1.convert(), HashChunkSize.convert(), file).toInt()
        }
        if (headRead != HashChunkSize) return@withContext null
        if (fseek(file, fileSize - HashChunkSize, SEEK_SET) != 0) return@withContext null
        val tail = ByteArray(HashChunkSize)
        val tailRead = tail.usePinned { pinned ->
            fread(pinned.addressOf(0), 1.convert(), HashChunkSize.convert(), file).toInt()
        }
        if (tailRead != HashChunkSize) return@withContext null
        val hash = (fileSize.toULong() + head.sumAsUnsignedLongs() + tail.sumAsUnsignedLongs())
            .toString(16)
            .padStart(16, '0')
        hash to fileSize
    } finally {
        fclose(file)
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

    val result: Triple<NSData?, NSURLResponse?, NSError?>? = memScoped {
        val response = alloc<ObjCObjectVar<NSURLResponse?>>()
        val error = alloc<ObjCObjectVar<NSError?>>()
        val data = NSURLConnection.sendSynchronousRequest(
            nativeRequest,
            response.ptr,
            error.ptr,
        )
        Triple(data, response.value, error.value)
    }
    if (result == null) return null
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
