package dev.flacplayer.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * A brick-breaking game on a 160 x 120 field. The wheel slides the paddle, the centre button launches
 * and pauses. Plain Kotlin, so the rules can be tested without a screen.
 */
internal class Rebound(seed: Long = System.nanoTime()) {
    enum class Phase { Ready, Playing, Paused, Over }

    private val random = Random(seed)

    var phase = Phase.Ready
        private set
    var score = 0
        private set
    var lives = 3
        private set
    var level = 1
        private set
    var paddleX = W / 2
        private set
    var ballX = W / 2
        private set
    var ballY = PADDLE_Y - PADDLE_H / 2 - BALL_R
        private set
    var vx = 0f
        private set
    var vy = 0f
        private set

    /** Hits each brick still needs; 0 means gone. */
    val bricks = IntArray(COLS * ROWS)

    init {
        fill()
    }

    val bricksLeft get() = bricks.count { it > 0 }
    val speed get() = min(62f + level * 7f, 125f)

    fun brickLeft(i: Int) = (W - (COLS * (BRICK_W + GAP) - GAP)) / 2 + (i % COLS) * (BRICK_W + GAP)
    fun brickTop(i: Int) = TOP + (i / COLS) * (BRICK_H + GAP)

    private fun fill() {
        for (i in bricks.indices) {
            val r = i / COLS
            val c = i % COLS
            val present = when (level % 3) {
                1 -> true
                2 -> (r + c) % 2 == 0 || r == 0
                else -> c >= r && c < COLS - r
            }
            // The upper rows get tougher as the levels go by.
            bricks[i] = if (!present) 0 else if (r < (level - 1) / 2) 2 else 1
        }
    }

    fun moveBy(units: Float) {
        if (phase == Phase.Paused || phase == Phase.Over) return
        paddleX = (paddleX + units).coerceIn(PADDLE_W / 2, W - PADDLE_W / 2)
        if (phase == Phase.Ready) ballX = paddleX
    }

    /** The centre button: launch, pause, resume or start again. */
    fun press() {
        when (phase) {
            Phase.Ready -> {
                val angle = (random.nextFloat() - 0.5f) * 0.7f
                vx = speed * sin(angle)
                vy = -speed * cos(angle)
                phase = Phase.Playing
            }
            Phase.Playing -> phase = Phase.Paused
            Phase.Paused -> phase = Phase.Playing
            Phase.Over -> {
                score = 0
                lives = 3
                level = 1
                paddleX = W / 2
                fill()
                serve()
            }
        }
    }

    private fun serve() {
        phase = Phase.Ready
        ballX = paddleX
        ballY = PADDLE_Y - PADDLE_H / 2 - BALL_R
        vx = 0f
        vy = 0f
    }

    fun step(dt: Float) {
        if (phase != Phase.Playing) return
        // Small moves, so the ball cannot pass through a brick or the paddle.
        val steps = max(1, ceil(speed * dt / 1f).toInt())
        val h = dt / steps
        repeat(steps) {
            if (phase == Phase.Playing) advance(h)
        }
    }

    private fun advance(h: Float) {
        ballX += vx * h
        ballY += vy * h
        if (ballX < BALL_R) { ballX = BALL_R; vx = abs(vx) }
        if (ballX > W - BALL_R) { ballX = W - BALL_R; vx = -abs(vx) }
        if (ballY < CEILING + BALL_R) { ballY = CEILING + BALL_R; vy = abs(vy) }

        if (vy > 0 && ballY + BALL_R >= PADDLE_Y - PADDLE_H / 2 && ballY - BALL_R <= PADDLE_Y + PADDLE_H / 2 &&
            abs(ballX - paddleX) <= PADDLE_W / 2 + BALL_R
        ) {
            // Off the middle goes straight up; off the ends, slanting.
            val hit = ((ballX - paddleX) / (PADDLE_W / 2)).coerceIn(-1f, 1f)
            val angle = hit * 1.05f
            vx = speed * sin(angle)
            vy = -speed * cos(angle)
            ballY = PADDLE_Y - PADDLE_H / 2 - BALL_R
        }

        for (i in bricks.indices) {
            if (bricks[i] == 0) continue
            val left = brickLeft(i)
            val top = brickTop(i)
            val nearX = ballX.coerceIn(left, left + BRICK_W)
            val nearY = ballY.coerceIn(top, top + BRICK_H)
            val dx = ballX - nearX
            val dy = ballY - nearY
            if (dx * dx + dy * dy >= BALL_R * BALL_R) continue
            if (abs(dx) > abs(dy)) vx = if (dx > 0) abs(vx) else -abs(vx) else vy = if (dy > 0 || (dx == 0f && dy == 0f)) abs(vy) else -abs(vy)
            bricks[i]--
            score += 10 * level
            if (bricksLeft == 0) nextLevel()
            break
        }

        if (ballY > H + BALL_R) {
            lives--
            if (lives == 0) phase = Phase.Over else serve()
        }
    }

    private fun nextLevel() {
        level++
        score += 100
        fill()
        serve()
    }

    companion object {
        const val W = 160f
        const val H = 120f
        const val COLS = 10
        const val ROWS = 6
        const val BRICK_W = 14f
        const val BRICK_H = 5f
        const val GAP = 1f
        const val TOP = 16f
        const val CEILING = 10f
        const val PADDLE_W = 26f
        const val PADDLE_H = 3f
        const val PADDLE_Y = 111f
        const val BALL_R = 2.2f

        /** Field units the paddle moves for each detent of the wheel. */
        const val DETENT = 6f
    }
}

