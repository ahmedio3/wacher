package com.aria.stream.ui.components.player

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.pressable

import com.aria.stream.ui.components.PressTier

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.AriaChip

import com.aria.stream.ui.components.AriaIcons
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.viewmodel.SubtitleLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.episode.EpisodeBadges
import com.aria.stream.ui.components.episode.EpisodeIndicators
import com.aria.stream.ui.components.episode.fillerKindAt
import com.aria.stream.ui.components.episode.EpisodeLoadingRow
import com.aria.stream.ui.components.episode.rememberEpisodeWindowScroll
import com.aria.stream.ui.components.episode.EpisodeEarlierRow
import com.aria.stream.ui.components.episode.EPISODE_EARLIER_KEY
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

data class PlayerEpisodeItem(
    val id: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val overview: String = "",
    val stillPath: String? = null,
    val localFilePath: String = "",
    val streamUrl: String = "",
    val isDownloaded: Boolean = false,
    val hasSubtitle: Boolean = false
)

@Composable
fun PortraitPlayerBottomContent(
    activeId: String,
    activeTitle: String,
    isTv: Boolean,
    currentSeason: Int,
    currentEpisode: Int,
    isStream: Boolean,
    streamResolution: String,
    episodes: List<PlayerEpisodeItem>,
    /** Filler flags by absolute episode number, and how many episodes came before this season. */
    fillerByAbsolute: Map<Int, String> = emptyMap(),
    episodesBeforeSeason: Int = 0,
    /** Index of the opened episode inside [episodes], or -1 when it sits outside the loaded window. */
    currentEpisodeIndex: Int = -1,
    hasEarlierEpisodes: Boolean = false,
    hasLaterEpisodes: Boolean = false,
    remainingLaterEpisodes: Int = 0,
    onLoadEarlierEpisodes: () -> Unit = {},
    onLoadLaterEpisodes: () -> Unit = {},
    selectedSeason: Int,
    onSelectSeason: (Int) -> Unit,
    onSelectEpisode: (PlayerEpisodeItem) -> Unit,
    // Subtitles
    parsedSubtitles: List<SubtitleLine>,
    subtitleStatusText: String,
    subtitleSourceText: String? = null,
    subtitleTimeOffsetMs: Long,
    onSubtitleTimeOffsetChange: (Long) -> Unit,
    subtitleSize: Float,
    onSubtitleSizeChange: (Float) -> Unit,
    subtitleYOffset: Float = 0f,
    onSubtitleYOffsetChange: (Float) -> Unit = {},
    subtitleWeight: Int = 500,
    onSubtitleWeightChange: (Int) -> Unit = {},
    isSubtitleHidden: Boolean,
    onToggleSubtitleHidden: () -> Unit,
    onOpenSubtitleSourceSheet: () -> Unit,
    // Quality selection
    availableQualities: List<Int> = emptyList(),
    selectedQuality: Int? = null,
    /** Resolutions whose stream is an Arabic dub, labelled in the quality row. */
    dubQualities: Set<Int> = emptySet(),
    /** Every stream the source returned, in display order, one entry each. */
    qualityLabels: List<String> = emptyList(),
    selectedQualityIndex: Int? = null,
    onSelectQualityIndex: (Int) -> Unit = {},
    onSelectQuality: ((Int) -> Unit)? = null,
    // Action callbacks
    playbackSpeed: Float,
    onCycleSpeed: () -> Unit,
    /** Which source is in use, and the choice the viewer made. */
    sourceLabel: String = "تلقائي",
    onSourceSelected: (String) -> Unit = {},
    onDownloadClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // Tab state: 0 = "الحلقات", 1 = "الترجمة" (Default to Episodes for TV, Subtitles for movie)
    var selectedTab by remember(isTv) { mutableIntStateOf(if (isTv) 0 else 1) }

    val episodesListState = rememberLazyListState()
    var loadingNextPage by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Auto-scroll to currently playing episode
    val seasonEpisodes = remember(episodes, selectedSeason) {
        episodes.filter { it.season == selectedSeason }.sortedBy { it.episode }
    }

    val earlierRows = if (hasEarlierEpisodes) 1 else 0
    val episodeIds = remember(seasonEpisodes) { seasonEpisodes.map { it.id } }

    // The window already opens on the batch that holds the watched episode, so this
    // is a short hop. It must not re-run when a batch is added, or the list would
    // jump back to the watched episode while he reads older ones.
    LaunchedEffect(activeId, selectedSeason, currentEpisodeIndex >= 0) {
        if (currentEpisodeIndex >= 0) {
            delay(120)
            episodesListState.animateScrollToItem(currentEpisodeIndex + earlierRows)
        }
    }

    val requestEarlierEpisodes = rememberEpisodeWindowScroll(
        state = episodesListState,
        ids = episodeIds,
        hasEarlier = hasEarlierEpisodes,
        hasLater = hasLaterEpisodes,
        topRows = earlierRows,
        onLoadEarlier = onLoadEarlierEpisodes,
        onLoadLater = {
            // The next page is composed in one frame, which read as a freeze.
            // Give the skeleton row below a frame to paint first, so the pause
            // looks like loading instead of a hang.
            if (!loadingNextPage) {
                loadingNextPage = true
                scope.launch {
                    delay(60)
                    onLoadLaterEpisodes()
                    delay(16)
                    loadingNextPage = false
                }
            }
        }
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. HEADER: Title & Status Chips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = activeTitle,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isTv) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "الموسم $currentSeason • الحلقة $currentEpisode",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = if (isStream) Icons.Default.Cloud else Icons.Default.PhoneAndroid,
                        contentDescription = if (isStream) "بث مباشر" else "ملف محلي",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    if (isStream && streamResolution.isNotEmpty()) {
                        Text(
                            text = streamResolution,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (parsedSubtitles.isNotEmpty() && !isSubtitleHidden) {
                    Icon(
                        imageVector = AriaIcons.ClosedCaptions,
                        contentDescription = "الترجمة مفعلة",
                        tint = Color(0xFF2E7D32),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 2. ACTION ROW (iOS-style pill buttons: Quality Dropdown, Speed, Download)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Quality Dropdown Menu Pill
            var qualityMenuExpanded by remember { mutableStateOf(false) }
            val haptics = rememberAriaHaptics()

            Box(modifier = Modifier.weight(1f)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(CircleShape)
                        .touchTargetAtLeast(44.dp)
                        .then(
                            if (isStream && availableQualities.isNotEmpty()) {
                                Modifier.pressable(tier = PressTier.Medium, onClick = {
                                    haptics(AriaHaptic.MenuOpen)
                                    qualityMenuExpanded = true
                                })
                            } else {
                                Modifier
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.HighQuality,
                            contentDescription = null,
                            tint = if (isStream && availableQualities.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (selectedQualityIndex != null &&
                                qualityLabels.getOrNull(selectedQualityIndex) != null
                            ) qualityLabels[selectedQualityIndex]!!
                            else if (selectedQuality != null && selectedQuality > 0) "${selectedQuality}p"
                            else if (isStream) (if (streamResolution.isNotEmpty()) streamResolution else "الجودة")
                            else "محلي",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isStream && availableQualities.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        if (isStream && availableQualities.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (isStream && availableQualities.isNotEmpty()) {
                    DropdownMenu(
                        expanded = qualityMenuExpanded,
                        onDismissRequest = { qualityMenuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        shadowElevation = 8.dp,
                        tonalElevation = 0.dp
                    ) {
                        if (qualityLabels.isNotEmpty()) {
                            qualityLabels.forEachIndexed { index, label ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = label,
                                                fontWeight = if (index == selectedQualityIndex) FontWeight.Bold else FontWeight.Normal,
                                                color = if (index == selectedQualityIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                            if (index == selectedQualityIndex) {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Icon(
                                                    imageVector = AriaIcons.Checkmark,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        haptics(AriaHaptic.QualitySelect)
                                        qualityMenuExpanded = false
                                        onSelectQualityIndex(index)
                                    }
                                )
                            }
                        }
                        if (qualityLabels.isEmpty()) availableQualities.forEach { q ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = if (q in dubQualities) "${q}p · مدبلج" else "${q}p",
                                            fontWeight = if (q == selectedQuality) FontWeight.Bold else FontWeight.Normal,
                                            color = if (q == selectedQuality) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (q == selectedQuality) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Icon(
                                                imageVector = AriaIcons.Checkmark,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    haptics(AriaHaptic.QualitySelect)
                                    qualityMenuExpanded = false
                                    onSelectQuality?.invoke(q)
                                }
                            )
                        }
                    }
                }
            }

            // Source pill: the default is preselected, so a normal tap plays the
            // same way it always did; choosing the other source re-resolves here.
            if (isStream) {
                var sourceMenuExpanded by remember { mutableStateOf(false) }
                Box(modifier = Modifier.weight(1f)) {
                    ActionPillButton(
                        icon = AriaIcons.Refresh,
                        label = sourceLabel,
                        onClick = { sourceMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(
                        expanded = sourceMenuExpanded,
                        onDismissRequest = { sourceMenuExpanded = false }
                    ) {
                        // The owner's labels, in the bundled monospace face: Auto / 4Up / MB.
                        listOf(
                            "animeify" to "AFY",
                            "hianime" to "HI",
                            "stremio" to "ST",
                            "moviebox" to "MB"
                        ).forEach { (key, label) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = if (label == sourceLabel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (label == sourceLabel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    sourceMenuExpanded = false
                                    onSourceSelected(key)
                                }
                            )
                        }
                    }
                }
            }

            ActionPillButton(
                icon = Icons.Default.Speed,
                label = "${playbackSpeed}x",
                onClick = onCycleSpeed,
                modifier = Modifier.weight(1f)
            )

            if (onDownloadClick != null) {
                ActionPillButton(
                    icon = AriaIcons.Download,
                    label = "تنزيل",
                    onClick = onDownloadClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 3. SEGMENTED FLOATING CAPSULE TABS ("الحلقات" vs "الترجمة")
        val availableSeasons = remember(episodes) {
            episodes.map { it.season }.distinct().sorted()
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                val animatedTabOffset by animateFloatAsState(
                    targetValue = selectedTab.toFloat(),
                    animationSpec = spring(
                        dampingRatio = 0.86f,
                        stiffness = 170f
                    ),
                    label = "capsule_slide"
                )

                BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(3.dp)) {
                    val halfWidth = maxWidth / 2

                    // Sliding active pill
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (halfWidth.toPx() * animatedTabOffset).toInt(),
                                    y = 0
                                )
                            }
                            .width(halfWidth)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                    )

                    Row(modifier = Modifier.fillMaxSize()) {
                        // Tab 0: الحلقات
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .pressable(tier = PressTier.Medium, onClick = {
                                    if (selectedTab != 0) haptics(AriaHaptic.TabSwitch)
                                    selectedTab = 0
                                }),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = AriaIcons.Library,
                                    contentDescription = null,
                                    tint = if (selectedTab == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (isTv && episodes.isNotEmpty()) "الحلقات (${episodes.size})" else "الحلقات",
                                    fontSize = 13.sp,
                                    fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selectedTab == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Tab 1: الترجمة
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .pressable(tier = PressTier.Medium, onClick = {
                                    if (selectedTab != 1) haptics(AriaHaptic.TabSwitch)
                                    selectedTab = 1
                                }),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = AriaIcons.ClosedCaptions,
                                    contentDescription = null,
                                    tint = if (selectedTab == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "الترجمة",
                                    fontSize = 13.sp,
                                    fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selectedTab == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 4. CONTENT AREA (Tab 0: Episodes / Tab 1: Subtitles)
        if (selectedTab == 0) {
            // ===== TAB 0: EPISODES =====
            if (isTv) {
                // Season Chips (if multiple seasons)
                if (availableSeasons.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsByKey(availableSeasons, id = { it }) { seasonNum ->
                            val isSelected = seasonNum == selectedSeason
                            val haptics = rememberAriaHaptics()
                            AriaChip(
                                shape = CircleShape,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                onClick = {
                                    if (!isSelected) haptics(AriaHaptic.SeasonSwitch)
                                    onSelectSeason(seasonNum)
                                }
                            ) {
                                Text(
                                    text = "الموسم $seasonNum",
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (seasonEpisodes.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "جاري تحميل الحلقات...",
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                            fontSize = 14.sp
                        )
                    }
                } else {
                    LazyColumn(
                        state = episodesListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        if (hasEarlierEpisodes) {
                            item(key = EPISODE_EARLIER_KEY) {
                                EpisodeEarlierRow(onClick = requestEarlierEpisodes)
                            }
                        }
                        itemsByKey(seasonEpisodes, id = { it.id }) { ep ->
                            val isPlayingThis = ep.id == activeId || (ep.season == currentSeason && ep.episode == currentEpisode)

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isPlayingThis) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                } else {
                                    Color.Transparent
                                },
                                border = if (isPlayingThis) {
                                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                                } else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelectEpisode(ep) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = if (isPlayingThis) 12.dp else 6.dp,
                                            vertical = if (isPlayingThis) 12.dp else 8.dp
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Episode Number badge / play state
                                    Box(
                                        modifier = Modifier
                                            .size(if (isPlayingThis) 40.dp else 34.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isPlayingThis) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isPlayingThis) {
                                            Icon(
                                                imageVector = AriaIcons.Play,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        } else {
                                            Text(
                                                text = "${ep.episode}",
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ep.title.ifEmpty { "الحلقة ${ep.episode}" },
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                                        )

                                        if (isPlayingThis && ep.overview.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = ep.overview,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(8.dp))
                                    EpisodeBadges(
                                        indicators = EpisodeIndicators(
                                            downloaded = ep.isDownloaded,
                                            subtitle = ep.hasSubtitle,
                                            fillerKind = fillerKindAt(
                                                fillerByAbsolute,
                                                episodesBeforeSeason,
                                                ep.episode
                                            )
                                        ),
                                        iconSize = 18.dp
                                    )
                                }
                            }
                        }
                        if (loadingNextPage || hasLaterEpisodes) {
                            item { EpisodeLoadingRow(remaining = remainingLaterEpisodes) }
                        }
                    }
                }
            } else {
                // Movie Info View
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(16.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("فيلم سينمائي", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "يمكنك التحكم في الترجمة وتأخيرها أو تصغير الشاشة من الأزرار أعلاه.",
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        } else {
            // ===== TAB 1: SUBTITLES =====
            // Scrollable: the last button of this tab used to sit below the fold
            // with no way to reach it.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Status & Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "حالة الترجمة",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (parsedSubtitles.isNotEmpty()) subtitleStatusText else "لا توجد ملفات ترجمة مدمجة حالياً",
                            fontSize = 12.sp,
                            color = if (parsedSubtitles.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                        )
                        if (parsedSubtitles.isNotEmpty() && !subtitleSourceText.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = subtitleSourceText,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                            )
                        }
                    }

                    if (parsedSubtitles.isNotEmpty()) {
                        TextButton(onClick = onToggleSubtitleHidden) {
                            Text(
                                text = if (isSubtitleHidden) "إظهار" else "إخفاء",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                // Subtitle Delay Offset Row
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "مزامنة توقيت الترجمة",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = "${subtitleTimeOffsetMs / 1000f} ثانية",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TextButton(
                            onClick = { onSubtitleTimeOffsetChange(subtitleTimeOffsetMs - 500L) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Text("-0.5s", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(
                            onClick = { onSubtitleTimeOffsetChange(subtitleTimeOffsetMs - 100L) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Text("-0.1s", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(
                            onClick = { onSubtitleTimeOffsetChange(0L) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Text("إعادة ضبط", fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
                        }
                        TextButton(
                            onClick = { onSubtitleTimeOffsetChange(subtitleTimeOffsetMs + 100L) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Text("+0.1s", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        TextButton(
                            onClick = { onSubtitleTimeOffsetChange(subtitleTimeOffsetMs + 500L) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                        ) {
                            Text("+0.5s", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                // Size, position and weight — the same three controls the landscape
                // drawer draws, so the two orientations can no longer disagree.
                SubtitleStyleControls(
                    sizeSp = subtitleSize,
                    yOffsetDp = subtitleYOffset,
                    weight = subtitleWeight,
                    onSizeChange = onSubtitleSizeChange,
                    onYOffsetChange = onSubtitleYOffsetChange,
                    onWeightChange = onSubtitleWeightChange,
                    modifier = Modifier.padding(vertical = 8.dp)
                )

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                // Search Online Subtitles Button
                TextButton(
                    onClick = onOpenSubtitleSourceSheet,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = AriaIcons.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "البحث عن ترجمات إضافية (SubDL / OpenSubtitles)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionPillButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .touchTargetAtLeast(44.dp)
            .pressable(tier = PressTier.Medium, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
