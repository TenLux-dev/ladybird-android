# -*- coding: utf-8 -*-
"""Engine-radio PoC: background test on Tecno via HOME (screen stays on) — AAC Radio Record Main, 150 s; then return & stop."""
import json, os, re, subprocess, time
T = 'adb-130243749V004997-v7GoAG._adb-tls-connect._tcp'
PKG = 'tech.tenlux.ladybird'
D = r'E:\Workspace\_work\release-032\release-058\puskach-core'
LOG = os.path.join(D, 'engine-log.txt')

def sh(cmd, timeout=40):
    r = subprocess.run(['adb', '-s', T, 'shell', cmd], capture_output=True, timeout=timeout)
    return (r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace')).strip()

def read_log():
    out = []
    try:
        for l in open(LOG, encoding='utf-8'):
            l = l.strip()
            if l.startswith('{'):
                try: out.append(json.loads(l))
                except Exception: pass
    except OSError: pass
    return out

def wait_for(pred, timeout, mono0):
    t0 = time.time()
    while time.time() - t0 < timeout:
        hit = [r for r in read_log() if r.get('_mono', 0) > mono0 and pred(r)]
        if hit: return round(time.time() - t0, 1), hit[-1]
        time.sleep(0.35)
    return None, None

def started():
    return sh('dumpsys audio | grep -cE "AudioPlaybackConfiguration.*state:started"').strip()

def ms():
    o = sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")
    m = re.search(r'state=(\w+)', o); return m.group(1) if m else '?'

print('locksettings get-disabled:', sh('locksettings get-disabled'))
sh('input keyevent KEYCODE_WAKEUP; sleep 1; logcat -c')
sh(f'am force-stop {PKG}; sleep 1; am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 2')
mono0 = time.monotonic()
sh(f"am start -a android.intent.action.VIEW -d 'http://127.0.0.1:8140/engine-radio.html?i=4' -n {PKG}/.LadybirdActivity >/dev/null")
t, hit = wait_for(lambda o: o.get('ev') == 'loaded' and o.get('i') == 4, 12, mono0)
print('loaded in', t, 's:', hit and {k: hit.get(k) for k in ('i', 'iw', 'ih', 'dpr')})
time.sleep(0.7)
sh('input tap 540 700')
t, hit = wait_for(lambda o: o.get('ev') == 'playing' and o.get('i') == 4, 10, mono0)
print('playing in', t, 's:', hit and {k: hit.get(k) for k in ('ev', 'i', 't')}, '| started', started(), '| ms', ms())
sh('logcat -c')
print('\n== HOME (app in background, screen ON) — 150 s:')
sh('input keyevent KEYCODE_HOME')
t0 = time.monotonic()
for k in range(30):
    time.sleep(5)
    if k in (5, 11, 17, 23, 29):
        rows = read_log(); tk = [o for o in rows if o.get('ev') == 'tick' and o.get('_mono', 0) > t0 and o.get('i') == 4]
        print('  +%ss: ticks=%d last_t=%s started=%s ms=%s focus=%s' % (int(time.monotonic()-t0), len(tk), (tk[-1].get('t') if tk else None), started(), ms(), sh('dumpsys window | grep -m1 mCurrentFocus | cut -c1-60')))
rows = read_log(); tk = [o for o in rows if o.get('ev') == 'tick' and o.get('_mono', 0) > t0 and o.get('i') == 4]
print('  during 150s background: ticks=%d, t: %s -> %s' % (len(tk), (tk[0].get('t') if tk else None), (tk[-1].get('t') if tk else None)))
print('  logcat LadybirdMedia tail:', [l.split('LadybirdMedia:')[-1].strip() for l in sh('logcat -d | grep LadybirdMedia | tail -2').splitlines()])
print('\n== return to app (am start main):')
sh(f'am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 3')
print('  started', started(), '| ms', ms(), '| focus:', sh('dumpsys window | grep -m1 mCurrentFocus | cut -c1-70'))
print('== stop via KEYCODE_MEDIA_STOP:')
sh('input keyevent 86'); time.sleep(2.5)
print('  started', started(), '| ms', ms(), '| last evs', [(o.get('ev'), o.get('i')) for o in read_log()[-3:]])
print('== crash tech.tenlux lines:', sh("logcat -b crash -d | grep -c 'tech.tenlux'"))
print('== FATAL/ANR:', sh("logcat -d | grep -E 'FATAL EXCEPTION|ANR in' | grep -v adbd | head -2") or 'none')
print('== lock disabled now:', sh('locksettings get-disabled'))
