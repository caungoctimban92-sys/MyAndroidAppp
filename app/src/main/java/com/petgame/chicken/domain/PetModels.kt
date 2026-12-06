package com.petgame.chicken.domain

/**
 * ============================================================
 *  LỚP DỮ LIỆU THUẦN (không phụ thuộc Android)
 * ============================================================
 * Toàn bộ trạng thái của thú cưng được gói trong một data class bất biến (immutable).
 * Mỗi thao tác / mỗi lần tính thời gian sẽ trả về một bản sao mới (copy) thay vì sửa trực tiếp,
 * giúp logic dễ kiểm thử và tránh lỗi trạng thái chồng chéo.
 */

/** Giai đoạn phát triển của gà: Trứng -> Gà con -> Gà trưởng thành. */
enum class Stage { EGG, BABY, ADULT }

data class PetState(
    /** Giai đoạn hiện tại. */
    val stage: Stage = Stage.EGG,

    /** Độ no: 100 = no căng, 0 = đói lả. */
    val hunger: Float = 80f,

    /** Năng lượng: 100 = tràn đầy, 0 = kiệt sức. */
    val energy: Float = 80f,

    /** Vệ sinh: 100 = sạch sẽ, 0 = rất bẩn. */
    val hygiene: Float = 80f,

    /** Điểm tăng trưởng trong giai đoạn hiện tại (reset về 0 mỗi khi lên giai đoạn mới). */
    val growthPoints: Float = 0f,

    /** Tổng "tuổi" tính bằng mili-giây thời gian sống (kể cả lúc tắt app). */
    val ageMs: Long = 0L,

    /** Đang ngủ hay không. */
    val isSleeping: Boolean = false,

    /** Đang bị ốm hay không. */
    val isSick: Boolean = false,

    /**
     * Bộ đếm "bỏ bê": cộng dồn thời gian (ms) mà Đói hoặc Vệ sinh ở mức nguy hiểm.
     * Khi vượt ngưỡng [GameConfig.SICK_AFTER_NEGLECT_MS] gà sẽ bị ốm.
     */
    val neglectMs: Long = 0L,
) {
    /** Trạng thái hiển thị tổng hợp (ưu tiên: ốm > ngủ > bình thường). */
    val status: PetStatus
        get() = when {
            stage == Stage.EGG -> PetStatus.INCUBATING
            isSick -> PetStatus.SICK
            isSleeping -> PetStatus.SLEEPING
            else -> PetStatus.NORMAL
        }
}

enum class PetStatus { INCUBATING, NORMAL, SLEEPING, SICK }

/** Kết quả của một thao tác chăm sóc: trạng thái mới + thông báo cho người chơi. */
data class ActionResult(
    val state: PetState,
    val success: Boolean,
    val message: String,
)
