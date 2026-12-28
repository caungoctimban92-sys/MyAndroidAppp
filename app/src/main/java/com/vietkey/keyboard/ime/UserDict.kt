package com.vietkey.keyboard.ime

import java.io.BufferedReader
import java.io.File
import java.io.Reader
import java.io.Writer

/**
 * Học thói quen gõ (như iPhone) – chỉ lưu trên máy:
 *  - từ riêng của người dùng (tên, biệt danh, teencode…) và số lần gõ;
 *  - từ người dùng đã HOÀN TÁC khi bị tự sửa 2 lần (2 lúc khác nhau) → không tự sửa nữa;
 *    hoàn tác 1 lần chỉ giữ nguyên lần đó (cố tình giữ lỗi / lỡ tay không làm bàn phím học sai);
 *  - lỗi gõ rõ ràng ("khôgn", xem [SpellChecker.isClearTypo]) không bao giờ được nhớ; đã lỡ nhớ từ bản cũ thì
 *    vẫn nằm trong file nhưng không còn tác dụng (không giữ nguyên, không gợi ý);
 *  - cặp từ hay đi liền nhau → gợi ý từ tiếp theo ("cảm" → "ơn").
 *
 * Thuần Kotlin (đọc/ghi qua Reader/Writer) để test bằng kotlinc. Mọi truy cập đồng bộ trên [lock].
 */
object UserDict {

    private val lock = Any()
    private val fileLock = Any()
    private val words = HashMap<String, Int>()
    private val rejected = HashSet<String>()
    /** Số lần đã hoàn tác (chưa đủ 2 lần để ghi nhớ). */
    private val pending = HashMap<String, Int>()
    private val bigrams = HashMap<String, HashMap<String, Int>>()
    /** Kiểu viết hoa gốc của từ có chữ hoa ở giữa / viết hoa toàn bộ (TikTok, iPhone, iOS, CCCD), khoá = chữ thường. */
    private val forms = HashMap<String, String>()
    @Volatile var dirty = false
        private set

    private const val BACKUP_HEAD = "VIE-KEYBOARD\tTU-DA-HOC\t1"
    private const val BACKUP_END = "HET"
    private const val MAX_COUNT = 1_000_000
    private const val MAX_WORDS = 6000
    private const val MAX_PREV = 4000
    private const val MAX_NEXT = 8
    /** Gõ từ này ≥ KNOWN_AT lần → coi là từ của người dùng, không tự sửa. */
    private const val KNOWN_AT = 2
    /** Từ lạ (không bị tự sửa) phải gõ ≥ KEEP_AT lần mới được giữ nguyên mãi (tránh học nhầm lỗi gõ). */
    private const val KEEP_AT = 4
    /** Hoàn tác tự sửa bao nhiêu lần thì ghi nhớ từ gốc. */
    private const val REJECT_AT = 2

    val size: Int get() = synchronized(lock) { words.size }

    private fun key(w: String) = w.lowercase()

    private fun isWord(w: String) = w.length in 1..24 && w.all { it.isLetter() }

    /** Từ có chữ hoa sau ký tự đầu (TikTok, iPhone, iOS, eBay, CCCD) → cần giữ kiểu viết hoa khi gợi ý. */
    private fun hasInnerCaps(w: String) = w.length >= 2 && w.drop(1).any { it.isUpperCase() }

    /** Chữ Việt thường gõ VIẾT HOA cả chữ (KHÔNG, ƠN) là đang nhấn mạnh, không phải kiểu viết riêng như CCCD. */
    private fun isShouting(w: String) = w.all { it.isUpperCase() } && Lexicon.isReal(w)

    /** Viết hoa chữ đầu GIỮA câu, không phải chữ Việt hay từ Anh thông dụng → tên riêng (Messi), nhớ kiểu viết hoa. */
    private fun isProperName(w: String) = w.length >= 3 && w[0].isUpperCase() && w.drop(1).all { it.isLowerCase() } &&
        !Lexicon.isReal(w) && Lexicon.englishRank(w) !in 0 until 12000 && Lexicon.loaded

    /** Cách hiển thị một từ đã học: kiểu viết hoa gốc nếu có, không thì theo chữ đầu của [prefix]. */
    private fun display(key: String, prefix: String?): String =
        forms[key]?.takeUnless { isShouting(it) } ?: if (prefix != null && prefix.first().isUpperCase()) key.replaceFirstChar { it.uppercaseChar() } else key

    /** Ghi nhận một từ vừa chốt (và từ đứng trước nó, nếu có) – tăng tần suất & cặp từ. */
    fun learn(word: String, prev: String?, weight: Int = 1) {
        if (!isWord(word) || SpellChecker.isClearTypo(word)) return
        val w = key(word)
        synchronized(lock) {
            words[w] = (words[w] ?: 0) + weight
            if ((hasInnerCaps(word) && !isShouting(word)) || (prev != null && isProperName(word))) forms[w] = word
            if (prev != null && isWord(prev) && !SpellChecker.isClearTypo(prev)) {
                val p = key(prev)
                val m = bigrams.getOrPut(p) { HashMap(4) }
                m[w] = (m[w] ?: 0) + weight
                if (m.size > MAX_NEXT) m.remove(m.minByOrNull { it.value }!!.key)
                if (bigrams.size > MAX_PREV) trimBigrams()
            }
            if (words.size > MAX_WORDS) trimWords()
            dirty = true
        }
    }

