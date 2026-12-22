package com.nuvio.app.features.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.calendar.CalendarEntry
import com.nuvio.app.features.calendar.EpisodeStatus
import com.nuvio.app.features.calendar.artworkUrl
import com.nuvio.app.features.watchprogress.computeAirDateBadgeText
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_upcoming_episodes_title
import org.jetbrains.compose.resources.stringResource

@Composable
fun HomeUpcomingEpisodesSection(
    entries: List<CalendarEntry>,
    todayIso: String,
    sectionPadding: Dp,
    modifier: Modifier = Modifier,
    onEntryClick: (CalendarEntry) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.home_upcoming_episodes_title),
            modifier = Modifier
                .padding(horizontal = sectionPadding)
                .padding(bottom = 10.dp),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = sectionPadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(items = entries, key = { it.key }) { entry ->
                HomeUpcomingEpisodeCard(
                    entry = entry,
                    todayIso = todayIso,
                    onClick = { onEntryClick(entry) },
                )
            }
        }
    }
}

@Composable
private fun HomeUpcomingEpisodeCard(
    entry: CalendarEntry,
    todayIso: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val shape = RoundedCornerShape(10.dp)
    val dateLabel = computeAirDateBadgeText(entry.episode.released, todayIso)
        ?: entry.episode.released.take(10)

    Column(
        modifier = Modifier
            .width(248.dp)
            .clip(shape)
            .background(colors.surface)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp),
        ) {
            AsyncImage(
                model = entry.artworkUrl(useEpisodeThumbnails = true),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            EpisodeStatus(
                entry = entry,
                todayIso = todayIso,
                showAired = false,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            )
        }
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                localizedSeasonEpisodeCode(entry.episode.season, entry.episode.episode)?.let { code ->
                    Text(
                        text = code,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accent,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
