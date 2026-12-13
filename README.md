# VietKey – Bàn phím tiếng Việt cho Android (Giai đoạn 1–3)

Bàn phím Telex viết bằng Kotlin (View tự vẽ bằng Canvas), target SDK 36, minSdk 26.

## Build APK bằng GitHub Actions

1. Tạo repo mới trên GitHub, đẩy toàn bộ thư mục này lên nhánh `main`:
   ```bash
   git init && git add . && git commit -m "VietKey phase 1"
   git branch -M main
   git remote add origin https://github.com/<tài-khoản>/VietKey.git
   git push -u origin main
   ```
2. Vào tab **Actions** → workflow **Build APK** tự chạy (hoặc bấm *Run workflow*).
3. Chạy xong, tải artifact **VietKey-apk** → giải nén → cài `app-debug.apk`
   (hoặc `app-release.apk`, cũng đã ký bằng debug key) lên điện thoại.

> Project không kèm Gradle Wrapper (file nhị phân); workflow dùng Gradle 8.13 qua `gradle/actions/setup-gradle`.
> Muốn build trên máy: mở bằng Android Studio (nó sẽ tự tạo wrapper) hoặc chạy `gradle wrapper` một lần.

## Sử dụng

1. Mở app **VietKey** → Bước 1: bật bàn phím trong Cài đặt → Bước 2: chọn VietKey.
2. Gõ thử ngay trong ô "Gõ thử tại đây".
3. **Tùy chỉnh giao diện**: chủ đề, ảnh nền + độ tối, độ đục phím, chiều cao, bo góc, khoảng cách,
   hàng số, Key Popup, rung, âm thanh, chữ trên phím Space — xem trước trực tiếp ở cuối màn hình.

### Thao tác trên bàn phím
| Thao tác | Kết quả |
|---|---|
| Chạm Shift 1 lần / 2 lần nhanh | Viết hoa 1 ký tự / CapsLock |
| Nhấn giữ a e o u i y d | Menu chọn dấu (á à ả ã ạ â ă…), trượt ngón tay để chọn, nhả để gõ |
| Nhấn giữ phím chữ khác | Gõ ký tự phụ ở góc phím (số, ký hiệu) |
| Vuốt ngang trên Space | Di chuyển con trỏ từng ký tự |
| Nhấn đúp Space | Chèn ". " |
| Nhấn giữ Xóa | Xóa liên tục |
| Nhấn giữ Space | Mở hộp chọn bàn phím khác |
| Nút VI/EN trên thanh công cụ | Bật/tắt Telex |

**Telex:** s f r x j (dấu), z (xóa dấu), aa ee oo aw ow uw dd, `w` = ư, `uow` = ươ.
Gõ lặp phím dấu để hoàn tác (`ass` → `as`). Dấu tự đặt lại vị trí (`hoasn` → `hoán`).
Mặc định đặt dấu **kiểu mới** (oà, uý, khoẻ); đổi sang kiểu cũ trong màn Tùy chỉnh giao diện.
`uo` + `w` ở cuối từ → `uơ` (thuở, huơ); gõ tiếp chữ khác tự thành `ươ` (người, đường).

## Hiệu năng & pin (Giai đoạn 3)

- **Lớp phím tĩnh được vẽ sẵn vào Bitmap**: mỗi lần chạm chỉ vẽ 1 bitmap + phím đang nhấn,
  thay vì ~35 phím mỗi khung hình. Chỉ dựng lại khi đổi bảng phím / theme / Shift.
- **Ảnh nền giải mã ở luồng nền**, thu nhỏ theo màn hình rồi "nướng" sẵn (cắt + lớp phủ tối)
  → mỗi khung hình là 1 lệnh drawBitmap không co giãn. Gradient nền được cache.
- **Rung & âm thanh chạy trên HandlerThread riêng**: IPC tới hệ thống không chặn luồng UI.
- **Giảm IPC với ứng dụng**: Xóa (kể cả giữ liên tục) dùng vị trí con trỏ đã theo dõi;
  bỏ qua getCursorCapsMode khi ô nhập không cần viết hoa.
- **Thanh gợi ý dùng lại view có sẵn**, bỏ qua khi danh sách không đổi.
- **Từ điển tìm kiếm nhị phân** + cache; bộ gõ + gợi ý ≈ 2 µs/phím (đo trên JVM).
- Nạp sẵn từ điển ở luồng nền khi khởi động; giải phóng bộ đệm trong `onTrimMemory`.
- Không wakelock, không luồng chạy nền liên tục; animation chỉ chạy 100ms sau mỗi lần chạm.
- Bản release bật R8 (`isMinifyEnabled`, `isShrinkResources`).

## Cấu trúc

```
app/src/main/java/com/vietkey/keyboard/
├── MainActivity.kt              # Hướng dẫn 2 bước + ô gõ thử
├── ThemeCustomizerActivity.kt   # Tùy chỉnh giao diện + xem trước trực tiếp
├── ime/
│   ├── VietKeyIME.kt            # InputMethodService: xử lý phím, Telex, gợi ý, Shift, chế độ
│   ├── KeyboardRootView.kt      # Khung: nền/ảnh nền + lớp phủ, thanh công cụ, gợi ý
│   ├── KeyboardView.kt          # Vẽ phím, glow 100ms, vuốt Space, menu dấu, lặp Xóa
│   ├── KeyPreviewOverlay.kt     # Bong bóng phóng to ký tự
│   ├── KeyboardLayouts.kt       # QWERTY, ?123, =\<, Emoji (6 trang)
│   ├── Key.kt                   # Model phím
│   ├── VietnameseTelexEngine.kt # Bộ gõ Telex + biến thể dấu (Kotlin thuần, dễ unit test)
│   ├── Dictionary.kt            # Gợi ý từ cơ bản theo tiền tố không dấu
│   └── KeyFeedback.kt           # Rung + âm thanh
├── prefs/KeyboardPrefs.kt       # SharedPreferences
├── theme/KeyboardTheme.kt       # 3 preset: Liquid Glass Neon, Obsidian Matte, Light Minimal
└── util/Insets.kt               # Xử lý tràn viền (edge-to-edge) cho Activity
```
