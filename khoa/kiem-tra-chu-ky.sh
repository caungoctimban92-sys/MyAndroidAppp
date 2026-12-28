#!/usr/bin/env bash
# Chốt chặn trước khi phát hành: APK phải ký đủ hai khoá và đúng giấy uỷ quyền (signing lineage) khoá cũ → khoá mới.
# Dùng: CHUNG_THU_CU=… CHUNG_THU_MOI=… kiem-tra-chu-ky.sh <tệp.apk> [lineage đã duyệt]
# Chứng thư là SHA-256, chữ thường, không dấu hai chấm. Sai hoặc thiếu bất kỳ điểm nào → thoát mã 1.
set -uo pipefail
APK=${1:?thiếu tệp APK}; DUYET=${2:-}
loi() { echo "::error::CHẶN PHÁT HÀNH: $*"; exit 1; }
for v in "${CHUNG_THU_CU:-}" "${CHUNG_THU_MOI:-}"; do [[ "$v" =~ ^[0-9a-f]{64}$ ]] || loi "chưa khai báo đủ chứng thư khoá cũ và khoá mới"; done
[ "$CHUNG_THU_CU" != "$CHUNG_THU_MOI" ] || loi "hai chứng thư giống nhau"
[ -s "$APK" ] || loi "không có tệp APK"
# Cố định 36.0.0: bản mới hơn in kết quả theo kiểu khác, đọc không ra thì chặn cả APK đúng.
S=${APKSIGNER:-$ANDROID_HOME/build-tools/36.0.0/apksigner}
[ -x "$S" ] || loi "không có apksigner 36.0.0"

# Khoá có hiệu lực trên từng đời Android. Xét riêng từng đời để không bỏ sót khoảng nào.
khoa() { # <api>
  local o; o=$("$S" verify --min-sdk-version "$1" --max-sdk-version "$1" --print-certs "$APK" 2>/dev/null) || { echo KHONG-HOP-LE; return; }
  # có dòng ghi rõ khoảng Android thì lấy dòng chứa đời đang xét, không thì lấy người ký duy nhất
  echo "$o" | python3 -c '
import re,sys
api=int(sys.argv[1]); t=sys.stdin.read()
r=re.findall(r"Signer \(minSdkVersion=(\d+), maxSdkVersion=(\d+)\) certificate SHA-256 digest: ([0-9a-f]{64})",t)
k=[c for a,b,c in r if int(a)<=api<=int(b)] if r else re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})",t)
print(" ".join(k) or "KHONG-RO")' "$1"
}
for api in 26 27 28 29 30 31 32; do k=$(khoa $api); [ "$k" = "$CHUNG_THU_CU" ] || loi "Android API $api phải là khoá cũ, nhưng là: $k"; done
for api in 33 34 35 36 37; do k=$(khoa $api); [ "$k" = "$CHUNG_THU_MOI" ] || loi "Android API $api phải là khoá mới, nhưng là: $k"; done

xem() { "$S" lineage --in "$1" --print-certs -v 2>/dev/null; }
L=$(xem "$APK") || loi "APK không có giấy uỷ quyền"
CHUOI=$(grep -oP 'in lineage certificate SHA-256 digest: \K[0-9a-f]{64}' <<< "$L" | tr '\n' ' ')
[ "$CHUOI" = "$CHUNG_THU_CU $CHUNG_THU_MOI " ] || loi "giấy uỷ quyền không phải đúng khoá cũ → khoá mới: ${CHUOI:-trống}"
[ "$(grep -c 'Has rollback capability *: false' <<< "$L")" = 2 ] || loi "giấy uỷ quyền cho phép quay về khoá cũ"
if [ -n "$DUYET" ]; then
  [ -s "$DUYET" ] || loi "không có tệp lineage đã duyệt: $DUYET"
  [ "$(xem "$DUYET")" = "$L" ] || loi "giấy uỷ quyền trong APK khác bản đã duyệt"
fi
echo "ĐẠT: Android 8-12 khoá cũ, Android 13+ khoá mới, giấy uỷ quyền đúng."
