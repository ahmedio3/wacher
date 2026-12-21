package com.aria.stream.ui.components.social

import com.aria.stream.utils.userMessageFor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aria.stream.data.social.LikerProfile
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.components.rememberDelayedSkeleton
import com.aria.stream.data.social.SocialRepository
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.launch
import com.aria.stream.utils.itemsByKey

/** "منذ ٣ دقايق" style label for a like timestamp. */
fun relativeLikeTime(millis: Long): String {
    if (millis <= 0L) return ""
    val diff = System.currentTimeMillis() - millis
    val minutes = diff / 60_000L
    val hours = diff / 3_600_000L
    val days = diff / 86_400_000L
    return when {
        minutes < 1 -> "الآن"
        minutes < 60 -> "منذ ${com.aria.stream.utils.ArabicPlural.minutes(minutes.toInt())}"
        hours < 24 -> "منذ ${com.aria.stream.utils.ArabicPlural.hours(hours.toInt())}"
        days < 30 -> "منذ ${com.aria.stream.utils.ArabicPlural.days(days.toInt())}"
        else -> "منذ أكثر من شهر"
    }
}

/**
 * The accounts that liked one show. Names and photos only, newest first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LikersSheet(
    mediaKey: String,
    totalCount: Int,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var likers by remember { mutableStateOf<List<LikerProfile>>(emptyList()) }
    var cursor by remember { mutableStateOf<DocumentSnapshot?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(mediaKey) {
        isLoading = true
        errorMessage = null
        try {
            val page = SocialRepository.loadLikers(mediaKey)
            likers = page.items
            cursor = page.cursor
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            errorMessage = userMessageFor(e, "تعذّر تحميل القايمة")
        }
        isLoading = false
    }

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
                .padding(bottom = 12.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                Text(
                    text = "اللي عملوا لايك",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (totalCount > 0) "$totalCount حساب · مرتبين بالأحدث" else "لسه محدش عمل لايك",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))

            when {
                isLoading -> LikersSkeleton()

                errorMessage != null -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = errorMessage ?: "",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                }

                likers.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "لسه محدش عمل لايك على العرض ده",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp)
                ) {
                    itemsByKey(likers, id = { it.uid }) { liker ->
                        LikerRow(liker)
                    }
                    if (cursor != null) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(
                                    enabled = !isLoadingMore,
                                    onClick = {
                                        val current = cursor ?: return@TextButton
                                        isLoadingMore = true
                                        scope.launch {
                                            try {
                                                val page = SocialRepository.loadLikers(mediaKey, after = current)
                                                likers = likers + page.items
                                                cursor = page.cursor
                                            } catch (caught: Exception) {
                                                if (caught is kotlinx.coroutines.CancellationException &&
                                                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                                                cursor = null
                                            }
                                            isLoadingMore = false
                                        }
                                    }
                                ) {
                                    if (isLoadingMore) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text("اعرض المزيد", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LikersSkeleton() {
    val showShimmer = rememberDelayedSkeleton(true)
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        repeat(7) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SkeletonItem(width = 38.dp, height = 38.dp, cornerRadius = 19.dp, showShimmer = showShimmer)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SkeletonItem(width = 130.dp, height = 13.dp, cornerRadius = 6.dp, showShimmer = showShimmer)
                    SkeletonItem(width = 64.dp, height = 10.dp, cornerRadius = 5.dp, showShimmer = showShimmer)
                }
            }
        }
    }
}

@Composable
private fun LikerRow(liker: LikerProfile) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LikerAvatar(liker)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = liker.displayName,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val when_ = relativeLikeTime(liker.likedAt)
            if (when_.isNotEmpty()) {
                Text(
                    text = when_,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }
        }
    }
}

@Composable
private fun LikerAvatar(liker: LikerProfile) {
    val size = 38.dp
    if (!liker.photoUrl.isNullOrBlank()) {
        AsyncImage(
            model = liker.photoUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = liker.displayName.trim().take(1),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
