package dev.flacplayer.ui.wheel

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View

/** Haptic tick and click sound for the wheel. Call [release] when done. */
internal class WheelFeedback(context: Context, private val view: View) {
    private val vibrator = context.getSystemService(Vibrator::class.java)

    private val tick: VibrationEffect? =
        if (Build.VERSION.SDK_INT >= 31 &&
            vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK) == true
        ) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
                .compose()
        } else {
            null
        }

    private val soundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val soundId = soundPool.load(context, R.raw.wheel_tick, 1)

    fun tick(haptics: Boolean, sound: Boolean) {
        if (haptics) {
            if (tick != null) vibrator?.vibrate(tick)
            else view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        if (sound) soundPool.play(soundId, 0.5f, 0.5f, 0, 0, 1f)
    }

    fun press(haptics: Boolean) {
        if (haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun release() = soundPool.release()
}
