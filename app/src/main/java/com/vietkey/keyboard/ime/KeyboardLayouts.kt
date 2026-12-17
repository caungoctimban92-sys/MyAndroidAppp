package com.vietkey.keyboard.ime

/**
 * Định nghĩa toàn bộ các bảng phím: chữ (QWERTY), ký tự ?123, ký tự =\<, Emoji.
 * Mỗi hàng có tổng độ rộng = 10 đơn vị.
 */
object KeyboardLayouts {

    private val NUMBERS = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    fun alpha(numberRow: Boolean, spaceLabel: String, iosRow: Boolean = false): Keyboard {
        val rows = mutableListOf<List<Key>>()
        if (numberRow) rows += NUMBERS.map { Key.char(it) }

        val r1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
        rows += r1.mapIndexed { i, c -> Key.char(c, hint = if (numberRow) null else NUMBERS[i]) }

        val r2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
        val r2Hints = listOf("@", "#", "$", "%", "&", "-", "+", "(", ")")
        rows.add(buildList<Key> {
            add(Key.spacer(0.5f))
            r2.forEachIndexed { i, c -> add(Key.char(c, hint = r2Hints[i])) }
            add(Key.spacer(0.5f))
        })

        val r3 = listOf("z", "x", "c", "v", "b", "n", "m")
        val r3Hints = listOf("*", "\"", "'", ":", ";", "!", "?")
        rows.add(buildList<Key> {
            add(Key(KeyCodes.SHIFT, "", KeyType.SHIFT, 1.3f))
            add(Key.spacer(0.2f))
            r3.forEachIndexed { i, c -> add(Key.char(c, hint = r3Hints[i])) }
            add(Key.spacer(0.2f))
            add(Key(KeyCodes.DELETE, "", KeyType.DELETE, 1.3f))
        })

        rows += if (iosRow) iosBottomRow("123", KeyCodes.MODE_SYMBOLS, spaceLabel)
        else bottomRow("?123", KeyCodes.MODE_SYMBOLS, spaceLabel)
        return Keyboard(KeyboardMode.ALPHA, rows, shortFirstRow = numberRow)
    }

    fun symbols(spaceLabel: String, iosRow: Boolean = false): Keyboard {
        if (iosRow) {
            // như iPhone (tiếng Việt): 1–0 · - / : ; ( ) ₫ & @ " · #+= . , ? ! ' ⌫
            val rows = listOf(
                NUMBERS.map { Key.char(it) },
                listOf("-", "/", ":", ";", "(", ")", "₫", "&", "@", "\"").map { Key.char(it) },
                iosPunctRow(KeyCodes.MODE_SYMBOLS2, "#+="),
                iosBottomRow("ABC", KeyCodes.MODE_ALPHA, spaceLabel),
            )
            return Keyboard(KeyboardMode.SYMBOLS, rows)
        }
        val row3 = listOf("*", "\"", "'", ":", ";", "!", "?")
        val rows = listOf(
            NUMBERS.map { Key.char(it) },
            listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/").map { Key.char(it) },
            buildList {
                add(Key(KeyCodes.MODE_SYMBOLS2, "=\\<", KeyType.MODE, 1.5f))
                row3.forEach { add(Key.char(it)) }
                add(Key(KeyCodes.DELETE, "", KeyType.DELETE, 1.5f))
            },
            bottomRow("ABC", KeyCodes.MODE_ALPHA, spaceLabel),
        )
        return Keyboard(KeyboardMode.SYMBOLS, rows)
    }

    fun symbols2(spaceLabel: String, iosRow: Boolean = false): Keyboard {
        if (iosRow) {
            // như iPhone: [ ] { } # % ^ * + = · _ \ | ~ < > $ ¥ € • · 123 . , ? ! ' ⌫
            val rows = listOf(
                listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=").map { Key.char(it) },
                listOf("_", "\\", "|", "~", "<", ">", "$", "¥", "€", "•").map { Key.char(it) },
                iosPunctRow(KeyCodes.MODE_SYMBOLS, "123"),
                iosBottomRow("ABC", KeyCodes.MODE_ALPHA, spaceLabel),
            )
            return Keyboard(KeyboardMode.SYMBOLS2, rows)
        }
        val rows = listOf(
            listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆").map { Key.char(it) },
            listOf("£", "€", "¥", "₫", "^", "°", "=", "{", "}", "\\").map { Key.char(it) },
            buildList {
                add(Key(KeyCodes.MODE_SYMBOLS, "?123", KeyType.MODE, 1.5f))
                listOf("%", "©", "®", "[", "]", "<", ">").forEach { add(Key.char(it)) }
                add(Key(KeyCodes.DELETE, "", KeyType.DELETE, 1.5f))
            },
            bottomRow("ABC", KeyCodes.MODE_ALPHA, spaceLabel),
        )
        return Keyboard(KeyboardMode.SYMBOLS2, rows)
    }

