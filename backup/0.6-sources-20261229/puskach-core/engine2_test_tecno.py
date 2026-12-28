# -*- coding: utf-8 -*-
"""0.6.0-engine Эфир на Tecno (screen ON only, NO sleep/lock): 10 станций, pause/play/stop, фон HOME 60 с, 0 FATAL."""
import json, re, subprocess, time

T = 'adb-130243749V004997-v7GoAG._adb-tls-connect._tcp'; PKG = 'tech.tenlux.ladybird'
URL = 'http://127.0.0.1:8141/radio.html'
NAMES = ['RP Main mp3', 'RP AAC', 'BBC WS mp3', 'Classic FM mp3', 'Record Main AAC', 'Record Big Hits AAC', 'Record Deep AAC', 'Европа Плюс mp3', 'Русское Радио mp3', 'Русское Радио AAC']

def sh(cmd, timeout=45):
    r = subprocess.run(['adb', '-s', T, 'shell', cmd], capture_output=True, timeout=timeout)
    return (r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace')).strip()

def events():
    out = sh('logcat -d -s RadioPage:I')
    res = []
    for l in out.splitlines():
        if 'RadioPage' in l and '{' in l:
            try: res.append(json.loads(l[l.index('{'):]))
            except Exception: pass
    return res

def wait_ev(pred, timeout):
    t0 = time.time()
    while time.time() - t0 < timeout:
        hit = [e for e in events() if pred(e)]
        if hit: return round(time.time() - t0, 1), hit[-1]
        time.sleep(0.35)
    return None, None

def started():
    return sh('dumpsys audio | grep -cE "AudioPlaybackConfiguration.*state:started"').strip()

def ms():
    o = sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")
    m = re.search(r'state=(\w+)', o); return m.group(1) if m else '?'

def open_station(i):
    sh('logcat -c')
    sh(f"am start -a android.intent.action.VIEW -d '{URL}?i={i}' -n {PKG}/.LadybirdActivity >/dev/null")
    t, hit = wait_ev(lambda e: e.get('ev') == 'loaded' and e.get('i') == i, 10)
    if hit is None: return None
    time.sleep(0.6)
    sh('input tap 540 200')
    t, hit = wait_ev(lambda e: (e.get('ev') == 'playing' and e.get('i') == i) or (e.get('ev') == 'tick' and e.get('i') == i and (e.get('t') or 0) > 0.1), 10.0)
    return t if hit else None

sh('input keyevent KEYCODE_WAKEUP; sleep 1')
sh(f'am force-stop {PKG}; sleep 1; logcat -c; am start -n {PKG}/.RadioActivity >/dev/null; sleep 5')
evs = events(); ld = [e for e in evs if e.get('ev') == 'loaded']
print('== RadioActivity -> radio.html loaded:', (ld[-1] if ld else None))
tmp = sh('uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml')
tx = [m.group(1) for m in re.finditer(r'text="([^"]*)"', tmp) if m.group(1).strip()]
print('   ui texts:', tx[:16])
print('\n== 10 stations (?i=N -> tap header -> audio.play):')
res = []
for i in range(10):
    t = open_station(i); res.append(t)
    print('  %d %-20s %s' % (i, NAMES[i], ('PLAYING %ss' % t) if t is not None else 'no PLAYING'))
    time.sleep(0.3)
print('stations OK: %d/10 | ms=%s started=%s notif4101=%s' % (sum(1 for x in res if x is not None), ms(), started(), sh("dumpsys notification --noredact | grep -cE 'id=4101'")))
print('   notif4102 count:', sh("dumpsys notification --noredact | grep -cE 'id=4102'"))
print('\n== pause/play via page MediaSession keys:')
sh('input keyevent 127'); time.sleep(2); print('  PAUSE: started=%s ms=%s' % (started(), ms()))
sh('input keyevent 126'); time.sleep(3); print('  PLAY: started=%s ms=%s' % (started(), ms()))
print('\n== background via HOME (screen on) 60 s:')
sh('logcat -c'); sh('input keyevent KEYCODE_HOME'); time.sleep(60)
tks = [e for e in events() if e.get('ev') == 'tick' and (e.get('t') or 0) > 0]
print('  +60s: started=%s ms=%s ticks=%d last_t=%s focus=%s' % (started(), ms(), len(tks), (tks[-1].get('t') if tks else None), sh('dumpsys window | grep -m1 mCurrentFocus | cut -c1-50')))
sh(f'am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 2')
print('  return: started=%s ms=%s' % (started(), ms()))
sh('logcat -c'); sh('input keyevent 86'); time.sleep(2.5)
print('== stop via KEYCODE_MEDIA_STOP: started=%s ms=%s' % (started(), ms()))
sh(f'am force-stop {PKG}; sleep 1; am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 3')
print('== crash tech.tenlux lines:', sh("logcat -b crash -d | grep -c 'tech.tenlux'"))
print('== FATAL/ANR:', sh("logcat -d | grep -E 'FATAL EXCEPTION|ANR in' | grep -v adbd | head -2") or 'none')
print('== state: locked=%s flags=%s crash=%s' % (sh('dumpsys trust | grep -m1 -o "deviceLocked=[0-9]"'), sh('ls /storage/emulated/0/Android/data/tech.tenlux.ladybird/files/*.flag 2>/dev/null | xargs -n1 basename | tr "\\n" " "'), sh('logcat -b crash -d | grep -c "tech.tenlux"')))
