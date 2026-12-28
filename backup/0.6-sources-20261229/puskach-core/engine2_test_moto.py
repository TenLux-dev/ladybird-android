# -*- coding: utf-8 -*-
"""0.6.0-engine Эфир (all-via-engine) на Moto: открытие локальной страницы движка, 10 станций, pause/play/stop, фон 60 с, локскрин 5 мин, 0 FATAL."""
import json, re, subprocess, time

T = 'ZY22DZVLMC'; PKG = 'tech.tenlux.ladybird'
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
            s = l[l.index('{'):]
            try: res.append(json.loads(s))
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

def unlock():
    sh('input keyevent KEYCODE_WAKEUP; sleep 1; input swipe 540 2100 540 700 200; sleep 1.8')
    if sh('dumpsys trust | grep -m1 -o "deviceLocked=[0-9]"') != 'deviceLocked=0':
        sh('input motionevent DOWN 265 1508; input motionevent MOVE 350 1508; input motionevent MOVE 440 1508; input motionevent MOVE 540 1508; input motionevent MOVE 630 1508; input motionevent MOVE 730 1508; input motionevent MOVE 815 1508; input motionevent MOVE 720 1620; input motionevent MOVE 620 1700; input motionevent MOVE 540 1783; input motionevent MOVE 540 1880; input motionevent MOVE 540 1970; input motionevent MOVE 540 2058; input motionevent UP 540 2058; sleep 2')

def wait_playing(i, timeout=10.0):
    return wait_ev(lambda e: (e.get('ev') == 'playing' and e.get('i') == i) or (e.get('ev') == 'tick' and e.get('i') == i and (e.get('t') or 0) > 0.1), timeout)

def open_station(i):
    sh('logcat -c')
    sh(f"am start -a android.intent.action.VIEW -d '{URL}?i={i}' -n {PKG}/.LadybirdActivity >/dev/null")
    t, hit = wait_ev(lambda e: e.get('ev') == 'loaded' and e.get('i') == i, 10)
    if hit is None: return None, None
    time.sleep(0.6)
    sh('input tap 300 90')
    t, hit = wait_playing(i, 10.0)
    return t, hit

print('== unlock Moto:', sh('dumpsys trust | grep -m1 -o "deviceLocked=[0-9]"'))
unlock()
print('   after unlock:', sh('dumpsys trust | grep -m1 -o "deviceLocked=[0-9]"'), '|', sh('dumpsys window | grep -m1 mCurrentFocus | cut -c1-60'))
sh('input keyevent KEYCODE_WAKEUP; svc power stayon true; input keyevent KEYCODE_HOME; sleep 1; logcat -c')
sh(f'am force-stop {PKG}; sleep 1; am start -n {PKG}/.RadioActivity >/dev/null; sleep 6')
evs = events()
ld = [e for e in evs if e.get('ev') == 'loaded']
print('\n== RadioActivity -> radio.html: loaded=', (ld[-1] if ld else None))
if ld:
    r = ld[-1]; print('   n=%s iw=%s ih=%s dpr=%s | rects[0..2]=' % (r.get('n'), r.get('iw'), r.get('ih'), r.get('dpr')), r.get('rects', [])[:3])
print('   ui texts:', [x for x in sh('uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml').split('text="')[1:] if x][:8] and '')
tmp = sh('uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml')
tx = [m.group(1) for m in re.finditer(r'text="([^"]*)"', tmp) if m.group(1).strip()]
print('   ui texts:', tx[:26])

print('\n== 10 stations (radio.html?i=N -> tap header -> audio.play):')
res = []
for i in range(10):
    t, hit = open_station(i)
    res.append(t)
    print('  %d %-20s %s' % (i, NAMES[i], ('PLAYING %ss' % t) if t is not None else 'no PLAYING'))
    time.sleep(0.4)
print('stations OK: %d/10' % sum(1 for x in res if x is not None))
print('  now: ms=%s started=%s notif4101=%s' % (ms(), started(), sh("dumpsys notification --noredact | grep -cE 'id=4101'")))

print('\n== pause/play via page MediaSession keys:')
sh('input keyevent 127'); time.sleep(2)
print('  PAUSE: started=%s ms=%s' % (started(), ms()))
sh('input keyevent 126'); time.sleep(3)
print('  PLAY: started=%s ms=%s' % (started(), ms()))

print('\n== background via HOME (screen on) 60 s on last station (Русское Радио AAC):')
sh('logcat -c'); sh('input keyevent KEYCODE_HOME')
t0 = time.time(); time.sleep(60)
tks = [e for e in events() if e.get('ev') == 'tick' and (e.get('t') or 0) > 0]
print('  +60s: started=%s ms=%s ticks=%d last_t=%s focus=%s' % (started(), ms(), len(tks), (tks[-1].get('t') if tks else None), sh('dumpsys window | grep -m1 mCurrentFocus | cut -c1-50')))
sh(f'am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 2')

print('\n== lockscreen 5 min on station 4 (Radio Record Main AAC):')
t, hit = open_station(4)
print('  playing in', t, 's | started', started(), '| ms', ms())
sh('logcat -c'); sh('input keyevent KEYCODE_SLEEP')
t0 = time.time()
for k in range(30):
    time.sleep(10)
    if k in (5, 14, 29):
        evs = events(); tks = [e for e in evs if e.get('ev') == 'tick']
        print('  +%ss: started=%s ms=%s ticks=%d last_t=%s' % (int(time.time()-t0), started(), ms(), len(tks), (tks[-1].get('t') if tks else None)))
print('  wake/unlock:')
unlock()
time.sleep(2)
print('  after unlock: locked=%s started=%s ms=%s' % (sh('dumpsys trust | grep -m1 -o "deviceLocked=[0-9]"'), started(), ms()))
print('== stop via KEYCODE_MEDIA_STOP:')
sh('input keyevent 86'); time.sleep(2.5)
print('  started=%s ms=%s' % (started(), ms()))

print('\n== main/start page sanity:')
sh(f'am force-stop {PKG}; sleep 1; am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 3')
tmp = sh('uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; cat /sdcard/ui.xml')
tx = [m.group(1) for m in re.finditer(r'text="([^"]*)"', tmp) if m.group(1).strip()]
print('  texts:', tx[:10])
print('== crash tech.tenlux lines:', sh("logcat -b crash -d | grep -c 'tech.tenlux'"))
print('== FATAL/ANR:', sh("logcat -d | grep -E 'FATAL EXCEPTION|ANR in' | grep -v adbd | head -2") or 'none')
sh('svc power stayon false')
