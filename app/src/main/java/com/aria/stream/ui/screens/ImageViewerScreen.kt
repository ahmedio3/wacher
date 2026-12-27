package com.aria.stream.ui.screens

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.floatingMaterial

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.SavedImageEntity
import com.aria.stream.data.remote.HttpClients
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.AriaTextButton

/** Soft-landing curve for the viewer zoom and chrome motion. */
private val ViewerEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

/**
 * Full-screen viewer for posters and backdrops, on iOS Photos terms
 * (1.4.2): swipe down to dismiss following the finger, tap to hide the
 * chrome, pinch zoom anchored at the touch point with rubber-band
 * bounds, double-tap zoom to the tapped spot, and — for saved images —
 * paging between the whole library.
 *
 * A remote poster is heavy and the screen used to sit black until it
 * arrived, so it is fetched here with a real progress readout (percent
 * and megabytes) instead of being handed to the image loader blind.
 * The save action stores the image inside the app (Room row +
 * app-private storage), never in the device gallery.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageViewerScreen(
    imageUrl: String,
    title: String,
    kind: String,
    localPath: String = "",
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var saving by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }

    // Swipe-down-to-dismiss travel, shared by whichever page is showing.
    val dismissOffset = remember { Animatable(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    var attempt by remember { mutableIntStateOf(0) }
    var bitmap by remember(imageUrl, localPath) { mutableStateOf<ImageBitmap?>(null) }
    var downloadedBytes by remember(imageUrl, localPath) { mutableStateOf<ByteArray?>(null) }
    var loadedBytes by remember(imageUrl, localPath) { mutableLongStateOf(0L) }
    var totalBytes by remember(imageUrl, localPath) { mutableLongStateOf(-1L) }
    var loadFailed by remember(imageUrl, localPath) { mutableStateOf(false) }

    LaunchedEffect(imageUrl, localPath, attempt) {
        if (localPath.isNotBlank() || imageUrl.isBlank()) return@LaunchedEffect
        loadFailed = false
        loadedBytes = 0L
        totalBytes = -1L
        val bytes = fetchWithProgress(imageUrl) { loaded, total ->
            loadedBytes = loaded
            totalBytes = total
        }
        if (bytes == null) {
            loadFailed = true
        } else {
            downloadedBytes = bytes
            bitmap = withContext(Dispatchers.Default) { decodeDownsampled(bytes) }
            if (bitmap == null) loadFailed = true
        }
    }

    // Saved images page through the whole library; a remote poster is a
    // single page. The pager starts on the image that was tapped.
    val savedImages = if (localPath.isNotBlank()) {
        val db = remember { MovieDatabase.getDatabase(context) }
        db.movieDao.getSavedImages().collectAsState(initial = emptyList()).value
    } else {
        emptyList()
    }
    val pagerState = rememberPagerState(pageCount = { savedImages.size.coerceAtLeast(1) })
    var pagerPositioned by remember { mutableStateOf(false) }
    LaunchedEffect(savedImages) {
        if (!pagerPositioned && savedImages.isNotEmpty()) {
            val index = savedImages.indexOfFirst { it.localFilePath == localPath }
            if (index > 0) pagerState.scrollToPage(index)
            pagerPositioned = true
        }
    }
    var currentPageScale by remember { mutableFloatStateOf(1f) }

    val dismissFraction = if (containerSize.height > 0) {
        (dismissOffset.value / (containerSize.height * 0.7f)).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 1f - dismissFraction))
            .onSizeChanged { containerSize = it }
    ) {
        val pageModifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = dismissOffset.value
                val shrink = 1f - dismissFraction * 0.10f
                scaleX = shrink
                scaleY = shrink
            }

        if (localPath.isNotBlank() && savedImages.isNotEmpty()) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = currentPageScale <= 1.01f,
                beyondViewportPageCount = 1,
                // No stretch here: the viewer owns zoom and
                // swipe-to-dismiss gestures on these pages.
                overscrollEffect = null,
                modifier = pageModifier
            ) { page ->
                val item = savedImages[page]
                ViewerPage(
                    pageKey = item.id,
                    dismissOffset = dismissOffset,
                    containerSize = containerSize,
                    onTap = { chromeVisible = !chromeVisible },
                    onDismiss = onBackClick,
                    onScaleChanged = { scale ->
                        if (page == pagerState.currentPage) currentPageScale = scale
                    }
                ) {
                    AsyncImage(
                        model = File(item.localFilePath),
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        } else {
            ViewerPage(
                pageKey = localPath.ifBlank { imageUrl },
                dismissOffset = dismissOffset,
                containerSize = containerSize,
                onTap = { chromeVisible = !chromeVisible },
                onDismiss = onBackClick,
                onScaleChanged = { currentPageScale = it },
                modifier = pageModifier
            ) {
                when {
                    localPath.isNotBlank() -> AsyncImage(
                        model = File(localPath),
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    bitmap != null -> Image(
                        bitmap = bitmap!!,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    loadFailed -> Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "تعذر تحميل الصورة",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        AriaTextButton(onClick = { attempt++ }) {
                            Text("حاول مرة أخرى", color = Color.White)
                        }
                    }
                    else -> PosterLoading(
                        loadedBytes = loadedBytes,
                        totalBytes = totalBytes,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }

        // Chrome: close, title/counter, save. A tap anywhere on the
        // image hides it; the dismiss drag fades it out too.
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(200)) + slideInVertically(
                initialOffsetY = { -it / 2 },
                animationSpec = tween(240, easing = ViewerEasing)
            ),
            exit = fadeOut(tween(180)) + slideOutVertically(
                targetOffsetY = { -it / 2 },
                animationSpec = tween(200, easing = ViewerEasing)
            ),
            modifier = Modifier
                .align(Alignment.TopStart)
                .graphicsLayer { alpha = 1f - dismissFraction }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AriaIconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(40.dp)
                        .floatingMaterial(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.15f),
                            borderColor = Color.White.copy(alpha = 0.25f)
                        )
                        .touchTargetAtLeast(44.dp)
                ) {
                    Icon(
                        imageVector = AriaIcons.Close,
                        contentDescription = "إغلاق",
                        tint = Color.White
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    val shownTitle = if (savedImages.isNotEmpty()) {
                        savedImages.getOrNull(pagerState.currentPage)?.title ?: title
                    } else {
                        title
                    }
                    if (shownTitle.isNotBlank()) {
                        Text(
                            text = shownTitle,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (savedImages.size > 1) {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr
                        ) {
                            Text(
                                text = "${pagerState.currentPage + 1} / ${savedImages.size}",
                                color = Color.White.copy(alpha = 0.75f),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                if (localPath.isBlank()) {
                    AriaIconButton(
                        onClick = {
                            if (!saving) {
                                saving = true
                                scope.launch {
                                    val ok = saveImageToLibrary(
                                        context, imageUrl, title, kind, downloadedBytes
                                    )
                                    saving = false
                                    Toast.makeText(
                                        context,
                                        if (ok) "تم الحفظ في الصور المحفوظة" else "فشل حفظ الصورة",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .floatingMaterial(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.15f),
                                borderColor = Color.White.copy(alpha = 0.25f)
                            )
                            .touchTargetAtLeast(44.dp)
                    ) {
                        if (saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = AriaIcons.Download,
                                contentDescription = "حفظ الصورة",
                                tint = Color.White
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(40.dp))
                }
            }
        }
    }
}

/** Real download progress for a remote poster: percent and megabytes. */
@Composable
private fun PosterLoading(loadedBytes: Long, totalBytes: Long, modifier: Modifier = Modifier) {
    val fraction = if (totalBytes > 0L) {
        (loadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }
    Column(
        modifier = modifier.padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (fraction != null) {
            CircularProgressIndicator(
                progress = { fraction },
                modifier = Modifier.size(64.dp),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.2f),
                strokeWidth = 5.dp
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = "${(fraction * 100).toInt()}%",
                    color = Color.White,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.2f)
            )
        } else {
            CircularProgressIndicator(
                modifier = Modifier.size(64.dp),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.2f),
                strokeWidth = 5.dp
            )
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = if (totalBytes > 0L) {
                    "${formatMb(loadedBytes)} / ${formatMb(totalBytes)} MB"
                } else if (loadedBytes > 0L) {
                    "${formatMb(loadedBytes)} MB"
                } else {
                    ""
                },
                color = Color.White.copy(alpha = 0.75f),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 13.sp
            )
        }
        Text(
            text = "جارٍ تحميل الملصق…",
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 13.sp
        )
    }
}

