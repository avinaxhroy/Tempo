package me.avinas.tempo.ui.components.share

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import me.avinas.tempo.utils.SHARE_STORY_SECONDS
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The motion scenes, as GPU fragment shaders.
 *
 * Every scene is a single SkSL pass in `assets/motion/<scene>.glsl`, ported from
 * the reference implementation the user pointed at, and drawn with
 * [RuntimeShader]: one `drawRect` per frame on whatever GPU canvas is current —
 * the card's own canvas on screen, or the exporter's RenderNode.
 *
 * The previous renderer evaluated the same pictures per pixel in Kotlin and
 * uploaded a bitmap every frame. That is why the preview stuttered and why the
 * theme chips (seven more full rasterisations per frame) were unusable: the work
 * was O(pixels) on the UI thread. Here the work is one rectangle on the GPU.
 *
 * Only the scenes' *inputs* are declared in Kotlin: each [Program] reads the
 * uniforms its GLSL declares and binds them by name, so the shader files stay the
 * single source of truth for the look. Binding is allocation-free after the first
 * frame — colours are re-sent only when the palette changes, and the clock and
 * size are plain float writes — because this runs sixty times a second next to
 * the rest of the card.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class MotionShaderRenderer(private val assets: AssetManager) {

    /**
     * One slot per scene. `attempted` distinguishes "not loaded yet" from "failed
     * to compile", so a shader this driver rejects is not parsed again on every
     * frame.
     */
    private val programs = arrayOfNulls<Program>(ShareMotion.entries.size)
    private val attempted = BooleanArray(ShareMotion.entries.size)
    private var atlasShader: BitmapShader? = null
    private val paint = Paint().apply { isDither = true; isFilterBitmap = true }

    /**
     * Bars keep a mutable path between frames. Each renderer owns its instance:
     * the preview and the exporter shade on different threads, and a shared
     * singleton path would let one rewind the other's frame mid-draw.
     */
    private val bars = BarsScene()

    /**
     * Paints [motion] over the whole of [canvas] at [seconds] into its clock.
     *
     * Returns false when the scene could not be prepared (a shader that fails to
     * compile on this driver), so the caller can fall back to the palette fill
     * instead of drawing nothing.
     */
    fun draw(
        canvas: Canvas,
        motion: ShareMotion,
        palette: MotionPalette,
        seconds: Float,
        width: Int,
        height: Int,
    ): Boolean {
        if (width <= 0 || height <= 0) return false
        // The bars scene is painted, not shaded: its dashes are five sine reads
        // per candidate per rule, which is cheap in a Path and ruinous per
        // fragment. Same call site, same canvas.
        if (motion == ShareMotion.VERTICAL_BARS) {
            bars.draw(canvas, palette, seconds, width, height)
            return true
        }
        val program = program(motion) ?: return false
        if (program.needsAtlas && !program.atlasBound) {
            // The glyph atlas is built once per renderer: a monospace strip of the
            // ten density marks the ASCII scene picks from.
            program.shader.setInputShader(ATLAS, atlasShader() ?: return false)
            program.atlasBound = true
        }
        program.bind(palette, seconds, width, height)
        paint.shader = program.shader
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        return true
    }

    private fun program(motion: ShareMotion): Program? {
        val index = motion.ordinal
        if (!attempted[index]) {
            attempted[index] = true
            programs[index] =
                runCatching { Program(assets, motion) }
                    .onFailure {
                        // A shader the driver rejects paints nothing, and the
                        // compositor silently falls back to a flat fill. Say why
                        // once, so a device-specific compile failure is visible
                        // instead of looking like a palette bug.
                        Log.e("MotionShaderRenderer", "Could not compile $motion", it)
                    }
                    .getOrNull()
        }
        return programs[index]
    }

    private fun atlasShader(): BitmapShader? {
        atlasShader?.let { return it }
        return BitmapShader(sharedAtlasBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }.also {
            atlasShader = it
        }
    }

    /**
     * Parsed shader source and its declared uniforms, cached once per [ShareMotion]
     * across all renderers so carousel swipes and video exports never re-read
     * assets or re-run the uniform regex.
     */
    private class ShaderSpec(
        val source: String,
        val needsAtlas: Boolean,
        val declaresTime: Boolean,
        val declaresWidth: Boolean,
        val declaresHeight: Boolean,
        val declaresAspect: Boolean,
        val declaresDitherStops: Boolean,
        val declaresOkChord: Boolean,
        val declaresSeed: Boolean,
        val declaresIntro: Boolean,
        val declaresLoop: Boolean,
        val declaresGlyphSize: Boolean,
        val declaresGlyphTotal: Boolean,
        val declaresTweak: Boolean,
        val colorNames: Array<String>,
    )

    /**
     * One compiled shader plus the uniforms its source declares.
     *
     * The uniform list is read out of the GLSL rather than kept in a Kotlin
     * table: adding a scene means adding a file, and a shader that declares a
     * uniform this class has no value for still compiles — it just keeps the
     * driver's zero.
     */
    private class Program(assets: AssetManager, motion: ShareMotion) {
        private val spec: ShaderSpec = loadSpec(assets, motion)
        val shader: RuntimeShader = RuntimeShader(spec.source)
        val needsAtlas: Boolean get() = spec.needsAtlas
        var atlasBound = false

        private var boundPalette: MotionPalette? = null
        private var boundWidth = -1
        private var boundHeight = -1

        init {
            // Everything that does not change between frames is written once,
            // here, instead of being recomputed per frame.
            if (spec.declaresSeed) shader.setFloatUniform(SEED, 0.5f)
            if (spec.declaresIntro) shader.setFloatUniform(INTRO, 1f)
            if (spec.declaresLoop) shader.setFloatUniform(LOOP, MOTION_LOOP_SECONDS.toFloat())
            if (spec.declaresGlyphSize) shader.setFloatUniform(GLYPH_SIZE, GLYPH_PX.toFloat())
            if (spec.declaresGlyphTotal) shader.setFloatUniform(GLYPH_TOTAL, GLYPH_COUNT.toFloat())
            if (spec.declaresTweak) shader.setFloatUniform(TWEAK, knobs(motion))
        }

        /**
         * Writes this frame's inputs.
         *
         * The palette comparison is by identity: the card derives one palette per
         * theme and holds it for as long as the sheet is open, so colour uniforms
         * (and derived OKLab / dithering ramps) are sent when the user picks a
         * theme and never again. Dimensions are likewise sent only on change.
         */
        fun bind(palette: MotionPalette, seconds: Float, width: Int, height: Int) {
            if (palette !== boundPalette) {
                boundPalette = palette
                spec.colorNames.forEach { name ->
                    val color =
                        when (name) {
                            BACKGROUND -> palette.background
                            PRIMARY -> palette.primary
                            SECONDARY -> palette.secondary
                            CREST -> palette.crest
                            HORIZON -> palette.horizon
                            else -> palette.deep
                        }
                    shader.setFloatUniform(name, color.red, color.green, color.blue, 1f)
                }
                if (spec.declaresDitherStops) {
                    val stops = MotionUniformMath.ditheringStops(palette)
                    shader.setFloatUniform(STOP_1, stops[0], stops[1], stops[2], 1f)
                    shader.setFloatUniform(STOP_2, stops[3], stops[4], stops[5], 1f)
                    shader.setFloatUniform(STOP_3, stops[6], stops[7], stops[8], 1f)
                }
                if (spec.declaresOkChord) {
                    val ok = MotionUniformMath.oklabChord(palette.primary)
                    shader.setFloatUniform(OK_0, ok[0], ok[1], ok[2], 0f)
                    shader.setFloatUniform(OK_1, ok[3], ok[4], ok[5], 0f)
                    shader.setFloatUniform(OK_2, ok[6], ok[7], ok[8], 0f)
                    shader.setFloatUniform(OK_3, ok[9], ok[10], ok[11], 0f)
                }
            }
            if (spec.declaresTime) shader.setFloatUniform(TIME, seconds)
            if (width != boundWidth || height != boundHeight) {
                boundWidth = width
                boundHeight = height
                if (spec.declaresWidth) shader.setFloatUniform(WIDTH, width.toFloat())
                if (spec.declaresHeight) shader.setFloatUniform(HEIGHT, height.toFloat())
                if (spec.declaresAspect) {
                    shader.setFloatUniform(ASPECT, width.toFloat() / height.coerceAtLeast(1))
                }
            }
        }
    }

    companion object {
        private const val ATLAS = "uAtlas"
        private const val GLYPH_COUNT = 10

        /** Atlas cell height; the shader derives the 60:100 width from it. */
        private const val GLYPH_PX = 100
        private const val ATLAS_CELL_W = 60f
        private const val ATLAS_CELL_H = 100f
        private const val ATLAS_COLUMNS = 16
        private const val ATLAS_WEIGHT = 300
        private const val DESIGN_WIDTH = 1080f

        private const val TIME = "uTime"
        private const val WIDTH = "uResX"
        private const val HEIGHT = "uResY"
        private const val ASPECT = "uAspect"
        private const val SEED = "uSeed"
        private const val INTRO = "uIntro"
        private const val LOOP = "uLoop"
        private const val GLYPH_SIZE = "uGlyphPx"
        private const val GLYPH_TOTAL = "uGlyphCount"
        private const val TWEAK = "uTweak"

        private const val BACKGROUND = "uBg"
        private const val PRIMARY = "uPrimary"
        private const val SECONDARY = "uSecondary"
        private const val CREST = "uCrest"
        private const val HORIZON = "uHorizon"
        private const val DEEP = "uDeep"

        private const val STOP_1 = "uStop1"
        private const val STOP_2 = "uStop2"
        private const val STOP_3 = "uStop3"
        private const val OK_0 = "uOk0"
        private const val OK_1 = "uOk1"
        private const val OK_2 = "uOk2"
        private const val OK_3 = "uOk3"

        private val PALETTE_UNIFORMS =
            arrayOf(BACKGROUND, PRIMARY, SECONDARY, CREST, HORIZON, DEEP)

        /**
         * The reference's density ramp, in its order: the space first so the
         * darkest cells drop out entirely, the heaviest mark last.
         */
        private const val GLYPHS = " =+xX0S8#@"

        private val UniformRegex =
            Regex("""uniform\s+(float4|float3|float2|float|shader)\s+(\w+)\s*;""")

        private val specCache = arrayOfNulls<ShaderSpec>(ShareMotion.entries.size)
        private val atlasLock = Any()

        @Volatile
        private var cachedAtlasBitmap: Bitmap? = null

        private fun loadSpec(assets: AssetManager, motion: ShareMotion): ShaderSpec {
            val idx = motion.ordinal
            specCache[idx]?.let { return it }
            synchronized(specCache) {
                specCache[idx]?.let { return it }
                val source =
                    assets.open("motion/${motion.name.lowercase()}.glsl")
                        .bufferedReader()
                        .use { it.readText() }
                val declared = HashSet<String>(16)
                var atlas = false
                UniformRegex.findAll(source).forEach { match ->
                    val type = match.groupValues[1]
                    val name = match.groupValues[2]
                    if (type == "shader") {
                        if (name == ATLAS) atlas = true
                        return@forEach
                    }
                    declared += name
                }
                val spec =
                    ShaderSpec(
                        source = source,
                        needsAtlas = atlas,
                        declaresTime = TIME in declared,
                        declaresWidth = WIDTH in declared,
                        declaresHeight = HEIGHT in declared,
                        declaresAspect = ASPECT in declared,
                        declaresDitherStops = STOP_1 in declared && STOP_2 in declared && STOP_3 in declared,
                        declaresOkChord = OK_0 in declared && OK_1 in declared && OK_2 in declared && OK_3 in declared,
                        declaresSeed = SEED in declared,
                        declaresIntro = INTRO in declared,
                        declaresLoop = LOOP in declared,
                        declaresGlyphSize = GLYPH_SIZE in declared,
                        declaresGlyphTotal = GLYPH_TOTAL in declared,
                        declaresTweak = TWEAK in declared,
                        colorNames = PALETTE_UNIFORMS.filter { it in declared }.toTypedArray(),
                    )
                specCache[idx] = spec
                return spec
            }
        }

        /**
         * Immutable glyph atlas shared across all preview cards and video exports:
         * ten marks in a 16-column grid, each in a 60×100 cell, white on transparent.
         */
        private fun sharedAtlasBitmap(): Bitmap {
            cachedAtlasBitmap?.let { if (!it.isRecycled) return it }
            synchronized(atlasLock) {
                cachedAtlasBitmap?.let { if (!it.isRecycled) return it }
                val rows = (GLYPH_COUNT + ATLAS_COLUMNS - 1) / ATLAS_COLUMNS
                val bitmap =
                    Bitmap.createBitmap(
                        ATLAS_COLUMNS * ATLAS_CELL_W.toInt(),
                        rows * ATLAS_CELL_H.toInt(),
                        Bitmap.Config.ALPHA_8,
                    )
                bitmap.density = Bitmap.DENSITY_NONE
                val canvas = Canvas(bitmap)
                val paint =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFFFFFFFF.toInt()
                        typeface = Typeface.create(Typeface.MONOSPACE, ATLAS_WEIGHT, false)
                        textSize = ATLAS_CELL_H * 0.78f
                        textAlign = Paint.Align.CENTER
                    }
                val metrics = paint.fontMetrics
                val baseline = ATLAS_CELL_H * 0.5f - (metrics.ascent + metrics.descent) * 0.5f + 3f
                GLYPHS.forEachIndexed { index, mark ->
                    val column = index % ATLAS_COLUMNS
                    val row = index / ATLAS_COLUMNS
                    canvas.drawText(
                        mark.toString(),
                        column * ATLAS_CELL_W + ATLAS_CELL_W * 0.5f,
                        row * ATLAS_CELL_H + baseline,
                        paint,
                    )
                }
                cachedAtlasBitmap = bitmap
                return bitmap
            }
        }

        /**
         * Scene knobs: `x`/`y` are scene-specific, `z` is the grid the scene
         * quantises onto (columns of glyphs, cells, bars) and `w` the scene's
         * overall opacity.
         *
         * The grid counts are quoted for a 1080-wide card and the scenes divide
         * their own width by them, so a scene keeps the same number of cells in
         * the preview, in a theme chip and in the exported 1080p frame.
         */
        private fun knobs(motion: ShareMotion): FloatArray =
            when (motion) {
                ShareMotion.GRADIENT_WAVES -> floatArrayOf(0f, 0.05f, 0f, 1f)
                ShareMotion.GRADIENT_ASCII -> floatArrayOf(0f, 0f, columns(18f), 1f)
                else -> floatArrayOf(0f, 0f, 0f, 1f)
            }

        private fun columns(cellPx: Float): Float = (DESIGN_WIDTH / cellPx).roundToInt().toFloat()
    }
}

