package thu.onhap;
import android.app.Activity; import android.os.Bundle; import android.text.InputType; import android.view.Gravity; import android.webkit.WebView; import android.widget.*;
public class Man extends Activity {
  @Override protected void onCreate(Bundle b) { super.onCreate(b);
    FrameLayout f = new FrameLayout(this); f.setPadding(40, 200, 40, 0);
    if (getIntent().getBooleanExtra("web", false)) { WebView w = new WebView(this); w.loadDataWithBaseURL(null, "<body><textarea id=t rows=4 style='width:95%;font-size:20px'></textarea></body>", "text/html", "utf-8", null); f.addView(w); }
    else { EditText e = new EditText(this); e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT); if (getIntent().getBooleanExtra("chat", false)) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); if (getIntent().getBooleanExtra("ma", false)) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); e.setMinLines(3); e.setGravity(Gravity.TOP); f.addView(e, new FrameLayout.LayoutParams(-1, -2)); }
    setContentView(f); } }
