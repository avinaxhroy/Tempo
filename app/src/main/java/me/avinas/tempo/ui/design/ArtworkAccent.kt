package me.avinas.tempo.ui.design

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The most vibrant colour of an artwork, for Appearance → Accent → From my music.
 * Returns null when the image can't be loaded; the theme then keeps its fallback accent.
 */
suspend fun extractArtworkAccent(context: Context, url: String): Color? {
    val request = ImageRequest.Builder(context)
        .data(url)
        .allowHardware(false)
        .size(128)
        .build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
    val bitmap = (result.image as? BitmapImage)?.bitmap ?: return null
    val palette = withContext(Dispatchers.Default) { Palette.from(bitmap).generate() }
    val rgb = palette.vibrantSwatch?.rgb
        ?: palette.lightVibrantSwatch?.rgb
        ?: palette.dominantSwatch?.rgb
        ?: return null
    return Color(rgb)
}
