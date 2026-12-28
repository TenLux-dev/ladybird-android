# -*- coding: utf-8 -*-
"""Ether/Puskach MVP-1a: Moto smoke — UI, 10 stations, pause/resume, next, stop, wakelock, media_session, notification, lockscreen, crash."""
import subprocess, re, time

T = 'ZY22DZVLMC'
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

def tap_text(text):
    for phase in (0, 1):
        if phase == 0:
            ns = nodes()
        else:
            # прокрутить список вверх до упора, затем искать вниз
            for _ in range(3):
                sh('input swipe 540 900 540 1750 250')
                time.sleep(0.4)
            ns = []
        for _ in range(7):
            for t, x1, y1, x2, y2 in ns:
                if t == text:
                    sh(f'input tap {(x1+x2)//2} {(y1+y2)//2}')
                    return True
            sh('input swipe 540 1750 540 850 300')
            time.sleep(0.7)
            ns = nodes()
    return False

def plog():
    out = sh('logcat -d -s Puskach:I')
    res = []
    for l in out.splitlines():
        if ' Puskach' in l:
            res.append(l.split('Puskach :')[-1].strip() if 'Puskach :' in l else l.strip())
    return res

def ms_state():
    out = sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -2")
    m = re.search(r'state=(\d+)', out)
    return m.group(1) if m else '?'

def wakelock():
    out = sh("dumpsys power | grep -i 'Puskach:playback' | head -2")
    return out.replace('\n', ' | ')[:110]

def wait_state(want, timeout=9.0):
    t0 = time.time()
    while time.time() - t0 < timeout:
        lines = plog()
        if any(('state=' + want) in l for l in lines):
            return round(time.time() - t0, 1)
        if any('reconnect exhausted' in l for l in lines):
            return None
        time.sleep(0.4)
    return None

sh('input keyevent KEYCODE_WAKEUP; svc power stayon true')
sh(f'am force-stop {PKG}; sleep 1; logcat -c')
sh(f'am start -n {PKG}/.RadioActivity >/dev/null; sleep 2.5')
tx = texts()
print('UI (%d texts):' % len(tx), tx[:6], '... last:', tx[-3:])
stations = [
    'Radio Paradise — Main Mix',
    'Radio Paradise — Main Mix (AAC)',
    'BBC World Service',
    'Classic FM UK',
    'Radio Record — Main',
    'Radio Record — Big Hits',
    'Radio Record — Deep',
    'Европа Плюс',
    'Русское Радио',
    'Русское Радио (AAC)',
]

# ---- 10 stations: tap -> wait PLAYING (max 9 s each)
print('\n== 10 stations (tap -> wait PLAYING up to 9 s):')
results = []
for name in stations:
    sh('logcat -c')
    ok = tap_text(name)
    t = wait_state('PLAYING', 9.0) if ok else None
    res = 'PLAYING %ss' % t if t is not None else ('no PLAYING' if ok else 'TAP FAIL')
    results.append((name, res))
    print('  %-34s %s' % (name, res))
    if t is not None:
        time.sleep(0.5)

# ---- detailed checks on last PLAYING station (or first)
playing = [n for n, r in results if r.startswith('PLAYING')]
print('\n== detailed check on:', playing[0] if playing else stations[0])
sh('logcat -c')
if not playing:
    tap_text(stations[0]); wait_state('PLAYING', 9.0)
time.sleep(1.0)
print('  media_session state:', ms_state(), '(3=PLAYING)')
print('  wakelock:', wakelock() or 'NONE')
n = sh('dumpsys notification --noredact | grep -E "id=4102|mId=.radio-playback|mName=.Эфир|MediaStyle" | head -6')
print('  notification:'); [print('    ', l.strip()[:130]) for l in n.splitlines() if l.strip()]

# pause via MediaSession dispatch
sh('cmd media_session dispatch pause'); time.sleep(1.5)
print('\n== pause: plog tail:', plog()[-2:], '| ms state:', ms_state(), '(2=PAUSED) | wakelock:', wakelock() or 'NONE')
# resume
sh('logcat -c'); sh('cmd media_session dispatch play')
t = wait_state('PLAYING', 8.0)
print('== resume: PLAYING in', t, 's | ms state:', ms_state(), '| wakelock:', (wakelock() or 'NONE')[:60])
# next
sh('logcat -c'); tap_text('Radio Paradise — Main Mix')
wait_state('PLAYING', 9.0)
sh('logcat -c'); sh('cmd media_session dispatch next')
t = wait_state('PLAYING', 9.0)
print('== next (dispatch): PLAYING in', t, 's | ui status:', [x for x in texts() if ' — ' in x][:3])

# ---- lockscreen 20 s while playing
print('\n== lockscreen 20 s:')
sh('input keyevent KEYCODE_SLEEP')
time.sleep(20)
print('  after sleep plog tail:', plog()[-2:] or 'none', '| wakelock:', (wakelock() or 'NONE')[:80])
sh('input keyevent KEYCODE_WAKEUP; sleep 1; input swipe 540 2100 540 700 200; sleep 1.8')
sh('input motionevent DOWN 265 1508; input motionevent MOVE 350 1508; input motionevent MOVE 440 1508; input motionevent MOVE 540 1508; input motionevent MOVE 630 1508; input motionevent MOVE 730 1508; input motionevent MOVE 815 1508; input motionevent MOVE 720 1620; input motionevent MOVE 620 1700; input motionevent MOVE 540 1783; input motionevent MOVE 540 1880; input motionevent MOVE 540 1970; input motionevent MOVE 540 2058; input motionevent UP 540 2058; sleep 2')
print('  after unlock: ms state', ms_state(), '| focus:', sh('dumpsys window | grep -m1 mCurrentFocus | cut -c1-70'))
print('  ui status:', [x for x in texts() if ' — ' in x][:3])

# stop
sh('logcat -c'); sh('cmd media_session dispatch stop'); time.sleep(2)
print('\n== stop: plog:', plog()[-3:])
print('  ms state:', ms_state(), '(0/1=stopped/idle) | wakelock:', wakelock() or 'NONE')
svc = sh(f'dumpsys activity services {PKG} | grep -c "RadioPlaybackService"')
print('  service records:', svc)

# crash check (app only)
crash = sh("logcat -b crash -d | grep -c 'tech.tenlux'")
fatal = sh("logcat -d | grep -E 'FATAL EXCEPTION|ANR in' | head -3")
print('\n== crash buffer lines mentioning tech.tenlux:', crash)
print('== FATAL/ANR lines in main log:', (fatal or 'none')[:200])
