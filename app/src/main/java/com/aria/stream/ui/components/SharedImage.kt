package com.aria.stream.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.aria.stream.utils.canonicalSharedImageUrl
import com.aria.stream.utils.sharedImageCacheKey

/**
 * An image that belongs to something kept on the phone (continue watching,
 * history, downloads, watchlist, likes, stats). It always loads through the
 * canonical shared URL and cache key, so the same poster is one file on disk
 * everywhere it appears: loaded once, then instant and offline in every
 * other section.
 */
@Composable
fun SharedAsyncImage(
    raw: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    /** Intrinsic pixel size once loaded, for layouts that follow the
     * image's real shape (a landscape poster shown 16:9, never a
     * portrait one cropped to pretend). */
    onImageSize: ((width: Int, height: Int) -> Unit)? = null,
    /** Decode bound in pixels for small thumbs: the file still
     * downloads once and caches, but a 100dp row never decodes a
     * full-size still, which is what left MAL episode rows blank
     * for so long on a weak phone. */
    decodeWidthPx: Int? = null,
    decodeHeightPx: Int? = null
) {
    val context = LocalContext.current
    val model = remember(raw, decodeWidthPx, decodeHeightPx) {
        ImageRequest.Builder(context)
            .data(canonicalSharedImageUrl(raw))
            .memoryCacheKey(sharedImageCacheKey(raw))
            .diskCacheKey(sharedImageCacheKey(raw))
            .crossfade(200)
            .apply {
                if (decodeWidthPx != null && decodeHeightPx != null) {
                    size(decodeWidthPx, decodeHeightPx)
                }
            }
            .build()
    }
    AsyncImage(
        model = model,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        onSuccess = { state ->
            val size = state.painter.intrinsicSize
            if (size.width > 0f && size.height > 0f &&
                size.width.isFinite() && size.height.isFinite()
            ) {
                onImageSize?.invoke(size.width.toInt(), size.height.toInt())
            }
        }
    )
}
