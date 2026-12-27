package android.os;

/** Chỉ dùng cho unit test: đồng hồ do test điều khiển (android.jar trên máy tính không có đồng hồ thật). */
public final class SystemClock {
    public static long now = 1_000_000L;

    private SystemClock() {}

    public static long uptimeMillis() { return now; }

    public static long elapsedRealtime() { return now; }
}
