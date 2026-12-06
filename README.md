# Gà Cưng – Giai đoạn 1 (Core module)

Game nuôi gà 2D cho Android (Kotlin, View + ViewBinding).

## Cấu trúc (tách lớp rõ ràng)

```
app/src/main/java/com/petgame/chicken/
├── domain/              ← LOGIC THUẦN KOTLIN (không dùng API Android, có unit test)
│   ├── PetModels.kt     PetState, Stage (EGG/BABY/ADULT), PetStatus, ActionResult
│   ├── GameConfig.kt    Toàn bộ thông số cân bằng (tốc độ đói, thời gian nở, ngưỡng ốm…)
│   └── PetEngine.kt     Offline Time Engine + feed()/sleep()/clean() + kiểm tra SICK
├── data/
│   └── PetRepository.kt Lưu/đọc PetState + last_exit_timestamp (SharedPreferences)
└── ui/
    ├── PetViewModel.kt  Điều phối vòng đời, tick mỗi giây, gọi engine
    └── MainActivity.kt  Chỉ hiển thị + chuyển nút bấm thành lệnh
app/src/test/.../PetEngineTest.kt   Unit test cho engine
```

## Luồng thời gian

- `onPause/onStop` → `PetViewModel.onAppPaused()` → chốt thời gian, lưu state + `last_exit_timestamp` (epoch ms).
- `onResume` → `onAppResumed()` → `elapsed = now - last_exit_timestamp` → `PetEngine.simulate(state, elapsed)`.
- Khi app đang mở: tick mỗi 1 giây (dùng `SystemClock.elapsedRealtime`) cũng đi qua `simulate`, nên online và offline tính giống hệt nhau.
- Thời gian dài được chia bước 1 phút để các mốc (nở trứng, ốm, tự thức, trưởng thành) xảy ra đúng lúc.
- Đồng hồ máy bị chỉnh lùi → không tính thời gian. Tối đa tính 14 ngày offline.

## Quy tắc mặc định (sửa trong GameConfig.kt)

| Mục | Giá trị |
|---|---|
| Trứng nở | 10 phút |
| Đói / Năng lượng / Vệ sinh giảm | 8 / 6 / 5 điểm mỗi giờ |
| Ngủ | +25 năng lượng/giờ, đói & bẩn chậm một nửa, tự dậy khi đầy |
| Gà con → trưởng thành | 100 điểm, +12.5/giờ khi khỏe và mọi chỉ số ≥ 30 (~8 giờ) |
| Bị ốm | Đói hoặc Vệ sinh < 20 cộng dồn 2 giờ |
| Khỏi ốm | Đói và Vệ sinh đều ≥ 60 |

Công tắc **"Test: tua nhanh x60"** trên màn hình: 1 phút thật = 1 giờ game (áp dụng cả lúc tắt app) để thử trên điện thoại.

## Ảnh

Ảnh nằm trong `res/drawable-nodpi/` thay vì `res/drawable/`: ảnh 1024×1024 đặt trong `drawable/` sẽ bị Android phóng to ×3–4 trên máy màn hình nét, tốn hàng chục MB RAM mỗi ảnh và có thể crash ("Canvas: trying to draw too large bitmap"). Tên tài nguyên `R.drawable.xxx` không đổi.

## Build

```
./gradlew testDebugUnitTest assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`. Workflow `.github/workflows/android.yml` chạy test, build và upload APK làm artifact.
