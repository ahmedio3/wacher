package com.aistudio.cinemios.fxtyr.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aistudio.cinemios.fxtyr.data.social.OverrideRecommendation
import com.aistudio.cinemios.fxtyr.data.social.SocialRepository
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons
import com.aistudio.cinemios.fxtyr.ui.components.SkeletonItem
import com.aistudio.cinemios.fxtyr.ui.components.rememberDelayedSkeleton
import com.aistudio.cinemios.fxtyr.ui.components.social.relativeLikeTime
import com.aistudio.cinemios.fxtyr.ui.theme.PaletteMutedRed
import com.aistudio.cinemios.fxtyr.ui.viewmodel.MovieBoxOverride
import com.aistudio.cinemios.fxtyr.ui.viewmodel.MovieViewModel
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch

/**
 * Published MovieBox matches for TMDB titles. Any signed-in account can publish
 * one; the author is the only one who can edit or delete it. Applying a match
 * only changes this device, through the same local override store the player uses.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverrideRecommendationsScreen(
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val overrides by viewModel.movieBoxOverrides.collectAsState()
    val currentUid = FirebaseAuth.getInstance().currentUser?.uid

    var recommendations by remember { mutableStateOf<List<OverrideRecommendation>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var showPublishSheet by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<OverrideRecommendation?>(null) }
    var deleting by remember { mutableStateOf<OverrideRecommendation?>(null) }
    var showAuthSheet by remember { mutableStateOf(false) }

    suspend fun refresh() {
        isLoading = true
        errorMessage = null
        try {
            recommendations = SocialRepository.loadRecentOverrides()
        } catch (e: Exception) {
            errorMessage = e.message ?: "تعذّر تحميل التوصيات"
        }
        isLoading = false
    }

    LaunchedEffect(Unit) { refresh() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .height(44.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(onClick = onBackClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = IosIcons.ChevronRight,
                        contentDescription = "رجوع",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "توصيات الربط",
                    modifier = Modifier.align(Alignment.Center),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            Text(
                text = "ربط العرض بنسخة MovieBox الصح، ومشاركته مع الناس",
                modifier = Modifier.padding(horizontal = 24.dp),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f)
            )
            Spacer(modifier = Modifier.height(14.dp))

            when {
                isLoading -> OverridesSkeleton()

                errorMessage != null -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = errorMessage ?: "",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                }

                recommendations.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "لسه مفيش توصيات. لو ظبّطت ربط لعرض، انشره عشان غيرك يستفيد.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f)
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        bottom = 120.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(recommendations, key = { it.id }) { item ->
                        OverrideCard(
                            item = item,
                            isMine = item.authorUid == currentUid,
                            onApply = {
                                viewModel.setMovieBoxOverride(
                                    item.tmdbId,
                                    MovieBoxOverride(
                                        subjectId = item.mb,
                                        title = item.title,
                                        posterUrl = item.posterPath.orEmpty(),
                                        type = if (item.mediaType == "tv") "series" else "movie",
                                        seasonOverride = item.mbs,
                                        episodeOffset = item.mbo ?: 0
                                    )
                                )
                                Toast.makeText(context, "تم تطبيق الربط على العرض", Toast.LENGTH_SHORT).show()
                                scope.launch {
                                    try {
                                        SocialRepository.incrementApplyCount(item.id)
                                        recommendations = recommendations.map {
                                            if (it.id == item.id) it.copy(applyCount = it.applyCount + 1) else it
                                        }
                                    } catch (_: Exception) {
                                        // counting is cosmetic; the match is already applied
                                    }
                                }
                            },
                            onCopy = {
                                clipboard.setText(AnnotatedString(linkOf(item)))
                                Toast.makeText(context, "تم نسخ الربط", Toast.LENGTH_SHORT).show()
                            },
                            onEdit = { editing = item },
                            onDelete = { deleting = item }
                        )
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                if (FirebaseAuth.getInstance().currentUser == null) showAuthSheet = true
                else showPublishSheet = true
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            icon = {
                Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            text = { Text("انشر ربط", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, bottom = 24.dp)
        )
    }

    if (showPublishSheet) {
        PublishOverrideSheet(
            overrides = overrides,
            onDismiss = { showPublishSheet = false },
            onPublished = {
                showPublishSheet = false
                Toast.makeText(context, "تم نشر الربط", Toast.LENGTH_SHORT).show()
                scope.launch { refresh() }
            }
        )
    }

    editing?.let { item ->
        EditDescriptionDialog(
            item = item,
            onDismiss = { editing = null },
            onSaved = {
                editing = null
                scope.launch { refresh() }
            }
        )
    }

    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("حذف الربط؟", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = { Text("النشر بتاعك هيتشال من القايمة عند كل الناس.", fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        try {
                            SocialRepository.deleteOverride(item.id)
                            recommendations = recommendations.filterNot { it.id == item.id }
                            Toast.makeText(context, "تم الحذف", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(context, e.message ?: "تعذّر الحذف", Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text("حذف", color = PaletteMutedRed) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("إلغاء") }
            }
        )
    }

    if (showAuthSheet) {
        AuthSheet(
            onDismiss = { showAuthSheet = false },
            onSignedIn = { showAuthSheet = false }
        )
    }
}

/** The `mb/mbs/mbo` part of the share link for one recommendation. */
fun linkOf(item: OverrideRecommendation): String {
    val parts = mutableListOf("mb=${item.mb}")
    item.mbs?.let { parts += "mbs=$it" }
    item.mbo?.let { if (it != 0) parts += "mbo=$it" }
    return parts.joinToString("&")
}

