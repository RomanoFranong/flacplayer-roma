package dev.flacplayer.ui.screen

import android.graphics.Bitmap
import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Paint
import android.os.Handler
import android.os.HandlerThread
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The pace of film, which suits the grain and asks little of the phone. */
private const val FRAME_MS = 42L
/** Through quiet passages little moves, so half as many frames do. */
private const val CALM_FRAME_MS = 84L

/** Shown before there is a cover, or when a song has none. */
internal val defaultMask by lazy {
    coverMask(
        IntArray(MASK_SIDE * MASK_SIDE) { i ->
            val x = i % MASK_SIDE
            val y = i / MASK_SIDE
            when {
                (x - 28) * (x - 28) + (y - 30) * (y - 30) < 400 -> 0xFF4E7FA8.toInt()
                (x - 66) * (x - 66) + (y - 64) * (y - 64) < 520 -> 0xFFA8624E.toInt()
                x > 58 && y < 30 -> 0xFF4E8A72.toInt()
                else -> 0xFF6E6252.toInt()
            }
        },
        MASK_SIDE,
    )
}

/** The warm grey every ground colour is pulled towards, so any cover still reads as sand. */
private val sand = Color(0xFF9C835C)

/** Dark accents are lifted so they show against the sand. */
private fun lifted(argb: Int): Color {
    val color = Color(argb)
    val light = color.red * 0.3f + color.green * 0.6f + color.blue * 0.1f
    return if (light < 0.4f) lerp(color, Color(0xFFFFE9C4), 0.45f - light) else color
}

private fun groundOf(mask: CoverMask) = lerp(lerp(Color(mask.background), sand, 0.72f), Color.Black, 0.22f)

/** The shader with one cover's colours and patches in it. */
@RequiresApi(33)
internal fun visualShader(mask: CoverMask, visual: Visual): RuntimeShader {
    val shader = RuntimeShader(visual.shader)
    val picture = Bitmap.createBitmap(mask.pixels, MASK_SIDE, MASK_SIDE, Bitmap.Config.ARGB_8888)
    shader.setInputShader(
        "mask",
        BitmapShader(picture, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        },
    )
    // Only the sand is sand coloured; the others start from the cover's own background.
    val ground = if (visual == Visual.Sand) groundOf(mask) else Color(mask.background)
    shader.setColorUniform("ground", ground.toArgb())
    shader.setColorUniform("first", lifted(mask.accents[0]).toArgb())
    shader.setColorUniform("second", lifted(mask.accents[1]).toArgb())
    shader.setColorUniform("third", lifted(mask.accents[2]).toArgb())
    return shader
}

/**
 * A surface drawn from its own thread, so a new frame of sand costs the app's interface nothing. The
 * surface is half the size of the view and stretched by the display hardware: a quarter of the pixels,
 * and grain of a visible size.
 */
@RequiresApi(33)
private class SandView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {
    var beat: () -> Pair<Float, Float> = { 0f to 0f }

    // Set on the main thread.
    private var mask: CoverMask? = null
    private var visual = Visual.Sand
    private var moving = false
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    // Used by the drawing thread only.
    private val paint = Paint()
    private var shader: RuntimeShader? = null
    private var shaderFor: Pair<CoverMask, Visual>? = null
    private var animate = false
    private var last = 0L
    private var phase = 0f
    private var bass = 0f
    private var treble = 0f

    init {
        holder.addCallback(this)
    }

    /** Called whenever the screen recomposes; only a change of cover or of motion does anything. */
    fun show(mask: CoverMask?, visual: Visual, animate: Boolean) {
        if (mask === this.mask && visual == this.visual && animate == moving) return
        this.mask = mask
        this.visual = visual
        moving = animate
        post()
    }

