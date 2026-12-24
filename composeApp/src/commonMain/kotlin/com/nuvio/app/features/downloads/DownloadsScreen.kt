package com.nuvio.app.features.downloads

import com.nuvio.app.core.ui.NativeToolbarActionsEffect
import com.nuvio.app.core.ui.NativeToolbarAction
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Settings
import com.nuvio.app.core.ui.nuvio
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioActionLabel
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.action_delete_confirm_message
import nuvio.composeapp.generated.resources.compose_settings_page_root
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.downloads_delete_message
import nuvio.composeapp.generated.resources.downloads_delete_title
import nuvio.composeapp.generated.resources.downloads_action_deselect
import nuvio.composeapp.generated.resources.downloads_empty_message
import nuvio.composeapp.generated.resources.downloads_empty_title
import nuvio.composeapp.generated.resources.downloads_episodes
import nuvio.composeapp.generated.resources.downloads_open_directory
import nuvio.composeapp.generated.resources.downloads_open_directory_failed
import nuvio.composeapp.generated.resources.downloads_pause_all
import nuvio.composeapp.generated.resources.downloads_resume_all
import nuvio.composeapp.generated.resources.downloads_select
import nuvio.composeapp.generated.resources.downloads_select_all
import nuvio.composeapp.generated.resources.downloads_selected_count
import nuvio.composeapp.generated.resources.downloads_section_active
import nuvio.composeapp.generated.resources.downloads_section_downloaded
import nuvio.composeapp.generated.resources.downloads_show_downloads
import nuvio.composeapp.generated.resources.downloads_titles
import nuvio.composeapp.generated.resources.downloads_watched_count
import nuvio.composeapp.generated.resources.episodes_season
import nuvio.composeapp.generated.resources.episodes_specials
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun DownloadsScreen(
    onBack: (() -> Unit)? = null,
    onOpenDownload: (DownloadItem) -> Unit,
    onOpenDetails: (DownloadItem) -> Unit,
    initialShowId: String? = null,
    onNavigateToShow: ((showId: String, title: String) -> Unit)? = null,
    onBackFromShow: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    nativeToolbarOwner: Any? = null,
) {
    val uiState by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchProgressState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    LaunchedEffect(uiState.completedItems.size) {
        DownloadsRepository.markCompletedSeen()
    }

    var selectedShowId by rememberSaveable(initialShowId) { mutableStateOf(initialShowId) }
    var actionsItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptyList<String>()) }
    var pendingDeleteIds by remember { mutableStateOf(emptyList<String>()) }
    val speeds = rememberDownloadSpeeds(uiState.items)
    val watchStatusOf = remember(watchProgressState, watchedState) {
        { item: DownloadItem -> item.watchStatus(watchProgressState) }
    }
    val selectedShowTitle = remember(selectedShowId, uiState.items) {
        selectedShowId?.let { showId ->
            uiState.items.firstOrNull { it.isEpisode && it.parentMetaId == showId }?.title
        }
    }
    val onOpenActions: (DownloadItem) -> Unit = { actionsItemId = it.id }

    val itemIds = remember(uiState.items) { uiState.items.map { it.id }.toSet() }
    val selectedIdSet = remember(selectedIds, itemIds) { selectedIds.filter { it in itemIds }.toSet() }
    val selectableIds = remember(selectedShowId, uiState.items, itemIds) {
        val showId = selectedShowId
        if (showId == null) {
            itemIds
        } else {
            uiState.items.filter { it.isEpisode && it.parentMetaId == showId }.map { it.id }.toSet()
        }
    }
    val allSelectableSelected = selectableIds.isNotEmpty() && selectableIds.all { it in selectedIdSet }
    val endSelection: () -> Unit = {
        selectionMode = false
        selectedIds = emptyList()
    }
    val startSelection: (Set<String>) -> Unit = { ids ->
        selectionMode = true
        selectedIds = ids.toList()
    }
    val toggleSelection: (Set<String>) -> Unit = { ids ->
        val updated = toggleDownloadSelection(selectedIdSet, ids)
        selectedIds = updated.toList()
        if (updated.isEmpty()) selectionMode = false
    }

    val openFolderLabel = stringResource(Res.string.downloads_open_directory)
    val openFolderFailedText = stringResource(Res.string.downloads_open_directory_failed)
    val settingsLabel = stringResource(Res.string.compose_settings_page_root)
    val selectLabel = stringResource(Res.string.downloads_select)
    val selectAllLabel = stringResource(Res.string.downloads_select_all)
    val deselectAllLabel = stringResource(Res.string.downloads_action_deselect)
    val deleteLabel = stringResource(Res.string.action_delete)
    val closeLabel = stringResource(Res.string.action_close)
    val showsSettingsAction = selectedShowId == null && onOpenSettings != null
    NativeToolbarActionsEffect(
        owner = nativeToolbarOwner,
        actions = buildList {
            if (selectionMode) {
                add(
                    NativeToolbarAction(
                        id = "select_all",
                        systemImage = "checklist",
                        label = if (allSelectableSelected) deselectAllLabel else selectAllLabel,
                    ),
                )
                add(NativeToolbarAction(id = "delete_selected", systemImage = "trash", label = deleteLabel))
                add(NativeToolbarAction(id = "close_selection", systemImage = "xmark", label = closeLabel))
            } else {
                add(NativeToolbarAction(id = "folder", systemImage = "folder", label = openFolderLabel))
                if (selectedShowId == null && uiState.items.isNotEmpty()) {
                    add(NativeToolbarAction(id = "select", systemImage = "checklist", label = selectLabel))
                }
                if (showsSettingsAction) {
                    add(NativeToolbarAction(id = "settings", systemImage = "gearshape", label = settingsLabel))
                }
            }
        },
        onAction = { actionId ->
            when (actionId) {
                "folder" -> if (!DownloadsPlatformDownloader.openDownloadsDirectory()) NuvioToastController.show(openFolderFailedText)
                "settings" -> onOpenSettings?.invoke()
                "select" -> startSelection(emptySet())
                "select_all" -> selectedIds = if (allSelectableSelected) emptyList() else selectableIds.toList()
                "delete_selected" -> if (selectedIdSet.isNotEmpty()) pendingDeleteIds = selectedIdSet.toList()
                "close_selection" -> endSelection()
            }
        },
    )

    PlatformBackHandler(enabled = selectionMode) {
        endSelection()
    }
    PlatformBackHandler(enabled = !selectionMode && selectedShowId != null && onBackFromShow == null) {
        selectedShowId = null
    }

    NuvioScreen {
        stickyHeader {
            NuvioScreenHeader(
                title = when {
                    selectionMode -> stringResource(Res.string.downloads_selected_count, selectedIdSet.size)
                    selectedShowId == null -> stringResource(Res.string.compose_settings_root_downloads_title)
                    else -> selectedShowTitle ?: stringResource(Res.string.downloads_show_downloads)
                },
                onBack = when {
                    selectionMode -> endSelection
                    selectedShowId != null -> {
                        { onBackFromShow?.invoke() ?: run { selectedShowId = null } }
                    }
                    else -> onBack
                },
                actions = {
                    if (nativeToolbarOwner != null) return@NuvioScreenHeader
                    if (selectionMode) {
                        IconButton(
                            onClick = {
                                selectedIds = if (allSelectableSelected) emptyList() else selectableIds.toList()
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Checklist,
                                contentDescription = if (allSelectableSelected) deselectAllLabel else selectAllLabel,
                                tint = MaterialTheme.nuvio.colors.textPrimary,
                            )
                        }
                        IconButton(
                            onClick = { if (selectedIdSet.isNotEmpty()) pendingDeleteIds = selectedIdSet.toList() },
                            enabled = selectedIdSet.isNotEmpty(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = deleteLabel,
                                tint = if (selectedIdSet.isNotEmpty()) {
                                    MaterialTheme.nuvio.colors.danger
                                } else {
                                    MaterialTheme.nuvio.colors.textMuted
                                },
                            )
                        }
                        IconButton(onClick = endSelection) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = closeLabel,
                                tint = MaterialTheme.nuvio.colors.textPrimary,
                            )
                        }
                    } else {
                        OpenDownloadsFolderButton(tint = MaterialTheme.nuvio.colors.textPrimary)
                        if (selectedShowId == null && uiState.items.isNotEmpty()) {
                            IconButton(onClick = { startSelection(emptySet()) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Checklist,
                                    contentDescription = selectLabel,
                                    tint = MaterialTheme.nuvio.colors.textPrimary,
                                )
                            }
                        }
                        if (selectedShowId == null && onOpenSettings != null) {
                            IconButton(onClick = onOpenSettings) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = stringResource(Res.string.compose_settings_page_root),
                                    tint = MaterialTheme.nuvio.colors.textPrimary,
                                )
                            }
                        }
                    }
                },
            )
        }

        val showId = selectedShowId
        if (showId == null) {
            downloadsRootContent(
                items = uiState.items,
                speeds = speeds,
                watchStatusOf = watchStatusOf,
                onPlay = onOpenDownload,
                onOpenShow = { item ->
                    onNavigateToShow?.invoke(item.parentMetaId, item.title) ?: run { selectedShowId = item.parentMetaId }
                },
                onOpenActions = onOpenActions,
                selectionMode = selectionMode,
                selectedIds = selectedIdSet,
                onStartSelection = startSelection,
                onToggleSelection = toggleSelection,
            )
        } else {
            downloadsShowContent(
                episodes = uiState.items
                    .filter { it.isEpisode && it.parentMetaId == showId }
                    .sortedForSeriesDownloads(),
                speeds = speeds,
                watchStatusOf = watchStatusOf,
                onPlay = onOpenDownload,
                onOpenActions = onOpenActions,
                selectionMode = selectionMode,
                selectedIds = selectedIdSet,
                onStartSelection = startSelection,
                onToggleSelection = toggleSelection,
            )
        }
    }

    val actionsItem = actionsItemId?.let { id -> uiState.items.firstOrNull { it.id == id } }
    DownloadActionSheet(
        item = actionsItem,
        watchStatus = actionsItem?.let(watchStatusOf) ?: DownloadWatchStatus(),
        onDismiss = { actionsItemId = null },
        onPlay = { actionsItem?.let(onOpenDownload) },
        onToggleTransfer = { actionsItem?.toggleTransfer() },
        onOpenDetails = { actionsItem?.let(onOpenDetails) },
        onDelete = { deleteItemId = actionsItem?.id },
    )

    val deleteItem = deleteItemId?.let { id -> uiState.items.firstOrNull { it.id == id } }
    if (deleteItem != null) {
        DeleteDownloadDialog(
            item = deleteItem,
            onConfirm = {
                DownloadsRepository.cancelDownload(deleteItem.id)
                deleteItemId = null
            },
            onDismiss = { deleteItemId = null },
        )
    }

    if (pendingDeleteIds.isNotEmpty()) {
        DownloadDeleteConfirmation(
            count = pendingDeleteIds.size,
            onConfirm = {
                DownloadsRepository.cancelDownloads(pendingDeleteIds)
                pendingDeleteIds = emptyList()
                endSelection()
            },
            onDismiss = { pendingDeleteIds = emptyList() },
        )
    }
}