private enum class ViewerGesture { Undecided, Pan, Pinch, Dismiss, Pager }

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 6f
private const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * One image with its own zoom state and the full gesture set. A single
 * custom detector decides between paging (horizontal, unzoomed),
 * dismissing (vertical, unzoomed), panning (zoomed) and pinching, so
 * the four never fight; taps ride a separate detector.
 */
@Composable
private fun ViewerPage(
    pageKey: String,
    dismissOffset: Animatable<Float, *>,
    containerSize: IntSize,
    onTap: () -> Unit,
    onDismiss: () -> Unit,
    onScaleChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val scale = remember(pageKey) { Animatable(1f) }
    val offsetX = remember(pageKey) { Animatable(0f) }
    val offsetY = remember(pageKey) { Animatable(0f) }

    LaunchedEffect(pageKey) {
        snapshotFlow { scale.value }.collect { onScaleChanged(it) }
    }

    fun maxOffsetX(forScale: Float): Float =
        ((forScale - 1f) * containerSize.width / 2f).coerceAtLeast(0f)

    fun maxOffsetY(forScale: Float): Float =
        ((forScale - 1f) * containerSize.height / 2f).coerceAtLeast(0f)

    /** Rubber-band a value past its bound instead of stopping dead. */
    fun rubber(value: Float, bound: Float): Float = when {
        value > bound -> bound + (value - bound) * 0.35f
        value < -bound -> -bound + (value + bound) * 0.35f
        else -> value
    }

    fun rubberScale(raw: Float): Float = when {
        raw < MIN_ZOOM -> (MIN_ZOOM - (MIN_ZOOM - raw) * 0.4f).coerceAtLeast(0.8f)
        raw > MAX_ZOOM -> MAX_ZOOM + (raw - MAX_ZOOM) * 0.25f
        else -> raw
    }

    // Snap through the composition scope: the gesture detector's
    // restricted scope cannot call these suspending updates itself.
    // Launches on the main dispatcher keep their order.
    fun applyPan(pan: Offset) {
        val targetX = rubber(offsetX.value + pan.x, maxOffsetX(scale.value))
        val targetY = rubber(offsetY.value + pan.y, maxOffsetY(scale.value))
        scope.launch {
            offsetX.snapTo(targetX)
            offsetY.snapTo(targetY)
        }
    }

    fun applyZoom(centroid: Offset, factor: Float) {
        val oldScale = scale.value
        val newScale = rubberScale(oldScale * factor)
        if (newScale == oldScale) return
        val ratio = newScale / oldScale
        val centerX = containerSize.width / 2f
        val centerY = containerSize.height / 2f
        // Keep the content point under the fingers where it is.
        val newOffsetX = centroid.x - centerX -
            (centroid.x - centerX - offsetX.value) * ratio
        val newOffsetY = centroid.y - centerY -
            (centroid.y - centerY - offsetY.value) * ratio
        val targetX = rubber(newOffsetX, maxOffsetX(newScale))
        val targetY = rubber(newOffsetY, maxOffsetY(newScale))
        scope.launch {
            scale.snapTo(newScale)
            offsetX.snapTo(targetX)
            offsetY.snapTo(targetY)
        }
    }

    fun settleZoom() {
        scope.launch {
            val targetScale = scale.value.coerceIn(MIN_ZOOM, MAX_ZOOM)
            if (targetScale <= 1.01f) {
                launch { scale.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) }
                launch { offsetX.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) }
                launch { offsetY.animateTo(0f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) }
            } else {
                launch { scale.animateTo(targetScale, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) }
                launch {
                    offsetX.animateTo(
                        offsetX.value.coerceIn(-maxOffsetX(targetScale), maxOffsetX(targetScale)),
                        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
                    )
                }
                launch {
                    offsetY.animateTo(
                        offsetY.value.coerceIn(-maxOffsetY(targetScale), maxOffsetY(targetScale)),
                        spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
                    )
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(pageKey) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tap ->
                        scope.launch {
                            if (scale.value > 1.01f) {
                                launch { scale.animateTo(1f, tween(300, easing = ViewerEasing)) }
                                launch { offsetX.animateTo(0f, tween(300, easing = ViewerEasing)) }
                                launch { offsetY.animateTo(0f, tween(300, easing = ViewerEasing)) }
                            } else {
                                val centerX = containerSize.width / 2f
                                val centerY = containerSize.height / 2f
                                val targetX = ((tap.x - centerX) * (1f - DOUBLE_TAP_ZOOM))
                                    .coerceIn(-maxOffsetX(DOUBLE_TAP_ZOOM), maxOffsetX(DOUBLE_TAP_ZOOM))
                                val targetY = ((tap.y - centerY) * (1f - DOUBLE_TAP_ZOOM))
                                    .coerceIn(-maxOffsetY(DOUBLE_TAP_ZOOM), maxOffsetY(DOUBLE_TAP_ZOOM))
                                launch { scale.animateTo(DOUBLE_TAP_ZOOM, tween(300, easing = ViewerEasing)) }
                                launch { offsetX.animateTo(targetX, tween(300, easing = ViewerEasing)) }
                                launch { offsetY.animateTo(targetY, tween(300, easing = ViewerEasing)) }
                            }
                        }
                    }
                )
            }
            .pointerInput(pageKey, containerSize) {
                val dismissThresholdPx = with(density) { 120.dp.toPx() }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var mode = ViewerGesture.Undecided
                    var totalPan = Offset.Zero
                    var lastCentroid = down.position
                    var lastSpan = 0f
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)

                    var finished = false
                    while (!finished) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            if (mode != ViewerGesture.Pinch) {
                                mode = ViewerGesture.Pinch
                                lastSpan = 0f
                                lastCentroid = pressed.centroid()
                            }
                            val centroid = pressed.centroid()
                            val span = (pressed[0].position - pressed[1].position).getDistance()
                            if (lastSpan > 0f && span > 0f) {
                                applyZoom(centroid, span / lastSpan)
                            }
                            val pan = centroid - lastCentroid
                            if (scale.value > 1.01f) applyPan(pan)
                            lastCentroid = centroid
                            lastSpan = span
                            pressed.forEach { it.consume() }
                        } else {
                            val change = pressed[0]
                            val pan = change.positionChange()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            if (mode == ViewerGesture.Undecided) {
                                totalPan += pan
                                if (totalPan.getDistance() > viewConfiguration.touchSlop) {
                                    mode = when {
                                        scale.value > 1.01f -> ViewerGesture.Pan
                                        abs(totalPan.y) >= abs(totalPan.x) ->
                                            ViewerGesture.Dismiss
                                        else -> ViewerGesture.Pager
                                    }
                                    // Horizontal and unzoomed belongs to
                                    // the pager: leave every change
                                    // unconsumed and walk away.
                                    if (mode == ViewerGesture.Pager) break
                                }
                            }
                            when (mode) {
                                ViewerGesture.Pan,
                                ViewerGesture.Pinch -> {
                                    applyPan(pan)
                                    change.consume()
                                }
                                ViewerGesture.Dismiss -> {
                                    val next = dismissOffset.value + pan.y
                                    val target = if (next < 0f) next * 0.35f else next
                                    scope.launch { dismissOffset.snapTo(target) }
                                    change.consume()
                                }
                                else -> Unit
                            }
                            lastCentroid = change.position
                        }
                        if (event.changes.none { it.pressed }) finished = true
                    }

                    when (mode) {
                        ViewerGesture.Dismiss -> {
                            val velocityY = tracker.calculateVelocity().y
                            if (dismissOffset.value > dismissThresholdPx ||
                                velocityY > 1000f
                            ) {
                                scope.launch {
                                    dismissOffset.animateTo(
                                        containerSize.height.toFloat(),
                                        tween(260, easing = ViewerEasing)
                                    )
                                    onDismiss()
                                }
                            } else {
                                scope.launch {
                                    dismissOffset.animateTo(
                                        0f,
                                        spring(dampingRatio = 0.86f, stiffness = 340f)
                                    )
                                }
                            }
                        }
                        ViewerGesture.Pan,
                        ViewerGesture.Pinch -> settleZoom()
                        else -> Unit
                    }
                }
            }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                translationX = offsetX.value
                translationY = offsetY.value
            },
        content = content
    )
}

