package com.nuvio.app.features.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

internal actual suspend fun computeVideoHash(
    url: String,
    headers: Map<String, String>,
): Pair<String, Long>? {
    val result = OpenSubtitlesHasher.compute(url, headers) ?: return null
    return result.hash to result.fileSize
}

internal actual suspend fun computeLocalVideoHash(
    localVideoUri: String,
): Pair<String, Long>? = withContext(Dispatchers.IO) {
    if (!localVideoUri.startsWith("file:", ignoreCase = true)) return@withContext null
    val file = runCatching { File(URI(localVideoUri)) }.getOrNull() ?: return@withContext null
    val result = OpenSubtitlesHasher.computeLocal(file) ?: return@withContext null
    result.hash to result.fileSize
}
