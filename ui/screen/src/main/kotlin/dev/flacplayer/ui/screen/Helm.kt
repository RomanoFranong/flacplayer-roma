package dev.flacplayer.ui.screen

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Sail a ship around a sea that wraps at its edges, gathering buoys and keeping off the rocks.
 * The wheel is the helm: turning it sets the rudder, which eases back to centre by itself.
 * The centre button casts off and then changes the sail. Plain Kotlin, so the rules can be tested.
 */
internal class Helm(private val seed: Long = System.nanoTime()) {
    enum class Phase { Ready, Sailing, Over }

    class Spot(val x: Float, val y: Float, val r: Float)

    var phase = Phase.Ready
        private set
    var x = W / 2
        private set
    var y = H / 2
        private set
    /** Radians; 0 points up the screen, positive turns to starboard. */
    var heading = 0f
        private set
    /** -1 hard to port, 1 hard to starboard. */
    var rudder = 0f
        private set
    var sail = 1
        private set
    var hull = MAX_HULL
        private set
    var level = 1
        private set
    var score = 0
        private set
    var rocks: List<Spot> = emptyList()
        private set
    var buoys: List<Spot> = emptyList()
        private set
    private var got = BooleanArray(0)
    var collected = 0
        private set
    /** Seconds of protection left after a knock. */
    var safe = 0f
        private set
    var clock = 0f
        private set

    /** The wake, newest last. */
    val wake = ArrayDeque<Offset>()
    private var wakeTimer = 0f

    init {
        world()
    }

    val speed get() = SPEEDS[sail]
    val buoyCount get() = buoys.size

    fun gotBuoy(i: Int) = got[i]

    private fun world() {
        val random = Random(seed + level * 31)
        val rockList = ArrayList<Spot>()
        var tries = 0
        while (rockList.size < min(3 + level, 10) && tries++ < 500) {
            val r = 5f + random.nextFloat() * 4f
            val s = Spot(random.nextFloat() * W, random.nextFloat() * H, r)
            // Clear of the start and of each other.
            if (gap(s.x, s.y, W / 2, H / 2) > r + 26f && rockList.none { gap(it.x, it.y, s.x, s.y) < it.r + r + 14f }) rockList += s
        }
        rocks = rockList
        val buoyList = ArrayList<Spot>()
        tries = 0
        while (buoyList.size < 5 + level && tries++ < 800) {
            val s = Spot(random.nextFloat() * W, random.nextFloat() * H, 3f)
            if (rockList.none { gap(it.x, it.y, s.x, s.y) < it.r + 8f } && buoyList.none { gap(it.x, it.y, s.x, s.y) < 14f }) buoyList += s
        }
        buoys = buoyList
        got = BooleanArray(buoys.size)
        collected = 0
    }

    private fun min(a: Int, b: Int) = if (a < b) a else b

    /** Detents of the wheel; clockwise is to starboard. */
    fun turnBy(detents: Int) {
        if (phase == Phase.Over) return
        rudder = (rudder + detents * RUDDER_STEP).coerceIn(-1f, 1f)
    }

    fun press() {
        when (phase) {
            Phase.Ready -> phase = Phase.Sailing
            Phase.Sailing -> sail = (sail + 1) % SPEEDS.size
            Phase.Over -> {
                level = 1
                score = 0
                hull = MAX_HULL
                world()
                reset()
                phase = Phase.Ready
            }
        }
    }

    private fun reset() {
        x = W / 2
        y = H / 2
        heading = 0f
        rudder = 0f
        safe = 0f
        wake.clear()
    }

