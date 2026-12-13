package com.vietkey.keyboard

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.vietkey.keyboard.ime.VietKeyIME
import com.vietkey.keyboard.util.applySystemBarsPadding

/**
 * Màn hình chính: hướng dẫn 2 bước bật bàn phím + ô gõ thử.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var step1Status: TextView
    private lateinit var step2Status: TextView
    private lateinit var btnEnable: MaterialButton
    private lateinit var btnSelect: MaterialButton

    private val imm by lazy { getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<android.view.View>(R.id.main_root).applySystemBarsPadding()

        step1Status = findViewById(R.id.step1_status)
        step2Status = findViewById(R.id.step2_status)
        btnEnable = findViewById(R.id.btn_enable)
        btnSelect = findViewById(R.id.btn_select)

        val versionName = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()
        findViewById<TextView>(R.id.version_label).text = "Phiên bản ${versionName ?: "?"}"

        // Bước 1: mở cài đặt hệ thống để bật bàn phím
        btnEnable.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }

        // Bước 2: hiện hộp chọn bàn phím mặc định
        btnSelect.setOnClickListener {
            if (!isKeyboardEnabled()) {
                Toast.makeText(this, R.string.step2_need_step1, Toast.LENGTH_SHORT).show()
            } else {
                imm.showInputMethodPicker()
            }
        }

        findViewById<MaterialButton>(R.id.btn_customize).setOnClickListener {
            startActivity(Intent(this, ThemeCustomizerActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    /** Hộp chọn bàn phím đóng lại → cửa sổ lấy lại focus → cập nhật trạng thái. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshStatus()
    }

    private fun isKeyboardEnabled(): Boolean =
        imm.enabledInputMethodList.any { it.packageName == packageName }

    private fun isKeyboardDefault(): Boolean {
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?: return false
        val mine = ComponentName(this, VietKeyIME::class.java)
        return ComponentName.unflattenFromString(current) == mine
    }

    private fun refreshStatus() {
        val enabled = isKeyboardEnabled()
        val isDefault = enabled && isKeyboardDefault()
        setStatus(step1Status, enabled)
        setStatus(step2Status, isDefault)
        btnSelect.isEnabled = enabled
    }

    private fun setStatus(view: TextView, done: Boolean) {
        view.setText(if (done) R.string.status_done else R.string.status_pending)
        view.setTextColor(
            if (done) 0xFF2E9E5B.toInt() else 0xFFE0883A.toInt()
        )
    }
}
