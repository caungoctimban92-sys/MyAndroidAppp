package android.view.inputmethod;

/** Chỉ dùng cho unit test: giữ đúng các giá trị như lớp thật (bản trên máy tính luôn trả về 0). */
public final class SurroundingText {
    private final CharSequence text;
    private final int selectionStart, selectionEnd, offset;

    public SurroundingText(CharSequence text, int selectionStart, int selectionEnd, int offset) {
        this.text = text; this.selectionStart = selectionStart; this.selectionEnd = selectionEnd; this.offset = offset;
    }

    public CharSequence getText() { return text; }
    public int getSelectionStart() { return selectionStart; }
    public int getSelectionEnd() { return selectionEnd; }
    public int getOffset() { return offset; }
}
