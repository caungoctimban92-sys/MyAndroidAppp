"""Gõ bằng cách CHẠM phím trên bàn phím thật trong máy ảo: 1.0.60 rồi cài đè 1.0.61. Dùng: thu.py <api> <1.0.60.apk> <1.0.61.apk> <vi_syllables.txt>"""
import re, subprocess, sys, time, xml.etree.ElementTree as E
API, V53, OLD, NEW, ONHAP, SYL = int(sys.argv[1]), *sys.argv[2:7]
P = 'com.vietkey.keyboard'; DATA = f'/data/data/{P}'; IME = f'{P}/.ime.VietKeyIME'
bad = 0
def adb(*a, t=180):
    r = subprocess.run(['adb', *a], capture_output=True, text=True, timeout=t, errors='replace'); return (r.stdout + r.stderr).strip()
def shell(c): return adb('shell', c)
def rec(name, ok, note=''):
    global bad; bad += not ok; print('KQ', API, 'DAT' if ok else 'TRUOT', name, '|', str(note)[:300], flush=True)
def field():
    for _ in range(6):
        shell('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml')
        x = subprocess.run(['adb', 'exec-out', 'cat', '/sdcard/u.xml'], capture_output=True).stdout.decode('utf-8', 'replace')
        try:
            for n in E.fromstring(x).iter('node'):
                if n.get('class') == 'android.widget.EditText': return n.attrib
        except E.ParseError: pass
        time.sleep(1.5)
    ns = re.findall(r'text="([^"]+)"', x); print('man hinh dang co:', ' / '.join(ns)[:500], '| lop:', sorted(set(re.findall(r'class="([^"]+)"', x)))[:12], '|', x[:200] if not ns else '', flush=True)
    diag('khong_thay_o'); raise RuntimeError('không thấy ô gõ thử')
def text():
    t = field()['text']; return '' if t == HINT else t
def clear():
    for _ in range(4):
        if not text(): return
        shell('input keyevent 123'); shell('input keyevent ' + '67 ' * 45)
    raise RuntimeError('không xoá được ô: ' + text())
def diag(tag):
    import base64
    p = shell(f'cat {DATA}/shared_prefs/*.xml'); print('CHAN', API, tag, 'prefs:', re.findall(r'name="(?:telex|vni|number_row|autocorrect|search_bar)"[^>]*', p), '| ime:', shell('settings get secure default_input_method'), '| kieu o:', re.findall(r'inputType=\S+', shell('dumpsys input_method'))[:2], flush=True)
    c = [l for l in adb('logcat', '-d', '-b', 'crash').split('\n') if l.strip()][-14:]; print('CHAN', API, tag, 'crash:', c, flush=True)
    b = subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout; open('/tmp/s.png', 'wb').write(b)
    subprocess.run(['python3', '-m', 'pip', 'install', '-q', '--break-system-packages', 'pillow'], capture_output=True)
    subprocess.run(['python3', '-c', "from PIL import Image; i=Image.open('/tmp/s.png').convert('RGB'); i.resize((360,int(i.height*360/i.width))).save('/tmp/s.jpg',quality=45)"])
    print('ANH', API, tag, base64.b64encode(open('/tmp/s.jpg', 'rb').read()).decode(), flush=True)
def tap(x, y): shell(f'input tap {int(x)} {int(y)}')
def shown():
    d = shell('dumpsys input_method'); return ('mInputShown=true' in d or 'inputShown=true' in d or 'mIsInputViewShown=true' in d) and shell('settings get secure default_input_method') == IME
def start(where='app'):
    """app: ô "Gõ thử" của Vie-KeyBoard. khac: ô của ứng dụng khác. web: ô trong trang web."""
    shell(f'am force-stop {P}'); shell('am force-stop thu.onhap')
    for _ in range(20):
        shell(f'ime enable {IME}'); shell(f'ime set {IME}'); time.sleep(1.5)
        if shell('settings get secure default_input_method') == IME: break
    shell(f'am start -W -n {P}/.MainActivity' if where == 'app' else f'am start -W -n thu.onhap/.Man --ez web {str(where == "web").lower()} --ez chat {str(where == "chat").lower()} --ez ma {str(where == "ma").lower()}'); time.sleep(6)
    global HINT; HINT = 'Gõ thử tại đây…'
    a = list(map(int, re.findall(r'\d+', field()['bounds'])))
    for _ in range(8):
        tap((a[0]+a[2])/2, (a[1]+a[3])/2); time.sleep(3)
        if shown(): return
    diag('ban_phim_khong_hien'); raise RuntimeError('Vie-KeyBoard không hiện')
def calibrate():
    """Bố cục phím mặc định trên pixel_4 (đo từ ảnh chụp); gõ thử một chữ ở mỗi hàng để chắc toạ độ đúng."""
    global R; d = .0434 if API >= 35 else 0; R = {'t': H * (.678 + d), 'g': H * (.739 + d), 'v': H * (.800 + d), ' ': H * (.861 + d)}  # Android 15+: bàn phím nằm sát đáy hơn
    clear(); typ('t'); typ('g'); typ('v'); got = text().lower()
    if got != 'tgv': diag('sai_toa_do'); raise RuntimeError('toạ độ phím sai: ' + got)
    clear(); return R
def typ(s):
    for c in s:
        time.sleep(.12)
        if c == ' ': tap(W * .5, R[' '])
        elif c in 'qwertyuiop': tap(W * ('qwertyuiop'.index(c) + .5) / 10, R['t'])
        elif c in 'asdfghjkl': tap(W * ('asdfghjkl'.index(c) + 1) / 10, R['g'])
        else: tap(W * ('zxcvbnm'.index(c) + 2) / 10, R['v'])
    time.sleep(1)