    fun step(dt: Float) {
        if (phase != Phase.Sailing) return
        clock += dt
        // The helm settles back towards centre.
        val back = RETURN * dt
        rudder = if (abs(rudder) <= back) 0f else rudder - back * (if (rudder > 0) 1 else -1)
        heading += rudder * TURN * dt * (0.5f + 0.5f * speed / SPEEDS[1])
        x = wrap(x + sin(heading) * speed * dt, W)
        y = wrap(y - cos(heading) * speed * dt, H)
        safe = (safe - dt).coerceAtLeast(0f)
        wakeTimer -= dt
        if (wakeTimer <= 0f) {
            wakeTimer = 0.12f
            wake.addLast(Offset(x, y))
            if (wake.size > 22) wake.removeFirst()
        }

        for (i in buoys.indices) {
            if (got[i] || gap(x, y, buoys[i].x, buoys[i].y) > buoys[i].r + 3.5f) continue
            got[i] = true
            collected++
            score += 100
        }
        if (collected == buoys.size) {
            level++
            score += 50
            hull = (hull + 1).coerceAtMost(MAX_HULL)
            world()
            return
        }
        if (safe > 0f) return
        for (rock in rocks) {
            val d = gap(x, y, rock.x, rock.y)
            if (d >= rock.r + 2.5f) continue
            hull--
            safe = 1.6f
            // Thrown back off the rock, bow pointing away.
            var dx = x - rock.x
            var dy = y - rock.y
            dx -= W * Math.round(dx / W)
            dy -= H * Math.round(dy / H)
            heading = Math.atan2(dx.toDouble(), -dy.toDouble()).toFloat()
            x = wrap(rock.x + dx / (d.coerceAtLeast(0.01f)) * (rock.r + 3f), W)
            y = wrap(rock.y + dy / (d.coerceAtLeast(0.01f)) * (rock.r + 3f), H)
            rudder = 0f
            if (hull <= 0) phase = Phase.Over
            break
        }
    }

    companion object {
        const val W = 160f
        const val H = 120f
        const val MAX_HULL = 3
        val SPEEDS = floatArrayOf(16f, 28f, 42f)
        val SAIL_NAMES = listOf("Slow", "Half", "Full")
        const val RUDDER_STEP = 0.14f
        const val RETURN = 0.45f
        const val TURN = 1.9f

        fun wrap(v: Float, size: Float) = ((v % size) + size) % size

        /** Distance on a sea that wraps round. */
        fun gap(x1: Float, y1: Float, x2: Float, y2: Float): Float {
            var dx = abs(x1 - x2)
            var dy = abs(y1 - y2)
            if (dx > W / 2) dx = W - dx
            if (dy > H / 2) dy = H - dy
            return hypot(dx, dy)
        }
    }
}