private fun List<PointerInputChange>.centroid(): Offset {
    var x = 0f
    var y = 0f
    forEach {
        x += it.position.x
        y += it.position.y
    }
    return Offset(x / size, y / size)
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f", bytes / 1_048_576.0)

/** Streams the poster through the app's one HTTP client, reporting progress. */
private suspend fun fetchWithProgress(
    url: String,
    onProgress: (loaded: Long, total: Long) -> Unit
): ByteArray? = withContext(Dispatchers.IO) {
    try {
        val request = okhttp3.Request.Builder().url(url).get().build()
        HttpClients.base.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val body = response.body ?: return@withContext null
            val total = body.contentLength()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            var loaded = 0L
            var lastReportedPercent = -1
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    loaded += read
                    val percent = if (total > 0L) (loaded * 100 / total).toInt() else -1
                    if (percent != lastReportedPercent) {
                        lastReportedPercent = percent
                        withContext(Dispatchers.Main) { onProgress(loaded, total) }
                    }
                }
            }
            withContext(Dispatchers.Main) { onProgress(loaded, total) }
            out.toByteArray()
        }
    } catch (caught: Exception) {
        if (caught is kotlinx.coroutines.CancellationException &&
            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        null
    }
}

/** Decodes at most ~2048px on the long side so a full-size poster stays light. */
private fun decodeDownsampled(bytes: ByteArray): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1024) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

private suspend fun saveImageToLibrary(
    context: android.content.Context,
    imageUrl: String,
    title: String,
    kind: String,
    alreadyDownloaded: ByteArray? = null
): Boolean = withContext(Dispatchers.IO) {
    try {
        val bytes = alreadyDownloaded ?: run {
            val request = okhttp3.Request.Builder().url(imageUrl).get().build()
            HttpClients.base.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                response.body?.bytes() ?: return@withContext false
            }
        }
        val dir = File(context.filesDir, "saved_images").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val file = File(dir, "$id.jpg")
        file.writeBytes(bytes)
        MovieDatabase.getDatabase(context).movieDao.insertSavedImage(
            SavedImageEntity(
                id = id,
                title = title,
                kind = kind,
                sourceUrl = imageUrl,
                localFilePath = file.absolutePath
            )
        )
        true
    } catch (caught: Exception) {
        if (caught is kotlinx.coroutines.CancellationException &&
            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        false
    }
}
