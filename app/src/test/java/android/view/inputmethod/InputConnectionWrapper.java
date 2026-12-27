package android.view.inputmethod;

import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;

/** Chỉ dùng cho unit test: chuyển tiếp mọi lệnh như lớp thật (bản trong android.jar trên máy tính trả về rỗng). */
public class InputConnectionWrapper implements InputConnection {
    private InputConnection t;

    public InputConnectionWrapper(InputConnection target, boolean mutable) { t = target; }

    public void setTarget(InputConnection target) { t = target; }

    @Override public CharSequence getTextBeforeCursor(int n, int flags) { return t.getTextBeforeCursor(n, flags); }
    @Override public CharSequence getTextAfterCursor(int n, int flags) { return t.getTextAfterCursor(n, flags); }
    @Override public CharSequence getSelectedText(int flags) { return t.getSelectedText(flags); }
    @Override public int getCursorCapsMode(int reqModes) { return t.getCursorCapsMode(reqModes); }
    @Override public ExtractedText getExtractedText(ExtractedTextRequest r, int flags) { return t.getExtractedText(r, flags); }
    @Override public SurroundingText getSurroundingText(int b, int a, int flags) { return t.getSurroundingText(b, a, flags); }
    @Override public boolean deleteSurroundingText(int b, int a) { return t.deleteSurroundingText(b, a); }
    @Override public boolean deleteSurroundingTextInCodePoints(int b, int a) { return t.deleteSurroundingTextInCodePoints(b, a); }
    @Override public boolean setComposingText(CharSequence s, int p) { return t.setComposingText(s, p); }
    @Override public boolean setComposingRegion(int s, int e) { return t.setComposingRegion(s, e); }
    @Override public boolean finishComposingText() { return t.finishComposingText(); }
    @Override public boolean commitText(CharSequence s, int p) { return t.commitText(s, p); }
    @Override public boolean commitCompletion(CompletionInfo c) { return t.commitCompletion(c); }
    @Override public boolean commitCorrection(CorrectionInfo c) { return t.commitCorrection(c); }
    @Override public boolean setSelection(int s, int e) { return t.setSelection(s, e); }
    @Override public boolean performEditorAction(int a) { return t.performEditorAction(a); }
    @Override public boolean performContextMenuAction(int id) { return t.performContextMenuAction(id); }
    @Override public boolean beginBatchEdit() { return t.beginBatchEdit(); }
    @Override public boolean endBatchEdit() { return t.endBatchEdit(); }
    @Override public boolean sendKeyEvent(KeyEvent e) { return t.sendKeyEvent(e); }
    @Override public boolean clearMetaKeyStates(int s) { return t.clearMetaKeyStates(s); }
    @Override public boolean reportFullscreenMode(boolean e) { return t.reportFullscreenMode(e); }
    @Override public boolean performPrivateCommand(String a, Bundle d) { return t.performPrivateCommand(a, d); }
    @Override public boolean requestCursorUpdates(int m) { return t.requestCursorUpdates(m); }
    @Override public Handler getHandler() { return t.getHandler(); }
    @Override public void closeConnection() { t.closeConnection(); }
    @Override public boolean commitContent(InputContentInfo c, int flags, Bundle o) { return t.commitContent(c, flags, o); }
}
