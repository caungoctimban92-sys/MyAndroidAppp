package com.vietkey.keyboard.ime

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Phản hồi khi chạm phím: rung (haptic) và âm thanh gõ nhẹ.
 *
 * Rung & phát âm là lệnh gọi IPC sang dịch vụ hệ thống, có thể mất vài ms khi máy bận.
 * Vì vậy chúng chạy trên một HandlerThread riêng → luồng UI không bao giờ bị chặn.
 * Luồng này chỉ thức khi có phím được nhấn, không tốn pin lúc rảnh.
 */
class KeyFeedback(context: Context) {

    private val appContext = context.applicationContext
    private val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    @Volatile var hapticEnabled = true
    @Volatile var soundEnabled = false

    private val canVibrate: Boolean = vibrator?.hasVibrator() == true

    private val tickEffect: VibrationEffect? = vibrator?.let { v ->
        if (v.hasAmplitudeControl()) VibrationEffect.createOneShot(14, 90)
        else VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE)
    }

    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    private fun handler(): Handler {
        handler?.let { return it }
        val t = HandlerThread("vietkey-feedback", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        thread = t
        return Handler(t.looper).also { handler = it }
    }

    fun onKeyDown(key: Key) {
        val haptic = hapticEnabled && canVibrate
        val sound = soundEnabled
        if (!haptic && !sound) return
        val type = key.type
        handler().post {
            if (haptic) tickEffect?.let { runCatching { vibrator?.vibrate(it) } }
            if (sound) playSound(type)
        }
    }

    private fun playSound(type: KeyType) {
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val effect = when (type) {
            KeyType.DELETE -> AudioManager.FX_KEYPRESS_DELETE
            KeyType.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
            KeyType.ENTER -> AudioManager.FX_KEYPRESS_RETURN
            else -> AudioManager.FX_KEYPRESS_STANDARD
        }
        audio.playSoundEffect(effect, SOUND_VOLUME)
    }

    /** Dừng luồng phản hồi (gọi khi Service / Activity bị hủy). */
    fun release() {
        thread?.quitSafely()
        thread = null
        handler = null
    }

    companion object {
        private const val SOUND_VOLUME = 0.25f
    }
}
