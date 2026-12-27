package com.aria.stream.ui.components.moviebox

import com.aria.stream.ui.components.AriaSheet

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.SharedAsyncImage
import com.aria.stream.data.remote.moviebox.models.SearchResult
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.viewmodel.MovieBoxOverride
import com.aria.stream.ui.viewmodel.MovieBoxOverrideStore
import com.aria.stream.ui.viewmodel.MovieViewModel
import kotlinx.coroutines.delay
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaFilledTonalIconButton
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.PressTier

private fun posterUrlOf(url: String): String = when {
    url.isBlank() -> ""
    url.startsWith("http") -> url
    else -> "https://image.tmdb.org/t/p/w342$url"
}

/**
 * Lets the user pick the MovieBox title that a TMDB title is played from.
 * The pick is stored per TMDB id, so it sticks across restarts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovieBoxOverrideSheet(
    visible: Boolean,
    parentTmdbId: String,
    originalTitle: String,
    displayTitle: String,
    isTv: Boolean,
    viewModel: MovieViewModel,
    message: String? = null,
    onDismiss: () -> Unit
) {
    if (!visible) return

    val context = LocalContext.current
    val overrides by viewModel.movieBoxOverrides.collectAsStateWithLifecycle()
    val current = overrides[MovieBoxOverrideStore.keyFor(parentTmdbId, isTv)]
    val wantedType = if (isTv) "series" else "movie"

    var query by remember(parentTmdbId, originalTitle) {
        mutableStateOf(originalTitle.ifBlank { displayTitle })
    }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var searchFailed by remember { mutableStateOf(false) }
    var autoSubjectId by remember(parentTmdbId) { mutableStateOf<String?>(null) }

    // The match the app would use on its own, so the star means the same thing
    // before and after the user customizes anything.
    LaunchedEffect(parentTmdbId, displayTitle, wantedType) {
        if (current == null && displayTitle.isNotBlank()) {
            viewModel.movieBoxRepository.search(displayTitle, limit = 15).onSuccess { list ->
                autoSubjectId = list.firstOrNull { it.type == wantedType }?.subjectId
                    ?: list.firstOrNull()?.subjectId
            }
        }
    }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            searchFailed = false
            return@LaunchedEffect
        }
        delay(400)
        isSearching = true
        searchFailed = false
        val res = viewModel.movieBoxRepository.search(q, limit = 20)
        res.onSuccess { results = it }
        res.onFailure { results = emptyList(); searchFailed = true }
        isSearching = false
    }

    var seasonOverrideText by remember(parentTmdbId) {
        mutableStateOf(current?.seasonOverride?.toString() ?: "")
    }
    var episodeOffset by remember(parentTmdbId) {
        mutableIntStateOf(current?.episodeOffset ?: 0)
    }

    fun apply(item: SearchResult) {
        val override = MovieBoxOverride(
            subjectId = item.subjectId,
            title = item.title,
            posterUrl = item.posterUrl,
            type = item.type,
            seasonOverride = seasonOverrideText.toIntOrNull(),
            episodeOffset = episodeOffset,
            createdAt = System.currentTimeMillis()
        )
        viewModel.setMovieBoxOverride(parentTmdbId, override)
        Toast.makeText(context, "تم التخصيص", Toast.LENGTH_SHORT).show()
        onDismiss()
    }

    // Numbering changes on an existing override are saved right away.
    fun saveNumbering() {
        val existing = viewModel.movieBoxOverrideFor(parentTmdbId, isTv) ?: return
        viewModel.setMovieBoxOverride(
            parentTmdbId,
            existing.copy(
                seasonOverride = seasonOverrideText.toIntOrNull(),
                episodeOffset = episodeOffset
            )
        )
    }

    val starredId = current?.subjectId ?: autoSubjectId

    AriaSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.92f)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = "تخصيص النتيجة",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "اختَر العمل الصحيح من MovieBox لهذا العنوان. يُحفظ الاختيار ويُستخدم في التشغيل والتنزيل.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!message.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("ابحث باسم آخر...") },
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = null)
                    },
                    shape = RoundedCornerShape(14.dp)
                )

                Spacer(modifier = Modifier.height(12.dp))

                Box(modifier = Modifier.weight(1f)) {
                    when {
                        isSearching && results.isEmpty() -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            }
                        }
                        results.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = if (searchFailed) "تعذّر البحث، حاول مرة أخرى" else "لا توجد نتائج",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "جرّب كتابة الاسم الأصلي بالإنجليزية.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsByKey(results, id = { it.subjectId }) { item ->
                                    OverrideResultRow(
                                        item = item,
                                        isCurrent = item.subjectId == starredId,
                                        onClick = { apply(item) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (isTv) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "ترقيم الحلقات",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = seasonOverrideText,
                            onValueChange = { text ->
                                seasonOverrideText = text.filter { it.isDigit() }.take(2)
                                saveNumbering()
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            label = { Text("الموسم على MovieBox") },
                            placeholder = { Text("نفس رقم TMDB") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "إزاحة الحلقة",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AriaFilledTonalIconButton(
                                    onClick = {
                                        episodeOffset -= 1
                                        saveNumbering()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Outlined.Remove, contentDescription = "ناقص")
                                }
                                Text(
                                    text = if (episodeOffset > 0) "+$episodeOffset" else "$episodeOffset",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(40.dp),
                                    textAlign = TextAlign.Center
                                )
                                AriaFilledTonalIconButton(
                                    onClick = {
                                        episodeOffset += 1
                                        saveNumbering()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = "زائد")
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun OverrideResultRow(
    item: SearchResult,
    isCurrent: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
            .pressClickable(tier = PressTier.Large, onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SharedAsyncImage(
            raw = posterUrlOf(item.posterUrl),
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(46.dp)
                .height(68.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (item.type == "series") "مسلسل" else "فيلم",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (item.year.isNotBlank()) {
                    Text(
                        text = item.year,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (isCurrent) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = "المستخدم حاليًا",
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Shown from the capsule icon when the title has a manual MovieBox match.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovieBoxOverrideInfoSheet(
    visible: Boolean,
    parentTmdbId: String,
    isTv: Boolean,
    tmdbTitle: String,
    tmdbPosterUrl: String,
    viewModel: MovieViewModel,
    onDismiss: () -> Unit
) {
    if (!visible) return

    val context = LocalContext.current
    val overrides by viewModel.movieBoxOverrides.collectAsStateWithLifecycle()
    val current = overrides[MovieBoxOverrideStore.keyFor(parentTmdbId, isTv)] ?: return

    AriaSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "نتيجة MovieBox المخصّصة",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "هذا العنوان مرتبط بنتيجة مختلفة على MovieBox، ويستخدمها التشغيل والتنزيل بدلًا من المطابقة التلقائية بالاسم.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "إذا عدت إلى المطابقة التلقائية، فسيبحث التطبيق بالاسم من جديد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(16.dp))

                LinkedItemRow(
                    label = "المختار من MovieBox",
                    title = current.title,
                    posterUrl = current.posterUrl,
                    badge = if (current.type == "series") "مسلسل" else "فيلم"
                )
                Spacer(modifier = Modifier.height(10.dp))
                LinkedItemRow(
                    label = "الأصل في TMDB",
                    title = tmdbTitle,
                    posterUrl = tmdbPosterUrl,
                    badge = "TMDB"
                )

                Spacer(modifier = Modifier.height(18.dp))

                AriaButton(
                    onClick = {
                        viewModel.clearMovieBoxOverride(parentTmdbId, isTv)
                        Toast.makeText(context, "تم إرجاع المطابقة التلقائية", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                ) {
                    Text("إعادة الضبط", fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun LinkedItemRow(
    label: String,
    title: String,
    posterUrl: String,
    badge: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SharedAsyncImage(
            raw = posterUrlOf(posterUrl),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(46.dp)
                .height(68.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
