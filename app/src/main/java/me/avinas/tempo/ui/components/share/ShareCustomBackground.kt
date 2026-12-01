package me.avinas.tempo.ui.components.share

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.ShareThemePalette

/**
 * Longest edge, in pixels, a picked photo is decoded at.
 *
 * The story is 1080x1920, so anything larger is memory spent on pixels the
 * export throws away: a 12 MP camera shot is 48 MB as ARGB_8888, held for the
 * life of the sheet and drawn three times in the carousel.
 */
private const val MAX_BACKGROUND_EDGE_PX = 1920

/**
 * Decodes a photo the user picked into a software bitmap the card can print.
 *
 * Software on purpose: the capture source draws into a software canvas, which
 * cannot take a hardware bitmap. Returns null for anything that is not a
 * readable image rather than throwing, since the picker hands back whatever the
 * user's provider holds.
 */
internal suspend fun loadShareBackground(
    context: Context,
    uri: Uri,
): ImageBitmap? =
    withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) decodeWithDecoder(resolver, uri) else decodeWithFactory(resolver, uri))
                ?.asImageBitmap()
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            // A huge file on a small heap is a refusal, not a crash.
            null
        }
    }

private fun decodeWithDecoder(
    resolver: ContentResolver,
    uri: Uri,
): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        // A cap on the long edge rather than a fit into 1080x1920: the decoder's
        // size is not documented as pre- or post-rotation, and the cap is the
        // same either way.
        val scale = minOf(1f, MAX_BACKGROUND_EDGE_PX.toFloat() / max(info.size.width, info.size.height))
        if (scale < 1f) {
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }

/** API 26-27: no ImageDecoder, so sample down and apply the EXIF turn by hand. */
private fun decodeWithFactory(
    resolver: ContentResolver,
    uri: Uri,
): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_BACKGROUND_EDGE_PX) sample *= 2
    val decoded =
        resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
    val orientation =
        resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
    val degrees =
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return decoded
        }
    val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(degrees) }, true)
    // Drop the unrotated copy now: two full-size bitmaps is the peak otherwise.
    if (rotated !== decoded) decoded.recycle()
    return rotated
}

/**
 * The user's photo as a card's backdrop: full bleed, cropped to the card, under
 * a scrim.
 *
 * The scrim is the whole legibility story. A photo has no tone the card can
 * count on, and the card's type was set for a theme's own page, so the photo is
 * pulled toward that page's colour: black behind white type, the paper tone
 * behind dark type. It is heavier at the header and footer, where the type is
 * largest, and lighter through the middle so the picture is still the picture.
 */
@Composable
internal fun ShareCustomBackdrop(
    image: ImageBitmap,
    palette: ShareThemePalette,
    modifier: Modifier = Modifier,
) {
    val isDark = palette.isDark
    val tone = if (isDark) Color.Black else palette.gradient.last()
    val scrim =
        remember(tone, isDark) {
            val veil = if (isDark) floatArrayOf(0.55f, 0.36f, 0.44f, 0.72f) else floatArrayOf(0.78f, 0.66f, 0.72f, 0.86f)
            Brush.verticalGradient(
                0.00f to tone.copy(alpha = veil[0]),
                0.18f to tone.copy(alpha = veil[1]),
                0.60f to tone.copy(alpha = veil[2]),
                1.00f to tone.copy(alpha = veil[3]),
            )
        }
    Box(modifier = modifier.fillMaxSize().clipToBounds()) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            // Mipmapped sampling: the 1920px photo is drawn at a third of that in
            // the carousel, where bilinear alone shimmers.
            filterQuality = FilterQuality.Medium,
            modifier = Modifier.fillMaxSize(),
        )
        Box(modifier = Modifier.fillMaxSize().background(scrim))
    }
}

/**
 * The photo page: a theme whose backdrop the user supplies.
 *
 * It declares no card theme, so it is drawn on the default one (dark ink) and
 * exports as a still. The photo itself is not part of the choice — a choice is
 * an identity — it is handed to the page by the sheet, see [photoFrom].
 */
internal object PhotoChoice : ShareChoice {
    override val key: String = "photo"
    override val cardThemeId: ShareThemeId? = null
    override val accent: Color = Color.White

    @Composable
    override fun label(): String = stringResource(R.string.share_photo_label)

    @Composable
    override fun captionSuffix(motionEnabled: Boolean): String = stringResource(R.string.share_photo_caption)
}

/** The photo this choice prints on, or null: only [PhotoChoice] takes one. */
internal fun ShareChoice.photoFrom(photo: ImageBitmap?): ImageBitmap? = if (this === PhotoChoice) photo else null

/**
 * What sits over the photo page in the carousel, and only there.
 *
 * With no photo yet the page is a prompt: the card underneath is the default
 * theme and would otherwise look like a duplicate of it. With one, a small
 * pill at the top — inside the story-safe margin, where no card prints
 * anything — changes or removes it.
 */
@Composable
internal fun SharePhotoSlideChrome(
    hasPhoto: Boolean,
    loading: Boolean,
    enabled: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pillShape = RoundedCornerShape(50)
    val active = enabled && !loading
    val addLabel = stringResource(R.string.share_background_add)
    if (!hasPhoto) {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(enabled = active, role = Role.Button, onClick = onPick),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Image, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                    Text(
                        text = addLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
        return
    }
    Box(modifier = modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.TopEnd) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    Modifier
                        .clip(pillShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), pillShape)
                        .clickable(enabled = active, role = Role.Button, onClick = onPick)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Image, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.share_background_change),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
            val removeLabel = stringResource(R.string.share_background_remove)
            Box(
                modifier =
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                        .clickable(enabled = active, role = Role.Button, onClick = onClear)
                        .semantics { contentDescription = removeLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
    }
}
