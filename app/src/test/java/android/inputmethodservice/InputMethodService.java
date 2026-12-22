package android.inputmethodservice;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Chỉ dùng cho unit test: thay lớp hệ thống để chạy được VietKeyIME THẬT trên máy tính.
 * Không có logic bàn phím ở đây – chỉ nối ô nhập giả lập, SharedPreferences trong RAM và thư mục tạm.
 */
public class InputMethodService extends Service {
    public InputConnection testConnection;
    public EditorInfo testEditorInfo;
    public File testFilesDir;
    public final Map<String, SharedPreferences> testPrefs = new HashMap<>();
    public java.util.function.Function<String, SharedPreferences> testPrefsFactory;

    public static class Insets {
        public int contentTopInsets;
        public int visibleTopInsets;
        public int touchableInsets;
        public final android.graphics.Region touchableRegion = new android.graphics.Region();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public Context getApplicationContext() { return this; }
    @Override public File getFilesDir() { return testFilesDir; }
    @Override public SharedPreferences getSharedPreferences(String name, int mode) {
        return testPrefs.computeIfAbsent(name, testPrefsFactory);
    }

    public InputConnection getCurrentInputConnection() { return testConnection; }
    public EditorInfo getCurrentInputEditorInfo() { return testEditorInfo; }
    public boolean isInputViewShown() { return true; }
    public void requestHideSelf(int flags) {}

    public void onStartInput(EditorInfo attribute, boolean restarting) {}
    public void onStartInputView(EditorInfo info, boolean restarting) {}
    public void onFinishInputView(boolean finishingInput) {}
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd) {}
    public void onComputeInsets(Insets outInsets) {}
    public boolean onEvaluateFullscreenMode() { return false; }
    public View onCreateInputView() { return null; }

    public void sendKeyChar(char c) { testConnection.commitText(String.valueOf(c), 1); }
    /** Phím vật lý: ở đây chỉ cần KEYCODE_DEL (67). */
    public void sendDownUpKeyEvents(int keyCode) {
        if (keyCode == 67) testConnection.deleteSurroundingText(1, 0);
    }
}
