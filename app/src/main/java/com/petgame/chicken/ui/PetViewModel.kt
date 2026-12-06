package com.petgame.chicken.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.petgame.chicken.data.PetRepository
import com.petgame.chicken.domain.ActionResult
import com.petgame.chicken.domain.GameConfig
import com.petgame.chicken.domain.PetEngine
import com.petgame.chicken.domain.PetState
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * ============================================================
 *  CẦU NỐI giữa LOGIC (PetEngine + PetRepository) và GIAO DIỆN (MainActivity)
 * ============================================================
 * - Giữ trạng thái hiện tại trong StateFlow để Activity quan sát.
 * - Điều phối vòng đời: onAppResumed() bù giờ offline + bật tick; onAppPaused() lưu + tắt tick.
 * - Không chứa công thức tính toán nào: mọi công thức nằm trong PetEngine.
 */
class PetViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = PetRepository(app)

    private val _state = MutableStateFlow(PetState())
    val state: StateFlow<PetState> = _state.asStateFlow()

    private val _fastMode = MutableStateFlow(repo.fastMode)
    val fastMode: StateFlow<Boolean> = _fastMode.asStateFlow()

    /** Sự kiện một lần (Toast/thông báo). */
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var tickJob: Job? = null
    private var lastTickRealtime = 0L
    private var isRunning = false

    private val timeScale: Long
        get() = if (_fastMode.value) GameConfig.DEBUG_TIME_SCALE else 1L

    // ------------------------------------------------------------------
    //  Vòng đời
    // ------------------------------------------------------------------

    /** Gọi từ onResume: đọc last_exit_timestamp, bù thời gian offline, bắt đầu tick. */
    fun onAppResumed() {
        if (isRunning) return
        isRunning = true

        val snapshot = repo.load()
        val now = System.currentTimeMillis()
        val elapsed = PetEngine.elapsedSince(snapshot.lastExitTimestamp, now, timeScale)
        val before = snapshot.state
        val after = PetEngine.simulate(before, elapsed)
        _state.value = after
        repo.save(after, now)

        if (elapsed >= 60_000L) {
            _messages.trySend(buildOfflineReport(elapsed, before, after))
        }
        startTicking()
    }

    /** Gọi từ onPause/onStop: chốt thời gian tới hiện tại và lưu last_exit_timestamp. */
    fun onAppPaused() {
        if (!isRunning) return
        isRunning = false
        tickJob?.cancel()
        advanceToNow()
        repo.save(_state.value, System.currentTimeMillis())
    }

    // ------------------------------------------------------------------
    //  Tick khi app đang mở (mỗi giây)
    // ------------------------------------------------------------------

    private fun startTicking() {
        tickJob?.cancel()
        lastTickRealtime = SystemClock.elapsedRealtime()
        tickJob = viewModelScope.launch {
            var secondsSinceSave = 0
            while (isActive) {
                delay(1_000L)
                advanceToNow()
                // Lưu định kỳ 15s/lần phòng trường hợp app bị kill đột ngột
                if (++secondsSinceSave >= 15) {
                    secondsSinceSave = 0
                    repo.save(_state.value)
                }
            }
        }
    }

    /** Dùng đồng hồ đơn điệu (elapsedRealtime) cho tick online để không bị ảnh hưởng khi đổi giờ máy. */
    private fun advanceToNow() {
        val nowRt = SystemClock.elapsedRealtime()
        val delta = (nowRt - lastTickRealtime).coerceAtLeast(0L)
        lastTickRealtime = nowRt
        val old = _state.value
        val new = PetEngine.simulate(old, delta * timeScale)
        if (old.stage != new.stage) _messages.trySend(stageMessage(new))
        if (!old.isSick && new.isSick) _messages.trySend("Gà bị ốm rồi 🤒 Hãy cho ăn và dọn vệ sinh!")
        _state.value = new
    }

    // ------------------------------------------------------------------
    //  Thao tác người chơi
    // ------------------------------------------------------------------

    fun feed() = perform(PetEngine::feed)
    fun sleep() = perform(PetEngine::sleep)
    fun clean() = perform(PetEngine::clean)

    private fun perform(action: (PetState) -> ActionResult) {
        advanceToNow()
        val result = action(_state.value)
        _state.value = result.state
        repo.save(result.state)
        _messages.trySend(result.message)
    }

    fun setFastMode(enabled: Boolean) {
        if (enabled == _fastMode.value) return
        advanceToNow()            // chốt phần thời gian chạy ở tốc độ cũ
        _fastMode.value = enabled
        repo.fastMode = enabled
        _messages.trySend(if (enabled) "Đã bật tua nhanh x${GameConfig.DEBUG_TIME_SCALE}" else "Đã về thời gian thực")
    }

    fun resetGame() {
        repo.reset()
        repo.fastMode = _fastMode.value
        _state.value = PetState()
        repo.save(_state.value)
        lastTickRealtime = SystemClock.elapsedRealtime()
        _messages.trySend("Bắt đầu lại với một quả trứng mới 🥚")
    }

    // ------------------------------------------------------------------
    //  Văn bản thông báo
    // ------------------------------------------------------------------

    private fun stageMessage(s: PetState) = when (s.stage) {
        com.petgame.chicken.domain.Stage.BABY -> "Trứng đã nở! Chào gà con 🐣"
        com.petgame.chicken.domain.Stage.ADULT -> "Gà con đã trưởng thành 🐔"
        else -> ""
    }

    private fun buildOfflineReport(elapsed: Long, before: PetState, after: PetState): String {
        val totalMin = elapsed / 60_000L
        val time = if (totalMin >= 60) "${totalMin / 60} giờ ${totalMin % 60} phút" else "$totalMin phút"
        val extra = buildString {
            if (before.stage != after.stage) append(" • ").append(stageMessage(after))
            if (!before.isSick && after.isSick) append(" • Gà đã bị ốm!")
        }
        return "Bạn vắng mặt $time (thời gian game).$extra"
    }

    override fun onCleared() {
        onAppPaused()
        super.onCleared()
    }
}
