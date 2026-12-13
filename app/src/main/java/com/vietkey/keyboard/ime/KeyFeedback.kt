package com.vietkey.keyboard.ime

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.vietkey.keyboard.R

/**
 * Phản hồi khi chạm phím: rung và tiếng gõ phím.
 *
 *  - Rung: 3 mức (Nhẹ/Vừa/Mạnh), đủ dài để mô-tơ tuyến tính (Oppo, Realme, Xiaomi…) cảm nhận được.
 *    Dùng kiểu rung "âm thanh hệ thống" nên không bị chặn khi người dùng tắt "rung khi chạm" của máy.
 *  - Âm thanh: tiếng gõ phím riêng của app (phím chữ / Xóa / Space), không phụ thuộc âm hệ thống.
 *    Tôn trọng chế độ im lặng / rung của máy (giống iOS).
 *
 * Mọi lệnh rung & phát âm chạy trên HandlerThread riêng → luồng giao diện không bị chặn.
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
    @Volatile var soundEnabled = true
    /** 0 = Nhẹ, 1 = Vừa, 2 = Mạnh. */
    @Volatile var hapticStrength = 1
        set(value) { field = value.coerceIn(0, 2); effectCache = null }
    /** Âm lượng tiếng gõ 0..1. */
    @Volatile var soundVolume = 0.6f
    /** Vẫn phát tiếng gõ khi máy để rung / im lặng. */
    @Volatile var soundWhenSilent = false

    private val canVibrate: Boolean = vibrator?.hasVibrator() == true
    private val hasAmplitude: Boolean = vibrator?.hasAmplitudeControl() == true

    @Volatile private var effectCache: VibrationEffect? = null

    /**
     * Kiểu iPhone: một cái "tách" rất ngắn, gọn, giống nhau cho mọi phím.
     * Máy có mô-tơ tốt (hỗ trợ hiệu ứng có sẵn) → dùng TICK / CLICK / HEAVY_CLICK của hệ thống,
     * cảm giác gần Taptic Engine nhất; máy khác → xung ngắn tự tạo.
     */
    private fun effect(): VibrationEffect {
        effectCache?.let { return it }
        val predefined = when (hapticStrength) {
            0 -> VibrationEffect.EFFECT_TICK
            2 -> VibrationEffect.EFFECT_HEAVY_CLICK
            else -> VibrationEffect.EFFECT_CLICK
        }
        val supported = Build.VERSION.SDK_INT >= 30 && vibrator?.areAllEffectsSupported(predefined) ==
            Vibrator.VIBRATION_EFFECT_SUPPORT_YES
        val e = if (supported) VibrationEffect.createPredefined(predefined) else {
            // (thời lượng ms, cường độ 1–255): ngắn & sắc như iPhone, đủ để mô-tơ thường cảm nhận được
            val (ms, amp) = when (hapticStrength) {
                0 -> 10L to 110
                2 -> 22L to 255
                else -> 15L to 190
            }
            if (hasAmplitude) VibrationEffect.createOneShot(ms, amp)
            else VibrationEffect.createOneShot(ms + 4, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        effectCache = e
        return e
    }

    /*
     * Rung & tiếng gõ đi theo kênh MEDIA:
     *  - Rung kiểu "chạm" (USAGE_TOUCH / SONIFICATION) bị hệ thống chặn khi người dùng tắt
     *    "Rung khi chạm" (mặc định tắt trên nhiều máy Oppo/Realme/Xiaomi, Android 13+).
     *  - Tiếng ở luồng SYSTEM bị tắt khi máy để rung và thường có âm lượng rất nhỏ.
     */
    private val vibAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val soundAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val vibAttrs33: Any? = if (Build.VERSION.SDK_INT >= 33)
        android.os.VibrationAttributes.Builder().setUsage(android.os.VibrationAttributes.USAGE_MEDIA).build()
    else null

    // ---------------------------------------------------------------- âm thanh
    private var soundPool: SoundPool? = null
    private var sClick = 0
    private var sDelete = 0
    private var sSpace = 0
    private val loaded = HashSet<Int>()

    private fun ensureSounds() {
        if (soundPool != null) return
        val pool = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(soundAttrs)
            .build()
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) synchronized(loaded) { loaded += id } }
        sClick = pool.load(appContext, R.raw.key_click, 1)
        sDelete = pool.load(appContext, R.raw.key_delete, 1)
        sSpace = pool.load(appContext, R.raw.key_space, 1)
        soundPool = pool
    }

    // ---------------------------------------------------------------- luồng phản hồi
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    private fun handler(): Handler {
        handler?.let { return it }
        val t = HandlerThread("vietkey-feedback", Process.THREAD_PRIORITY_DISPLAY).also { it.start() }
        thread = t
        return Handler(t.looper).also { h ->
            handler = h
            h.post { ensureSounds() }   // nạp sẵn tiếng gõ
        }
    }

    /** Gọi trước để lần chạm đầu tiên không bị trễ (nạp tiếng gõ). */
    fun warmUp() { handler() }

    fun onKeyDown(key: Key) {
        val haptic = hapticEnabled && canVibrate
        val sound = soundEnabled
        if (!haptic && !sound) return
        val type = key.type
        handler().post {
            if (haptic) vibrateNow()
            if (sound) playNow(type)
        }
    }

    /** Phát thử (dùng trong màn cài đặt khi bật công tắc / đổi mức). */
    fun preview(haptic: Boolean, sound: Boolean) {
        handler().post {
            if (haptic && canVibrate) vibrateNow()
            if (sound) {
                ensureSounds()
                // tiếng vừa nạp có thể chưa sẵn sàng → thử lại sau chút
                handler?.postDelayed({ playNow(KeyType.CHAR) }, 120)
            }
        }
    }

    private fun vibrateNow() {
        val v = vibrator ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 33 && vibAttrs33 != null) {
                v.vibrate(effect(), vibAttrs33 as android.os.VibrationAttributes)
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect(), vibAttrs)
            }
        }.onFailure {
            // máy lạ không nhận thuộc tính → rung kiểu đơn giản nhất
            @Suppress("DEPRECATION")
            runCatching { v.vibrate(effect()) }
        }
    }

    private fun playNow(type: KeyType) {
        // máy để im lặng / rung: chỉ phát nếu người dùng cho phép
        if (!soundWhenSilent && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        ensureSounds()
        val pool = soundPool ?: return
        val id = when (type) {
            KeyType.DELETE -> sDelete
            KeyType.SPACE, KeyType.ENTER -> sSpace
            else -> sClick
        }
        val ready = synchronized(loaded) { id in loaded }
        if (!ready) return
        val vol = soundVolume.coerceIn(0f, 1f)
        pool.play(id, vol, vol, 1, 0, 1f)
    }

    /** Dừng luồng phản hồi & giải phóng âm thanh (gọi khi Service / Activity bị hủy). */
    fun release() {
        val pool = soundPool
        handler?.post { pool?.release() }
        thread?.quitSafely()
        thread = null
        handler = null
        soundPool = null
    }
}