/** Fits a w x h field in the canvas, centred, and returns the scale. */
internal fun DrawScope.fit(w: Float, h: Float): Float {
    val scale = min(size.width / w, size.height / h)
    return scale
}

internal fun fieldOffset(canvas: Size, w: Float, h: Float, scale: Float) =
    Offset((canvas.width - w * scale) / 2, (canvas.height - h * scale) / 2)

@Composable
internal fun ReboundScreen(input: GameInput, theme: PlayerTheme, active: Boolean) {
    val game = remember { Rebound() }
    var tick by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var seenTurn by remember { mutableIntStateOf(input.turn) }
    var seenPresses by remember { mutableIntStateOf(input.presses) }
    val measurer = rememberTextMeasurer()
    val context = androidx.compose.ui.platform.LocalContext.current
    var top by remember { mutableStateOf(HighScores.list(context, "rebound")) }
    var rank by remember { mutableIntStateOf(-1) }
    var submitted by remember { mutableStateOf(false) }

    /** Enters the score once per game, when it ends or when the player leaves. */
    fun commit() {
        if (submitted || game.score <= 0) return
        submitted = true
        rank = HighScores.submit(context, "rebound", game.score)
        top = HighScores.list(context, "rebound")
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { commit() } }

    fun refresh() {
        if (game.phase == Rebound.Phase.Over) commit()
        else if (submitted && game.score == 0) {
            // A new game has begun.
            submitted = false
            rank = -1
        }
        running = game.phase == Rebound.Phase.Playing
        tick++
    }

    LaunchedEffect(input.turn) {
        game.moveBy((input.turn - seenTurn) * Rebound.DETENT)
        seenTurn = input.turn
        refresh()
    }
    LaunchedEffect(input.presses) {
        repeat(input.presses - seenPresses) { game.press() }
        seenPresses = input.presses
        refresh()
    }
    // Frames are only asked for while the ball is in flight and the screen is in front.
    LaunchedEffect(active, running) {
        if (!active || !running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            game.step(((now - last) / 1e9f).coerceAtMost(0.05f))
            last = now
            refresh()
            if (game.phase != Rebound.Phase.Playing) break
        }
    }

    val ink = theme.lcdText
    val paper = theme.lcdBackground
    val faint = theme.lcdDim
    val rows = remember(theme) {
        if (theme.monochrome) List(Rebound.ROWS) { lerp(paper, ink, 0.35f + 0.1f * it) }
        else listOf(0xFFD9534F, 0xFFE8913A, 0xFFE6C84A, 0xFF5CB85C, 0xFF4A9BD9, 0xFF8E6BD0).map { Color(it) }
    }
    val label = TextStyle(ink, 9.sp, fontFamily = theme.menuFont)
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = "Rebound, a brick game. The wheel moves the paddle; the centre button launches and pauses." }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, dx ->
                    change.consume()
                    game.moveBy(dx / min(size.width / Rebound.W, size.height / Rebound.H))
                    tick++
                }
            }
            .pointerInput(Unit) { detectTapGestures { game.press(); refresh() } },
    ) {
        @Suppress("UNUSED_EXPRESSION") tick
        val s = fit(Rebound.W, Rebound.H)
        val o = fieldOffset(size, Rebound.W, Rebound.H, s)
        fun rect(x: Float, y: Float, w: Float, h: Float, c: Color) =
            drawRect(c, Offset(o.x + x * s, o.y + y * s), Size(w * s, h * s))

        rect(0f, Rebound.CEILING - 1f, Rebound.W, 0.8f, faint)
        for (i in game.bricks.indices) {
            val hits = game.bricks[i]
            if (hits == 0) continue
            val c = rows[(i / Rebound.COLS) % rows.size]
            rect(game.brickLeft(i), game.brickTop(i), Rebound.BRICK_W, Rebound.BRICK_H, c)
            // Toughened bricks are outlined.
            if (hits > 1) {
                rect(game.brickLeft(i), game.brickTop(i), Rebound.BRICK_W, 0.9f, ink)
                rect(game.brickLeft(i), game.brickTop(i) + Rebound.BRICK_H - 0.9f, Rebound.BRICK_W, 0.9f, ink)
            }
        }
        rect(game.paddleX - Rebound.PADDLE_W / 2, Rebound.PADDLE_Y - Rebound.PADDLE_H / 2, Rebound.PADDLE_W, Rebound.PADDLE_H, ink)
        drawCircle(ink, Rebound.BALL_R * s, Offset(o.x + game.ballX * s, o.y + game.ballY * s))

        drawText(measurer, "SCORE ${game.score}", Offset(o.x + 2 * s, o.y), label)
        val level = measurer.measure("LEVEL ${game.level}", label)
        drawText(level, topLeft = Offset(o.x + (Rebound.W * s - level.size.width) / 2, o.y))
        repeat(game.lives) { rect(Rebound.W - 6f - it * 6f, 2.5f, 4f, 4f, ink) }

        val note = when (game.phase) {
            Rebound.Phase.Ready -> "Centre: launch" + (top.firstOrNull()?.let { "\nBest  $it" } ?: "")
            Rebound.Phase.Paused -> "Paused · centre: resume"
            Rebound.Phase.Over -> "Game over · centre: again\n" + HighScores.summary(rank, top)
            Rebound.Phase.Playing -> null
        }
        if (note != null) {
            val text = measurer.measure(note, label.copy(fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
            val x = o.x + (Rebound.W * s - text.size.width) / 2
            val y = o.y + 78 * s
            drawRect(paper.copy(alpha = 0.85f), Offset(x - 4, y - 2), Size(text.size.width + 8f, text.size.height + 4f))
            drawText(text, topLeft = Offset(x, y))
        }
    }
}
