# -*- coding: utf-8 -*-
"""Puskach MVP-1a device smoke on Moto: screen, play, switch, pause/resume, next, stop, wakelock, media_session, crash."""
import subprocess, re, time, sys
T = 'ZY22DZVLMC'
PKG = 'tech.tenlux.ladybird'

def sh(cmd, timeout=40):
    r = subprocess.run(['adb', '-s', T, 'shell', cmd], capture_output=True, timeout=timeout)
    return (r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace'))

def nodes():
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
    return out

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
            sh('input swipe 540 1700 540 900 300')
            time.sleep(1.0)
    return False

def plog(n=8):
    out = sh("logcat -d -s Puskach:I | tail -%d" % n)
    return [l.split('Puskach')[-1].strip() if 'Puskach' in l else l for l in out.splitlines() if l.strip()]

def ms():
    out = sh("dumpsys media_session | grep -E 'PuskachRadio|state=PlaybackState|package=tech.tenlux' | head -6")
    return [l.strip()[:150] for l in out.splitlines() if l.strip()]

def svc():
    out = sh(f'dumpsys activity services {PKG} | grep -E "RadioPlaybackService|foreground|isForeground|startRequested" | head -6')
    return [l.strip()[:140] for l in out.splitlines() if l.strip()]

def wake():
    out = sh("dumpsys power | grep -i 'Puskach:playback' | head -3")
    return [l.strip()[:120] for l in out.splitlines() if l.strip()]

def step(title, fn):
    print('\n== ' + title)
    fn()

state = {}
sh('input keyevent KEYCODE_WAKEUP; svc power stayon true')
sh('am force-stop ' + PKG + '; sleep 1; logcat -c')
sh(f'am start -n {PKG}/.RadioActivity >/dev/null; sleep 2.5')
print('== screen texts:', texts())
tap_text('Radio Paradise — Main Mix')
time.sleep(5)
print('\n== after tap Radio Paradise: logs'); [print('  ', l) for l in plog(6)]
print('  media_session:'); [print('  ', l) for l in ms()]
print('  service:'); [print('  ', l) for l in svc()]
print('  wakelock:'); [print('  ', l) for l in wake()]
print('  ui status:', [t for t in texts() if ' — ' in t or 'Play' in t or 'Pause' in t or 'Игра' in t or 'Пауза' in t][:4])

# switch station (visible row or scroll)
ok = tap_text('Radio Record — Main', scroll=True)
time.sleep(5)
print('\n== switch to Radio Record — Main (tap ok=%s): logs' % ok); [print('  ', l) for l in plog(8)]
print('  ui status:', [t for t in texts() if ' — ' in t][:4])

# pause via MediaSession dispatch
sh('cmd media_session dispatch pause')
time.sleep(1.5)
print('\n== after dispatch pause: logs'); [print('  ', l) for l in plog(4)]
print('  media_session:'); [print('  ', l) for l in ms()]
print('  wakelock:', wake())

# resume via dispatch play
sh('cmd media_session dispatch play')
time.sleep(4)
print('\n== after dispatch play: logs'); [print('  ', l) for l in plog(5)]
print('  wakelock:'); [print('  ', l) for l in wake()]

# next station
sh('cmd media_session dispatch next')
time.sleep(4)
print('\n== after dispatch next: logs'); [print('  ', l) for l in plog(6)]
print('  ui status:', [t for t in texts() if ' — ' in t][:4])

# notification check
n = sh('dumpsys notification --noredact | grep -E "id=4102|radio-playback|android.media.session.MediaStyle|pkg=tech.tenlux" | head -14')
print('\n== notification dump:'); [print('  ', l.strip()[:150]) for l in n.splitlines() if l.strip()]

# stop
sh('cmd media_session dispatch stop')
time.sleep(2)
print('\n== after dispatch stop: logs'); [print('  ', l) for l in plog(5)]
print('  service:'); [print('  ', l) for l in svc()]
print('  wakelock:', wake())
print('  ui status:', [t for t in texts() if ' — ' in t][:4])

print('\n== crash buffer bytes:', sh('logcat -b crash -d | wc -c').strip())
fat = sh("logcat -d | grep -E 'FATAL EXCEPTION|AndroidRuntime.*FATAL' | head -3")
print('== FATAL:', fat.strip() or 'none')