private fun LazyListScope.downloadsRootContent(
    items: List<DownloadItem>,
    speeds: Map<String, Long>,
    watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    onPlay: (DownloadItem) -> Unit,
    onOpenShow: (DownloadItem) -> Unit,
    onOpenActions: (DownloadItem) -> Unit,
    selectionMode: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    onStartSelection: (Set<String>) -> Unit = {},
    onToggleSelection: (Set<String>) -> Unit = {},
) {
    if (items.isEmpty()) {
        item(key = "empty") {
            DownloadsEmptyState(
                title = stringResource(Res.string.downloads_empty_title),
                message = stringResource(Res.string.downloads_empty_message),
            )
        }
        return
    }

    val activeItems = items.filter { it.status != DownloadStatus.Completed }
    val entries = items.downloadedEntries()

    item(key = "summary") {
        val titleCount = items.distinctBy { it.parentMetaId }.size
        SummaryText(
            listOf(
                pluralStringResource(Res.plurals.downloads_titles, titleCount, titleCount),
                formatBytes(items.sumOf { it.sizeOnDiskBytes }),
            ),
        )
    }

    if (activeItems.isNotEmpty()) {
        item(key = "active_header") {
            val hasDownloading = activeItems.any { it.status == DownloadStatus.Downloading }
            val hasPaused = activeItems.any { it.status == DownloadStatus.Paused }
            SectionHeader(
                title = stringResource(Res.string.downloads_section_active),
                actionText = when {
                    activeItems.size < 2 -> null
                    hasDownloading -> stringResource(Res.string.downloads_pause_all)
                    hasPaused -> stringResource(Res.string.downloads_resume_all)
                    else -> null
                },
                onAction = {
                    if (hasDownloading) {
                        DownloadsRepository.pauseActiveDownloads()
                    } else {
                        DownloadsRepository.resumePausedDownloads()
                    }
                },
            )
        }
        items(items = activeItems, key = { it.id }) { item ->
            ActiveDownloadRow(
                item = item,
                speedBytesPerSecond = speeds[item.id],
                inShowPage = false,
                onToggle = item::toggleTransfer,
                onOpenActions = { onOpenActions(item) },
                selectionMode = selectionMode,
                selected = item.id in selectedIds,
                onToggleSelection = { onToggleSelection(setOf(item.id)) },
                onStartSelection = { onStartSelection(setOf(item.id)) },
            )
        }
    }

    if (entries.isNotEmpty()) {
        item(key = "downloaded_header") {
            SectionHeader(title = stringResource(Res.string.downloads_section_downloaded))
        }
        items(items = entries, key = { it.key }) { entry ->
            when (entry) {
                is DownloadedEntry.Movie -> DownloadedMovieRow(
                    item = entry.item,
                    watchStatus = watchStatusOf(entry.item),
                    onPlay = { onPlay(entry.item) },
                    onOpenActions = { onOpenActions(entry.item) },
                    selectionMode = selectionMode,
                    selected = entry.item.id in selectedIds,
                    onToggleSelection = { onToggleSelection(setOf(entry.item.id)) },
                    onStartSelection = { onStartSelection(setOf(entry.item.id)) },
                )
                is DownloadedEntry.Show -> {
                    val episodeIds = entry.episodes.mapTo(mutableSetOf()) { it.id }
                    DownloadedShowRow(
                        cover = entry.episodes.first(),
                        episodeCount = entry.episodes.size,
                        sizeBytes = entry.episodes.sumOf { it.sizeOnDiskBytes },
                        downloadingCount = entry.downloadingCount,
                        onOpen = { onOpenShow(entry.episodes.first()) },
                        selectionMode = selectionMode,
                        selected = episodeIds.isNotEmpty() && episodeIds.all { it in selectedIds },
                        onToggleSelection = { onToggleSelection(episodeIds) },
                        onStartSelection = { onStartSelection(episodeIds) },
                    )
                }
            }
        }
    }

    item(key = "downloads_device_storage_bar") {
        DeviceStorageBar(
            appDownloadsBytes = items.sumOf { it.downloadedBytes },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
        )
    }
}