    /** Hàng 3 kiểu iPhone: [đổi bảng] . , ? ! ' [⌫] — 5 phím dấu câu rộng 1,4. */
    private fun iosPunctRow(modeCode: Int, modeLabel: String): List<Key> = buildList {
        add(Key(modeCode, modeLabel, KeyType.MODE, 1.5f))
        listOf(".", ",", "?", "!", "'").forEach { add(Key.char(it, width = 1.4f)) }
        add(Key(KeyCodes.DELETE, "", KeyType.DELETE, 1.5f))
    }

    private fun bottomRow(modeLabel: String, modeCode: Int, spaceLabel: String): List<Key> = listOf(
        Key(modeCode, modeLabel, KeyType.MODE, 1.5f),
        Key.char(","),
        Key(KeyCodes.SPACE, spaceLabel, KeyType.SPACE, 5f, text = " "),
        Key.char("."),
        Key(KeyCodes.ENTER, "", KeyType.ENTER, 1.5f),
    )

    /** Hàng dưới kiểu iOS: [123] [☺] [ Space ] [ Enter ]. */
    private fun iosBottomRow(modeLabel: String, modeCode: Int, spaceLabel: String): List<Key> = listOf(
        Key(modeCode, modeLabel, KeyType.MODE, 1.25f),
        Key(KeyCodes.EMOJI, "", KeyType.EMOJI, 1.25f),
        Key(KeyCodes.SPACE, spaceLabel, KeyType.SPACE, 4.9f, text = " "),
        Key(KeyCodes.ENTER, "", KeyType.ENTER, 2.6f),
    )

    // ------------------------------------------------------------------ Emoji

    val EMOJI_PAGES: List<Pair<String, List<String>>> = listOf(
        "Mặt cười" to listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣",
            "😊", "😇", "🙂", "😉", "😌", "😍", "🥰", "😘",
            "😋", "😛", "😜", "🤪", "😎", "🤩", "🥳", "😏",
            "😢", "😭", "😤", "😡", "😱", "😴", "🤔", "🙄",
        ),
        "Cử chỉ" to listOf(
            "👍", "👎", "👌", "✌️", "🤞", "🤟", "🤙", "👋",
            "👏", "🙌", "🙏", "💪", "🤝", "✋", "👊", "🤘",
            "👀", "💁", "🙋", "🤷", "🤦", "🙆", "🙅", "💃",
            "🕺", "👶", "👦", "👧", "👨", "👩", "👴", "👵",
        ),
        "Trái tim" to listOf(
            "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍",
            "💔", "💕", "💞", "💓", "💗", "💖", "💘", "💝",
            "⭐", "🌟", "✨", "⚡", "🔥", "💯", "✅", "❌",
            "❗", "❓", "💤", "💢", "💥", "💫", "🎉", "🎁",
        ),
        "Thiên nhiên" to listOf(
            "🐶", "🐱", "🐭", "🐰", "🦊", "🐻", "🐼", "🐨",
            "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🐔", "🐧",
            "🌸", "🌹", "🌻", "🌷", "🍀", "🌴", "🌈", "☀️",
            "🌙", "⛅", "🌧️", "❄️", "🌊", "🍁", "🌵", "🐝",
        ),
        "Đồ ăn" to listOf(
            "🍎", "🍊", "🍋", "🍉", "🍇", "🍓", "🥭", "🍍",
            "🍌", "🥥", "🍜", "🍲", "🍚", "🍱", "🍣", "🥟",
            "🍕", "🍔", "🍟", "🌭", "🥖", "🍰", "🎂", "🍩",
            "☕", "🍵", "🧋", "🍺", "🥤", "🍷", "🍦", "🍫",
        ),
        "Đồ vật" to listOf(
            "📱", "💻", "⌚", "📷", "🎧", "🎮", "📺", "💡",
            "📚", "✏️", "📌", "📎", "🔑", "💰", "💳", "🎈",
            "🚗", "🛵", "🚲", "✈️", "🚀", "🏠", "🏫", "🏥",
            "⚽", "🏀", "🎵", "🎤", "🎬", "🏆", "🕐", "📅",
        ),
    )

    fun emoji(page: Int): Keyboard {
        val safePage = page.mod(EMOJI_PAGES.size)
        val (title, items) = EMOJI_PAGES[safePage]
        val rows = mutableListOf<List<Key>>()
        items.chunked(8).forEach { chunk ->
            rows += chunk.map { e -> Key(e.codePointAt(0), e, KeyType.CHAR, 1.25f) }
        }
        rows += listOf(
            Key(KeyCodes.MODE_ALPHA, "ABC", KeyType.MODE, 1.5f),
            Key(KeyCodes.EMOJI_PREV, "◀", KeyType.EMOJI_NAV, 1.25f),
            Key(
                KeyCodes.SPACE, "$title  ${safePage + 1}/${EMOJI_PAGES.size}",
                KeyType.SPACE, 4.5f, text = " "
            ),
            Key(KeyCodes.EMOJI_NEXT, "▶", KeyType.EMOJI_NAV, 1.25f),
            Key(KeyCodes.DELETE, "", KeyType.DELETE, 1.5f),
        )
        return Keyboard(KeyboardMode.EMOJI, rows)
    }
}