    /** Kiểu viết hoa gốc đang ghi cho [word] (null nếu chưa có) – để hoàn tác trả lại đúng kiểu trước lần học. */
    fun formOf(word: String): String? = synchronized(lock) { forms[key(word)] }

    /**
     * Gỡ đúng phần [learn] đã ghi cho [word] (và cặp [prev] → [word]) – dùng khi người dùng hoàn tác một lần tự sửa:
     * chữ bị sửa không phải chữ người dùng muốn, không được tính là đã gõ.
     * [prevForm]: kiểu viết hoa của từ ngay trước lần học đó ([formOf]); nếu kiểu đang ghi đúng là [word] vừa học
     * thì trả lại [prevForm] (không có thì xoá), không làm mất kiểu viết hoa từ những lần học trước.
     */
    fun unlearn(word: String, prev: String?, weight: Int = 1, prevForm: String? = null) {
        if (!isWord(word)) return
        val w = key(word)
        synchronized(lock) {
            val n = (words[w] ?: 0) - weight
            if (n > 0) {
                words[w] = n
                if (forms[w] == word) { if (prevForm != null) forms[w] = prevForm else forms.remove(w) }
            } else { words.remove(w); if (w !in rejected) forms.remove(w) }
            if (prev != null && isWord(prev)) {
                val p = key(prev)
                bigrams[p]?.let { m ->
                    val c = (m[w] ?: 0) - weight
                    if (c > 0) m[w] = c else m.remove(w)
                    if (m.isEmpty()) bigrams.remove(p)
                }
            }
            dirty = true
        }
    }

    /** Người dùng bấm Xóa ngay sau khi bị tự sửa → đủ [REJECT_AT] lần thì nhớ từ gốc, không sửa nữa. */
    fun reject(original: String) {
        if (!isWord(original) || SpellChecker.isClearTypo(original)) return
        val k = key(original)
        synchronized(lock) {
            val n = (pending[k] ?: 0) + 1
            if (n >= REJECT_AT) {
                pending.remove(k)
                rejected += k
                words[k] = maxOf(words[k] ?: 0, KEEP_AT)
            } else pending[k] = n
            dirty = true
        }
    }

    /** Từ của người dùng → giữ nguyên, không tự sửa. */
    fun isKnown(word: String): Boolean {
        val w = key(word)
        return synchronized(lock) { w in rejected || (words[w] ?: 0) >= KEEP_AT } && !SpellChecker.isClearTypo(word)
    }

    /** Người dùng đã hoàn tác bản sửa của từ này đủ [REJECT_AT] lần. */
    fun isRejected(word: String): Boolean = synchronized(lock) { key(word) in rejected }

    fun count(word: String): Int = synchronized(lock) { words[key(word)] ?: 0 }

