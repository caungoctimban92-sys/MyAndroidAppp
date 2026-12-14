package com.vietkey.keyboard.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.vietkey.keyboard.MainActivity
import com.vietkey.keyboard.R

/**
 * Cứ 6 tiếng kiểm tra bản phát hành CHÍNH THỨC mới nhất trên GitHub (bản thử không tính).
 * Có bản mới hơn bản đang cài → hiện thông báo "Có bản cập nhật mới" (mỗi 6 tiếng nhắc 1 lần
 * cho tới khi cập nhật). Chạy bằng JobScheduler của hệ thống: chỉ khi có mạng, rất nhẹ pin.
 */
class UpdateJob : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        Thread({
            runCatching { checkAndNotify(applicationContext) }
            jobFinished(params, false)
        }, "vietkey-update").start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true

    companion object {
        private const val JOB_ID = 6106
        private const val CHANNEL = "updates"
        private const val NOTIFY_ID = 6107
        const val EXTRA_SHOW_UPDATE = "show_update"
        private const val INTERVAL = 6 * 3600_000L

        /** Đăng ký lịch kiểm tra (gọi nhiều lần cũng không sao). */
        fun schedule(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (js.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(INTERVAL, 30 * 60_000L)
                .setPersisted(true) // giữ lịch sau khi khởi động lại máy
                .build()
            runCatching { js.schedule(job) }
        }

        fun checkAndNotify(context: Context) {
            val rel = UpdateChecker.fetchLatest() ?: return
            if (rel.versionCode <= UpdateChecker.currentVersionCode(context)) {
                context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFY_ID)
                return
            }
            val sp = context.getSharedPreferences("update_state", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            if (now - sp.getLong("last_notify", 0L) < INTERVAL - 30 * 60_000L) return
            if (!notify(context, rel)) return
            sp.edit().putLong("last_notify", now).apply()
        }

        private fun notify(context: Context, rel: UpdateChecker.Release): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Cập nhật ứng dụng", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Báo khi có phiên bản Vie-KeyBoard mới" }
            )
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(EXTRA_SHOW_UPDATE, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val firstLine = rel.notes.lineSequence().map { it.trim().removePrefix("-").removePrefix("•").trim() }
                .firstOrNull { it.isNotEmpty() } ?: "Cải thiện & sửa lỗi."
            val n = android.app.Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_refresh)
                .setContentTitle("Có bản cập nhật mới ${rel.versionName}")
                .setContentText(firstLine)
                .setStyle(android.app.Notification.BigTextStyle().bigText(rel.notes.ifBlank { firstLine }.take(600)))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIFY_ID, n)
            return true
        }
    }
}