/**
 * Palette-dependent shader ramps hoisted out of the fragment shaders so they
 * run once on palette change instead of 2 million times per frame.
 */
internal object MotionUniformMath {
    private fun rec709Luma(r: Float, g: Float, b: Float): Float =
        0.2126f * r + 0.7152f * g + 0.0722f * b

    private fun mix3(a0: Float, a1: Float, a2: Float, b0: Float, b1: Float, b2: Float, t: Float): FloatArray =
        floatArrayOf(a0 + (b0 - a0) * t, a1 + (b1 - a1) * t, a2 + (b2 - a2) * t)

    private fun liftChroma(c: FloatArray, amount: Float): FloatArray {
        val l = rec709Luma(c[0], c[1], c[2])
        return floatArrayOf(
            (l + (c[0] - l) * amount).coerceIn(0f, 1f),
            (l + (c[1] - l) * amount).coerceIn(0f, 1f),
            (l + (c[2] - l) * amount).coerceIn(0f, 1f),
        )
    }

    /** Returns `[c1.rgb, c2.rgb, c3.rgb]` for `dithering.glsl`. */
    fun ditheringStops(palette: MotionPalette): FloatArray {
        val bgR = palette.background.red
        val bgG = palette.background.green
        val bgB = palette.background.blue
        val pR = palette.primary.red
        val pG = palette.primary.green
        val pB = palette.primary.blue
        val dR = palette.deep.red
        val dG = palette.deep.green
        val dB = palette.deep.blue

        val pageLuma = rec709Luma(bgR, bgG, bgB)
        val ink = liftChroma(mix3(pR, pG, pB, dR, dG, dB, 0.35f), 1.3f)
        val inkScale = minOf(1f, 0.30f / maxOf(rec709Luma(ink[0], ink[1], ink[2]), 1e-3f))
        ink[0] *= inkScale
        ink[1] *= inkScale
        ink[2] *= inkScale

        var c1 =
            if (pageLuma > 0.5f) {
                mix3(bgR, bgG, bgB, ink[0], ink[1], ink[2], 0.30f)
            } else {
                mix3(bgR, bgG, bgB, pR, pG, pB, 0.42f)
            }
        var c2 =
            if (pageLuma > 0.5f) {
                mix3(bgR, bgG, bgB, ink[0], ink[1], ink[2], 0.65f)
            } else {
                mix3(pR, pG, pB, dR, dG, dB, 0.15f)
            }
        var c3 =
            if (pageLuma > 0.5f) {
                ink.copyOf()
            } else {
                mix3(pR, pG, pB, dR, dG, dB, 0.30f)
            }

        val inkBoost = if (pageLuma > 0.5f) 1.0f else 1.34f
        c1 = liftChroma(c1, inkBoost)
        c2 = liftChroma(c2, inkBoost)
        c3 = liftChroma(c3, 1.0f + (inkBoost - 1.0f) * 0.6f)
        if (pageLuma <= 0.5f) {
            val s2 = minOf(1f, 0.45f / maxOf(rec709Luma(c2[0], c2[1], c2[2]), 1e-3f))
            val s3 = minOf(1f, 0.58f / maxOf(rec709Luma(c3[0], c3[1], c3[2]), 1e-3f))
            c2[0] *= s2; c2[1] *= s2; c2[2] *= s2
            c3[0] *= s3; c3[1] *= s3; c3[2] *= s3
        }
        return floatArrayOf(c1[0], c1[1], c1[2], c2[0], c2[1], c2[2], c3[0], c3[1], c3[2])
    }

