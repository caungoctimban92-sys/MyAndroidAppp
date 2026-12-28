package com.vietkey.keyboard

import android.app.Dialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.vietkey.keyboard.ime.Key
import com.vietkey.keyboard.ime.KeyCodes
import com.vietkey.keyboard.ime.KeyFeedback
import com.vietkey.keyboard.ime.KeyType
import com.vietkey.keyboard.ime.KeyboardLayouts
import com.vietkey.keyboard.ime.KeyboardMode
import com.vietkey.keyboard.ime.KeyboardRootView
import com.vietkey.keyboard.ime.KeyboardView
import com.vietkey.keyboard.ime.ShiftState
import com.vietkey.keyboard.ime.VietKeyIME
import com.vietkey.keyboard.prefs.KeyboardPrefs
import android.view.MotionEvent
import com.vietkey.keyboard.ime.Dictionary
import com.vietkey.keyboard.ime.UserDict
import com.vietkey.keyboard.prefs.TextShortcuts
import com.vietkey.keyboard.prefs.KeyboardSettings
import com.vietkey.keyboard.prefs.LayoutMode
import com.vietkey.keyboard.theme.ThemePresets
import com.vietkey.keyboard.ui.GlassDrawable
import com.vietkey.keyboard.ui.GlassSlider
import com.vietkey.keyboard.ui.GlassStyle
import com.vietkey.keyboard.ui.GlassSwitch
import com.vietkey.keyboard.ui.LiquidBackgroundDrawable
import com.vietkey.keyboard.ui.ImageBackgroundDrawable
import com.vietkey.keyboard.ui.ThemePreviewView
import com.vietkey.keyboard.ui.TetBackgroundDrawable
import com.vietkey.keyboard.ui.TetCreamDrawable
import com.vietkey.keyboard.ui.TetRedDrawable
import com.vietkey.keyboard.ui.TetTagDrawable
import com.vietkey.keyboard.update.UpdateChecker
import com.vietkey.keyboard.update.UpdateJob
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * App cài đặt VietKey – giao diện Liquid Glass.
 * 2 tab (Chủ đề / Cài đặt) + các trang con (Bố cục, Phím, Âm thanh, Kiểu gõ),
 * kiểm tra & cài bản cập nhật ngay trong app.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: KeyboardPrefs
    private lateinit var feedback: KeyFeedback
    private lateinit var rootFrame: FrameLayout
    private lateinit var pageHost: FrameLayout
    private lateinit var nav: LinearLayout
    private lateinit var navFade: View
    private val navItems = ArrayList<Pair<ImageView, TextView>>()

    private class Page(
        val root: View,
        val scroll: ScrollView,
        val body: LinearLayout,
        val sub: Boolean,
        val rebuild: () -> Page,
        var preview: KeyboardRootView? = null,
    )

    private val stack = ArrayList<Page>()
    private var currentTab = 1
    private var insetTop = 0
    private var insetBottom = 0
    private lateinit var statusFade: View
    private var insetIme = 0

    // cập nhật
    private var latestRelease: UpdateChecker.Release? = null
    private var checkingUpdate = false
    private var pendingInstall: File? = null

    // setup
    private var setupRefresh: (() -> Unit)? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Toast.makeText(this,
            if (granted) "Đã cho phép micro. Quay lại bàn phím và bấm micro để nói." else "Chưa có quyền micro nên chưa gõ bằng giọng nói được",
            Toast.LENGTH_LONG).show()
    }

    private fun ensureMicPermission() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_REQUEST_MIC, false)) ensureMicPermission()
        if (intent.getBooleanExtra(UpdateJob.EXTRA_SHOW_UPDATE, false)) checkUpdate(manual = true)
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** Android 13+: xin quyền thông báo 1 lần để báo khi có bản cập nhật. */
    private fun askNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        if (prefs.sp.getBoolean("asked_notif", false)) return
        prefs.sp.edit().putBoolean("asked_notif", true).apply()
        notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    private val exportWords = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runBackup {
            loadWords()
            val text = UserDict.exportBackup()
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            // đọc lại để chắc chắn tệp ghi đủ
            if (readBackup(uri) == text) "Đã xuất ${UserDict.size} từ" else "Tệp ghi chưa đủ, hãy xuất lại"
        }
    }
    private val importWords = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runBackup {
            loadWords()
            val added = readBackup(uri)?.let { UserDict.importBackup(it) }
            when {
                added == null -> "Tệp này không phải bản sao lưu, hoặc đã hỏng. Từ đã học giữ nguyên"
                !UserDict.saveFile(File(filesDir, "user_dict.txt")) -> "Không lưu được, hãy thử lại"
                else -> "Đã nhập xong: thêm $added từ, tổng ${UserDict.size} từ"
            }
        }
    }

    /** Nạp từ đã học nếu bàn phím chưa chạy trong lần mở này (gộp, không mất từ vừa gõ). */
    private fun loadWords() {
        if (UserDict.size == 0) File(filesDir, "user_dict.txt").takeIf { it.exists() }?.reader(Charsets.UTF_8)?.use { UserDict.load(it) }
    }

    /** Đọc tệp sao lưu, tối đa 5 MB (bản đầy nhất chỉ khoảng 1 MB); null nếu quá lớn. */
    private fun readBackup(uri: android.net.Uri): String? = contentResolver.openInputStream(uri)!!.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > 5 * 1024 * 1024) return null
        }
        out.toString("UTF-8")
    }

    private fun runBackup(work: () -> String) {
        Thread {
            val msg = runCatching(work).getOrElse { "Không đọc hoặc ghi được tệp này" }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                refreshCurrent()
            }
        }.start()
    }

    private fun backupDialog() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Sao lưu từ đã học")
            .setMessage("Tệp sao lưu chứa các từ bạn hay gõ, kể cả tên riêng. Hãy cất ở nơi riêng tư, đừng gửi cho người khác.\n\n" +
                "Nhập lại thì từ trong tệp được gộp thêm, từ đang có không bị xoá.")
            .setNeutralButton("Huỷ", null)
            .setNegativeButton("Nhập") { _, _ -> openPicker { importWords.launch(arrayOf("*/*")) } }
            .setPositiveButton("Xuất") { _, _ -> openPicker { exportWords.launch("Vie-KeyBoard-tu-da-hoc.txt") } }
            .show()
    }

    private fun openPicker(launch: () -> Unit) {
        runCatching(launch).onFailure { Toast.makeText(this, "Máy này không có trình chọn tệp", Toast.LENGTH_LONG).show() }
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) importBackground(uri)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun dpi(v: Float) = dp(v).toInt()
    private val s: KeyboardSettings get() = prefs.load()

    // ================================================================= lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        // nền luôn tối → chữ thanh trạng thái / điều hướng màu sáng
        // Giao diện app: Tết 2027 (mặc định) · Trống đồng · Đơn giản kiểu iOS – không ảnh hưởng bàn phím
        val stylePrefs = getSharedPreferences(KeyboardPrefs.PREFS_NAME, MODE_PRIVATE)
        // bản 1.0.41: chuyển mọi máy sang Tết 2027 một lần (sau đó người dùng vẫn tự đổi được)
        if (!stylePrefs.getBoolean("app_style_tet_default_v1", false))
            stylePrefs.edit().putString(KeyboardPrefs.KEY_APP_STYLE, APP_STYLE_TET).putBoolean("app_style_tet_default_v1", true).apply()
        val appStyle = stylePrefs.getString(KeyboardPrefs.KEY_APP_STYLE, APP_STYLE_TET) ?: APP_STYLE_TET
        val simpleStyle = appStyle == "simple"
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        GlassStyle.apply(simpleStyle, night, appStyle == APP_STYLE_TET)
        val lightBars = simpleStyle && !night
        enableEdgeToEdge(
            statusBarStyle = if (lightBars) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = if (lightBars) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        prefs = KeyboardPrefs(this)
        feedback = KeyFeedback(this)
        // nạp thói quen gõ đã học (để hiện số từ đã nhớ trong Cài đặt)
        if (UserDict.size == 0) Thread {
            runCatching { File(filesDir, "user_dict.txt").takeIf { it.exists() }?.reader(Charsets.UTF_8)?.use { UserDict.load(it) } }
        }.start()
        GlassStyle.clarity = 0.90f
        window.setBackgroundDrawable(ColorDrawable(if (GlassStyle.simple || GlassStyle.tet) GlassStyle.PAGE_BG else 0xFF3A0508.toInt()))

        // nền trống đồng: giải mã vừa màn hình để nhẹ bộ nhớ (Tết 2027: nhung vẽ bằng code, không cần ảnh nền)
        val bgBitmap = if (GlassStyle.simple || GlassStyle.tet) null else runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.app_bg)
        }.getOrNull()
        rootFrame = FrameLayout(this).apply {
            background = if (GlassStyle.simple) ColorDrawable(GlassStyle.PAGE_BG)
                else if (GlassStyle.tet) TetBackgroundDrawable(this@MainActivity)
                else bgBitmap?.let { ImageBackgroundDrawable(it) } ?: LiquidBackgroundDrawable()
        }
        pageHost = FrameLayout(this)
        rootFrame.addView(pageHost, FrameLayout.LayoutParams(-1, -1))
        // lớp mờ dần ở đáy: nội dung cuộn chìm dần trước khi tới thanh tab
        navFade = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                if (GlassStyle.tet) intArrayOf(ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 0), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 150), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 215))
                else intArrayOf(ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 0), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 225), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 252)))
            isClickable = false
        }
        // Tết 2027: lớp mờ ngắn & nhạt hơn để không che hình trang trí ở hai góc dưới
        rootFrame.addView(navFade, FrameLayout.LayoutParams(-1, dpi(if (GlassStyle.tet) 96f else 170f), Gravity.BOTTOM))
        // lớp mờ dưới thanh trạng thái: nội dung cuộn lên không đè lên giờ / pin
        statusFade = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                if (GlassStyle.tet) intArrayOf(ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 190), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 120), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 0))
                else intArrayOf(ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 252), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 245), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 170), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 0)))
            isClickable = false
        }
        rootFrame.addView(statusFade, FrameLayout.LayoutParams(-1, dpi(40f), Gravity.TOP))
        nav = buildBottomNav()
        rootFrame.addView(nav, if (GlassStyle.tet) FrameLayout.LayoutParams(-1, dpi(64f), Gravity.BOTTOM).apply {
            leftMargin = dpi(22f); rightMargin = dpi(22f)
        } else FrameLayout.LayoutParams(dpi(300f), dpi(64f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        setContentView(rootFrame)

        ViewCompat.setOnApplyWindowInsetsListener(rootFrame) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            insetTop = bars.top
            insetBottom = bars.bottom
            insetIme = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            (nav.layoutParams as FrameLayout.LayoutParams).apply {
                if (GlassStyle.simple) {
                    width = -1; height = dpi(56f) + insetBottom; bottomMargin = 0
                    nav.setPadding(0, 0, 0, insetBottom)
                } else bottomMargin = insetBottom + dpi(14f)
            }
            nav.visibility = if (insetIme > 0 || stack.lastOrNull()?.sub == true) View.GONE else View.VISIBLE
            navFade.visibility = nav.visibility
            nav.requestLayout()
            statusFade.layoutParams.height = if (GlassStyle.tet) insetTop + dpi(14f) else insetTop * 2 + dpi(10f)
            statusFade.requestLayout()
            stack.lastOrNull()?.let { padPage(it) }
            WindowInsetsCompat.CONSUMED
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (stack.size > 1) popPage() else finish()
            }
        })

        showTab(1)
        UpdateJob.schedule(this)
        askNotificationPermission()
        if (intent?.getBooleanExtra(UpdateJob.EXTRA_SHOW_UPDATE, false) == true) checkUpdate(manual = true)
        else autoCheckUpdate()
        // bàn phím mở app để xin quyền micro
        if (intent?.getBooleanExtra(EXTRA_REQUEST_MIC, false) == true) ensureMicPermission()
    }

    override fun onResume() {
        super.onResume()
        setupRefresh?.invoke()
        pendingInstall?.let { f ->
            if (UpdateChecker.canInstall(this)) {
                pendingInstall = null
                UpdateChecker.install(this, f)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setupRefresh?.invoke()
    }

    override fun onDestroy() {
        feedback.release()
        super.onDestroy()
    }

    // ================================================================= navigation

    private fun showTab(tab: Int) {
        currentTab = tab
        stack.clear()
        pageHost.removeAllViews()
        val page = if (tab == 0) buildThemesPage() else buildSettingsPage()
        stack += page
        pageHost.addView(page.root, FrameLayout.LayoutParams(-1, -1))
        padPage(page)
        navItems.forEachIndexed { i, (icon, label) ->
            val active = i == tab
            val c = if (GlassStyle.tet) (if (active) GlassStyle.TET_GOLD else GlassStyle.TET_INK)
                else if (active) GlassStyle.CYAN else GlassStyle.TEXT_DIM
            icon.imageTintList = android.content.res.ColorStateList.valueOf(c)
            label.setTextColor(c)
            label.typeface = if (active || GlassStyle.tet) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            if (GlassStyle.tet) label.setTextColor(if (active) GlassStyle.TET_CREAM else GlassStyle.TET_INK)
            (icon.parent as View).background = if (active && !GlassStyle.simple)
                (if (GlassStyle.tet) TetRedDrawable(this, 26f) else GlassDrawable(this, 22f, ColorUtils.setAlphaComponent(GlassStyle.CYAN, 34), 1.2f)) else null
        }
        nav.visibility = if (insetIme > 0) View.GONE else View.VISIBLE
        navFade.visibility = nav.visibility
    }

    private fun pushPage(page: Page) {
        stack.lastOrNull()?.root?.visibility = View.GONE
        stack += page
        pageHost.addView(page.root, FrameLayout.LayoutParams(-1, -1))
        padPage(page)
        nav.visibility = View.GONE
        navFade.visibility = View.GONE
        page.root.alpha = 0f
        page.root.translationX = dp(40f)
        page.root.animate().alpha(1f).translationX(0f).setDuration(180).start()
    }

    private fun popPage() {
        val top = stack.removeAt(stack.lastIndex)
        pageHost.removeView(top.root)
        val prev = stack.last()
        prev.root.visibility = View.VISIBLE
        // trang trước có thể cần làm mới (vd. phụ đề "Telex · kiểu mới")
        replaceTop(prev.rebuild())
        nav.visibility = if (stack.size == 1 && insetIme == 0) View.VISIBLE else View.GONE
        navFade.visibility = nav.visibility
    }

    /** Dựng lại trang trên cùng (giữ vị trí cuộn). */
    private fun replaceTop(newPage: Page) {
        val old = stack.removeAt(stack.lastIndex)
        val scrollY = old.scroll.scrollY
        val idx = pageHost.indexOfChild(old.root)
        pageHost.removeView(old.root)
        stack += newPage
        pageHost.addView(newPage.root, if (idx >= 0) idx else pageHost.childCount, FrameLayout.LayoutParams(-1, -1))
        padPage(newPage)
        // Trang dựng lại (vd. vừa chọn bộ giao diện) phải hiện ra ĐÚNG như trang cũ ngay khung hình đầu:
        // cuộn về chỗ cũ, thẻ xem trước thu đúng cỡ theo chỗ cuộn. Lần vẽ đầu bị huỷ (màn hình giữ khung cũ
        // ~1/60 giây) để kịp dàn trang lại → không còn cảnh thẻ to ra rồi co lại, trang nhảy lên xuống (nháy).
        val vto = newPage.scroll.viewTreeObserver
        vto.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            var passes = 0
            override fun onPreDraw(): Boolean {
                passes++
                if (newPage.scroll.scrollY != scrollY) newPage.scroll.scrollTo(0, scrollY)
                val settled = newPage.scroll.scrollY == scrollY || passes >= 3
                if (settled || passes >= 3) {
                    if (newPage.scroll.viewTreeObserver.isAlive) newPage.scroll.viewTreeObserver.removeOnPreDrawListener(this)
                }
                // lần đầu luôn bỏ khung để thẻ xem trước kịp đổi cỡ theo chỗ cuộn
                return passes > 1 && settled
            }
        })
    }

    private fun refreshCurrent() = replaceTop(stack.last().rebuild())

    /**
     * Tết 2027: chữ nằm thẳng trên ảnh nền (ngoài thẻ be) – phụ đề, dòng gợi ý, tiêu đề trang con –
     * đổi sang kem có bóng đỏ sẫm để đọc rõ trên ảnh. Chữ trong thẻ / nút / ô nhập giữ nguyên màu đỏ.
     */
    private fun tetPhotoText(v: View) {
        if (!GlassStyle.tet || v is KeyboardRootView) return
        if (v.background != null && v !== rootFrame) return // thẻ, nút, ô nhập: chữ bên trong để nguyên
        if (v is TextView) {
            if (v is EditText) return
            val c = v.currentTextColor
            if (c == GlassStyle.TEXT || c == GlassStyle.TEXT_DIM) {
                v.setTextColor(if (c == GlassStyle.TEXT) GlassStyle.TET_PHOTO_TEXT else 0xF0FFE9D2.toInt())
                v.setShadowLayer(dp(4f), 0f, dp(1.2f), Color.argb(240, 70, 0, 0))
            }
            return
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) tetPhotoText(v.getChildAt(i))
    }

    private fun padPage(p: Page) {
        tetPhotoText(p.root)
        val bottom = if (p.sub) dpi(24f) else insetBottom + dpi(130f)
        p.body.setPadding(dpi(16f), insetTop + dpi(14f), dpi(16f), max(bottom, insetIme + dpi(16f)))
        if (p.sub) p.preview?.setPadding(0, 0, 0, insetBottom)
    }

    // ================================================================= building blocks

    private fun newPage(
        title: String, subtitle: String?, sub: Boolean, withPreview: Boolean, rebuild: () -> Page,
    ): Page {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
        val root: View
        var preview: KeyboardRootView? = null
        if (withPreview) {
            root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            preview = buildPreviewKeyboard()
            root.addView(preview, LinearLayout.LayoutParams(-1, -2))
        } else root = scroll

        // tiêu đề
        if (sub) {
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            val back = ImageView(this).apply {
                setImageResource(R.drawable.ic_arrow_back)
                imageTintList = android.content.res.ColorStateList.valueOf(GlassStyle.TEXT)
                background = GlassDrawable(this@MainActivity, 21f, 0, 1.2f)
                setPadding(dpi(10f), dpi(10f), dpi(10f), dpi(10f))
                setOnClickListener { onBackPressedDispatcher.onBackPressed() }
            }
            row.addView(back, LinearLayout.LayoutParams(dpi(42f), dpi(42f)))
            row.addView(label(title, 24f, bold = true).apply { setPadding(dpi(14f), 0, 0, 0) })
            body.addView(row, lp(bottom = 10f))
        } else {
            body.addView(label(title, 32f, if (GlassStyle.tet) GlassStyle.TET_GOLD else GlassStyle.TEXT, true).apply {
                if (GlassStyle.tet) setShadowLayer(dp(5f), 0f, dp(2f), Color.argb(240, 70, 0, 0))
            }, lp(top = 8f))
            subtitle?.let { body.addView(label(it, 13f, GlassStyle.TEXT_DIM), lp(bottom = 12f)) }
        }
        return Page(root, scroll, body, sub, rebuild, preview)
    }

    private fun lp(top: Float = 0f, bottom: Float = 0f, w: Int = -1, h: Int = -2) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = dpi(top); bottomMargin = dpi(bottom) }

    private fun label(text: String, sizeSp: Float, color: Int = GlassStyle.TEXT, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    /** Tiêu đề mục. Tết 2027: thẻ đỏ viền vàng, đồng xu treo bên trái, cành mai bên phải. */
    private fun sectionLabel(text: String): View = if (GlassStyle.tet) label(text.uppercase(), 11.5f, 0xFFFCE8C0.toInt(), true).apply {
        letterSpacing = 0.08f
        setShadowLayer(dp(1.5f), 0f, dp(1f), Color.argb(200, 60, 0, 0))
        background = TetTagDrawable(this@MainActivity)
        setPadding(dpi(10f + TetTagDrawable.PAD_LEFT_DP), dpi(13f), dpi(16f + TetTagDrawable.PAD_RIGHT_DP - 10f), dpi(8f))
    } else label(text.uppercase(), 11.5f, sectionColor(), !GlassStyle.simple).apply {
        letterSpacing = 0.08f
        // bóng mờ để đọc được khi nằm đè lên hoa văn trống đồng
        if (!GlassStyle.simple) setShadowLayer(dp(3f), 0f, dp(1f), Color.argb(230, 30, 0, 0))
        setPadding(dpi(14f), 0, 0, 0)
    }

    private fun section(body: LinearLayout, title: String): LinearLayout {
        body.addView(sectionLabel(title), if (GlassStyle.tet) lp(top = 12f, bottom = 4f, w = -2) else lp(top = 18f, bottom = 8f))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GlassDrawable(this@MainActivity)
            setPadding(0, dpi(4f), 0, dpi(4f))
        }
        body.addView(card, lp())
        return card
    }

    private fun divider(card: LinearLayout) {
        if (card.childCount == 0) return
        card.addView(View(this).apply { setBackgroundColor(if (GlassStyle.tet) GlassStyle.SEPARATOR else Color.argb(22, 255, 255, 255)) },
            LinearLayout.LayoutParams(-1, dpi(0.8f)).apply { marginStart = dpi(62f); marginEnd = dpi(16f) })
    }

    private fun sectionColor(): Int =
        if (GlassStyle.simple) GlassStyle.TEXT_DIM else ColorUtils.setAlphaComponent(GlassStyle.CYAN, 240)

    /** Màu ô biểu tượng kiểu Cài đặt iPhone. */
    private fun iosChipColor(res: Int): Int = when (res) {
        R.drawable.ic_edit, R.drawable.ic_refresh -> 0xFF007AFF.toInt()
        R.drawable.ic_swap -> 0xFFFF9500.toInt()
        R.drawable.ic_keyboard -> 0xFF5856D6.toInt()
        R.drawable.ic_text_format -> 0xFF34C759.toInt()
        R.drawable.ic_music -> 0xFFFF2D55.toInt()
        R.drawable.ic_mic, R.drawable.ic_spellcheck -> 0xFFFF3B30.toInt()
        R.drawable.ic_palette -> 0xFFAF52DE.toInt()
        R.drawable.ic_sparkle -> 0xFFFF9500.toInt()
        else -> 0xFF8E8E93.toInt()
    }

    private fun iconChip(res: Int): ImageView = if (GlassStyle.simple) ImageView(this).apply {
        setImageResource(res)
        imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        background = GradientDrawable().apply { cornerRadius = dp(8f); setColor(iosChipColor(res)) }
        setPadding(dpi(7f), dpi(7f), dpi(7f), dpi(7f))
    } else if (GlassStyle.tet) ImageView(this).apply {
        setImageResource(res)
        imageTintList = android.content.res.ColorStateList.valueOf(GlassStyle.TET_CREAM)
        background = GradientDrawable().apply {
            cornerRadius = dp(10f)
            colors = intArrayOf(0xFFB0222A.toInt(), 0xFF8A1418.toInt())
            setStroke(dpi(1.6f).coerceAtLeast(2), GlassStyle.TET_GOLD)
        }
        setPadding(dpi(8f), dpi(8f), dpi(8f), dpi(8f))
    } else ImageView(this).apply {
        setImageResource(res)
        imageTintList = android.content.res.ColorStateList.valueOf(GlassStyle.CYAN)
        background = LayerDrawable(arrayOf(
            GradientDrawable().apply {
                cornerRadius = dp(11f)
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(30f)
                colors = intArrayOf(Color.argb(200, 168, 34, 28), Color.argb(150, 110, 14, 14))
            },
            GlassDrawable(this@MainActivity, 11f, 0, 0.9f),
        ))
        setPadding(dpi(8f), dpi(8f), dpi(8f), dpi(8f))
    }

    /** Một dòng: [biểu tượng] tiêu đề / phụ đề ......... [trailing]. */
    private fun row(card: LinearLayout, icon: Int?, title: String, sub: String?, trailing: View?, onClick: (() -> Unit)?) {
        divider(card)
        val r = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dpi(if (sub != null) 62f else 56f)
            setPadding(dpi(14f), dpi(6f), dpi(14f), dpi(6f))
            if (onClick != null) {
                val tv = TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
                setOnClickListener { onClick() }
            }
        }
        if (icon != null) r.addView(iconChip(icon), LinearLayout.LayoutParams(dpi(34f), dpi(34f)).apply { marginEnd = dpi(14f) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(title, 15.5f))
        sub?.let { texts.addView(label(it, 12f, GlassStyle.TEXT_DIM), lp(top = 2f)) }
        r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        trailing?.let { r.addView(it) }
        card.addView(r, lp())
    }

    private fun chevron() = ImageView(this).apply {
        setImageResource(R.drawable.ic_chevron_right)
        imageTintList = android.content.res.ColorStateList.valueOf(if (GlassStyle.tet) 0xFFA07A66.toInt() else Color.argb(110, 255, 255, 255))
        layoutParams = LinearLayout.LayoutParams(dpi(22f), dpi(22f))
    }

    private fun navRow(card: LinearLayout, icon: Int, title: String, sub: String?, trailingText: String? = null, onClick: () -> Unit) {
        val trailing = if (trailingText != null) LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(trailingText, 12.5f, GlassStyle.CYAN).apply { setPadding(0, 0, dpi(4f), 0) })
            addView(chevron())
        } else chevron()
        row(card, icon, title, sub, trailing, onClick)
    }

    private fun switchRow(card: LinearLayout, icon: Int?, title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
        val sw = GlassSwitch(this).apply { setChecked(checked); this.onChange = onChange }
        row(card, icon, title, sub, sw) { sw.setChecked(!sw.isChecked, animate = true, notify = true) }
    }

    private fun sliderRow(
        card: LinearLayout, title: String, min: Int, max: Int, step: Int, value: Int, unit: String,
        onRelease: ((Int) -> Unit)? = null, onChange: (Int) -> Unit,
    ) {
        divider(card)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(18f), dpi(12f), dpi(18f), dpi(4f)) }
        val head = LinearLayout(this)
        head.addView(label(title, 15f), LinearLayout.LayoutParams(0, -2, 1f))
        val valueLabel = label("$value$unit", 13.5f, GlassStyle.CYAN)
        head.addView(valueLabel)
        box.addView(head)
        val slider = GlassSlider(this, min, max, step).apply {
            this.value = value
            this.onChange = { v -> valueLabel.text = "$v$unit"; onChange(v) }
            this.onRelease = onRelease
        }
        box.addView(slider, lp())
        card.addView(box, lp())
    }

    private fun segmented(card: LinearLayout, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        divider(card)
        val r = LinearLayout(this).apply { setPadding(dpi(8f), dpi(8f), dpi(8f), dpi(8f)) }
        options.forEachIndexed { i, text ->
            val active = i == selected
            val tet = GlassStyle.tet
            val tv = label(if (tet && active) "✓ $text" else text, 14f,
                if (tet) (if (active) GlassStyle.TET_CREAM else GlassStyle.TET_INK) else if (active) GlassStyle.TEXT else GlassStyle.TEXT_DIM,
                active || tet).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dpi(12f), 0, dpi(12f))
                if (tet) {
                    background = if (active) TetRedDrawable(this@MainActivity, 16f) else TetCreamDrawable(this@MainActivity, 16f)
                    if (text == "Tết 2027") ContextCompat.getDrawable(this@MainActivity, R.drawable.tet27_goat_btn)?.let { g ->
                        g.setBounds(0, 0, dpi(26f), dpi(26f) * g.intrinsicHeight / g.intrinsicWidth.coerceAtLeast(1))
                        setCompoundDrawablesRelative(null, null, g, null); compoundDrawablePadding = dpi(2f)
                    }
                } else if (active) background = GlassDrawable(this@MainActivity, 16f, ColorUtils.setAlphaComponent(GlassStyle.CYAN, 46), 1.2f)
                setOnClickListener { if (!active) onSelect(i) }
            }
            r.addView(tv, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dpi(3f); marginEnd = dpi(3f) })
        }
        card.addView(r, lp())
    }

    private fun glassButton(text: String, primary: Boolean, onClick: () -> Unit) = label(text, 15f, bold = primary).apply {
        gravity = Gravity.CENTER
        setPadding(dpi(18f), dpi(12f), dpi(18f), dpi(12f))
        if (GlassStyle.tet && primary) setTextColor(GlassStyle.TET_CREAM)
        background = if (GlassStyle.tet && primary) TetRedDrawable(this@MainActivity, 26f) else if (primary) LayerDrawable(arrayOf(
            GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(ColorUtils.setAlphaComponent(GlassStyle.VIOLET, 200), ColorUtils.setAlphaComponent(GlassStyle.CYAN, 190)))
                .apply { cornerRadius = dp(26f) },
            GlassDrawable(this@MainActivity, 26f, 0, 1.2f),
        )) else GlassDrawable(this@MainActivity, 26f, 0, 1f)
        setOnClickListener { onClick() }
    }

    private fun glassField(hint: String, value: String, multiLine: Boolean, onChange: ((String) -> Unit)?) = EditText(this).apply {
        setText(value)
        this.hint = hint
        setHintTextColor(if (GlassStyle.tet) 0x998A5A44.toInt() else GlassStyle.TEXT_DIM)
        setTextColor(if (GlassStyle.tet) 0xFF4A2418.toInt() else GlassStyle.TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
        background = if (GlassStyle.tet) TetCreamDrawable(this@MainActivity, 22f) else GlassDrawable(this@MainActivity, 18f)
        setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(14f))
        if (multiLine) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
        } else {
            inputType = InputType.TYPE_CLASS_TEXT
            maxLines = 1
        }
        if (onChange != null) addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(e: Editable?) = onChange(e?.toString().orEmpty())
        })
    }

    // ================================================================= bottom nav

    private fun buildBottomNav(): LinearLayout {
        val bar = LinearLayout(this).apply {
            background = if (GlassStyle.simple) LayerDrawable(arrayOf(
                ColorDrawable(if (GlassStyle.simpleDark) 0xF2161618.toInt() else 0xF2F9F9F9.toInt()),
                GradientDrawable().apply { setColor(GlassStyle.SEPARATOR); setSize(1, dpi(0.7f).coerceAtLeast(1)) },
            )).apply { setLayerGravity(1, Gravity.TOP or Gravity.FILL_HORIZONTAL) } else if (GlassStyle.tet) TetCreamDrawable(this@MainActivity, 32f)
            else LayerDrawable(arrayOf(
                GradientDrawable().apply { cornerRadius = dp(32f); setColor(ColorUtils.setAlphaComponent(GlassStyle.CARD, 215)) },
                GlassDrawable(this@MainActivity, 32f, 0, 1.3f),
            ))
            if (!GlassStyle.simple) setPadding(dpi(6f), dpi(6f), dpi(6f), dpi(6f))
            elevation = 0f
        }
        listOf(R.drawable.ic_palette to "Chủ đề", R.drawable.ic_settings to "Cài đặt").forEachIndexed { i, (icon, text) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setOnClickListener { if (currentTab != i || stack.size > 1) showTab(i) }
            }
            val iv = ImageView(this).apply { setImageResource(icon) }
            val tv = label(text, if (GlassStyle.tet) 13f else 11.5f)
            if (GlassStyle.tet) {
                item.addView(iv, LinearLayout.LayoutParams(dpi(24f), dpi(24f)))
                item.addView(tv, lp(top = 1f, w = -2))
            } else {
                item.addView(iv, LinearLayout.LayoutParams(dpi(22f), dpi(22f)))
                item.addView(tv, lp(top = 2f, w = -2))
            }
            navItems += iv to tv
            bar.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return bar
    }

    // ================================================================= tab: Cài đặt

    private fun buildSettingsPage(): Page {
        val p = newPage("Cài đặt", "Vie-KeyBoard · phiên bản ${UpdateChecker.currentVersionName(this)}", false, false) { buildSettingsPage() }
        val body = p.body
        val st = s

        // Banner cập nhật
        latestRelease?.takeIf { it.versionCode > UpdateChecker.currentVersionCode(this) }?.let { rel ->
            val banner = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = GlassDrawable(this@MainActivity, 22f, ColorUtils.setAlphaComponent(GlassStyle.CYAN, 36), 1.2f)
                setPadding(dpi(12f), dpi(12f), dpi(12f), dpi(12f))
            }
            banner.addView(iconChip(R.drawable.ic_refresh), LinearLayout.LayoutParams(dpi(34f), dpi(34f)).apply { marginEnd = dpi(12f) })
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            t.addView(label("Có bản cập nhật ${rel.versionName}", 15f, bold = true))
            t.addView(label("Bấm để xem có gì mới", 12f, GlassStyle.TEXT_DIM))
            banner.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            banner.addView(glassButton("Cập nhật", true) { showUpdateSheet(rel) })
            body.addView(banner, lp(top = 4f, bottom = 4f))
        }

        // Thẻ thiết lập (ẩn khi đã bật & chọn mặc định)
        val setup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GlassDrawable(this@MainActivity, 22f, ColorUtils.setAlphaComponent(GlassStyle.VIOLET, 40), 1.2f)
            setPadding(dpi(18f), dpi(16f), dpi(18f), dpi(16f))
        }
        setup.addView(label("Bật bàn phím Vie-KeyBoard", 16f, bold = true))
        setup.addView(label("Làm 2 bước sau để bắt đầu gõ.", 12.5f, GlassStyle.TEXT_DIM), lp(top = 2f, bottom = 10f))
        val b1 = glassButton("1 · Bật trong cài đặt", false) { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        val b2 = glassButton("2 · Chọn làm mặc định", true) {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        setup.addView(b1, lp(bottom = 8f))
        setup.addView(b2, lp())
        body.addView(setup, lp(top = 6f))
        setupRefresh = {
            val enabled = isKeyboardEnabled()
            val def = enabled && isKeyboardDefault()
            setup.visibility = if (def) View.GONE else View.VISIBLE
            b1.text = if (enabled) "1 · Đã bật ✓" else "1 · Bật trong cài đặt"
            b2.alpha = if (enabled) 1f else 0.45f
            b2.isEnabled = enabled
        }
        setupRefresh?.invoke()

        // Ô gõ thử: chỗ giữ chỗ trong danh sách; ô thật nằm trên lớp phủ để có thể "dính" ở mép trên
        val testHeight = dpi(64f)
        val placeholder = View(this)
        body.addView(placeholder, lp(top = 12f, h = testHeight))

        var card = section(body, "Bàn phím")
        navRow(card, R.drawable.ic_edit, "Kiểu gõ", null, if (!st.telex) "Tắt" else if (st.vni) "VNI" else "Telex") { pushPage(buildTypingPage()) }
        val sc = st.shortcuts.entries.take(2).joinToString(", ") { "${it.key} → ${it.value}" }
        navRow(card, R.drawable.ic_swap, "Thay thế văn bản",
            if (sc.isEmpty()) "Chưa có gõ tắt nào" else if (st.shortcuts.size > 2) "$sc…" else sc
        ) { pushPage(buildShortcutsPage()) }
        navRow(card, R.drawable.ic_keyboard, "Bố cục bàn phím", "Chế độ, khoảng cách phím, đệm dưới, hàng số",
            if (st.layoutMode == LayoutMode.FLOATING) "Thả nổi" else "Thường") { pushPage(buildLayoutPage()) }
        navRow(card, R.drawable.ic_sparkle, "Chữ ở đệm dưới", "Tên, lời chúc kèm icon hai bên",
            if (st.decoOn) "Bật" else "Tắt") { pushPage(buildDecoPage()) }

        card = section(body, "Phản hồi")
        switchRow(card, R.drawable.ic_text_format, "Xem trước ký tự", null, st.keyPopup) { prefs.putBool(KeyboardPrefs.KEY_POPUP, it) }
        val vibText = if (st.haptic) "Rung " + listOf("Nhẹ", "Vừa", "Mạnh")[st.hapticStrength] else "Tắt rung"
        val sndText = if (st.sound) "tiếng gõ ${st.soundVolume}%" else "tắt tiếng gõ"
        navRow(card, R.drawable.ic_music, "Âm thanh và rung", "$vibText · $sndText") { pushPage(buildSoundPage()) }

        card = section(body, "Nhập liệu")
        switchRow(card, null, "Tự động viết hoa", null, st.autoCaps) { prefs.putBool(KeyboardPrefs.KEY_AUTO_CAPS, it) }
        switchRow(card, null, "Tự động sửa", null, st.autoCorrect) { prefs.putBool(KeyboardPrefs.KEY_AUTOCORRECT, it) }
        switchRow(card, null, "Văn bản dự đoán", null, st.suggestions) { prefs.putBool(KeyboardPrefs.KEY_SUGGESTIONS, it) }
        switchRow(card, null, "Khôi phục từ tiếng Anh", null, st.restoreEnglish) { prefs.putBool(KeyboardPrefs.KEY_RESTORE_EN, it) }
        switchRow(card, null, "Bật Caps Lock", null, st.capsLock) { prefs.putBool(KeyboardPrefs.KEY_CAPS_LOCK, it) }
        switchRow(card, null, "Dấu câu thông minh", null, st.smartPunct) { prefs.putBool(KeyboardPrefs.KEY_SMART_PUNCT, it) }
        switchRow(card, null, "Phím tắt \".\"", null, st.doubleSpacePeriod) { prefs.putBool(KeyboardPrefs.KEY_DOUBLE_SPACE, it) }
        switchRow(card, null, "Học từ cách gõ của bạn",
            if (UserDict.size > 0) "Đã nhớ ${UserDict.size} từ · chỉ lưu trên máy" else "Nhớ từ riêng, gợi ý từ tiếp theo · chỉ lưu trên máy",
            st.learnHabits) { prefs.putBool(KeyboardPrefs.KEY_LEARN, it) }
        body.addView(label("Chạm vào thanh dấu cách hai lần sẽ chèn một dấu chấm sau đó là một dấu cách.",
            11.5f, GlassStyle.TEXT_DIM).apply { setPadding(dpi(14f), dpi(6f), dpi(14f), 0) })

        card = section(body, "Khác")
        switchRow(card, R.drawable.ic_mic, "Đọc chính tả", "Nút micro ở góc phải dưới", st.showMic) {
            prefs.putBool(KeyboardPrefs.KEY_SHOW_MIC, it)
            if (it) ensureMicPermission()
        }
        switchRow(card, R.drawable.ic_search, "Thanh tìm kiếm", "Viên kính tìm Google trên bàn phím", st.searchBar) {
            prefs.putBool(KeyboardPrefs.KEY_SEARCH_BAR, it)
        }

        card = section(body, "Giao diện app")
        segmented(card, listOf("Tết 2027", "Trống đồng", "Đơn giản"), if (GlassStyle.tet) 0 else if (GlassStyle.simple) 2 else 1) { i ->
            prefs.putString(KeyboardPrefs.KEY_APP_STYLE, listOf(APP_STYLE_TET, "drum", "simple")[i])
            recreate()
        }
        card.addView(label("Chỉ đổi giao diện app – bàn phím giữ nguyên", 11.5f, GlassStyle.TEXT_DIM).apply {
            setPadding(dpi(18f), 0, dpi(18f), dpi(10f))
        })

        card = section(body, "Ứng dụng")
        val updText = when {
            checkingUpdate -> "Đang kiểm tra…"
            latestRelease == null -> null
            latestRelease!!.versionCode > UpdateChecker.currentVersionCode(this) -> "${latestRelease!!.versionName} mới"
            else -> "Mới nhất"
        }
        navRow(card, R.drawable.ic_refresh, "Kiểm tra cập nhật", "Hiện tại ${UpdateChecker.currentVersionName(this)}", updText) {
            checkUpdate(manual = true)
        }
        navRow(card, R.drawable.ic_text_format, "Sao lưu từ đã học", "Xuất ra tệp hoặc nhập lại từ tệp") { backupDialog() }
        navRow(card, R.drawable.ic_spellcheck, "Xoá dữ liệu đã học", "Quên các từ & thói quen gõ đã ghi nhớ") {
            android.app.AlertDialog.Builder(this)
                .setTitle("Xoá dữ liệu đã học?")
                .setMessage("Bàn phím sẽ quên các từ riêng và thói quen gõ của bạn. Không thể hoàn tác.")
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Xoá") { _, _ ->
                    UserDict.clear()
                    File(filesDir, "user_dict.txt").delete()
                    // quên luôn thói quen chạm (bàn phím đang mở sẽ nhận ngay qua "gen")
                    getSharedPreferences("touch_model", MODE_PRIVATE).edit().clear()
                        .putLong("gen", System.currentTimeMillis()).apply()
                    Toast.makeText(this, "Đã xoá dữ liệu đã học", Toast.LENGTH_SHORT).show()
                    refreshCurrent()
                }
                .show()
        }
        navRow(card, R.drawable.ic_palette, "Khôi phục giao diện mặc định", null) {
            s.bgImagePath?.let { File(it).delete() }
            prefs.resetAppearance()
            GlassStyle.clarity = 0.90f
            GlassStyle.invalidateTree(rootFrame)
            Toast.makeText(this, "Đã khôi phục mặc định", Toast.LENGTH_SHORT).show()
        }
        // Dòng bản quyền cuối trang
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dpi(28f), 0, dpi(8f))
            if (GlassStyle.tet) { background = TetCreamDrawable(this@MainActivity, 16f); setPadding(dpi(14f), dpi(12f), dpi(14f), dpi(12f)) }
        }
        footer.addView(label("Vie-KeyBoard · phiên bản ${UpdateChecker.currentVersionName(this)}", 12.5f, GlassStyle.TEXT_DIM).apply {
            gravity = Gravity.CENTER
        })
        footer.addView(label("Thiết kế & phát triển bởi Thưởng Bắc Bling", 13.5f, ColorUtils.setAlphaComponent(GlassStyle.CYAN, 220), bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL
            // lá cờ Việt Nam ngay sau chữ "Bắc Bling"
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_flag_vn, 0)
            compoundDrawablePadding = dpi(6f)
        }, lp(top = 4f, w = -2))
        footer.addView(label("© 2026 Thưởng Bắc Bling. Bảo lưu mọi quyền.", 11.5f, GlassStyle.TEXT_DIM).apply {
            gravity = Gravity.CENTER
        }, lp(top = 2f, w = -2))
        body.addView(footer, if (GlassStyle.tet) lp(top = 22f).apply { marginStart = dpi(10f); marginEnd = dpi(10f) } else lp())

        return withStickyTestField(p, placeholder, testHeight)
    }

    /**
     * Ô "Gõ thử" trôi theo danh sách; khi cuộn tới mép trên thì dính lại ở đó
     * (nền kính đậm dần + hiệu ứng nảy nhẹ), cuộn ngược lại thì trả về chỗ cũ.
     */
    private fun withStickyTestField(p: Page, placeholder: View, height: Int): Page {
        val frame = FrameLayout(this)
        frame.addView(p.root, FrameLayout.LayoutParams(-1, -1))

        // nền đậm dần khi dính (để chữ không lẫn với nội dung cuộn phía dưới)
        val backing = GradientDrawable().apply { cornerRadius = dp(18f); setColor(ColorUtils.setAlphaComponent(GlassStyle.CARD, 250)) }
        backing.alpha = 0
        // màn che từ mép trên tới dưới ô: chữ cuộn phía sau không lộ qua ô gõ thử
        val scrim = topScrim(frame)
        val field = glassField("Gõ thử tại đây…", "", true, null).apply {
            minLines = 1
            background = LayerDrawable(arrayOf(backing, GlassDrawable(this@MainActivity, 18f)))
            pivotY = 0f
        }
        frame.addView(field, FrameLayout.LayoutParams(-1, height).apply {
            leftMargin = dpi(16f); rightMargin = dpi(16f)
        })

        var pinned = false
        var backingAnim: android.animation.ValueAnimator? = null
        fun sync() {
            val natural = (placeholder.top - p.scroll.scrollY).toFloat()
            val pinTop = (insetTop + dpi(8f)).toFloat()
            field.translationY = max(natural, pinTop)
            val nowPinned = natural < pinTop
            if (nowPinned == pinned) return
            pinned = nowPinned
            // hiệu ứng: nảy nhẹ khi dính, viền/nền kính đậm dần
            field.animate().cancel()
            if (nowPinned) {
                field.scaleX = 0.96f; field.scaleY = 0.96f
                field.animate().scaleX(1f).scaleY(1f).setDuration(320)
                    .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
            }
            backingAnim?.cancel()
            backingAnim = android.animation.ValueAnimator.ofInt(backing.alpha, if (nowPinned) 255 else 0).apply {
                duration = 220
                addUpdateListener {
                    backing.alpha = it.animatedValue as Int; field.invalidate()
                    scrim.alpha = backing.alpha / 255f
                    scrim.layoutParams.height = insetTop + dpi(8f) + height + dpi(22f); scrim.requestLayout()
                }
                start()
            }
        }
        p.scroll.setOnScrollChangeListener { _, _, _, _, _ -> sync() }
        placeholder.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sync() }
        return Page(frame, p.scroll, p.body, p.sub, p.rebuild, p.preview)
    }

    /** Lớp nền tối mờ dần ở đầu trang, nằm sau phần tử dính (ô gõ thử / thẻ xem trước). */
    private fun topScrim(frame: FrameLayout): View {
        val v = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 252), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 240), ColorUtils.setAlphaComponent(GlassStyle.PAGE_BG, 0)))
            alpha = 0f
            isClickable = false
        }
        frame.addView(v, 1, FrameLayout.LayoutParams(-1, dpi(1f), Gravity.TOP))
        return v
    }

    private fun isKeyboardEnabled(): Boolean =
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.any { it.packageName == packageName }

    private fun isKeyboardDefault(): Boolean {
        val cur = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: return false
        return ComponentName.unflattenFromString(cur) == ComponentName(this, VietKeyIME::class.java)
    }

    // ================================================================= tab: Chủ đề

    private fun buildThemesPage(): Page {
        val p = newPage("Chủ đề", "Chọn giao diện cho bàn phím", false, false) { buildThemesPage() }
        val body = p.body
        val st = s

        // chỗ giữ chỗ cho thẻ xem trước (thẻ thật nằm ở lớp phủ để thu gọn & dính khi cuộn)
        val expandedH = dpi(300f)
        val placeholder = View(this)
        body.addView(placeholder, lp(top = 4f, h = expandedH))

        // Giao diện: Sáng · Tối · iOS · Kính lỏng
        val card = section(body, "Giao diện")
        val cur = ThemePresets.byId(st.themeId)
        val angel = cur.isAngel
        val tet = cur.isTet
        val devil = cur.isDevil
        val car = cur.isCar
        val neon = cur.isNeon
        val xmas = cur.isXmas
        val cute = cur.isCute
        val glassRain = cur.isGlassRain
        val appearance = when (cur) {
            ThemePresets.GLASS_DARK -> 1; ThemePresets.CLEAR -> 2; ThemePresets.LIQUID -> 3
            ThemePresets.ANGEL, ThemePresets.TET, ThemePresets.DEVIL, ThemePresets.CAR, ThemePresets.NEON_PACK, ThemePresets.XMAS, ThemePresets.CUTE, ThemePresets.GLASS_RAIN -> -1; else -> 0
        }
        segmented(card, listOf("Sáng", "Tối", "iOS", "Kính lỏng"), appearance) { i ->
            prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
            prefs.setTheme(listOf(ThemePresets.DEFAULT, ThemePresets.GLASS_DARK, ThemePresets.CLEAR, ThemePresets.LIQUID)[i].id)
            refreshCurrent()
        }
        body.addView(label("Kính lỏng: tấm nền kính trong suốt, viền mảnh cong 3D", 11.5f, GlassStyle.TEXT_DIM).apply {
            setPadding(dpi(14f), dpi(6f), 0, 0)
        })

        // Hình nền chỉ áp dụng cho Sáng/Tối/iOS/Kính lỏng → đặt ngay dưới, bộ giao diện có nền cố định thì ẩn
        if (!cur.hasFixedBg) {
            // Hình nền bàn phím: Không · Trống đồng · Ảnh của bạn
            body.addView(sectionLabel("HÌNH NỀN BÀN PHÍM"), if (GlassStyle.tet) lp(top = 12f, bottom = 4f, w = -2) else lp(top = 18f, bottom = 8f))
            val kind = st.bgKind
            val hasPhoto = st.bgImagePath != null
            val baseTheme = if (st.autoTheme) ThemePresets.resolve(this, st.copy(bgKind = KeyboardSettings.BG_NONE))
                else ThemePresets.byId(st.themeId)
            val tiles = LinearLayout(this)
            fun choose(k: String) { prefs.setBgKind(k); refreshCurrent() }
            val tNone = bgTile("Không", kind == KeyboardSettings.BG_NONE, ThemePreviewView(this, baseTheme), null) {
                choose(KeyboardSettings.BG_NONE)
            }
            val tDrum = bgTile("Trống đồng", kind == KeyboardSettings.BG_DRUM, drumTile(), null) {
                choose(KeyboardSettings.BG_DRUM)
            }
            val tPhoto = bgTile("Ảnh của bạn", kind == KeyboardSettings.BG_PHOTO, photoTile(st), if (hasPhoto) ({
                st.bgImagePath?.let { File(it).delete() }
                prefs.setBackgroundImage(null)
                if (kind == KeyboardSettings.BG_PHOTO) prefs.setBgKind(KeyboardSettings.BG_DRUM)
                refreshCurrent()
            }) else null) {
                // chưa có ảnh, hoặc đang dùng ảnh rồi → chọn ảnh (mới); có ảnh mà chưa dùng → dùng ảnh đó
                if (!hasPhoto || kind == KeyboardSettings.BG_PHOTO) {
                    pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } else choose(KeyboardSettings.BG_PHOTO)
            }
            listOf(tNone, tDrum, tPhoto).forEachIndexed { i, v ->
                tiles.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = if (i == 0) 0 else dpi(5f); marginEnd = if (i == 2) 0 else dpi(5f)
                })
            }
            body.addView(tiles, lp())
            body.addView(label(
                if (kind == KeyboardSettings.BG_PHOTO) "Chạm lại ô ảnh để đổi ảnh khác · ✕ để gỡ ảnh"
                else "Có hình nền: phím thành kính lỏng, bẻ cong nhẹ hình phía sau",
                11.5f, GlassStyle.TEXT_DIM).apply { setPadding(dpi(14f), dpi(10f), dpi(14f), 0) })
        }

        // Bộ giao diện có sẵn: hình nền cố định, chỉ chọn để dùng (vẫn đổi được chữ ở đệm dưới & kích thước)
        body.addView(sectionLabel("BỘ GIAO DIỆN"), if (GlassStyle.tet) lp(top = 12f, bottom = 4f, w = -2) else lp(top = 18f, bottom = 8f))
        val packs = LinearLayout(this)
        val tAngel = bgTile("Thiên Thần", angel, drumTile(R.drawable.angel_thumb), null) {
            if (!angel) {
                prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
                prefs.setTheme(ThemePresets.ANGEL.id)
                // khe phím hẹp như ảnh mẫu (vẫn chỉnh lại được ở Bố cục bàn phím)
                prefs.putInt(KeyboardPrefs.KEY_GAP, 4)
                refreshCurrent()
            }
        }
        val tTet = bgTile("Tết Nguyên Đán", tet, drumTile(R.drawable.tet_thumb), null) {
            if (!tet) {
                prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
                prefs.setTheme(ThemePresets.TET.id)
                // đệm cao hơn một chút cho kỳ lân & pháo rõ (vẫn chỉnh lại được)
                if (st.bottomPadDp < 16) prefs.putInt(KeyboardPrefs.KEY_BOTTOM_PAD, 16)
                refreshCurrent()
            }
        }
        val tDevil = bgTile("Ác Quỷ", devil, drumTile(R.drawable.devil_thumb), null) {
            if (!devil) {
                prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
                prefs.setTheme(ThemePresets.DEVIL.id)
                prefs.putInt(KeyboardPrefs.KEY_GAP, 4)
                refreshCurrent()
            }
        }
        val tCar = bgTile("Siêu Xe", car, drumTile(R.drawable.car_thumb), null) {
            if (!car) {
                prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
                prefs.setTheme(ThemePresets.CAR.id)
                prefs.putInt(KeyboardPrefs.KEY_GAP, 4)
                refreshCurrent()
            }
        }
        val tNeon = bgTile("Neon", neon, drumTile(R.drawable.neon_thumb), null) {
            if (!neon) {
                prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
                prefs.setTheme(ThemePresets.NEON_PACK.id)
                prefs.putInt(KeyboardPrefs.KEY_GAP, 4)
                refreshCurrent()
            }
        }
        val tXmas = bgTile("Giáng Sinh", xmas, drumTile(R.drawable.xmas_thumb), null) {
            if (!xmas) {
                prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
                prefs.setTheme(ThemePresets.XMAS.id)
                prefs.putInt(KeyboardPrefs.KEY_GAP, 4)
                refreshCurrent()
            }
        }
        val tCute = bgTile("Cute", cute, drumTile(R.drawable.cute_thumb), null) {
            if (!cute) {
                prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
                prefs.setTheme(ThemePresets.CUTE.id)
                prefs.putInt(KeyboardPrefs.KEY_GAP, 4)
                refreshCurrent()
            }
        }
        val tGlass = bgTile("Thủy Tinh", glassRain, drumTile(R.drawable.glass_thumb), null) {
            if (!glassRain) {
                prefs.putBool(KeyboardPrefs.KEY_AUTO_THEME, false)
                prefs.setTheme(ThemePresets.GLASS_RAIN.id)
                prefs.putInt(KeyboardPrefs.KEY_GAP, 4)
                refreshCurrent()
            }
        }
        // lưới 3 cột (mỗi hàng 3 ô) → ô cân đối, thêm bộ mới tự xuống hàng
        listOf(tAngel, tTet, tDevil, tCar, tNeon, tXmas, tCute, tGlass).chunked(3).forEachIndexed { ri, rowTiles ->
            val row = if (ri == 0) packs else LinearLayout(this)
            (rowTiles + List(3 - rowTiles.size) { View(this) }).forEachIndexed { i, v ->
                row.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = if (i == 0) 0 else dpi(5f); marginEnd = if (i == 2) 0 else dpi(5f)
                })
            }
            body.addView(row, lp(top = if (ri == 0) 0f else 10f))
        }
        body.addView(label("Hình nền cố định, không đổi được · vẫn đổi được chữ ở đệm dưới và kích thước", 11.5f, GlassStyle.TEXT_DIM).apply {
            setPadding(dpi(14f), dpi(10f), dpi(14f), 0)
        })

        return withCollapsingPreview(p, placeholder, expandedH)
    }

    /**
     * Thẻ xem trước ở đầu trang. Khi cuộn xuống: thẻ co dần (300 → 150dp), dính ở mép trên,
     * nền kính đậm dần, chữ "Chủ đề" nhỏ hiện trong thẻ (giống hiệu ứng app thời tiết).
     */
    private fun withCollapsingPreview(p: Page, placeholder: View, expandedH: Int): Page {
        // khi thu gọn vẫn đủ to để nhìn rõ bàn phím (trước đây 150dp → quá bé)
        val collapsedH = dpi(220f)
        val frame = FrameLayout(this)
        frame.addView(p.root, FrameLayout.LayoutParams(-1, -1))

        val backing = GradientDrawable().apply { cornerRadius = dp(28f); setColor(ColorUtils.setAlphaComponent(GlassStyle.CARD, 248)) }
        backing.alpha = 0
        // thẻ chặn chạm: bàn phím bên trong chỉ để xem
        val card = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(ev: android.view.MotionEvent) = true
        }.apply {
            background = LayerDrawable(arrayOf(backing, GlassDrawable(this@MainActivity, 28f, 0, 1.2f)))
            clipChildren = true
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(28f))
            }
        }
        val st = s
        val theme = ThemePresets.resolve(this, st)
        val smallTitle = label("Chủ đề", 14f, bold = true).apply { alpha = 0f }
        val bgName = if (ThemePresets.byId(st.themeId).hasFixedBg && !st.autoTheme) "Hình nền cố định" else when (st.bgKind) {
            KeyboardSettings.BG_DRUM -> "Trống đồng"; KeyboardSettings.BG_PHOTO -> "Ảnh của bạn"; else -> "Không nền"
        }
        val caption = label((if (st.autoTheme) "Tự động" else ThemePresets.byId(st.themeId).name) + " · " + bgName,
            11.5f, GlassStyle.TEXT_DIM)
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(18f), dpi(12f), dpi(18f), 0) }
        val headTitle = label("XEM TRƯỚC", 10.5f, GlassStyle.CYAN, true).apply { letterSpacing = 0.08f }
        val titles = FrameLayout(this)
        titles.addView(headTitle); titles.addView(smallTitle)
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(caption)
        card.addView(head, FrameLayout.LayoutParams(-1, -2))

        val preview = buildPreviewKeyboard()
        preview.pivotY = 0f
        card.addView(preview, FrameLayout.LayoutParams(-1, -2).apply { topMargin = dpi(36f) })
        val scrim = topScrim(frame)
        frame.addView(card, FrameLayout.LayoutParams(-1, expandedH).apply {
            leftMargin = dpi(12f); rightMargin = dpi(12f)
        })

        val range = (expandedH - collapsedH).toFloat()
        fun sync() {
            val sy = p.scroll.scrollY.toFloat()
            val pinTop = (insetTop + dpi(8f)).toFloat()
            val natural = placeholder.top - sy
            card.translationY = max(natural, pinTop)
            // Chỉ thu nhỏ sau khi thẻ đã chạm mép trên, và đáy thẻ luôn bám đúng chỗ nội dung bên dưới
            // bắt đầu → không còn khoảng trống giữa thẻ và mục "Tự động sáng / tối".
            val contentTop = natural + expandedH
            val h = (contentTop - card.translationY).toInt().coerceIn(collapsedH, expandedH)
            val t = ((expandedH - h) / range).coerceIn(0f, 1f)
            val lpCard = card.layoutParams
            if (lpCard.height != h) { lpCard.height = h; card.layoutParams = lpCard }
            // bàn phím thu nhỏ vừa thẻ
            val ph = preview.measuredHeight.takeIf { it > 0 } ?: return
            val avail = h - dpi(42f)
            val scale = (avail.toFloat() / ph).coerceIn(0.2f, 1f)
            preview.pivotX = preview.width / 2f
            preview.scaleX = scale; preview.scaleY = scale
            backing.alpha = (255 * t).toInt()
            scrim.alpha = t
            val sh = (card.translationY + h + dpi(20f)).toInt()
            if (scrim.layoutParams.height != sh) { scrim.layoutParams.height = sh; scrim.requestLayout() }
            smallTitle.alpha = t
            headTitle.alpha = 1f - t
            card.invalidate()
        }
        p.scroll.setOnScrollChangeListener { _, _, _, _, _ -> sync() }
        placeholder.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sync() }
        preview.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sync() }
        // trang ngắn vẫn phải cuộn được đủ xa để thẻ thu gọn hết
        p.scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val need = p.scroll.height + (placeholder.top - insetTop - dpi(8f)).coerceAtLeast(0) + range.toInt()
            if (p.body.minimumHeight != need) p.body.post { p.body.minimumHeight = need }
        }
        return Page(frame, p.scroll, p.body, p.sub, p.rebuild, preview)
    }

    /** Ô chọn hình nền (3 cột): ảnh xem trước, tên, dấu ✓ ở góc ảnh khi đang chọn. */
    private fun bgTile(name: String, selected: Boolean, preview: View, onRemove: (() -> Unit)?, onClick: () -> Unit): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GlassDrawable(this@MainActivity, 20f,
                if (selected) ColorUtils.setAlphaComponent(GlassStyle.CYAN, 34) else 0, if (selected) 1.35f else 1f)
            setPadding(dpi(7f), dpi(7f), dpi(7f), dpi(10f))
            setOnClickListener { onClick() }
        }
        val holder = FrameLayout(this)
        holder.addView(preview, FrameLayout.LayoutParams(-1, -2))
        if (selected) holder.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_done)
            imageTintList = android.content.res.ColorStateList.valueOf(GlassStyle.ON_ACCENT)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GlassStyle.CYAN); setStroke(dpi(1.5f), GlassStyle.ON_ACCENT) }
            setPadding(dpi(3f), dpi(3f), dpi(3f), dpi(3f))
        }, FrameLayout.LayoutParams(dpi(22f), dpi(22f), Gravity.TOP or Gravity.END).apply { setMargins(0, dpi(5f), dpi(5f), 0) })
        if (onRemove != null) holder.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            background = LayerDrawable(arrayOf(
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(140, 0, 0, 0)) },
                GlassDrawable(this@MainActivity, 12f, 0, 1.3f),
            ))
            setPadding(dpi(5f), dpi(5f), dpi(5f), dpi(5f))
            contentDescription = "Gỡ ảnh"
            setOnClickListener { onRemove() }
        }, FrameLayout.LayoutParams(dpi(24f), dpi(24f), Gravity.TOP or Gravity.START).apply { setMargins(dpi(5f), dpi(5f), 0, 0) })
        c.addView(holder, lp())
        c.addView(label(name, 13f, if (selected) GlassStyle.TEXT else GlassStyle.TEXT_DIM, selected).apply {
            // tên căn giữa ô; tên dài (Tết Nguyên Đán) xuống 2 dòng thay vì bị cắt
            maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_HORIZONTAL
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setPadding(dpi(2f), dpi(8f), dpi(2f), 0)
        }, LinearLayout.LayoutParams(-1, -2))
        return c
    }

    /** Ảnh trống đồng thu nhỏ cho ô "Trống đồng". */
    private fun drumTile(res: Int = R.drawable.app_bg): View = object : FrameLayout(this) {
        override fun onMeasure(w: Int, h: Int) {
            val width = MeasureSpec.getSize(w)
            super.onMeasure(w, MeasureSpec.makeMeasureSpec((width * 0.62f).toInt(), MeasureSpec.EXACTLY))
        }
    }.apply {
        addView(ImageView(this@MainActivity).apply {
            setImageBitmap(THUMBS[res] ?: runCatching {
                BitmapFactory.decodeResource(resources, res, BitmapFactory.Options().apply { inSampleSize = 2 })
            }.getOrNull()?.also { THUMBS[res] = it })
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12f))
            }
        }, FrameLayout.LayoutParams(-1, -1))
    }

    private fun photoTile(st: KeyboardSettings): View {
        val frame = object : FrameLayout(this) {
            override fun onMeasure(w: Int, h: Int) {
                val width = MeasureSpec.getSize(w)
                super.onMeasure(w, MeasureSpec.makeMeasureSpec((width * 0.62f).toInt(), MeasureSpec.EXACTLY))
            }
        }
        val path = st.bgImagePath
        val thumb = path?.let { runCatching { BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = 8 }) }.getOrNull() }
        if (thumb != null) {
            frame.addView(ImageView(this).apply {
                setImageBitmap(thumb)
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, view.width, view.height, dp(12f))
                }
            }, FrameLayout.LayoutParams(-1, -1))
        } else {
            frame.background = object : android.graphics.drawable.Drawable() {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = dp(1f)
                    pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(4f), dp(4f)), 0f)
                    color = Color.argb(90, 255, 255, 255)
                }
                override fun draw(canvas: Canvas) {
                    val r = RectF(bounds); r.inset(dp(1f), dp(1f))
                    canvas.drawRoundRect(r, dp(12f), dp(12f), paint)
                }
                override fun setAlpha(alpha: Int) = Unit
                override fun setColorFilter(cf: android.graphics.ColorFilter?) = Unit
                @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
            }
            frame.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_add)
                imageTintList = android.content.res.ColorStateList.valueOf(GlassStyle.CYAN)
            }, FrameLayout.LayoutParams(dpi(36f), dpi(36f), Gravity.CENTER))
        }
        return frame
    }

    // ================================================================= trang con

    private fun buildLayoutPage(): Page {
        val p = newPage("Bố cục bàn phím", null, true, true) { buildLayoutPage() }
        val st = s
        var card = section(p.body, "Chế độ")
        segmented(card, listOf("Thường", "Thả nổi"), st.layoutMode.ordinal) {
            prefs.setLayoutMode(LayoutMode.entries[it]); refreshCurrent()
        }
        when (st.layoutMode) {
            LayoutMode.FLOATING -> {
                card = section(p.body, "Thả nổi")
                card.addView(label("Kéo thanh phía trên bàn phím để di chuyển. Bấm nút ⤓ trên thanh để ghim bàn phím lại.",
                    13.5f, GlassStyle.TEXT_DIM).apply { setPadding(dpi(18f), dpi(12f), dpi(18f), dpi(10f)) })
                card.addView(glassButton("Đặt lại vị trí", false) {
                    prefs.setFloatPosition(0, 120)
                    Toast.makeText(this, "Đã đưa bàn phím về giữa", Toast.LENGTH_SHORT).show()
                }, lp(bottom = 10f).apply { marginStart = dpi(14f); marginEnd = dpi(14f) })
            }
            LayoutMode.NORMAL -> Unit
        }
        card = section(p.body, "Kích thước")
        // Sát → phím to, dày; Thưa → khe rộng. Phím luôn giữ tỷ lệ iPhone (chiều cao theo bề rộng).
        sliderRow(card, "Khoảng cách phím", 3, 8, 1, st.keyGapDp, "dp",
            onRelease = { prefs.putInt(KeyboardPrefs.KEY_GAP, it); updatePreview() }) { }
        // Máy màn to / máy tính bảng: nâng cả bàn phím lên (đệm dưới dày hơn); số âm = hạ thấp
        sliderRow(card, "Khoảng đệm dưới", -8, 40, 4, st.bottomPadDp, "dp",
            onRelease = { prefs.putInt(KeyboardPrefs.KEY_BOTTOM_PAD, it); updatePreview() }) { }
        card.addView(label("Máy màn to, máy tính bảng: kéo đệm dưới lên để bàn phím cao hơn, dễ với tay.",
            12.5f, GlassStyle.TEXT_DIM).apply { setPadding(dpi(18f), dpi(2f), dpi(18f), dpi(12f)) })

        card = section(p.body, "Phím")
        switchRow(card, null, "Phím chữ in hoa", "Mặt phím luôn hiện chữ hoa, chữ gõ ra vẫn theo Shift", st.upperLabels) {
            prefs.putBool(KeyboardPrefs.KEY_UPPER_LABELS, it); updatePreview()
        }
        switchRow(card, null, "Hàng số", "Thêm hàng 1–0 phía trên bàn phím chữ", st.numberRow) {
            prefs.putBool(KeyboardPrefs.KEY_NUMBER_ROW, it); updatePreview()
        }
        section(p.body, "Mẹo").addView(label(
            "• Phím giữ tỷ lệ iPhone. Hay bấm nhầm thì kéo Khoảng cách phím về Sát cho phím to hơn\n" +
                "• Nhấn giữ phím chữ để gõ số / ký hiệu, nhấn giữ a e o u i y d để chọn dấu\n" +
                "• Nhấn giữ ☺ để mở cài đặt · Bấm quả địa cầu để đổi VI / EN\n" +
                "• Vuốt ngang trên Space để di con trỏ",
            13f, GlassStyle.TEXT_DIM).apply { setLineSpacing(0f, 1.35f); setPadding(dpi(18f), dpi(12f), dpi(18f), dpi(12f)) })
        return p
    }

    // ================================================================= Chữ ở đệm dưới

    private fun checkMark(on: Boolean) = ImageView(this).apply {
        setImageResource(R.drawable.ic_done)
        imageTintList = android.content.res.ColorStateList.valueOf(GlassStyle.CYAN)
        visibility = if (on) View.VISIBLE else View.INVISIBLE
        layoutParams = LinearLayout.LayoutParams(dpi(22f), dpi(22f))
    }

    /** Dòng chọn 1 trong nhiều (font / màu / icon): cùng kiểu với các dòng cài đặt khác (vạch ngăn, hiệu ứng chạm, dấu ✓). */
    private fun choiceRow(card: LinearLayout, leading: View?, leadingW: Int, title: View, selected: Boolean, onClick: () -> Unit) {
        divider(card)
        val r = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dpi(56f)
            setPadding(dpi(14f), dpi(6f), dpi(14f), dpi(6f))
            val tv = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener { if (!selected) onClick() }
        }
        leading?.let { r.addView(it, LinearLayout.LayoutParams(leadingW, dpi(34f)).apply { marginEnd = dpi(14f) }) }
        r.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(checkMark(selected))
        card.addView(r, lp())
    }

    /** Ô màu tròn (cầu vồng / pha màu vẽ dải màu). */
    private fun colorSwatch(id: String) = View(this).apply {
        val cols = when (id) {
            "gold" -> intArrayOf(0xFFFFF7D6.toInt(), 0xFFF0D690.toInt(), 0xFFD6AE60.toInt())
            "fire" -> intArrayOf(0xFFFFEC96.toInt(), 0xFFFF9F32.toInt(), 0xFFB41E0A.toInt())
            "xmas" -> intArrayOf(0xFFE83A3C.toInt(), 0xFFE83A3C.toInt(), 0xFF40A04C.toInt())
            "cute" -> intArrayOf(0xFFF07AA0.toInt(), 0xFFEC608C.toInt(), 0xFFD44E74.toInt())
            "glass" -> intArrayOf(0xFFFFFFFF.toInt(), 0xFFE6ECF8.toInt(), 0xFFB9C8E6.toInt())
            "neon" -> intArrayOf(0xFFFFAAF0.toInt(), 0xFF9646F0.toInt(), 0xFF6EC8FF.toInt())
            "chrome" -> intArrayOf(0xFFFFC428.toInt(), 0xFFF0F0F0.toInt(), 0xFFC8CDD4.toInt())
            "rainbow" -> intArrayOf(0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFD60A.toInt(), 0xFF34C759.toInt(),
                0xFF00C7FF.toInt(), 0xFF0A84FF.toInt(), 0xFFBF5AF2.toInt())
            "mix" -> intArrayOf(0xFF3CDCFF.toInt(), 0xFFFF465A.toInt(), 0xFFBE64FF.toInt(), 0xFFFFDC3C.toInt())
            "pink" -> intArrayOf(0xFFFF6ED8.toInt(), 0xFFFF6ED8.toInt())
            "blue" -> intArrayOf(0xFF4FB4FF.toInt(), 0xFF4FB4FF.toInt())
            "green" -> intArrayOf(0xFF4BE07A.toInt(), 0xFF4BE07A.toInt())
            "red" -> intArrayOf(0xFFFF5A5A.toInt(), 0xFFFF5A5A.toInt())
            "purple" -> intArrayOf(0xFFB77BFF.toInt(), 0xFFB77BFF.toInt())
            "yellow" -> intArrayOf(0xFFFFD43B.toInt(), 0xFFFFD43B.toInt())
            else -> intArrayOf(Color.WHITE, Color.WHITE)
        }
        background = GradientDrawable(if (id == "gold" || id == "fire") GradientDrawable.Orientation.TOP_BOTTOM else GradientDrawable.Orientation.LEFT_RIGHT, cols).apply {
            shape = GradientDrawable.OVAL
            setStroke(dpi(1f), ColorUtils.setAlphaComponent(GlassStyle.TEXT, 60))
        }
    }

    private fun buildDecoPage(): Page {
        val p = newPage("Chữ ở đệm dưới", null, true, true) { buildDecoPage() }
        val st = s
        var card = section(p.body, "Hiển thị")
        switchRow(card, R.drawable.ic_sparkle, "Hiện chữ ở đệm dưới", "Nằm giữa quả địa cầu và micro, tự co cho vừa", st.decoOn) {
            prefs.putBool(KeyboardPrefs.KEY_DECO_ON, it); updatePreview()
        }

        card = section(p.body, "Nội dung (tên hoặc lời chúc)")
        card.addView(glassField("Vd: A Thưởng Pro", st.decoText, false) { prefs.putString(KeyboardPrefs.KEY_DECO_TEXT, it); updatePreview() }
            .apply { filters = arrayOf(android.text.InputFilter.LengthFilter(40)) },
            lp(top = 10f, bottom = 10f).apply { marginStart = dpi(14f); marginEnd = dpi(14f) })

        // Bộ giao diện (Thiên Thần, Tết, Ác Quỷ, Siêu Xe): kiểu chữ thiết kế sẵn → chỉ đổi nội dung
        val pack = (if (st.autoTheme) null else ThemePresets.byId(st.themeId)).takeIf { it?.packDeco != null }
        if (pack != null) {
            p.body.addView(label("Bộ giao diện \"${pack.name}\" đã có kiểu chữ, màu và hoạ tiết thiết kế sẵn cho đẹp nhất — " +
                "bạn chỉ cần đổi nội dung chữ. Chọn giao diện khác để tự chỉnh font, màu và icon.",
                12.5f, GlassStyle.TEXT_DIM).apply { setLineSpacing(0f, 1.3f); setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(8f)) })
            return p
        }

        card = section(p.body, "Font chữ")
        for ((id, name) in com.vietkey.keyboard.ime.DecoTextView.FONTS) {
            val title = label(name, 20f).apply { typeface = com.vietkey.keyboard.ime.DecoTextView.loadFont(this@MainActivity, id) }
            choiceRow(card, null, 0, title, id == st.decoFont) { prefs.putString(KeyboardPrefs.KEY_DECO_FONT, id); refreshCurrent() }
        }

        card = section(p.body, "Màu chữ")
        for ((id, name) in com.vietkey.keyboard.ime.DecoTextView.COLORS) {
            choiceRow(card, colorSwatch(id), dpi(26f), label(name, 15.5f), id == st.decoColor) {
                prefs.putString(KeyboardPrefs.KEY_DECO_COLOR, id); refreshCurrent()
            }
        }

        card = section(p.body, "Icon hai bên chữ")
        for ((id, name) in com.vietkey.keyboard.ime.DecoTextView.ICONS) {
            val (l, rr) = com.vietkey.keyboard.ime.DecoTextView.icons(id)
            val pics = LinearLayout(this).apply { gravity = Gravity.CENTER }
            if (l == null) pics.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_close)
                imageTintList = android.content.res.ColorStateList.valueOf(GlassStyle.TEXT_DIM)
            }, LinearLayout.LayoutParams(dpi(20f), dpi(20f)))
            else listOf(l, rr).forEach { res ->
                pics.addView(ImageView(this).apply { setImageResource(res!!); scaleType = ImageView.ScaleType.FIT_CENTER },
                    LinearLayout.LayoutParams(dpi(28f), dpi(30f)))
            }
            choiceRow(card, pics, dpi(58f), label(name, 15.5f), id == st.decoIcon) {
                prefs.putString(KeyboardPrefs.KEY_DECO_ICON, id); refreshCurrent()
            }
        }
        return p
    }

    // ================================================================= Thay thế văn bản

    private var shortcutFilter = ""

    private fun buildShortcutsPage(): Page {
        val p = newPage("Thay thế văn bản", null, true, false) { buildShortcutsPage() }
        // nút + vàng ở góc phải tiêu đề
        (p.body.getChildAt(0) as? LinearLayout)?.let { head ->
            head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            head.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_add)
                imageTintList = android.content.res.ColorStateList.valueOf(GlassStyle.ON_ACCENT)
                background = LayerDrawable(arrayOf(
                    GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GlassStyle.VIOLET) },
                    GlassDrawable(this@MainActivity, 21f, 0, 1.2f),
                ))
                setPadding(dpi(9f), dpi(9f), dpi(9f), dpi(9f))
                contentDescription = "Thêm gõ tắt"
                setOnClickListener { showShortcutEditor(null, null) }
            }, LinearLayout.LayoutParams(dpi(42f), dpi(42f)))
        }
        val search = glassField("Tìm kiếm", shortcutFilter, false, null).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = dpi(10f)
            compoundDrawablesRelative[0]?.setTint(GlassStyle.TEXT_DIM)
        }
        p.body.addView(search, lp(top = 6f, bottom = 4f))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.body.addView(list, lp())
        p.body.addView(label("Gõ phím tắt rồi bấm Space để bung thành cụm từ. Bấm Xóa ngay sau đó để trả lại chữ đã gõ.\n" +
            "Chạm một dòng để sửa, vuốt sang trái để xoá.", 11.5f, GlassStyle.TEXT_DIM).apply {
            setLineSpacing(0f, 1.3f); setPadding(dpi(14f), dpi(14f), dpi(14f), 0)
        })
        fun render() {
            list.removeAllViews()
            val q = Dictionary.removeDiacritics(shortcutFilter.trim())
            val items = s.shortcuts.entries
                .filter { q.isEmpty() || Dictionary.removeDiacritics(it.key).contains(q) || Dictionary.removeDiacritics(it.value).contains(q) }
                .sortedBy { it.key.lowercase() }
            if (items.isEmpty()) {
                list.addView(label(if (q.isEmpty()) "Chưa có gõ tắt nào. Bấm + để thêm." else "Không tìm thấy \"$shortcutFilter\"",
                    14f, GlassStyle.TEXT_DIM).apply { gravity = Gravity.CENTER; setPadding(0, dpi(28f), 0, dpi(10f)) }, lp())
                return
            }
            items.groupBy { Dictionary.removeDiacritics(it.key.take(1)).uppercase().ifEmpty { "#" } }.forEach { (letter, group) ->
                val card = section(list, letter)
                group.forEach { (k, v) -> shortcutRow(card, k, v) }
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(e: Editable?) { shortcutFilter = e?.toString().orEmpty(); render() }
        })
        render()
        return p
    }

    /** Một dòng gõ tắt: chạm để sửa, vuốt sang trái để xoá (có nút hoàn tác). */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun shortcutRow(card: LinearLayout, key: String, value: String) {
        divider(card)
        val r = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dpi(54f)
            setPadding(dpi(18f), dpi(8f), dpi(18f), dpi(8f))
        }
        r.addView(label(key, 15.5f, bold = true), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dpi(16f) })
        r.addView(label(value, 14.5f, GlassStyle.TEXT_DIM).apply {
            gravity = Gravity.END; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        var downX = 0f
        var dragging = false
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        r.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; dragging = false; v.isPressed = true; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    if (!dragging && dx < -slop) { dragging = true; v.parent?.requestDisallowInterceptTouchEvent(true) }
                    if (dragging) { v.translationX = dx.coerceAtMost(0f); v.alpha = 1f + dx.coerceAtMost(0f) / v.width }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    if (dragging) {
                        if (-v.translationX > v.width * 0.35f && e.actionMasked == MotionEvent.ACTION_UP) {
                            v.animate().translationX(-v.width.toFloat()).alpha(0f).setDuration(160).withEndAction {
                                deleteShortcut(key, value)
                            }.start()
                        } else v.animate().translationX(0f).alpha(1f).setDuration(160).start()
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) showShortcutEditor(key, value)
                    true
                }
                else -> false
            }
        }
        card.addView(r, lp())
    }

    private fun deleteShortcut(key: String, value: String) {
        val m = LinkedHashMap(s.shortcuts); m.remove(key)
        prefs.saveShortcuts(m)
        refreshCurrent()
        com.google.android.material.snackbar.Snackbar.make(rootFrame, "Đã xoá \"$key\"", 4000)
            .setAction("Hoàn tác") {
                val back = LinkedHashMap(s.shortcuts); back[key] = value
                prefs.saveShortcuts(back); refreshCurrent()
            }.show()
    }

    /** Bảng thêm / sửa gõ tắt ([key] = null là thêm mới). */
    private fun showShortcutEditor(key: String?, value: String?) {
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = LayerDrawable(arrayOf(
                GradientDrawable().apply { cornerRadius = dp(30f); setColor(ColorUtils.setAlphaComponent(GlassStyle.CARD, 242)) },
                GlassDrawable(this@MainActivity, 30f, 0, 1.4f),
            ))
            setPadding(dpi(22f), dpi(14f), dpi(22f), dpi(22f))
        }
        panel.addView(View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(3f); setColor(Color.argb(90, 255, 255, 255)) }
        }, LinearLayout.LayoutParams(dpi(44f), dpi(5f)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dpi(16f) })
        panel.addView(label(if (key == null) "Thêm gõ tắt" else "Sửa gõ tắt", 20f, bold = true))
        panel.addView(label("CỤM TỪ", 11.5f, GlassStyle.CYAN, true).apply { letterSpacing = 0.08f }, lp(top = 16f, bottom = 6f))
        val phrase = glassField("Ví dụ: nói chuyện", value.orEmpty(), true, null)
        panel.addView(phrase, lp())
        panel.addView(label("GÕ TẮT", 11.5f, GlassStyle.CYAN, true).apply { letterSpacing = 0.08f }, lp(top = 14f, bottom = 6f))
        val shortcut = glassField("Ví dụ: nch", key.orEmpty(), false, null).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        }
        panel.addView(shortcut, lp())
        val err = label("", 12.5f, GlassStyle.PINK)
        panel.addView(err, lp(top = 6f))
        val buttons = LinearLayout(this)
        val left = if (key == null) glassButton("Huỷ", false) { dialog.dismiss() }
        else glassButton("Xoá", false) { dialog.dismiss(); deleteShortcut(key, value.orEmpty()) }
        val save = glassButton("Lưu", true) {
            val k = shortcut.text.toString().trim()
            val v = phrase.text.toString().trim()
            val m = LinkedHashMap(s.shortcuts)
            when {
                v.isEmpty() -> err.text = "Hãy nhập cụm từ"
                !TextShortcuts.validKey(k) -> err.text = "Gõ tắt cần 1–20 ký tự, không có dấu cách"
                k != key && m.keys.any { it.equals(k, ignoreCase = true) } -> err.text = "Gõ tắt \"$k\" đã có"
                else -> {
                    if (key != null) m.remove(key)
                    m[k] = v
                    prefs.saveShortcuts(m)
                    dialog.dismiss()
                    refreshCurrent()
                }
            }
        }
        buttons.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dpi(7f) })
        buttons.addView(save, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dpi(7f) })
        panel.addView(buttons, lp(top = 12f))

        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(panel)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.55f)
            @Suppress("DEPRECATION")
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
        dialog.show()
        (if (key == null) phrase else shortcut).requestFocus()
    }

    private fun buildSoundPage(): Page {
        val p = newPage("Âm thanh và rung", null, true, false) { buildSoundPage() }
        val st = s
        feedback.hapticStrength = st.hapticStrength
        feedback.soundVolume = st.soundVolume / 100f
        feedback.soundWhenSilent = st.soundWhenSilent

        val vib = section(p.body, "Rung")
        switchRow(vib, null, "Rung khi nhấn phím", "Rung cả khi máy tắt \"Rung khi chạm\"", st.haptic) {
            prefs.putBool(KeyboardPrefs.KEY_HAPTIC, it)
            if (it) feedback.preview(haptic = true, sound = false)
        }
        segmented(vib, listOf("Nhẹ", "Vừa", "Mạnh"), st.hapticStrength) {
            prefs.putInt(KeyboardPrefs.KEY_HAPTIC_STRENGTH, it)
            feedback.hapticStrength = it
            feedback.preview(haptic = true, sound = false)
            refreshCurrent()
        }

        val snd = section(p.body, "Âm thanh")
        switchRow(snd, null, "Tiếng gõ phím", "Tiếng riêng cho phím chữ, Xóa và Space", st.sound) {
            prefs.putBool(KeyboardPrefs.KEY_SOUND, it)
            if (it) feedback.preview(haptic = false, sound = true)
        }
        sliderRow(snd, "Âm lượng", 0, 100, 5, st.soundVolume, "%",
            onRelease = {
                prefs.putInt(KeyboardPrefs.KEY_SOUND_VOLUME, it)
                feedback.soundVolume = it / 100f
                feedback.preview(haptic = false, sound = true)
            }) {}
        switchRow(snd, null, "Phát cả khi máy để rung", "Tắt (như iPhone): máy im lặng / rung thì bàn phím không có tiếng", st.soundWhenSilent) {
            prefs.putBool(KeyboardPrefs.KEY_SOUND_SILENT, it)
            feedback.soundWhenSilent = it
        }
        snd.addView(label("Như iPhone: tiếng \"tách\" cho phím chữ, tiếng riêng cho Xóa và Space / Enter. Tiếng theo âm lượng Media của máy.", 11.5f, GlassStyle.TEXT_DIM).apply {
            setPadding(dpi(18f), dpi(4f), dpi(18f), dpi(12f))
        })
        return p
    }

    private fun buildTypingPage(): Page {
        val p = newPage("Kiểu gõ", null, true, false) { buildTypingPage() }
        val st = s
        val card = section(p.body, "Tiếng Việt")
        switchRow(card, null, "Gõ tiếng Việt", "Tắt để gõ tiếng Anh. Cũng đổi được bằng nút VI/EN", st.telex) {
            prefs.setTelex(it)
        }
        segmented(card, listOf("Telex", "VNI"), if (st.vni) 1 else 0) {
            prefs.putBool(KeyboardPrefs.KEY_VNI, it == 1)
            refreshCurrent()
        }
        switchRow(card, null, "Đặt dấu kiểu mới", "oà, uý, khoẻ thay vì òa, úy, khỏe", st.modernTone) {
            prefs.putBool(KeyboardPrefs.KEY_MODERN_TONE, it)
        }
        section(p.body, if (st.vni) "Quy tắc VNI" else "Quy tắc Telex").addView(label(
            if (st.vni) "1 sắc · 2 huyền · 3 hỏi · 4 ngã · 5 nặng · 0 xóa dấu\n" +
                "6 mũ (â ê ô) · 7 móc (ơ ư) · 8 trăng (ă) · 9 đ\n" +
                "Gõ lặp số để trả lại chữ số (a11 → a1). Hàng số luôn hiện\n" +
                "Nhấn giữ a, e, o, u, i, y, d để chọn nhanh dấu"
            else "s sắc · f huyền · r hỏi · x ngã · j nặng · z xóa dấu\n" +
                "aa â · aw ă · ee ê · oo ô · ow ơ · uw ư · w ư · dd đ\n" +
                "Gõ lặp phím dấu để trả lại chữ gốc (ass → as)\n" +
                "Nhấn giữ a, e, o, u, i, y, d để chọn nhanh dấu",
            13.5f, GlassStyle.TEXT_DIM).apply { setLineSpacing(0f, 1.35f); setPadding(dpi(18f), dpi(12f), dpi(18f), dpi(12f)) })
        return p
    }

    // ================================================================= bàn phím xem trước

    private var previewMode = KeyboardMode.ALPHA
    private var previewShift = ShiftState.OFF
    private var previewEmojiPage = 0

    private fun buildPreviewKeyboard(): KeyboardRootView {
        val preview = layoutInflater.inflate(R.layout.keyboard_root, null) as KeyboardRootView
        preview.setPreviewMode(true)
        preview.keyboardView.listener = object : KeyboardView.Listener {
            override fun onKeyDown(key: Key) = feedback.onKeyDown(key)
            override fun onKey(key: Key) {
                when (key.type) {
                    KeyType.SHIFT -> {
                        previewShift = if (previewShift == ShiftState.OFF) ShiftState.SHIFT else ShiftState.OFF
                        preview.keyboardView.shiftState = previewShift
                    }
                    KeyType.MODE -> {
                        previewMode = when (key.code) {
                            KeyCodes.MODE_SYMBOLS -> KeyboardMode.SYMBOLS
                            KeyCodes.MODE_SYMBOLS2 -> KeyboardMode.SYMBOLS2
                            else -> KeyboardMode.ALPHA
                        }
                        renderPreview(preview)
                    }
                    KeyType.EMOJI -> {
                        previewMode = if (previewMode == KeyboardMode.EMOJI) KeyboardMode.ALPHA else KeyboardMode.EMOJI
                        renderPreview(preview)
                    }
                    KeyType.EMOJI_NAV -> {
                        val n = KeyboardLayouts.EMOJI_PAGES.size
                        previewEmojiPage = (previewEmojiPage + if (key.code == KeyCodes.EMOJI_NEXT) 1 else n - 1) % n
                        renderPreview(preview)
                    }
                    else -> Unit
                }
            }
            override fun onLongPressText(text: String) = Unit
            override fun onSpaceLongPress() = Unit
            override fun onCursorMove(steps: Int) = Unit
        }
        preview.toolbarListener = object : KeyboardRootView.ToolbarListener {
            override fun onSettingsClicked() = Unit
            override fun onEmojiClicked() {
                previewMode = if (previewMode == KeyboardMode.EMOJI) KeyboardMode.ALPHA else KeyboardMode.EMOJI
                renderPreview(preview)
            }
            override fun onTelexClicked() = Unit
            override fun onSuggestionClicked(text: String) = Unit
        }
        applyPreview(preview)
        return preview
    }

    private fun applyPreview(preview: KeyboardRootView) {
        val st = s
        feedback.hapticEnabled = st.haptic
        feedback.soundEnabled = st.sound
        feedback.hapticStrength = st.hapticStrength
        feedback.soundVolume = st.soundVolume / 100f
        feedback.soundWhenSilent = st.soundWhenSilent
        preview.applySettings(ThemePresets.resolve(this, st), st)
        preview.setTelexState(st.telex)
        preview.setSuggestions(listOf("Tiếng", "Việt", "tiếp"))
        renderPreview(preview)
    }

    private fun renderPreview(preview: KeyboardRootView) {
        val st = s
        val label = st.spaceLabel
        val ios = st.iosBottomRow
        preview.keyboardView.keyboard = when (previewMode) {
            KeyboardMode.ALPHA -> KeyboardLayouts.alpha(st.numberRow, label, ios)
            KeyboardMode.SYMBOLS -> KeyboardLayouts.symbols(label, ios)
            KeyboardMode.SYMBOLS2 -> KeyboardLayouts.symbols2(label, ios)
            KeyboardMode.EMOJI -> KeyboardLayouts.emoji(previewEmojiPage)
        }
        preview.keyboardView.shiftState = if (previewMode == KeyboardMode.ALPHA) previewShift else ShiftState.OFF
    }

    private fun updatePreview() {
        stack.lastOrNull()?.preview?.let { applyPreview(it) }
    }

    // ================================================================= ảnh nền

    private fun importBackground(uri: Uri) {
        Toast.makeText(this, "Đang xử lý ảnh…", Toast.LENGTH_SHORT).show()
        Thread {
            val path = runCatching {
                val bmp = decodeScaled(uri, 1440)
                val file = File(filesDir, "keyboard_background.jpg")
                FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                file.absolutePath
            }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (path == null) Toast.makeText(this, "Không đọc được ảnh này", Toast.LENGTH_SHORT).show()
                else { prefs.setBackgroundImage(path); prefs.setBgKind(KeyboardSettings.BG_PHOTO); if (currentTab == 0 && stack.size == 1) refreshCurrent() }
            }
        }.start()
    }

    private fun decodeScaled(uri: Uri, maxSize: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                val longest = max(info.size.width, info.size.height)
                if (longest > maxSize) {
                    val scale = maxSize.toFloat() / longest
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSize) sample *= 2
        return contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("decode failed")
    }

    // ================================================================= cập nhật

    private fun autoCheckUpdate() {
        val last = prefs.sp.getLong("last_update_check", 0L)
        if (System.currentTimeMillis() - last > 6 * 3600_000L) checkUpdate(manual = false)
    }

    private fun checkUpdate(manual: Boolean) {
        if (checkingUpdate) return
        checkingUpdate = true
        if (manual && currentTab == 1 && stack.size == 1) refreshCurrent()
        Thread {
            val result = UpdateChecker.check()
            val rel = (result as? UpdateChecker.Check.Found)?.release
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                checkingUpdate = false
                prefs.sp.edit().putLong("last_update_check", System.currentTimeMillis()).apply()
                if (rel != null) latestRelease = rel
                val newer = rel != null && rel.versionCode > UpdateChecker.currentVersionCode(this)
                if (currentTab == 1 && stack.size == 1) refreshCurrent()
                when {
                    newer && manual -> showUpdateSheet(rel!!)
                    newer && System.currentTimeMillis() - prefs.sp.getLong("last_update_prompt", 0L) > 6 * 3600_000L -> {
                        prefs.sp.edit().putLong("last_update_prompt", System.currentTimeMillis()).apply()
                        showUpdateSheet(rel!!)
                    }
                    manual && result is UpdateChecker.Check.Failed -> Toast.makeText(this, "Không kiểm tra được, hãy thử lại khi có mạng", Toast.LENGTH_SHORT).show()
                    manual -> Toast.makeText(this, "Bạn đang dùng bản mới nhất", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    /** Bảng kính trượt lên: có gì mới, tải xuống, cài đặt. */
    private fun showUpdateSheet(rel: UpdateChecker.Release) {
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = LayerDrawable(arrayOf(
                GradientDrawable().apply { cornerRadius = dp(30f); setColor(ColorUtils.setAlphaComponent(GlassStyle.CARD, 240)) },
                GlassDrawable(this@MainActivity, 30f, 0, 1.4f),
            ))
            setPadding(dpi(22f), dpi(14f), dpi(22f), dpi(22f) + insetBottom)
        }
        panel.addView(View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(3f); setColor(Color.argb(90, 255, 255, 255)) }
        }, LinearLayout.LayoutParams(dpi(44f), dpi(5f)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dpi(16f) })
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(iconChip(R.drawable.ic_refresh), LinearLayout.LayoutParams(dpi(40f), dpi(40f)).apply { marginEnd = dpi(14f) })
        val ht = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ht.addView(label("Cập nhật Vie-KeyBoard", 20f, bold = true))
        ht.addView(label("${UpdateChecker.currentVersionName(this)}  →  ${rel.versionName}", 13.5f, GlassStyle.CYAN))
        head.addView(ht)
        panel.addView(head)
        panel.addView(label("CÓ GÌ MỚI", 11.5f, GlassStyle.CYAN, true).apply { letterSpacing = 0.08f }, lp(top = 18f, bottom = 8f))
        panel.addView(label(rel.notes.ifBlank { "Cải thiện & sửa lỗi." }, 14f).apply {
            background = GlassDrawable(this@MainActivity, 18f)
            setPadding(dpi(16f), dpi(12f), dpi(16f), dpi(12f))
            setLineSpacing(0f, 1.3f)
            maxLines = 8
        }, lp())
        val status = label("Dung lượng ${"%.1f".format(rel.sizeBytes / 1048576f)} MB", 13f, GlassStyle.TEXT_DIM)
        panel.addView(status, lp(top = 16f, bottom = 6f))
        val bar = ProgressBarView()
        panel.addView(bar, LinearLayout.LayoutParams(-1, dpi(8f)))
        val buttons = LinearLayout(this)
        val later = glassButton("Để sau", false) { dialog.dismiss() }
        val go = glassButton("Cập nhật ngay", true) {}
        buttons.addView(later, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dpi(7f) })
        buttons.addView(go, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dpi(7f) })
        panel.addView(buttons, lp(top = 18f))

        go.setOnClickListener {
            go.isEnabled = false; go.alpha = 0.6f
            status.text = "Đang tải…"
            Thread {
                val file = runCatching {
                    UpdateChecker.download(this, rel) { done, total ->
                        runOnUiThread {
                            bar.progress = if (total > 0) done.toFloat() / total else 0f
                            status.text = "Đang tải… ${"%.1f".format(done / 1048576f)} / ${"%.1f".format(total / 1048576f)} MB"
                        }
                    }
                }.getOrNull()
                runOnUiThread {
                    if (file == null) {
                        status.text = "Tải thất bại, hãy thử lại"
                        go.isEnabled = true; go.alpha = 1f
                        return@runOnUiThread
                    }
                    status.text = "Đã tải xong"
                    dialog.dismiss()
                    if (UpdateChecker.canInstall(this)) {
                        UpdateChecker.install(this, file)
                    } else {
                        pendingInstall = file
                        Toast.makeText(this, "Cho phép Vie-KeyBoard cài ứng dụng, rồi quay lại", Toast.LENGTH_LONG).show()
                        UpdateChecker.requestInstallPermission(this)
                    }
                }
            }.start()
        }

        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(panel)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.55f)
        }
        dialog.show()
    }

    /** Thanh tiến độ gradient tím → cyan. */
    private inner class ProgressBarView : View(this@MainActivity) {
        var progress = 0f
            set(v) { field = v.coerceIn(0f, 1f); invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            r.set(0f, 0f, width.toFloat(), h)
            paint.shader = null
            paint.color = Color.argb(28, 255, 255, 255)
            canvas.drawRoundRect(r, h / 2, h / 2, paint)
            if (progress > 0f) {
                r.right = width * progress
                paint.color = Color.WHITE
                paint.shader = LinearGradient(0f, 0f, r.right, 0f, GlassStyle.VIOLET, GlassStyle.CYAN, Shader.TileMode.CLAMP)
                canvas.drawRoundRect(r, h / 2, h / 2, paint)
            }
        }
    }

    companion object {
        /** Giao diện app mặc định từ bản 1.0.40: Tết 2027 (người đã tự chọn Trống đồng / Đơn giản giữ lựa chọn của mình). */
        const val APP_STYLE_TET = "tet2027"
        /** Ảnh xem trước các bộ giao diện đã giải nén (nhỏ) → dựng lại trang Chủ đề không phải giải nén lại. */
        private val THUMBS = HashMap<Int, android.graphics.Bitmap>()
        /** Bàn phím mở app kèm cờ này khi cần xin quyền micro. */
        const val EXTRA_REQUEST_MIC = "request_mic"
    }
}
