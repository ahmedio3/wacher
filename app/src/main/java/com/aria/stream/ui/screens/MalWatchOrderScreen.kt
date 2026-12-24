package com.aria.stream.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.mal.MalClient
import com.aria.stream.mal.MalOrderKind
import com.aria.stream.mal.MalRelatedNode
import com.aria.stream.mal.MalWatchOrder
import com.aria.stream.mal.MalWatchOrderBuilder
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.SharedAsyncImage
import com.aria.stream.ui.components.SkeletonBlock
import com.aria.stream.ui.components.detail.ErrorContent
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.utils.ArabicPlural

/**
 * Watch order for one MAL entry: the main line as one numbered
 * vertical line, side and recap works folded below it. Reached
 * from the small indicator on the MAL detail page, so the detail
 * page itself stays uncluttered. Floating back and title, like
 * the extensions page and the other modern pages.
 */
@Composable
fun MalWatchOrderScreen(
    malId: Int,
    onBackClick: () -> Unit,
    onOpenMal: (malId: Int, title: String, posterUrl: String) -> Unit,
) {
    val context = LocalContext.current
    var order by remember(malId) { mutableStateOf<MalWatchOrder?>(null) }
    var errorMessage by remember(malId) { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(malId, retryTrigger) {
        errorMessage = null
        MalClient.watchOrder(context, malId)
            .onSuccess { order = it }
            .onFailure { errorMessage = MalClient.errorMessage(it) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val loaded = order
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = FloatingControlsHeight + 8.dp,
                bottom = 40.dp,
            ),
        ) {
            item(key = "status-top") {
                Spacer(modifier = Modifier.statusBarsPadding())
            }
            when {
                loaded == null && errorMessage == null -> {
                    item(key = "skeleton") { WatchOrderSkeleton() }
                }
                loaded == null -> {
                    item(key = "error") {
                        Spacer(modifier = Modifier.height(80.dp))
                        ErrorContent(
                            errorMessage.orEmpty(),
                            onRetry = { retryTrigger++ },
                        )
                    }
                }
                else -> {
                    item(key = "intro") {
                        Text(
                            text = orderIntro(loaded),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground
                                .copy(alpha = 0.65f),
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                    if (loaded.branchBefore.isNotEmpty()) {
                        item(key = "branch-before") {
                            BranchOptions(
                                title = "قبل هذا الجزء توجد بدايات متعددة",
                                options = loaded.branchBefore,
                                currentId = loaded.currentId,
                                onOpenMal = onOpenMal,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                    val groups = MalWatchOrderBuilder.groups(loaded.mainLine)
                    items(groups, key = { "group-${it.first()}" }) { group ->
                        MainLineGroup(
                            order = loaded,
                            group = group,
                            isLastGroup = group == groups.last() &&
                                loaded.branchAfter.isEmpty(),
                            onOpenMal = onOpenMal,
                        )
                    }
                    if (loaded.branchAfter.isNotEmpty()) {
                        item(key = "branch-after") {
                            Spacer(modifier = Modifier.height(8.dp))
                            BranchOptions(
                                title = "بعد هذا الجزء توجد تكملات متعددة",
                                options = loaded.branchAfter,
                                currentId = loaded.currentId,
                                onOpenMal = onOpenMal,
                            )
                        }
                    }
                    item(key = "sections") {
                        Spacer(modifier = Modifier.height(24.dp))
                        FoldedSection(
                            title = "أعمال جانبية",
                            entries = loaded.side,
                            currentId = loaded.currentId,
                            onOpenMal = onOpenMal,
                        )
                        FoldedSection(
                            title = "أعمال تلخيصية",
                            entries = loaded.summary,
                            currentId = loaded.currentId,
                            onOpenMal = onOpenMal,
                        )
                        FoldedSection(
                            title = "نسخ بديلة",
                            entries = loaded.alternative,
                            currentId = loaded.currentId,
                            onOpenMal = onOpenMal,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "الترتيب حسب علاقات MyAnimeList، " +
                                "ولا يحدد موضع الفيلم أو الحلقة الخاصة " +
                                "داخل موسم بعينه.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onBackground
                                .copy(alpha = 0.65f),
                        )
                        Spacer(modifier = Modifier.navigationBarsPadding())
                    }
                }
            }
        }
        FloatingScreenControls(title = "ترتيب المشاهدة", onBack = onBackClick)
    }
}

private fun orderIntro(order: MalWatchOrder): String = when {
    order.kind == MalOrderKind.SUMMARY ->
        "هذا عمل تلخيصي، وليس بداية القصة. الخط الرئيسي يبدأ من أوله."
    order.kind == MalOrderKind.SIDE ->
        "هذا عمل جانبي، وليس بداية القصة. الخط الرئيسي يبدأ من أوله."
    order.kind == MalOrderKind.ALTERNATIVE ->
        "هذه نسخة بديلة، وليست بداية القصة. الخط الرئيسي يبدأ من أوله."
    order.currentIndex == 0 && order.mainLine.size > 1 ->
        "أنت عند بداية الخط الرئيسي."
    order.mainLine.size > 1 ->
        "الخط الرئيسي من البداية إلى النهاية، وأنت عند الجزء " +
            "${order.currentIndex + 1} من ${order.mainLine.size}."
    else -> "هذا العمل وحده في خطه الرئيسي."
}

/** One station, or one run of parts, on the main line. */
@Composable
private fun MainLineGroup(
    order: MalWatchOrder,
    group: List<Int>,
    isLastGroup: Boolean,
    onOpenMal: (Int, String, String) -> Unit,
) {
    if (group.size == 1) {
        val index = group.first()
        StationRow(
            order = order,
            index = index,
            isLast = isLastGroup,
            onOpenMal = onOpenMal,
        )
        return
    }
    // A run of parts under one name: one container, the parts
    // indented on the same line, never each called a season.
    val first = order.mainLine[group.first()]
    val last = order.mainLine[group.last()]
    val runName = first.title.substringBefore(" - ").trim()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(
                1.dp,
                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
                RoundedCornerShape(20.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = runName,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "أجزاء متتابعة" +
                yearRange(first.year, last.year)?.let { " • $it" }.orEmpty(),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
        )
        Spacer(modifier = Modifier.height(10.dp))
        group.forEachIndexed { position, index ->
            StationRow(
                order = order,
                index = index,
                isLast = position == group.lastIndex,
                partLabel = "الجزء ${position + 1}",
                onOpenMal = onOpenMal,
            )
        }
    }
    if (!isLastGroup) {
        LineConnector()
    }
}

@Composable
private fun LineConnector() {
    Box(
        modifier = Modifier
            .padding(start = 15.dp)
            .width(2.dp)
            .height(18.dp)
            .background(
                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.16f)
            ),
    )
}

@Composable
private fun StationRow(
    order: MalWatchOrder,
    index: Int,
    isLast: Boolean,
    partLabel: String? = null,
    onOpenMal: (Int, String, String) -> Unit,
) {
    val entry = order.mainLine[index]
    val isCurrent = entry.malId == order.currentId
    Row(modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${index + 1}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    },
                )
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(56.dp)
                        .background(
                            MaterialTheme.colorScheme.onBackground
                                .copy(alpha = 0.16f)
                        ),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            EntryRow(
                entry = entry,
                isCurrent = isCurrent,
                badge = when {
                    isCurrent -> "أنت هنا"
                    index == 0 -> "البداية"
                    else -> partLabel
                },
                onOpenMal = onOpenMal,
            )
            val options = order.branchOptions[entry.malId].orEmpty()
            if (options.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "توجد تكملة أخرى من هنا أيضًا:",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground
                        .copy(alpha = 0.65f),
                )
                options.forEach { option ->
                    EntryRow(
                        entry = option,
                        isCurrent = option.malId == order.currentId,
                        badge = "تكملة أخرى",
                        onOpenMal = onOpenMal,
                    )
                }
            }
            if (!isLast) Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun BranchOptions(
    title: String,
    options: List<MalRelatedNode>,
    currentId: Int,
    onOpenMal: (Int, String, String) -> Unit,
) {
    Text(
        text = title,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(modifier = Modifier.height(8.dp))
    options.forEach { option ->
        EntryRow(
            entry = option,
            isCurrent = option.malId == currentId,
            badge = null,
            onOpenMal = onOpenMal,
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun FoldedSection(
    title: String,
    entries: List<MalRelatedNode>,
    currentId: Int,
    onOpenMal: (Int, String, String) -> Unit,
) {
    if (entries.isEmpty()) return
    var expanded by remember(title) {
        mutableStateOf(entries.any { it.malId == currentId })
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .pressClickable { expanded = !expanded }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$title (${entries.size})",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expanded) {
                    AriaIcons.ChevronDown
                } else {
                    AriaIcons.ChevronLeft
                },
                contentDescription = if (expanded) "طي القسم" else "فتح القسم",
                tint = MaterialTheme.colorScheme.onBackground
                    .copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp),
            )
        }
        if (expanded) {
            entries.forEach { entry ->
                EntryRow(
                    entry = entry,
                    isCurrent = entry.malId == currentId,
                    badge = if (entry.malId == currentId) "أنت هنا" else null,
                    onOpenMal = onOpenMal,
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/** One openable entry: small poster, title, one meta line, one badge. */
@Composable
private fun EntryRow(
    entry: MalRelatedNode,
    isCurrent: Boolean,
    badge: String?,
    onOpenMal: (Int, String, String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isCurrent) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
            .pressClickable {
                onOpenMal(entry.malId, entry.title, entry.posterUrl.orEmpty())
            }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 44.dp, height = 62.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (!entry.posterUrl.isNullOrBlank()) {
                SharedAsyncImage(
                    raw = entry.posterUrl,
                    contentDescription = entry.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = entryMeta(entry)
            if (meta != null) {
                Text(
                    text = meta,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground
                        .copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (badge != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = badge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    },
                )
            }
        }
    }
}

private fun entryMeta(entry: MalRelatedNode): String? {
    val parts = mutableListOf<String>()
    entry.year?.let { parts += it.toString() }
    when {
        entry.isMovie -> parts += "فيلم"
        entry.type.equals("OVA", ignoreCase = true) -> parts += "OVA"
        entry.type.equals("ONA", ignoreCase = true) -> parts += "ONA"
        entry.type.equals("Special", ignoreCase = true) ->
            parts += "حلقة خاصة"
    }
    entry.episodes?.takeIf { !entry.isMovie }?.let {
        parts += ArabicPlural.episodes(it)
    }
    entry.score?.let { parts += "★ ${"%.1f".format(it)}" }
    return parts.joinToString(" • ").ifBlank { null }
}

private fun yearRange(first: Int?, last: Int?): String? = when {
    first == null -> last?.toString()
    last == null || last == first -> first.toString()
    else -> "$first–$last"
}

@Composable
private fun WatchOrderSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SkeletonBlock(height = 16.dp, modifier = Modifier.fillMaxWidth(0.7f))
        repeat(4) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(height = 32.dp, modifier = Modifier.size(32.dp))
                Spacer(modifier = Modifier.width(12.dp))
                SkeletonBlock(height = 82.dp, modifier = Modifier.weight(1f))
            }
        }
    }
}