    /** Từ người dùng hay gõ bắt đầu bằng [prefix] (không phân biệt dấu), phổ biến trước. */
    fun suggest(prefix: String, limit: Int): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val p = key(prefix)
        val pn = Dictionary.removeDiacritics(p)
        val list = synchronized(lock) {
            words.entries.filter { (w, c) -> c >= KNOWN_AT && w != p && Dictionary.removeDiacritics(w).startsWith(pn) && !SpellChecker.isClearTypo(w) }
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.key.startsWith(p) }.thenByDescending { it.value })
                .take(limit).map { display(it.key, prefix) }
        }
        return list
    }

    /** Gợi ý từ tiếp theo sau [prev] (đã gặp ≥ 2 lần), phổ biến trước. */
    fun next(prev: String?, limit: Int): List<String> {
        if (prev.isNullOrEmpty()) return emptyList()
        return synchronized(lock) {
            bigrams[key(prev)]?.entries?.filter { it.value >= 2 && !SpellChecker.isClearTypo(it.key) }?.sortedByDescending { it.value }
                ?.take(limit)?.map { display(it.key, null) }.orEmpty()
        }
    }

    fun clear() = synchronized(lock) { words.clear(); rejected.clear(); pending.clear(); bigrams.clear(); forms.clear(); dirty = true }

    private fun trimWords() {
        // bỏ bớt 10% từ ít dùng nhất (giữ từ đã hoàn tác)
        val drop = words.entries.filter { it.key !in rejected }.sortedBy { it.value }.take(MAX_WORDS / 10).map { it.key }
        drop.forEach { words.remove(it); forms.remove(it) }
    }

    private fun trimBigrams() {
        val drop = bigrams.entries.sortedBy { e -> e.value.values.sum() }.take(MAX_PREV / 10).map { it.key }
        drop.forEach { bigrams.remove(it) }
    }

    // ------------------------------------------------------------------ lưu / nạp

    /** Định dạng dòng: W\tword\tcount · R\tword · B\tprev\tnext\tcount · C\tword\tKiểuViếtHoa */
    fun save(out: Writer) {
        val text = synchronized(lock) { dump().also { dirty = false } }
        out.write(text)
        out.flush()
    }

    /** Ghi vào [file] qua tệp tạm; bàn phím và màn hình cài đặt gọi cùng lúc không ghi đè lẫn nhau. */
    fun saveFile(file: File): Boolean = synchronized(fileLock) {
        runCatching {
            val tmp = File(file.parentFile, "user_dict.tmp")
            tmp.writer(Charsets.UTF_8).use { save(it) }
            tmp.renameTo(file)
        }.getOrDefault(false)
    }

    private fun dump(): String {
        val sb = StringBuilder()
        run {
            for ((w, c) in words) sb.append("W\t").append(w).append('\t').append(c).append('\n')
            for (w in rejected) sb.append("R\t").append(w).append('\n')
            for ((w, c) in pending) sb.append("P\t").append(w).append('\t').append(c).append('\n')
            for ((w, f) in forms) sb.append("C\t").append(w).append('\t').append(f).append('\n')
            for ((p, m) in bigrams) for ((n, c) in m) sb.append("B\t").append(p).append('\t').append(n).append('\t').append(c).append('\n')
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ sao lưu

    /** Nội dung tệp sao lưu: dòng đầu nhận dạng, dữ liệu, dòng cuối ghi số dòng (thiếu / sai → tệp bị cắt cụt). */
    fun exportBackup(): String {
        val data = synchronized(lock) { dump() }
        return "$BACKUP_HEAD\n$data$BACKUP_END\t${data.count { it == '\n' }}\n"
    }

    /**
     * Gộp tệp sao lưu vào từ đang có (không xoá gì, không cộng dồn: từ có ở cả hai bên lấy số lần lớn hơn).
     * Trả về số từ mới thêm; null nếu không phải tệp sao lưu hoặc tệp hỏng – khi đó không đổi gì.
     */
    fun importBackup(text: String): Int? {
        val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").trimEnd('\n').split('\n')
        if (lines.size < 2 || lines.first() != BACKUP_HEAD || lines.last() != "$BACKUP_END\t${lines.size - 2}") return null
        fun word(s: String) = isWord(s) && s == key(s)
        fun count(s: String) = s.toIntOrNull()?.takeIf { it > 0 }?.coerceAtMost(MAX_COUNT)
        val rows = lines.subList(1, lines.size - 1).map { it.split('\t') }
        val ok = rows.all { f ->
            when (f[0]) {
                "W", "P" -> f.size == 3 && word(f[1]) && count(f[2]) != null
                "R" -> f.size == 2 && word(f[1])
                "C" -> f.size == 3 && word(f[1]) && f[2].lowercase() == f[1]
                "B" -> f.size == 4 && word(f[1]) && word(f[2]) && count(f[3]) != null
                else -> false
            }
        }
        if (!ok) return null
        synchronized(lock) {
            var added = 0
            for (f in rows) when (f[0]) {
                "W" -> { if (f[1] !in words) added++; words[f[1]] = maxOf(words[f[1]] ?: 0, count(f[2])!!) }
                "R" -> { rejected += f[1]; pending.remove(f[1]) }
                "P" -> if (f[1] !in rejected) pending[f[1]] = maxOf(pending[f[1]] ?: 0, count(f[2])!!).coerceAtMost(REJECT_AT - 1)
                "C" -> forms.getOrPut(f[1]) { f[2] }
                "B" -> bigrams.getOrPut(f[1]) { HashMap(4) }.let { m -> m[f[2]] = maxOf(m[f[2]] ?: 0, count(f[3])!!) }
            }
            for (m in bigrams.values) while (m.size > MAX_NEXT) m.remove(m.minByOrNull { it.value }!!.key)
            while (words.size > MAX_WORDS) { val n = words.size; trimWords(); if (words.size == n) break }
            while (bigrams.size > MAX_PREV) trimBigrams()
            dirty = true
            return added
        }
    }

    fun load(input: Reader) {
        synchronized(lock) {
            // gộp (không xoá): từ vừa học trước khi nạp xong file không bị mất
            val hadData = words.isNotEmpty() || bigrams.isNotEmpty()
            BufferedReader(input).forEachLine { line ->
                val f = line.split('\t')
                when (f.getOrNull(0)) {
                    "W" -> if (f.size == 3) f[2].toIntOrNull()?.let { words[f[1]] = maxOf(words[f[1]] ?: 0, it) }
                    "R" -> if (f.size == 2) rejected += f[1]
                    "C" -> if (f.size == 3 && f[2].lowercase() == f[1]) forms[f[1]] = f[2]
                    "P" -> if (f.size == 3) f[2].toIntOrNull()?.let { pending[f[1]] = maxOf(pending[f[1]] ?: 0, it) }
                    "B" -> if (f.size == 4) f[3].toIntOrNull()?.let {
                        val m = bigrams.getOrPut(f[1]) { HashMap(4) }
                        m[f[2]] = maxOf(m[f[2]] ?: 0, it)
                    }
                }
            }
            dirty = hadData
        }
    }
}
