package com.nuvio.app.features.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.rewind

private const val HashChunkSize = 65_536

internal actual suspend fun computeVideoHash(
    url: String,
    headers: Map<String, String>,
): Pair<String, Long>? = null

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
