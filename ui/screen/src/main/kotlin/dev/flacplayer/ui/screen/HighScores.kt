package dev.flacplayer.ui.screen

import android.content.Context

/** The five best scores of each game, kept in the app's own preferences. */
internal object HighScores {
    private const val FILE = "highscores"
    private const val MAX = 5

    fun list(context: Context, game: String): List<Int> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(game, "").orEmpty()
            .split(',').mapNotNull { it.toIntOrNull() }

    /** Where [score] would rank in [all] (0 for a new best, -1 for none) and the list with it in. */
    fun insert(all: List<Int>, score: Int): Pair<Int, List<Int>> {
        if (score <= 0) return -1 to all
        val rank = all.count { it >= score }
        if (rank >= MAX) return -1 to all
        return rank to (all.take(rank) + score + all.drop(rank)).take(MAX)
    }

    /** Keeps [score] if it makes the list; returns its rank as [insert] does. */
    fun submit(context: Context, game: String, score: Int): Int {
        val (rank, next) = insert(list(context, game), score)
        if (rank >= 0) {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString(game, next.joinToString(",")).apply()
        }
        return rank
    }

    /** What to say under "Game over". */
    fun summary(rank: Int, top: List<Int>): String = buildString {
        when {
            rank == 0 -> append("New best score!\n")
            rank > 0 -> append("High score #${rank + 1}\n")
        }
        if (top.isNotEmpty()) append("Top  ").append(top.joinToString(" · "))
    }
}