def case(right, left_keys, home=True, back=0):
    """Gõ [right], đưa con trỏ về đầu (hoặc lùi [back] chữ), rồi gõ tiếp [left_keys]."""
    clear(); typ(right); time.sleep(.5)
    if home: shell('input keyevent 122')
    for _ in range(back): shell('input keyevent 21')
    time.sleep(1); typ(left_keys); return text().lower()
CASES = [("Chèn 'ddinhf' sát trước 'nhé'", ('nhes', 'ddinhf'), 'đìnhnhé', True), ("Chèn 'conf' sát trước 'từ'", ('tuwf', 'conf'), 'còntừ', True),
         ("Chèn 'cunhx' + cách trước 'đi' (tự sửa)", ('ddi', 'cunhx '), 'cũng đi', True), ("Chèn 'khogn' + cách trước 'về' (tự sửa)", ('veef', 'khogn '), 'không về', True),
         ("Gõ cuối câu 'khogn' + cách (tự sửa)", ('khogn ', '', False), 'không ', False), ("Sửa giữa từ 'ho|ang' + f", ('hoang', 'f', False, 3), 'hoàng', False)]
PROBE = {'khogn ': 'không', 'tooi khogn ': 'tôi không', 'tooi khogn bieets ': 'tôi không biết', 'cunhx ': 'cũng', 'nguoiwf ta khogn ': 'người ta không'}
TEN = {'app': 'ô trong app', 'khac': 'ứng dụng khác', 'web': 'trang web', 'chat': 'khung chat không gợi ý', 'ma': 'ô mã'}
def probe(ver, where, must):
    for k in ['khogn ', 'tooi khogn ', 'khogn ', 'tooi khogn bieets ', 'cunhx ', 'nguoiwf ta khogn ']:
        clear(); typ(k); got = text(); ok = got.lower().strip() == PROBE[k]
        if must: rec(f'{ver}, {TEN[where]}: tự sửa cuối câu {k!r}', ok, got)
        else: print('SO', API, ver, TEN[where], repr(k), 'đúng' if ok else 'SAI', '|', got, flush=True)
def run(ver, where, must):
    for name, a, want, _ in CASES:
        got = case(*a); ok = got.strip() == want.strip()
        if must: rec(f'{ver}, {TEN[where]}: {name}', ok, got)
        else: print('SO', API, ver, TEN[where], name, 'đúng' if ok else 'SAI', '|', got, flush=True)
def every(ver, must):
    for w in ('app', 'khac', 'web'):
        try: start(w); calibrate(); probe(ver, w, must); run(ver, w, must)
        except Exception as e:
            diag(f'{ver}_{w}')
            if must: rec(f'{ver}, {TEN[w]}', False, f'{type(e).__name__}: {e}')
            else: print('SO', API, ver, TEN[w], 'KHONG CHAY DUOC', e, flush=True)
def words(): return {l.split('\t')[1] for l in shell(f'cat {DATA}/files/user_dict.txt').replace('\r', '').split('\n') if l.startswith('W\t')}

adb('root'); time.sleep(3); adb('wait-for-device'); W, H = map(int, re.findall(r'(\d+)x(\d+)', shell('wm size'))[-1])
for k in ('window_animation_scale', 'transition_animation_scale', 'animator_duration_scale'): shell(f'settings put global {k} 0')
shell('settings put secure show_ime_with_hard_keyboard 1'); adb('install', ONHAP)
r = adb('install', OLD); shell(f'pm grant {P} android.permission.POST_NOTIFICATIONS'); rec('Cài 1.0.62 chính thức', 'Success' in r, r[-60:])
syl = [w for w in (l.split()[0] for l in open(SYL, encoding='utf-8') if l.strip()) if w.isalpha() and w == w.lower()]
seed = list(dict.fromkeys(syl))[:1462]; open('/tmp/d.txt', 'w', encoding='utf-8').write(''.join(f'W\t{w}\t{5 + i % 7}\n' for i, w in enumerate(seed)))
shell(f'mkdir -p {DATA}/files'); adb('push', '/tmp/d.txt', '/data/local/tmp/d.txt'); u = shell(f'stat -c %u {DATA}')
shell(f'cp /data/local/tmp/d.txt {DATA}/files/user_dict.txt; chown -R {u}:{u} {DATA}/files; restorecon -R {DATA}'); rec('Có sẵn 1.462 từ đã học', len(words()) == 1462, len(words()))
start('chat'); calibrate(); probe('1.0.62', 'chat', False); shell('input keyevent 4'); time.sleep(2); before = words()
r = adb('install', '-r', NEW); v = re.search(r'versionCode=(\d+)', shell(f'dumpsys package {P}'))[1]
rec('Cài đè 1.0.63 lên 1.0.62', 'Success' in r and v == '63', f'{v} {r[-60:]}'); rec('Còn đủ 1.462 từ ngay sau khi cài đè', set(seed) <= words() and before <= words(), len(words()))
for w in ('chat', 'khac', 'app'): start(w); calibrate(); probe('1.0.63', w, True); run('1.0.63', w, True)
start('ma'); calibrate(); typ('khogn '); rec('1.0.63, ô mã / tên đăng nhập: giữ nguyên chữ đã gõ', text().lower().strip() == 'khogn', text())
shell('input keyevent 4'); time.sleep(3); rec('Dùng xong vẫn còn đủ 1.462 từ', set(seed) <= words(), len(words()))
crash = [l for l in adb('logcat', '-d', '-b', 'crash').split('\n') if P in l]; rec('Không lần nào bị văng', not crash, crash[:1])
sys.exit(1 if bad else 0)
