# -*- coding: utf-8 -*-
"""0.6.0-test bundle smoke on Tecno (owner build): start page texts, Ether screen, MP3 play, AAC station diagnostics."""
import subprocess, re, time

T = 'adb-130243749V004997-v7GoAG._adb-tls-connect._tcp'
PKG = 'tech.tenlux.ladybird'

def sh(cmd, timeout=40):
    r = subprocess.run(['adb', '-s', T, 'shell', cmd], capture_output=True, timeout=timeout)
    return (r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace')).strip()

def nodes():
    for _ in range(4):
        sh('uiautomator dump /sdcard/ui.xml >/dev/null 2>&1')
        x = sh('cat /sdcard/ui.xml')
        out = []
        for m in re.finditer(r'<node [^>]*>', x):
            s = m.group(0)
            tm = re.search(r'text="([^"]*)"', s)
            bm = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', s)
            if tm and bm and tm.group(1).strip():
                x1, y1, x2, y2 = map(int, bm.groups())
                out.append((tm.group(1), x1, y1, x2, y2))
        if out:
            return out
        time.sleep(0.7)
    return []

def texts():
    return [n[0] for n in nodes()]

def tap_text(text, scroll=False):
    for attempt in range(5 if scroll else 1):
        ns = nodes()
        for t, x1, y1, x2, y2 in ns:
            if t == text:
                sh(f'input tap {(x1+x2)//2} {(y1+y2)//2}')
                return True
        if scroll:
            sh('input swipe 540 1750 540 850 300')
            time.sleep(0.7)
    return False

def plog(lines=None):
    out = sh('logcat -d -s Puskach:I')
    res = [l.split('Puskach :')[-1].strip() for l in out.splitlines() if ' Puskach' in l]
    return res if lines is None else res[-lines:]

def mp_err():
    out = sh("logcat -d | grep -E 'MediaPlayer.*error|NuPlayer|AwesomePlayer|OMX.*[Ee]rror|MediaHTTP' | tail -8")
    return [l.strip()[:160] for l in out.splitlines() if l.strip()]

def ms():
    o = sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")
    m = re.search(r'state=(\d+)', o)
    return m.group(1) if m else '?'

def wait_playing(timeout=12.0):
    t0 = time.time()
    while time.time() - t0 < timeout:
        lines = plog()
        if any('state=PLAYING' in l for l in lines):
            return round(time.time() - t0, 1)
        if any('reconnect exhausted' in l for l in lines):
            return None
        time.sleep(0.4)
    return None

sh('input keyevent KEYCODE_WAKEUP; sleep 1')
# 1) start page (main activity) — just texts
sh(f'am force-stop {PKG}; sleep 1; am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 4')
tx = texts()
print('== main/start page texts (%d):' % len(tx), [t for t in tx if any(k in t for k in ('Поиск', 'Здесь', 'Изменить', 'сайты', 'Готово', 'Помогите', 'Введите', 'Часы', 'Топ', 'Заметка', 'Эфир'))][:14])

# 2) Ether screen
sh(f'am start -n {PKG}/.RadioActivity >/dev/null; sleep 2.5')
tx = texts()
print('\n== Ether screen texts (%d):' % len(tx), tx[:4], '... stations:', len([t for t in tx if ' · ' in t]))

# 3) MP3 play
sh('logcat -c')
tap_text('Radio Paradise — Main Mix')
t = wait_playing(12.0)
print('\n== Radio Paradise MP3: PLAYING in %ss | ms state %s' % (t, ms()))
print('   plog:', plog(6))

# 4) AAC: Radio Record Main
sh('logcat -c'); ok = tap_text('Radio Record — Main', scroll=True)
t = wait_playing(20.0)
print('\n== Radio Record — Main (AAC) tap ok=%s: PLAYING in %s | ms state %s' % (ok, t, ms()))
print('   plog:', plog(14))
print('   media errors:', mp_err())

# 5) AAC: Radio Paradise AAC
sh('logcat -c'); ok = tap_text('Radio Paradise — Main Mix (AAC)', scroll=False)
t = wait_playing(20.0)
print('\n== Radio Paradise AAC tap ok=%s: PLAYING in %s | ms state %s' % (ok, t, ms()))
print('   plog:', plog(14))
print('   media errors:', mp_err())

# 6) stop & back to start page
sh('logcat -c')
tap_text('Стоп')
time.sleep(1.5)
print('\n== after Стоп plog:', plog(4), '| ms state:', ms())
print('   service records:', sh(f'dumpsys activity services {PKG} | grep -c RadioPlaybackService'))
sh(f'am force-stop {PKG}; sleep 1; am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 3')
tx = texts()
print('\n== final main texts:', [t for t in tx if any(k in t for k in ('Поиск', 'Здесь', 'Изменить', 'Введите'))][:6])
print('== crash tech.tenlux lines:', sh("logcat -b crash -d | grep -c 'tech.tenlux'"))
print('== FATAL/ANR:', sh("logcat -d | grep -E 'FATAL EXCEPTION|ANR in' | head -2") or 'none')