private fun LazyListScope.downloadsShowContent(
    episodes: List<DownloadItem>,
    speeds: Map<String, Long>,
    watchStatusOf: (DownloadItem) -> DownloadWatchStatus,
    onPlay: (DownloadItem) -> Unit,
    onOpenActions: (DownloadItem) -> Unit,
    selectionMode: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    onStartSelection: (Set<String>) -> Unit = {},
    onToggleSelection: (Set<String>) -> Unit = {},
) {
    if (episodes.isEmpty()) {
        item(key = "empty") {
            DownloadsEmptyState(title = stringResource(Res.string.downloads_empty_title))
        }
        return
    }

    item(key = "summary") {
        val watchedCount = episodes.count { watchStatusOf(it).isWatched }
        SummaryText(
            listOfNotNull(
                pluralStringResource(Res.plurals.downloads_episodes, episodes.size, episodes.size),
                formatBytes(episodes.sumOf { it.sizeOnDiskBytes }),
                stringResource(Res.string.downloads_watched_count, watchedCount).takeIf { watchedCount > 0 },
            ),
        )
    }

    episodes
        .groupBy { it.seasonNumber ?: 0 }
        .toList()
        .sortedBy { (season, _) -> season }
        .forEach { (season, seasonEpisodes) ->
            item(key = "season_$season") {
                SectionHeader(
                    title = if (season == 0) {
                        stringResource(Res.string.episodes_specials)
                    } else {
                        stringResource(Res.string.episodes_season, season)
                    },
                    detail = listOf(
                        pluralStringResource(Res.plurals.downloads_episodes, seasonEpisodes.size, seasonEpisodes.size),
                        formatBytes(seasonEpisodes.sumOf { it.sizeOnDiskBytes }),
                    ).joinToString(DownloadTextSeparator),
                )
            }
            items(items = seasonEpisodes, key = { it.id }) { item ->
                if (item.status == DownloadStatus.Completed) {
                    DownloadedEpisodeRow(
                        item = item,
                        watchStatus = watchStatusOf(item),
                        onPlay = { onPlay(item) },
                        onOpenActions = { onOpenActions(item) },
                        selectionMode = selectionMode,
                        selected = item.id in selectedIds,
                        onToggleSelection = { onToggleSelection(setOf(item.id)) },
                        onStartSelection = { onStartSelection(setOf(item.id)) },
                    )
                } else {
                    ActiveDownloadRow(
                        item = item,
                        speedBytesPerSecond = speeds[item.id],
                        inShowPage = true,
                        onToggle = item::toggleTransfer,
                        onOpenActions = { onOpenActions(item) },
                        selectionMode = selectionMode,
                        selected = item.id in selectedIds,
                        onToggleSelection = { onToggleSelection(setOf(item.id)) },
                        onStartSelection = { onStartSelection(setOf(item.id)) },
                    )
                }
            }
        }
}

