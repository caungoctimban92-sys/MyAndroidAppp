package com.vietkey.keyboard.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cập nhật trong app: đọc bản phát hành mới nhất trên GitHub Releases,
 * so số phiên bản, tải APK và mở trình cài đặt của Android.
 *
 * Android luôn hiện hộp xác nhận cài đặt của hệ thống — app không thể cài thầm.
 * Lần đầu cần cho phép VietKey "cài ứng dụng không rõ nguồn gốc".
 */
object UpdateChecker {

    private const val LATEST_URL =
        "https://api.github.com/repos/caungoctimban92-sys/MyAndroidAppp/releases/latest"
    private const val PREFERRED_ASSET = "Vie-KeyBoard-release.apk"

    data class Release(
        val versionName: String,
        val versionCode: Long,
        val notes: String,
        val apkUrl: String,
        val sizeBytes: Long,
    )

    fun currentVersionCode(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    fun currentVersionName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"

    /** Kết quả kiểm tra: có bản phát hành / chưa có bản chính thức nào / lỗi mạng. */
    sealed class Check {
        data class Found(val release: Release) : Check()
        object NoRelease : Check()
        object Failed : Check()
    }

    /** Gọi ở luồng nền. */
    fun check(): Check {
        val conn = runCatching {
            (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
            }
        }.getOrNull() ?: return Check.Failed
        val code = runCatching { conn.responseCode }.getOrNull() ?: return Check.Failed
        // GitHub trả 404 khi chưa có bản chính thức nào (chỉ có bản thử) → coi như đang mới nhất
        if (code == 404) return Check.NoRelease
        if (code != 200) return Check.Failed
        return parse(conn)?.let { Check.Found(it) } ?: Check.NoRelease
    }

    /** Gọi ở luồng nền. Trả về null nếu chưa có bản chính thức / không có mạng. */
    fun fetchLatest(): Release? = (check() as? Check.Found)?.release

    private fun parse(conn: HttpURLConnection): Release? = runCatching {
        conn.inputStream.bufferedReader().use { reader ->
            val json = JSONObject(reader.readText())
            val tag = json.optString("tag_name").removePrefix("v")        // vd "1.0.12"
            val code = tag.substringAfterLast('.').toLongOrNull() ?: return@runCatching null
            val assets = json.optJSONArray("assets") ?: return@runCatching null
            var url: String? = null
            var size = 0L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name")
                if (name == PREFERRED_ASSET || (url == null && name.endsWith(".apk"))) {
                    url = a.optString("browser_download_url")
                    size = a.optLong("size")
                }
            }
            Release(tag, code, json.optString("body").trim(), url ?: return@runCatching null, size)
        }
    }.getOrNull()

    /** Tải APK (luồng nền), báo tiến độ qua [progress] (đã tải, tổng). */
    fun download(context: Context, release: Release, progress: (Long, Long) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "Vie-KeyBoard-${release.versionName}.apk")
        var url = URL(release.apkUrl)
        var conn: HttpURLConnection
        // GitHub chuyển hướng sang máy chủ lưu file
        var redirects = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            val code = conn.responseCode
            if (code in 300..399 && redirects < 5) {
                url = URL(url, conn.getHeaderField("Location"))
                conn.disconnect()
                redirects++
                continue
            }
            break
        }
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.sizeBytes
        conn.inputStream.use { input ->
            out.outputStream().use { output ->
                val buf = ByteArray(32 * 1024)
                var done = 0L
                var lastReport = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    done += n
                    if (done - lastReport > 64 * 1024) { progress(done, total); lastReport = done }
                }
                progress(done, total)
            }
        }
        return out
    }

    /** Đã được phép cài ứng dụng không rõ nguồn gốc chưa. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Mở màn hình cấp quyền "cài ứng dụng không rõ nguồn gốc" cho VietKey. */
    fun requestInstallPermission(activity: Activity) {
        activity.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
        )
    }

    /** Mở trình cài đặt của hệ thống cho file APK đã tải. */
    fun install(activity: Activity, apk: File) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(intent)
    }
}