@Composable
internal fun HelmScreen(input: GameInput, theme: PlayerTheme, active: Boolean) {
    val game = remember { Helm() }
    var tick by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var seenTurn by remember { mutableIntStateOf(input.turn) }
    var seenPresses by remember { mutableIntStateOf(input.presses) }
    val measurer = rememberTextMeasurer()
    val context = androidx.compose.ui.platform.LocalContext.current
    var top by remember { mutableStateOf(HighScores.list(context, "helm")) }
    var rank by remember { mutableIntStateOf(-1) }
    var submitted by remember { mutableStateOf(false) }

    /** Enters the score once per game, when it ends or when the player leaves. */
    fun commit() {
        if (submitted || game.score <= 0) return
        submitted = true
        rank = HighScores.submit(context, "helm", game.score)
        top = HighScores.list(context, "helm")
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { commit() } }

    fun refresh() {
        if (game.phase == Helm.Phase.Over) commit()
        else if (submitted && game.score == 0) {
            // A new game has begun.
            submitted = false
            rank = -1
        }
        running = game.phase == Helm.Phase.Sailing
        tick++
    }

    LaunchedEffect(input.turn) {
        game.turnBy(input.turn - seenTurn)
        seenTurn = input.turn
        refresh()
    }
    LaunchedEffect(input.presses) {
        repeat(input.presses - seenPresses) { game.press() }
        seenPresses = input.presses
        refresh()
    }
    LaunchedEffect(active, running) {
        if (!active || !running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            game.step(((now - last) / 1e9f).coerceAtMost(0.05f))
            last = now
            refresh()
            if (game.phase != Helm.Phase.Sailing) break
        }
    }

    val ink = theme.lcdText
    val paper = theme.lcdBackground
    val faint = theme.lcdDim
    val sea = if (theme.monochrome) paper else lerp(paper, Color(0xFF3A78B8), 0.22f)
    val land = if (theme.monochrome) lerp(paper, ink, 0.6f) else Color(0xFF8A7A4E)
    val label = TextStyle(ink, 9.sp, fontFamily = theme.menuFont)
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = "Helm, a sailing game. The wheel steers the ship; the centre button casts off and changes the sail." }
            .pointerInput(Unit) { detectTapGestures { game.press(); refresh() } },
    ) {
        @Suppress("UNUSED_EXPRESSION") tick
        val s = fit(Helm.W, Helm.H)
        val o = fieldOffset(size, Helm.W, Helm.H, s)
        fun at(x: Float, y: Float) = Offset(o.x + x * s, o.y + y * s)

        drawRect(sea, at(0f, 0f), Size(Helm.W * s, Helm.H * s))
        // Swell: short dashes that drift with the clock.
        for (i in 0 until 38) {
            val gx = (i * 37 % 160).toFloat()
            val gy = (i * 53 % 120).toFloat()
            val bob = sin(game.clock * 1.4f + i) * 0.6f
            drawRect(faint.copy(alpha = 0.35f), at(gx, gy + bob), Size(4f * s, 0.7f * s))
        }
        for (rock in game.rocks) {
            drawCircle(faint.copy(alpha = 0.5f), (rock.r + 1.6f) * s, at(rock.x, rock.y))
            drawCircle(land, rock.r * s, at(rock.x, rock.y))
            drawCircle(ink.copy(alpha = 0.25f), rock.r * 0.45f * s, at(rock.x - rock.r * 0.15f, rock.y - rock.r * 0.15f))
        }
        for (i in 0 until game.buoyCount) {
            if (game.gotBuoy(i)) continue
            val b = game.buoys[i]
            val bob = sin(game.clock * 2f + i * 1.7f) * 0.5f
            drawCircle(ink, 3f * s, at(b.x, b.y + bob), style = Stroke(1.1f * s))
            drawCircle(if (theme.monochrome) ink else Color(0xFFE05A3C), 1.5f * s, at(b.x, b.y + bob))
        }
        game.wake.forEachIndexed { i, p ->
            drawCircle(paper.copy(alpha = 0.15f + 0.5f * i / game.wake.size.coerceAtLeast(1)), 0.8f * s, at(p.x, p.y))
        }
        // The ship blinks while it is protected after a knock.
        if (game.safe <= 0f || (game.clock * 8).toInt() % 2 == 0) {
            val centre = at(game.x, game.y)
            val k = 1.35f * s
            rotate(game.heading * 180f / PI.toFloat(), centre) {
                val hull = Path().apply {
                    moveTo(centre.x, centre.y - 5f * k)
                    lineTo(centre.x + 2.6f * k, centre.y - 1f * k)
                    lineTo(centre.x + 2f * k, centre.y + 4f * k)
                    lineTo(centre.x - 2f * k, centre.y + 4f * k)
                    lineTo(centre.x - 2.6f * k, centre.y - 1f * k)
                    close()
                }
                drawPath(hull, ink)
                drawPath(Path().apply {
                    moveTo(centre.x, centre.y - 3f * k)
                    lineTo(centre.x + 2f * k, centre.y + 1f * k)
                    lineTo(centre.x - 2f * k, centre.y + 1f * k)
                    close()
                }, paper)
            }
        }

        drawText(measurer, "BUOYS ${game.collected}/${game.buoyCount}", at(2f, 1f), label)
        val level = measurer.measure("LEVEL ${game.level}", label)
        drawText(level, topLeft = Offset(o.x + (Helm.W * s - level.size.width) / 2, o.y + 1f * s))
        repeat(game.hull) { drawRect(ink, at(Helm.W - 6f - it * 6f, 2.5f), Size(4f * s, 4f * s)) }

        // The helm itself: a wheel that turns as the rudder does.
        val wheel = at(11f, 108f)
        rotate(game.rudder * 110f, wheel) {
            drawCircle(ink, 7f * s, wheel, style = Stroke(1.3f * s))
            for (k in 0 until 4) {
                val a = k * PI.toFloat() / 4
                drawLine(ink, Offset(wheel.x - cos(a) * 9f * s, wheel.y - sin(a) * 9f * s), Offset(wheel.x + cos(a) * 9f * s, wheel.y + sin(a) * 9f * s), 1.2f * s)
            }
            drawCircle(ink, 1.6f * s, wheel)
        }
        val sail = measurer.measure("SAIL ${Helm.SAIL_NAMES[game.sail].uppercase()}", label)
        drawText(sail, topLeft = Offset(o.x + (Helm.W - 3f) * s - sail.size.width, o.y + 112f * s))

        val note = when (game.phase) {
            Helm.Phase.Ready -> "Wheel steers · centre: cast off" + (top.firstOrNull()?.let { "\nBest  $it" } ?: "")
            Helm.Phase.Over -> "Wrecked · centre: again\n" + HighScores.summary(rank, top)
            Helm.Phase.Sailing -> null
        }
        if (note != null) {
            val text = measurer.measure(note, label.copy(fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
            val x = o.x + (Helm.W * s - text.size.width) / 2
            val y = o.y + 76 * s
            drawRect(paper.copy(alpha = 0.88f), Offset(x - 4, y - 2), Size(text.size.width + 8f, text.size.height + 4f))
            drawText(text, topLeft = Offset(x, y))
        }
    }
}
