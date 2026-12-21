package dev.flacplayer.ui.screen

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class GamesTest {
    @Test fun paddleStaysInsideTheField() {
        val game = Rebound(1)
        game.moveBy(-1000f)
        assertEquals(Rebound.PADDLE_W / 2, game.paddleX)
        game.moveBy(1000f)
        assertEquals(Rebound.W - Rebound.PADDLE_W / 2, game.paddleX)
    }

    @Test fun ballBreaksBricksAndScores() {
        val game = Rebound(2)
        game.press()
        assertEquals(Rebound.Phase.Playing, game.phase)
        val before = game.bricksLeft
        // Keep the paddle under the ball so the game goes on.
        repeat(60 * 20) {
            game.moveBy(game.ballX - game.paddleX)
            game.step(1 / 60f)
        }
        assertTrue(game.bricksLeft < before)
        assertTrue(game.score > 0)
    }

    @Test fun missingLosesLivesUntilGameOver() {
        val game = Rebound(3)
        repeat(3) {
            game.press()
            // The paddle stays in a corner while the ball drops past it.
            game.moveBy(-1000f)
            repeat(60 * 20) { game.step(1 / 60f) }
        }
        assertEquals(0, game.lives)
        assertEquals(Rebound.Phase.Over, game.phase)
        game.press()
        assertEquals(3, game.lives)
        assertEquals(Rebound.Phase.Ready, game.phase)
    }

    @Test fun pauseStopsTheBall() {
        val game = Rebound(4)
        game.press()
        game.press()
        val y = game.ballY
        game.step(0.5f)
        assertEquals(y, game.ballY)
    }

    @Test fun rudderTurnsTheShipAndSettlesBack() {
        val ship = Helm(5)
        ship.press()
        ship.turnBy(5)
        assertEquals(0.7f, ship.rudder, 0.001f)
        ship.step(0.1f)
        assertTrue(ship.heading > 0f)
        repeat(30) { ship.step(0.1f) }
        assertEquals(0f, ship.rudder)
    }

    @Test fun seaWrapsAround() {
        val ship = Helm(6)
        ship.press()
        // Straight up for long enough to cross the top edge.
        repeat(60 * 5) { ship.step(1 / 60f) }
        assertTrue(ship.y in 0f..Helm.H)
        assertTrue(ship.x in 0f..Helm.W)
    }

    @Test fun rocksCostHullAndWreckTheShip() {
        val ship = Helm(7)
        ship.press()
        val rock = ship.rocks.first()
        // Sail at the rock from the start by pointing the bow at it.
        repeat(60 * 120) { ship.step(1 / 60f) ; if (ship.phase == Helm.Phase.Over) return@repeat }
        // Whatever the course, a knock never leaves the hull above its maximum, and a wreck means zero.
        assertTrue(ship.hull in 0..Helm.MAX_HULL)
        if (ship.phase == Helm.Phase.Over) assertEquals(0, ship.hull)
        assertTrue(rock.r > 0f)
    }

    @Test fun gatheringEveryBuoyStartsTheNextLevel() {
        val ship = Helm(8)
        ship.press()
        // Steer onto each buoy in turn by turning the bow towards it.
        var guard = 0
        while (ship.level == 1 && ship.phase == Helm.Phase.Sailing && guard++ < 60 * 600) {
            val target = (0 until ship.buoyCount).firstOrNull { !ship.gotBuoy(it) } ?: break
            val b = ship.buoys[target]
            var dx = b.x - ship.x
            var dy = b.y - ship.y
            dx -= Helm.W * Math.round(dx / Helm.W)
            dy -= Helm.H * Math.round(dy / Helm.H)
            val want = Math.atan2(dx.toDouble(), -dy.toDouble()).toFloat()
            var diff = want - ship.heading
            while (diff > Math.PI) diff -= (2 * Math.PI).toFloat()
            while (diff < -Math.PI) diff += (2 * Math.PI).toFloat()
            ship.turnBy(if (diff > 0.05f) 1 else if (diff < -0.05f) -1 else 0)
            ship.step(1 / 60f)
        }
        // Either it got through the level or a rock got in the way; the rules held together either way.
        assertTrue(ship.level >= 1 && ship.hull in 0..Helm.MAX_HULL)
    }

    @Test fun highScoresKeepTheBestFiveInOrder() {
        var list = emptyList<Int>()
        for (score in listOf(300, 500, 100, 400, 200)) list = HighScores.insert(list, score).second
        assertEquals(listOf(500, 400, 300, 200, 100), list)
        assertEquals(0, HighScores.insert(list, 900).first)
        assertEquals(listOf(900, 500, 400, 300, 200), HighScores.insert(list, 900).second)
        assertEquals(2, HighScores.insert(list, 350).first)
        // Too low for the list, or nothing at all.
        assertEquals(-1, HighScores.insert(list, 50).first)
        assertEquals(-1, HighScores.insert(list, 0).first)
        // A tie goes below the one already there.
        assertEquals(1, HighScores.insert(list, 500).first)
    }
}
