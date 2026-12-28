"""Thử đổi khoá ký bằng KHOÁ NHÁP trên máy ảo. Dùng: thu.py <api> <thư mục apk> <thư mục kết quả>"""
import re, subprocess, sys, time, os, json, xml.etree.ElementTree as E
API, D, OUT = int(sys.argv[1]), sys.argv[2], sys.argv[3]
os.makedirs(OUT, exist_ok=True)
P = 'com.vietkey.keyboard'; DATA = f'/data/data/{P}'
DICT = 'W\ttèobin\t9\nW\thuyền\t7\nW\ttiktok\t6\nW\tơn\t5\nW\thok\t4\nR\thok\nC\ttiktok\tTikTok\nB\tcảm\tơn\t5\n'
res = []
def sh(*a, t=180):
    r = subprocess.run(a, capture_output=True, text=True, timeout=t, errors='replace'); return (r.stdout + r.stderr).strip()
def adb(*a, t=180): return sh('adb', *a, t=t)
def shell(c, t=120): return adb('shell', c, t=t)
def rec(name, ok, note=''):
    res.append((name, ok, note)); print('KQ', API, 'DAT' if ok else 'TRUOT', name, '|', note[:300], flush=True)
def install(f): return adb('install', '-r', f'{D}/{f}.apk')
def ver():
    m = re.search(r'versionCode=(\d+)', shell(f'dumpsys package {P}')); return int(m[1]) if m else 0
def data(): return shell(f'cat {DATA}/files/user_dict.txt')
def lines(s): return set(x for x in s.replace('\r', '').split('\n') if x)
def keeps():
    prefs = shell(f'cat {DATA}/shared_prefs/thu_khoa.xml')
    return lines(DICT) <= lines(data()) and 'gia-tri-123' in prefs
def launch():
    shell(f'am force-stop {P}'); adb('logcat', '-c')
    shell(f'am start -W -n {P}/.MainActivity'); time.sleep(6)
    crash = [l for l in adb('logcat', '-d', '-b', 'crash').split('\n') if P in l]
    return not crash and bool(shell(f'pidof {P}')), ' '.join(crash)[:200]
def shot(n):
    open(f'{OUT}/api{API}_{n}.png', 'wb').write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout)
