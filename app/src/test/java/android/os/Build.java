package android.os;

/** Chỉ dùng cho unit test: bản trên máy tính luôn có SDK_INT = 0; ở đây test chọn được phiên bản Android cần giả lập. */
public class Build {
    public static final String MODEL = "unit-test";
    public static final String MANUFACTURER = "unit-test";

    public static class VERSION {
        /** 0 như mặc định của unit test. Android 17 = 37. */
        public static int SDK_INT = 0;
    }

    public static class VERSION_CODES {
        public static final int O = 26;
        public static final int P = 28;
        public static final int S = 31;
    }
}