@Composable
private fun SummaryText(parts: List<String>) {
    Text(
        text = parts.joinToString(DownloadTextSeparator),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.nuvio.colors.textSecondary,
    )
}

@Composable
private fun SectionHeader(
    title: String,
    detail: String? = null,
    actionText: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = NuvioTokens.Space.s8),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NuvioSectionLabel(text = title)
        when {
            actionText != null -> NuvioActionLabel(text = actionText, onClick = onAction)
            detail != null -> Text(
                text = detail,
                style = MaterialTheme.nuvioTypeScale.bodySm,
                color = MaterialTheme.nuvio.colors.textMuted,
            )
        }
    }
}

@Composable
private fun DownloadsEmptyState(
    title: String,
    message: String? = null,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NuvioTokens.Space.s24, vertical = NuvioTokens.Space.s64),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = NuvioTokens.Space.s8)
                .size(NuvioTokens.Space.s64)
                .clip(tokens.shapes.avatar)
                .background(tokens.colors.surfaceCard),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = tokens.colors.textMuted,
                modifier = Modifier.size(NuvioTokens.Icon.xl),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DeleteDownloadDialog(
    item: DownloadItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = listOfNotNull(item.title, item.episodeCode()).joinToString(" ")
    val sizeBytes = item.sizeOnDiskBytes
    NuvioStatusModal(
        title = stringResource(Res.string.downloads_delete_title, name),
        message = if (sizeBytes > 0L) {
            stringResource(Res.string.downloads_delete_message, formatBytes(sizeBytes))
        } else {
            stringResource(Res.string.action_delete_confirm_message)
        },
        isVisible = true,
        destructive = true,
        confirmText = stringResource(Res.string.action_delete),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

private sealed interface DownloadedEntry {
    val key: String
    val addedAtEpochMs: Long

    data class Movie(val item: DownloadItem) : DownloadedEntry {
        override val key: String get() = item.id
        override val addedAtEpochMs: Long get() = item.createdAtEpochMs
    }

    data class Show(
        val episodes: List<DownloadItem>,
        val downloadingCount: Int,
    ) : DownloadedEntry {
        override val key: String get() = "show:${episodes.first().parentMetaId}"
        override val addedAtEpochMs: Long get() = episodes.maxOf { it.createdAtEpochMs }
    }
}

private fun List<DownloadItem>.downloadedEntries(): List<DownloadedEntry> {
    val completed = filter { it.status == DownloadStatus.Completed }
    val downloadingByShow = filter { it.isEpisode && it.status != DownloadStatus.Completed }
        .groupingBy { it.parentMetaId }
        .eachCount()
    val movies = completed
        .filterNot { it.isEpisode }
        .map { DownloadedEntry.Movie(it) }
    val shows = completed
        .filter { it.isEpisode }
        .groupBy { it.parentMetaId }
        .map { (showId, episodes) ->
            DownloadedEntry.Show(
                episodes = episodes.sortedForSeriesDownloads(),
                downloadingCount = downloadingByShow[showId] ?: 0,
            )
        }
    val sortedShows = shows.sortedWith(
        compareBy<DownloadedEntry.Show> { entry -> entry.episodes.first().title.trim().lowercase() }
            .thenBy { entry -> entry.episodes.first().parentMetaId },
    )
    val sortedMovies = movies.sortedWith(
        compareBy<DownloadedEntry.Movie> { entry -> entry.item.title.trim().lowercase() }
            .thenBy { entry -> entry.item.id },
    )
    return sortedShows + sortedMovies
}

private fun DownloadItem.toggleTransfer() {
    when (status) {
        DownloadStatus.Downloading, DownloadStatus.Queued -> DownloadsRepository.pauseDownload(id)
        DownloadStatus.Paused, DownloadStatus.Failed -> DownloadsRepository.resumeDownload(id)
        DownloadStatus.Completed -> Unit
    }
}
