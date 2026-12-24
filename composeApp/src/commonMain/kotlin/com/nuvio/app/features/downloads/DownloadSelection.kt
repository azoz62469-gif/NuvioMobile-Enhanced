package com.nuvio.app.features.downloads

/**
 * Toggles a group of downloads in a multi-selection: removes them when every id is
 * already selected, otherwise selects the whole group.
 */
internal fun toggleDownloadSelection(current: Set<String>, ids: Set<String>): Set<String> {
    if (ids.isEmpty()) return current
    return if (ids.all { it in current }) current - ids else current + ids
}
