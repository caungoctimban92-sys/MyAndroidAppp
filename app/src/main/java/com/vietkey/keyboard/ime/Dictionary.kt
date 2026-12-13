package com.vietkey.keyboard.ime

import java.text.Normalizer

/**
 * Từ điển gợi ý cơ bản (Giai đoạn 1): danh sách từ thông dụng, khớp theo tiền tố không dấu.
 * Giai đoạn sau có thể thay bằng từ điển lớn + mô hình bigram.
 */
object Dictionary {

    private val WORDS: List<String> = """
        không có là của và được cho người này một những các với đã trong khi để đến
        nhưng thì mình bạn anh em chị ông bà con cháu tôi chúng ta họ nó ai gì đâu sao
        như vậy thế nào bao giờ nhiều ít lắm rất quá hơn nhất cũng vẫn còn đang sẽ vừa mới
        làm đi về ăn uống ngủ học chơi xem nghe nói viết đọc biết hiểu nghĩ muốn cần phải
        thích yêu thương nhớ quên chờ đợi gặp gọi nhắn hỏi trả lời giúp cảm ơn xin lỗi
        chào tạm biệt vui buồn mệt khỏe đẹp tốt xấu hay dở nhanh chậm mới cũ to nhỏ dài ngắn
        hôm nay ngày mai hôm qua sáng trưa chiều tối đêm tuần tháng năm giờ phút lúc nữa
        nhà trường lớp công ty văn phòng đường phố chợ quán cơm phở bún cà phê trà nước
        tiền điện thoại máy tính tin nhắn ảnh video bài hát phim sách báo việc công việc
        gia đình bố mẹ ba má vợ chồng bạn bè thầy cô giáo học sinh sinh viên bác sĩ
        Việt Nam Hà Nội Sài Gòn tiếng Việt tiếng Anh thời gian thời tiết mưa nắng gió lạnh nóng
        được không nhé nha ạ à ừ ờ vâng dạ đúng rồi chưa xong luôn thôi đấy đó kia này
        trước sau trên dưới trong ngoài giữa bên cạnh gần xa đây kia đó nơi chỗ
        bắt đầu kết thúc tiếp tục quan trọng vấn đề chuyện câu hỏi ý kiến kế hoạch
        mua bán giá rẻ đắt khuyến mãi giao hàng đặt hàng thanh toán chuyển khoản
        người yêu hạnh phúc may mắn chúc mừng sinh nhật năm mới
        thật sự chắc chắn có thể nên cố gắng thử xem coi đọc lại gửi nhận lấy đưa mang
        hoà hoàn hoàng thuỷ thuý khuya khoẻ huỷ quý quyết quyển quyền chuyện chuyển truyện
        nguyễn trần lê phạm hoàng huỳnh phan vũ võ đặng bùi đỗ hồ ngô dương lý
        đẹp trai xinh gái dễ thương đáng yêu tuyệt vời quá trời ghê hết sức
        được rồi không sao bình thường mệt mỏi lo lắng vui vẻ buồn ngủ đói bụng no
        sáng nay tối nay chiều nay cuối tuần tuần sau tháng sau năm sau sớm muộn
        ở đâu khi nào tại sao như thế nào bao nhiêu mấy giờ người nào cái gì
        cảm thấy hy vọng mong muốn quyết định chuẩn bị sẵn sàng hoàn thành
        điện thoại nhắn tin gọi điện mạng internet wifi pin sạc ứng dụng tài khoản mật khẩu
        bàn phím chính tả lỗi sửa gõ chữ số dấu câu đúng sai thấp cao rộng hẹp thử nghiệm
        nhỉ nhé nhá đấy chứ mà nên vì nếu thì hoặc hay cùng với tại bởi do nhờ
        mọi người ai cũng đều tất cả từng mỗi vài chút ít hơi khá rất cực kỳ
        đang đã sẽ vừa mới sắp từng chưa bao giờ luôn luôn thường hay đôi khi
        ngành nghề lương thưởng tháng năm tuổi trẻ già lớn bé nhỏ con trai gái
        anh chị em ơi dạ vâng không có gì xin lỗi cảm ơn nhiều lắm
        nói chuyện kể nghe thấy biết nhìn ngắm đi chơi về nhà ăn cơm ngủ dậy
        trời đất nước lửa gió mây mưa nắng biển núi sông hồ cây hoa lá quả
        phố phường làng xóm quê hương thành phố tỉnh huyện xã nước ngoài
        những mỗi cũng vẫn lỗi chữ giữ sẽ nỗ lực phải trái thẳng cong mềm cứng
        thích ghét sợ giận thương nhớ mong chờ đợi tin tưởng hiểu biết quên
    """.trimIndent()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .distinct()