def seed():
    shell(f'am force-stop {P}')
    open('/tmp/d.txt', 'w').write(DICT); open('/tmp/p.xml', 'w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n    <string name=\"thu\">gia-tri-123</string>\n</map>\n")
    adb('push', '/tmp/d.txt', '/data/local/tmp/d.txt'); adb('push', '/tmp/p.xml', '/data/local/tmp/p.xml')
    u = shell(f'stat -c %u {DATA}')
    print(shell(f'mkdir -p {DATA}/files {DATA}/shared_prefs; cp /data/local/tmp/d.txt {DATA}/files/user_dict.txt; cp /data/local/tmp/p.xml {DATA}/shared_prefs/thu_khoa.xml; chown -R {u}:{u} {DATA}/files {DATA}/shared_prefs; restorecon -R {DATA}'))
    return keeps()
def fresh(f):
    adb('uninstall', P); r = install(f); launch(); shell(f'pm grant {P} android.permission.POST_NOTIFICATIONS'); return 'Success' in r, r
def why(r):
    m = re.search(r'INSTALL_[A-Z_]+[^\]\n]*', r); return (m[0] if m else r)[:160]

# --- giao diện
def nodes():
    for _ in range(5):
        shell('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml')
        x = subprocess.run(['adb', 'exec-out', 'cat', '/sdcard/u.xml'], capture_output=True).stdout.decode('utf-8', 'replace')
        try: return [n.attrib for n in E.fromstring(x).iter('node')]
        except E.ParseError: time.sleep(2)
    return []
def find(rx, scroll=0):
    for i in range(scroll + 1):
        for n in nodes():
            if re.search(rx, n.get('text', '')) or re.search(rx, n.get('content-desc', '')): return n
        if i < scroll: shell(f'input swipe {W//2} {int(H*.62)} {W//2} {int(H*.3)} 500'); time.sleep(1.5)
def box(n): return list(map(int, re.findall(r'\d+', n['bounds'])))
def tap(rx, scroll=0):
    n = find(rx, scroll)
    for _ in range(4):  # dòng nằm sát mép (dưới ô gõ thử dính đáy) → cuộn vào giữa màn rồi mới bấm
        if not n or not scroll: break
        y = (box(n)[1] + box(n)[3]) // 2
        if H * .2 < y < H * .6: break
        d = int(H * .2) * (1 if y > H * .4 else -1); shell(f'input swipe {W//2} {H//2} {W//2} {H//2 - d} 700'); time.sleep(2)
        m = find(rx)
        if m and m['bounds'] == n['bounds']: break  # đã cuộn hết
        n = m or n
    if not n: raise RuntimeError(f'không thấy "{rx}"; đang có: ' + ' / '.join(x.get('text', '') for x in nodes() if x.get('text'))[:700])
    a = box(n); print('bam', rx, a, flush=True); shell(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); time.sleep(2.5)

adb('root'); time.sleep(3); adb('wait-for-device'); rec('Máy ảo cho quyền đọc dữ liệu thử', 'uid=0' in shell('id'), shell('getprop ro.build.fingerprint'))
W, H = map(int, re.findall(r'(\d+)x(\d+)', shell('wm size'))[-1])
for k in ('window_animation_scale', 'transition_animation_scale', 'animator_duration_scale'): shell(f'settings put global {k} 0')

# --- lượt 1: đường cập nhật bình thường
ok, r = fresh('v59-cu'); rec('1. Cài 1.0.59 (ký khoá cũ nháp)', ok and ver() == 59, why(r))
rec('2. Có từ đã học và cài đặt', seed()); l, c = launch(); rec('3. 1.0.59 mở được với dữ liệu này', l and keeps(), c); shot('1_truoc')
r = install('v60-xoay'); rec('4. Cài đè bản đổi khoá 60', 'Success' in r and ver() == 60, why(r)); rec('5. Sau đổi khoá: còn nguyên từ và cài đặt', keeps())
l, c = launch(); rec('6. Bản đổi khoá mở được, dữ liệu vẫn còn', l and keeps(), c); shot('2_sau_doi_khoa')
r = install('v61-cu'); accepted = 'Success' in r
if API >= 33: rec('7. Bản giả ký khoá cũ BỊ TỪ CHỐI', not accepted and ver() == 60 and keeps(), why(r))
else: rec('7. (Android 12 trở xuống) bản ký khoá cũ vẫn cài được, đúng dự kiến: chưa bảo vệ', accepted, why(r))
r = install('v61-xoay'); rec('8. Cập nhật lần hai bằng khoá mới', 'Success' in r and ver() == 61 and keeps(), why(r))
r = install('v59-cu'); rec('9. Quay về 1.0.59 trực tiếp BỊ TỪ CHỐI, dữ liệu còn', 'Success' not in r and ver() == 61 and keeps(), why(r))
r = install('v62-xoay-ma59'); l, c = launch(); rec('10. Rollback bằng vá tiến: mã 1.0.59, số 62, khoá mới', 'Success' in r and ver() == 62 and l and keeps(), why(r) + c)
# --- lượt 2: ký thiếu giấy uỷ quyền
ok, r = fresh('v59-cu'); seed(); r = install('v60-thieu-uy-quyen')
rec('11. Ký khoá mới mà thiếu uỷ quyền: BỊ TỪ CHỐI, dữ liệu còn', 'Success' not in r and ver() == 59 and keeps(), why(r))
r = install('v60-xoay'); rec('12. Ký lại đúng thì cập nhật được', 'Success' in r and ver() == 60 and keeps(), why(r))
# --- lượt 3: xuất / nhập từ đã học qua giao diện, có gỡ ứng dụng ở giữa
try:
    launch(); tap('^Cài đặt$'); shot('3_cai_dat')
    n = find(r'Đã nhớ \d+ từ', 8); rec('13. Ứng dụng đọc được từ cũ sau đổi khoá', bool(n) and 'Đã nhớ 5 từ' in n['text'], n['text'] if n else 'không thấy dòng')
    tap('Sao lưu từ đã học', 8); shot('4_hop_thoai'); tap('(?i)^Xuất$'); time.sleep(3); shot('5_chon_noi_luu'); tap('(?i)^(save|lưu)$'); time.sleep(4); shot('6_da_xuat')
    f = shell("find /sdcard/ /data/media/0/ -name 'Vie-KeyBoard-tu-da-hoc*' 2>/dev/null | head -1"); body = shell(f'cat "{f}"')
    rec('14. Xuất ra tệp đủ dữ liệu', bool(f) and lines(DICT) <= lines(body), f)
    adb('uninstall', P); install('v60-xoay'); shell(f'pm grant {P} android.permission.POST_NOTIFICATIONS')
    gone = 'tèobin' not in data(); launch(); tap('^Cài đặt$'); tap('Sao lưu từ đã học', 10); tap('(?i)^Nhập$'); time.sleep(3); shot('7_chon_tep')
    if not find('Vie-KeyBoard-tu-da-hoc'):
        tap('(?i)show roots|hiển thị'); tap('(?i)^downloads?$')
    # bấm đúng TÊN tệp, không bấm biểu tượng xem trước (mô tả của nó cũng chứa tên tệp)
    n = next(x for x in nodes() if x.get('text', '').startswith('Vie-KeyBoard-tu-da-hoc')); a = box(n); print('bam ten tep', a, flush=True)
    shell(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); time.sleep(1.5); shot('8_da_nhap'); time.sleep(3)
    print('man hinh sau khi chon:', ' / '.join(x.get('text', '') for x in nodes() if x.get('text'))[:500], flush=True)
    rec('15. Gỡ ứng dụng, cài lại, nhập tệp: từ trở lại đủ', gone and lines(DICT) <= lines(data()), f'sau khi gỡ mất từ: {gone}')
except Exception as e: shot('loi_giao_dien'); rec('13-15. Sao lưu qua giao diện', False, f'{type(e).__name__}: {e}')
# --- lượt 4: bản giả có giấy uỷ quyền từ khoá cũ (đã lộ) sang KHOÁ LẠ của kẻ xấu
fresh('v59-cu'); seed(); install('v60-xoay'); ready = ver() == 60 and keeps()
r = install('v61-gia'); accepted = 'Success' in r
if API >= 33:
    rec('17. Bản giả: uỷ quyền khoá cũ sang khoá lạ BỊ TỪ CHỐI', ready and not accepted and ver() == 60 and keeps(), why(r))
    r = install('v61-gia-28'); rec('18. Bản giả kiểu 2 (uỷ quyền áp dụng từ Android 9) BỊ TỪ CHỐI', 'Success' not in r and ver() == 60 and keeps(), why(r))
    r = install('v61-xoay'); l, c = launch(); rec('19. Sau hai lần bị tấn công, bản thật vẫn cập nhật được', 'Success' in r and ver() == 61 and l and keeps(), why(r) + c)
else: rec('17. (Android 12 trở xuống) bản giả này vẫn cài được, đúng dự kiến: chưa bảo vệ', ready and accepted, why(r))
fresh('v59-cu'); seed(); r = install('v61-gia')
rec('20. Máy CHƯA nhận khoá mới: bản giả vẫn cài được, đúng dự kiến: chưa bảo vệ', 'Success' in r and ver() == 61, why(r))
# --- khoá thật
adb('uninstall', P); r = install('v59-that'); a = ver() == 59; r2 = install('v60-xoay')
rec('16. Bản nháp KHÔNG đè được lên 1.0.59 thật', a and 'Success' not in r2 and ver() == 59, why(r2))
json.dump([[API, *x] for x in res], open(f'{OUT}/api{API}.json', 'w'), ensure_ascii=False, indent=1)
sys.exit(0 if all(x[1] for x in res) else 1)
