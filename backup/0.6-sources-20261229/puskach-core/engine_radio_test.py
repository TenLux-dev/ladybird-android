# -*- coding: utf-8 -*-
"""Engine-radio PoC (all 10 via LibWeb <audio>): navigate ?i=N -> tap body (trusted gesture) -> playing; switch MP3<->AAC; pause/play/next/stop via page MediaSession 4101; background/lockscreen; crash."""
import json, os, re, subprocess, time

T = 'adb-130243749V004997-v7GoAG._adb-tls-connect._tcp'
PKG = 'tech.tenlux.ladybird'
D = r'E:\Workspace\_work\release-032\release-058\puskach-core'
LOG = os.path.join(D, 'engine-log.txt')
NAMES = ['RP Main mp3', 'RP AAC', 'BBC WS mp3', 'Classic FM mp3', 'Record Main AAC', 'Record Big Hits AAC', 'Record Deep AAC', 'Европа Плюс mp3', 'Русское Радио mp3', 'Русское Радио AAC']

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
    except OSError:
        pass
    return out

def wait_for(pred, timeout):
    t0 = time.time()
    while time.time() - t0 < timeout:
        hit = [r for r in read_log() if pred(r)]
        if hit: return round(time.time() - t0, 1), hit[-1]
        time.sleep(0.35)
    return None, None

def open_i(i, timeout=9):
    sh(f"am start -a android.intent.action.VIEW -d 'http://127.0.0.1:8140/engine-radio.html?i={i}' -n {PKG}/.LadybirdActivity >/dev/null")
    t, hit = wait_for(lambda o: o.get('ev') == 'loaded' and o.get('i') == i, timeout)
    if hit is None: return None
    time.sleep(0.7)
    sh('input tap 540 700')   # trusted gesture on page body (above bottom bar) -> play(sel)
    t, hit = wait_for(lambda o: o.get('ev') == 'playing' and o.get('i') == i, 9)
    if hit: return t
    t, hit = wait_for(lambda o: o.get('ev') == 'tick' and o.get('i') == i and (o.get('t') or 0) > 0.2, 3)
    return round(t + 9, 1) if hit else None

sh('input keyevent KEYCODE_WAKEUP; sleep 1; logcat -c')
sh(f'am force-stop {PKG}; sleep 1; am start -n {PKG}/.LadybirdActivity >/dev/null; sleep 2')
print('== all 10 stations via engine <audio> (navigate ?i=N, tap body -> trust gesture -> play):')
res = []
for i in range(10):
    t = open_i(i)
    res.append(t)
    print('  %-2d %-20s %s' % (i, NAMES[i], ('PLAYING %ss' % t) if t is not None else 'no PLAYING in 9s'))
    time.sleep(0.5)
print('stations OK: %d/10' % sum(1 for x in res if x is not None))
print('  now ms:', sh("dumpsys media_session | grep -E 'Media button|state=PlaybackState' | head -2"))
print('  notif 4101:', sh("dumpsys notification --noredact | grep -cE 'id=4101'"), '| started audio configs:', sh('dumpsys audio | grep -cE "AudioPlaybackConfiguration.*state:started"'))

# pause / play via page MediaSession (media keys -> 4101 session callbacks)
sh('logcat -c')
print('\n== pause via KEYCODE_MEDIA_PAUSE (page 4101 session):')
sh('input keyevent 127'); time.sleep(2)
print('  started configs:', sh('dumpsys audio | grep -cE "AudioPlaybackConfiguration.*state:started"'), '| ms:', sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")[:110])
print('== play via KEYCODE_MEDIA_PLAY:')
sh('input keyevent 126'); time.sleep(3)
print('  started configs:', sh('dumpsys audio | grep -cE "AudioPlaybackConfiguration.*state:started"'), '| ms:', sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")[:110])

# background/lockscreen on station 4 (Record Main AAC)
print('\n== background/lockscreen on station 4 (Radio Record Main AAC):')
sh('am force-stop ' + PKG); time.sleep(1)
t = open_i(4)
print('  playing in', t, 's | ms:', sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")[:100])
sh('input keyevent KEYCODE_SLEEP')
t0 = time.monotonic()
for k in range(30):  # 150 s
    time.sleep(5)
    rows = read_log(); tk = [o for o in rows if o.get('ev') == 'tick' and o.get('_mono', 0) > t0]
    if k in (5, 11, 17, 23, 29):
        st = sh('dumpsys audio | grep -cE "AudioPlaybackConfiguration.*state:started"').strip()
        ms = sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")
        print('  +%ss: ticks=%d last_t=%s started=%s ms=%s' % (int(time.monotonic()-t0), len(tk), (tk[-1].get('t') if tk else None), st, (re.search(r'state=(\w+)', ms).group(1) if re.search(r'state=(\w+)', ms) else '?')))
rows = read_log(); tk = [o for o in rows if o.get('ev') == 'tick' and o.get('_mono', 0) > t0]
print('  during 150s sleep: ticks=%d, t: %s -> %s' % (len(tk), (tk[0].get('t') if tk else None), (tk[-1].get('t') if tk else None)))
sh('input keyevent KEYCODE_WAKEUP; sleep 1; input swipe 540 2100 540 700 200; sleep 2')
t, hit = wait_for(lambda o: o.get('ev') == 'tick' and o.get('i') == 4 and o.get('_mono', 0) > time.monotonic() - 10, 10)
print('  after wake: tick t=', (hit.get('t') if hit else None), '| started=', sh('dumpsys audio | grep -cE "AudioPlaybackConfiguration.*state:started"').strip(), '| ms=', sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")[:90])

# stop via page session (KEYCODE_MEDIA_STOP)
sh('input keyevent 86'); time.sleep(2.5)
print('\n== after KEYCODE_MEDIA_STOP: started configs:', sh('dumpsys audio | grep -cE "AudioPlaybackConfiguration.*state:started"'), '| ms:', sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")[:90])
print('  last log evs:', [(o.get('ev'), o.get('i')) for o in read_log()[-4:]])
print('== crash tech.tenlux lines:', sh("logcat -b crash -d | grep -c 'tech.tenlux'"))
print('== FATAL/ANR:', sh("logcat -d | grep -E 'FATAL EXCEPTION|ANR in' | grep -v adbd | head -2") or 'none')