    private fun srgbChannelToLinear(c: Float): Float {
        val clamped = c.coerceIn(0f, 1f)
        return if (clamped < 0.04045f) {
            clamped / 12.92f
        } else {
            ((clamped + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
        }
    }

    /** Returns `[c0.lab, c1.lab, c2.lab, c3.lab]` for `gradient_ascii.glsl`. */
    fun oklabChord(primary: androidx.compose.ui.graphics.Color): FloatArray {
        val lr = srgbChannelToLinear(primary.red)
        val lg = srgbChannelToLinear(primary.green)
        val lb = srgbChannelToLinear(primary.blue)
        val l = cbrt(maxOf(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb, 0.0)).toFloat()
        val m = cbrt(maxOf(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb, 0.0)).toFloat()
        val s = cbrt(maxOf(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb, 0.0)).toFloat()
        val labA = 1.9779985f * l - 2.4285922f * m + 0.4505937f * s
        val labB = 0.025904037f * l + 0.78277177f * m - 0.80867577f * s
        val len = hypot(labA, labB)
        val dirA = if (len > 0.0001f) labA / len else 1f
        val dirB = if (len > 0.0001f) labB / len else 0f

        val out = FloatArray(12)
        fun writeTone(offset: Int, dh: Float, chroma: Float, lightness: Float) {
            val ax = dirA * chroma
            val ay = dirB * chroma
            val cs = cos(dh)
            val sn = sin(dh)
            out[offset] = lightness
            out[offset + 1] = ax * cs - ay * sn
            out[offset + 2] = ax * sn + ay * cs
        }
        writeTone(0, -0.18f, 0.21f, 0.44f)
        writeTone(3, 0.08f, 0.018f, 0.97f)
        writeTone(6, 0.22f, 0.085f, 0.86f)
        writeTone(9, 0.30f, 0.155f, 0.74f)
        return out
    }
}

/** Whether this device can draw the motion scenes (AGSL needs Android 13). */
object MotionShaders {
    val isSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
}

/** Length of one scene cycle, in seconds; the export writes exactly this much. */
const val MOTION_LOOP_SECONDS = SHARE_STORY_SECONDS

/** The story opens here: every shader's intro is over, so frame 0 is not blank. */
const val MOTION_START_SECONDS = 2.4f