    private fun post() {
        val drawing = handler ?: return
        val cover = mask ?: return
        val run = moving
        val wanted = cover to visual
        drawing.removeCallbacksAndMessages(null)
        drawing.post {
            if (wanted != shaderFor) {
                shaderFor = wanted
                shader = visualShader(wanted.first, wanted.second).also { paint.shader = it }
            }
            animate = run
            last = System.nanoTime()
            frame()
        }
    }

    private fun frame() {
        val started = System.nanoTime()
        val seconds = ((started - last) / 1e9f).coerceIn(0f, 0.1f)
        val aurora = shaderFor?.second == Visual.Aurora
        last = started
        if (animate) {
            val (low, high) = beat()
            // Jumps at once, settles over about a third of a second.
            val decay = 1f - seconds * 3f
            bass = maxOf(low, bass * decay)
            treble = maxOf(high, treble * decay)
            // The aurora moves at its own pace; the others speed up with bass and slow down with treble.
            phase += if (aurora) 0.6f * seconds else 0.6f * (1f + 7f * bass) / (1f + 5f * treble) * seconds
        }
        draw(started, if (aurora) bass else maxOf(bass, treble))
        if (animate) handler?.postDelayed(::frame, if (maxOf(bass, treble) < 0.15f) CALM_FRAME_MS else FRAME_MS)
    }

    private fun draw(now: Long, energy: Float) {
        val sand = shader ?: return
        val surface = holder.surface
        if (!surface.isValid) return
        val canvas = surface.lockHardwareCanvas()
        try {
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            sand.setFloatUniform("size", width, height)
            sand.setFloatUniform("phase", phase)
            sand.setFloatUniform("energy", energy)
            // A new scatter of grain each frame.
            sand.setFloatUniform("jitter", ((now / 1_000_000) % 997).toFloat(), ((now / 7_000_000) % 991).toFloat())
            canvas.drawRect(0f, 0f, width, height, paint)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        thread = HandlerThread("sand").also {
            it.start()
            handler = Handler(it.looper)
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = post()

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // The surface must not be drawn on after this returns.
        handler?.removeCallbacksAndMessages(null)
        handler = null
        thread?.quitSafely()
        thread?.join()
        thread = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) holder.setFixedSize((w + 1) / 2, (h + 1) / 2)
    }
}

/**
 * The device's face as sand shaped by the cover. Bass spikes drive them fast and treble
 * spikes slow them down.
 *
 * [beat] returns (bass, treble) spikes, 0 to 1. Nothing moves, and nothing is redrawn, unless
 * [animate] is true.
 */
@Composable
fun ReactiveFace(
    art: Any?,
    visual: Visual,
    animate: Boolean,
    beat: () -> Pair<Float, Float>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var mask by remember { mutableStateOf<CoverMask?>(null) }
    LaunchedEffect(art) {
        val result = art?.let {
            val request = ImageRequest.Builder(context).data(it).size(MASK_SIDE).allowHardware(false).build()
            SingletonImageLoader.get(context).execute(request) as? SuccessResult
        }
        val bitmap = result?.image?.toBitmap()
        mask = withContext(Dispatchers.Default) {
            if (bitmap == null) {
                defaultMask
            } else {
                val small = Bitmap.createScaledBitmap(bitmap, MASK_SIDE, MASK_SIDE, true)
                val pixels = IntArray(MASK_SIDE * MASK_SIDE)
                small.getPixels(pixels, 0, MASK_SIDE, 0, 0, MASK_SIDE, MASK_SIDE)
                coverMask(pixels, MASK_SIDE)
            }
        }
    }

    val cover = mask
    // Older phones have no programmable shaders: they get the cover's sand colour, standing still.
    if (Build.VERSION.SDK_INT < 33) {
        if (cover != null) Canvas(modifier.fillMaxSize()) { drawRect(groundOf(cover)) }
        return
    }
    AndroidView(
        factory = { SandView(it) },
        modifier = modifier.fillMaxSize(),
        update = {
            it.beat = beat
            it.show(cover, visual, animate)
        },
    )
}