    /** Mục từ: dạng không dấu, từ gốc, thứ hạng (từ càng phổ biến hạng càng nhỏ). */
    private class Entry(val norm: String, val word: String, val rank: Int)

    /** Sắp xếp theo dạng không dấu → tìm tiền tố bằng tìm kiếm nhị phân O(log n). */
    private val index: Array<Entry> by lazy {
        WORDS.mapIndexed { i, w -> Entry(removeDiacritics(w), w, i) }
            .sortedBy { it.norm }
            .toTypedArray()
    }

    /** Kết quả lần tìm gần nhất (truy vấn, kết quả) – gán nguyên khối nên an toàn giữa các luồng. */
    @Volatile
    private var cache: Pair<String, List<String>>? = null

    /** Duyệt toàn bộ từ điển: (dạng không dấu, từ gốc, thứ hạng phổ biến). */
    internal fun forEachEntry(block: (norm: String, word: String, rank: Int) -> Unit) {
        for (e in index) block(e.norm, e.word, e.rank)
    }

    fun removeDiacritics(s: String): String {
        val nfd = Normalizer.normalize(s, Normalizer.Form.NFD)
        val sb = StringBuilder(nfd.length)
        for (c in nfd) {
            if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) continue
            sb.append(
                when (c) {
                    'đ' -> 'd'
                    'Đ' -> 'D'
                    else -> c
                }
            )
        }
        return sb.toString().lowercase()
    }

    /**
     * Gợi ý tối đa [limit] từ bắt đầu bằng [prefix] (không phân biệt dấu & hoa thường).
     * Từ có dấu khớp chính xác tiền tố được ưu tiên, sau đó theo độ phổ biến.
     */
    fun suggest(prefix: String, limit: Int = 4): List<String> {
        if (prefix.isEmpty()) return emptyList()
        cache?.let { (q, r) -> if (q == prefix) return r }
        if (Lexicon.loaded) {
            val capitalize = prefix.first().isUpperCase()
            val r = Lexicon.suggest(prefix, limit)
                .map { w -> if (capitalize) w.replaceFirstChar { it.uppercaseChar() } else w }
            cache = prefix to r
            return r
        }
        val key = removeDiacritics(prefix)
        val lowerPrefix = prefix.lowercase()

        // Vị trí đầu tiên có norm >= key
        var lo = 0
        var hi = index.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (index[mid].norm < key) lo = mid + 1 else hi = mid
        }
        val candidates = ArrayList<Entry>()
        var i = lo
        while (i < index.size && index[i].norm.startsWith(key)) {
            val e = index[i]
            if (e.word.lowercase() != lowerPrefix) candidates += e
            i++
        }
        candidates.sortWith(
            compareByDescending<Entry> { it.word.lowercase().startsWith(lowerPrefix) }.thenBy { it.rank }
        )
        val capitalize = prefix.first().isUpperCase()
        val result = candidates.asSequence()
            .map { e -> if (capitalize) e.word.replaceFirstChar { it.uppercaseChar() } else e.word }
            .distinct()
            .take(limit)
            .toList()
        cache = prefix to result
        return result
    }
}
