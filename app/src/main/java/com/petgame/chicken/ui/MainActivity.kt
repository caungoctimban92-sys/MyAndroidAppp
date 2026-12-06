package com.petgame.chicken.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.os.Bundle
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Toast
import androidx.activity.viewModels
import androidx.annotation.ColorRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.petgame.chicken.R
import com.petgame.chicken.databinding.ActivityMainBinding
import com.petgame.chicken.domain.GameConfig
import com.petgame.chicken.domain.PetEngine
import com.petgame.chicken.domain.PetState
import com.petgame.chicken.domain.PetStatus
import com.petgame.chicken.domain.Stage
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * ============================================================
 *  LỚP GIAO DIỆN
 * ============================================================
 * Activity chỉ làm 3 việc:
 *  1. Báo vòng đời (onResume / onPause / onStop) cho ViewModel.
 *  2. Chuyển sự kiện bấm nút thành lời gọi feed()/sleep()/clean().
 *  3. Vẽ lại màn hình mỗi khi PetState thay đổi (hàm render).
 * Không có công thức game nào ở đây.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: PetViewModel by viewModels()

    private var idleAnimator: ObjectAnimator? = null
    private var currentStage: Stage? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemBarInsets()
        setupButtons()
        observeViewModel()
        startIdleAnimation()
    }

    // ---------------- Vòng đời -> Offline Time Engine ----------------

    override fun onResume() {
        super.onResume()
        viewModel.onAppResumed()    // đọc last_exit_timestamp + bù giờ offline
    }

    override fun onPause() {
        viewModel.onAppPaused()     // lưu trạng thái + last_exit_timestamp
        super.onPause()
    }

    override fun onStop() {
        viewModel.onAppPaused()     // gọi lại an toàn (đã chặn gọi trùng bên trong)
        super.onStop()
    }

    // ---------------- Thiết lập ----------------

    /** Android 15 bật edge-to-edge mặc định: đẩy nội dung tránh thanh trạng thái/điều hướng. */
    private fun applySystemBarInsets() {
        val basePadding = binding.rootContent.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContent) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(
                top = basePadding + bars.top,
                bottom = basePadding + bars.bottom,
                left = basePadding + bars.left,
                right = basePadding + bars.right,
            )
            insets
        }
    }

    private fun setupButtons() = with(binding) {
        btnFeed.setOnClickListener { viewModel.feed(); bounce() }
        btnSleep.setOnClickListener { viewModel.sleep() }
        btnClean.setOnClickListener { viewModel.clean(); bounce() }
        imgPet.setOnClickListener { bounce() }

        switchFast.isChecked = viewModel.fastMode.value
        switchFast.setOnCheckedChangeListener { _, checked -> viewModel.setFastMode(checked) }
        btnReset.setOnClickListener { viewModel.resetGame() }
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect { render(it) } }
                launch {
                    viewModel.messages.collect { msg ->
                        if (msg.isNotBlank()) Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // ---------------- Vẽ màn hình ----------------

    private fun render(s: PetState) = with(binding) {
        // 1. Hình theo giai đoạn
        if (s.stage != currentStage) {
            imgPet.setImageResource(
                when (s.stage) {
                    Stage.EGG -> R.drawable.chicken_egg
                    Stage.BABY -> R.drawable.chicken_baby_idle
                    Stage.ADULT -> R.drawable.chicken_adult_idle
                }
            )
            if (currentStage != null) bounce()   // hiệu ứng khi nở / lớn lên
            currentStage = s.stage
        }

        // 2. Hiệu ứng trạng thái: ngủ thì mờ, ốm thì ngả xanh xám
        imgPet.alpha = if (s.isSleeping) 0.75f else 1f
        imgPet.colorFilter = if (s.isSick) sickFilter else null
        txtZzz.visibility = if (s.isSleeping) android.view.View.VISIBLE else android.view.View.GONE

        // 3. Tiêu đề + chip trạng thái
        txtStage.text = when (s.stage) {
            Stage.EGG -> "🥚 Trứng"
            Stage.BABY -> "🐣 Gà con"
            Stage.ADULT -> "🐔 Gà trưởng thành"
        }
        val (statusText, statusColor) = when {
            s.status == PetStatus.INCUBATING -> "Đang ấp" to R.color.status_egg
            s.status == PetStatus.SICK -> "Bị ốm 🤒" to R.color.status_sick
            s.status == PetStatus.SLEEPING -> "Đang ngủ" to R.color.status_sleep
            PetEngine.isInDanger(s) -> "Cần chăm sóc!" to R.color.status_warn
            else -> "Khỏe mạnh" to R.color.status_ok
        }
        txtStatus.text = statusText
        txtStatus.backgroundTintList = ColorStateList.valueOf(color(statusColor))

        // 4. Tuổi + tăng trưởng
        txtAge.text = "Tuổi: ${formatAge(s.ageMs)}"

        // 5. Ba chỉ số chính
        setStat(lblHunger, barHunger, "🍗 Đói (no)", s.hunger)
        setStat(lblEnergy, barEnergy, "⚡ Năng lượng", s.energy)
        setStat(lblHygiene, barHygiene, "🧼 Vệ sinh", s.hygiene)

        // 6. Thanh tăng trưởng: trứng hiển thị tiến độ ấp
        if (s.stage == Stage.EGG) {
            val pct = (s.ageMs * 100f / GameConfig.EGG_HATCH_MS).coerceIn(0f, 100f)
            lblGrowth.text = "🌱 Tiến độ nở: ${pct.roundToInt()}%"
            barGrowth.progress = pct.roundToInt()
        } else {
            val label = if (s.stage == Stage.BABY) "Tăng trưởng → trưởng thành" else "Tăng trưởng (giai đoạn sau)"
            lblGrowth.text = "🌱 $label: ${s.growthPoints.roundToInt()}%"
            barGrowth.progress = s.growthPoints.roundToInt()
        }

        // 7. Nút bấm
        val careEnabled = s.stage != Stage.EGG
        btnFeed.isEnabled = careEnabled && !s.isSleeping
        btnClean.isEnabled = careEnabled && !s.isSleeping
        btnSleep.isEnabled = careEnabled
        btnSleep.setText(if (s.isSleeping) R.string.wake else R.string.sleep)
    }

    private fun setStat(label: android.widget.TextView, bar: android.widget.ProgressBar, name: String, value: Float) {
        val v = value.roundToInt()
        label.text = "$name: $v"
        bar.progress = v
    }

    private fun formatAge(ms: Long): String {
        val totalMin = ms / 60_000L
        val days = totalMin / (60 * 24)
        val hours = (totalMin / 60) % 24
        val mins = totalMin % 60
        return buildString {
            if (days > 0) append("$days ngày ")
            if (days > 0 || hours > 0) append("$hours giờ ")
            append("$mins phút")
        }
    }

    // ---------------- Hoạt ảnh nhỏ ----------------

    /** Gà nhún nhẹ lên xuống liên tục (idle). */
    private fun startIdleAnimation() {
        idleAnimator = ObjectAnimator.ofFloat(binding.imgPet, "translationY", 0f, -12f).apply {
            duration = 900
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    /** Nảy lên một cái khi được chăm sóc/chạm vào. */
    private fun bounce() {
        binding.imgPet.animate().cancel()
        binding.imgPet.scaleX = 1f
        binding.imgPet.scaleY = 1f
        binding.imgPet.animate().scaleX(1.12f).scaleY(0.9f).setDuration(120).withEndAction {
            binding.imgPet.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        }.start()
    }

    override fun onDestroy() {
        idleAnimator?.cancel()
        super.onDestroy()
    }

    private fun color(@ColorRes id: Int) = ContextCompat.getColor(this, id)

    private val sickFilter by lazy {
        // Giảm bão hòa + ngả xanh lá -> trông "xanh xao"
        val m = ColorMatrix().apply { setSaturation(0.35f) }
        m.postConcat(ColorMatrix(floatArrayOf(
            0.9f, 0f, 0f, 0f, 0f,
            0f, 1.05f, 0f, 0f, 10f,
            0f, 0f, 0.9f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )))
        ColorMatrixColorFilter(m)
    }
}