@Composable
private fun OverridesSkeleton() {
    val showShimmer = rememberDelayedSkeleton(true)
    Column(
        modifier = Modifier.padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(3) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SkeletonItem(width = 30.dp, height = 30.dp, cornerRadius = 15.dp, showShimmer = showShimmer)
                    Spacer(modifier = Modifier.width(9.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        SkeletonItem(width = 110.dp, height = 12.dp, cornerRadius = 6.dp, showShimmer = showShimmer)
                        SkeletonItem(width = 150.dp, height = 9.dp, cornerRadius = 5.dp, showShimmer = showShimmer)
                    }
                }
                SkeletonItem(width = 300.dp, height = 11.dp, cornerRadius = 5.dp, showShimmer = showShimmer)
                SkeletonItem(width = 322.dp, height = 28.dp, cornerRadius = 10.dp, showShimmer = showShimmer)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SkeletonItem(width = 146.dp, height = 38.dp, cornerRadius = 12.dp, showShimmer = showShimmer)
                    Spacer(modifier = Modifier.weight(1f))
                    SkeletonItem(width = 52.dp, height = 12.dp, cornerRadius = 6.dp, showShimmer = showShimmer)
                }
            }
        }
    }
}

@Composable
private fun OverrideCard(
    item: OverrideRecommendation,
    isMine: Boolean,
    onApply: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.authorName.trim().take(1),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.authorName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val when_ = relativeLikeTime(item.createdAt)
                Text(
                    text = if (when_.isNotEmpty()) "${item.title} · $when_" else item.title,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isMine) {
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "خيارات",
                            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("تعديل الوصف", fontSize = 13.sp) },
                            onClick = { menuOpen = false; onEdit() }
                        )
                        DropdownMenuItem(
                            text = { Text("حذف النشر", fontSize = 13.sp, color = PaletteMutedRed) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                    }
                }
            }
        }

        if (item.description.isNotBlank()) {
            Text(
                text = item.description,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                text = linkOf(item),
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onApply,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.height(38.dp)
            ) {
                Text("طبّق الربط عندي", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = PaletteMutedRed.copy(alpha = 0.8f),
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = formatLikeCount(item.applyCount),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(onClick = onCopy, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = "نسخ الربط",
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PublishOverrideSheet(
    overrides: Map<String, MovieBoxOverride>,
    onDismiss: () -> Unit,
    onPublished: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val entries = overrides.entries.toList()

    var selectedKey by remember { mutableStateOf(entries.firstOrNull()?.key) }
    var description by remember { mutableStateOf("") }
    var isPublishing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "انشر ربط",
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "اختار عرض من اللي ظبّطت ربطه، واكتب إيه اللي غيّرته.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
            )

            if (entries.isEmpty()) {
                Text(
                    text = "لسه مفيش ربط محفوظ عندك. افتح أي عرض، اختار نسخة MovieBox الصح، وبعدها ارجع هنا وانشرها.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 190.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(entries, key = { it.key }) { entry ->
                        val selected = entry.key == selectedKey
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else MaterialTheme.colorScheme.surface
                                )
                                .clickable { selectedKey = entry.key }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.value.title.ifBlank { entry.key },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "mb=${entry.value.subjectId}",
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            AnimatedVisibility(visible = selected, enter = scaleIn()) {
                                Icon(
                                    imageVector = IosIcons.Checkmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = {
                    if (it.length <= SocialRepository.MAX_DESCRIPTION) description = it
                    errorMessage = null
                },
                label = { Text("وصف بسيط") },
                placeholder = { Text("مثال: الموسم التاني فيه ٣ حلقات والترتيب بيبدأ من ١") },
                minLines = 2,
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                shape = RoundedCornerShape(14.dp),
                supportingText = {
                    Text(
                        text = "${description.length}/${SocialRepository.MAX_DESCRIPTION}",
                        fontSize = 10.sp
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (errorMessage != null) {
                Text(text = errorMessage ?: "", fontSize = 12.sp, color = PaletteMutedRed)
            }

            Button(
                onClick = {
                    val key = selectedKey ?: return@Button
                    val override = overrides[key] ?: return@Button
                    if (description.trim().length < 4) {
                        errorMessage = "اكتب وصف قصير يوضّح إيه اللي غيّرته"
                        return@Button
                    }
                    isPublishing = true
                    errorMessage = null
                    scope.launch {
                        try {
                            SocialRepository.publishOverride(
                                tmdbId = key,
                                mediaType = if (override.type == "series") "tv" else "movie",
                                title = override.title.ifBlank { key },
                                posterPath = override.posterUrl.takeIf { it.isNotBlank() },
                                mb = override.subjectId,
                                mbs = override.seasonOverride,
                                mbo = override.episodeOffset.takeIf { it != 0 },
                                description = description
                            )
                            onPublished()
                        } catch (e: Exception) {
                            errorMessage = e.message ?: "تعذّر النشر"
                        }
                        isPublishing = false
                    }
                },
                enabled = !isPublishing && entries.isNotEmpty(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (isPublishing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("نشر الربط", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun EditDescriptionDialog(
    item: OverrideRecommendation,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var text by remember { mutableStateOf(item.description) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعديل الوصف", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        if (it.length <= SocialRepository.MAX_DESCRIPTION) text = it
                        errorMessage = null
                    },
                    minLines = 2,
                    shape = RoundedCornerShape(14.dp),
                    supportingText = {
                        Text("${text.length}/${SocialRepository.MAX_DESCRIPTION}", fontSize = 10.sp)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMessage != null) {
                    Text(text = errorMessage ?: "", fontSize = 12.sp, color = PaletteMutedRed)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSaving,
                onClick = {
                    if (text.trim().length < 4) {
                        errorMessage = "الوصف قصير أوي"
                        return@TextButton
                    }
                    isSaving = true
                    scope.launch {
                        try {
                            SocialRepository.updateOverrideDescription(item.id, text)
                            onSaved()
                        } catch (e: Exception) {
                            errorMessage = e.message ?: "تعذّر الحفظ"
                        }
                        isSaving = false
                    }
                }
            ) { Text("حفظ") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}
