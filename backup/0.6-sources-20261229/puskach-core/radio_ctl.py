# -*- coding: utf-8 -*-
"""Ether controls via media keys + UI buttons (MediaSession callbacks) on Moto."""
import subprocess, re, time
T = 'ZY22DZVLMC'; PKG = 'tech.tenlux.ladybird'
def sh(cmd, timeout=40):
    r = subprocess.run(['adb', '-s', T, 'shell', cmd], capture_output=True, timeout=timeout)
    return (r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace')).strip()
def nodes():
    for _ in range(4):
        sh('uiautomator dump /sdcard/ui.xml >/dev/null 2>&1')
        x = sh('cat /sdcard/ui.xml'); out = []
        for m in re.finditer(r'<node [^>]*>', x):
            s = m.group(0); tm = re.search(r'text="([^"]*)"', s); bm = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', s)
            if tm and bm and tm.group(1).strip():
                x1, y1, x2, y2 = map(int, bm.groups()); out.append((tm.group(1), x1, y1, x2, y2))
        if out: return out
        time.sleep(0.7)
    return []
def tap_text(text):
    for t, x1, y1, x2, y2 in nodes():
        if t == text:
            sh(f'input tap {(x1+x2)//2} {(y1+y2)//2}'); return True
    return False
def plog():
    out = sh('logcat -d -s Puskach:I')
    return [l.split('Puskach :')[-1].strip() for l in out.splitlines() if ' Puskach' in l]
def ms():
    o = sh("dumpsys media_session | grep -E 'state=PlaybackState' | head -1")
    m = re.search(r'state=(\d+)', o); return m.group(1) if m else '?'
def wl():
    o = sh("dumpsys power | grep -c 'Puskach:playback'"); return o
def svc():
    return sh(f'dumpsys activity services {PKG} | grep -c RadioPlaybackService')

print('start: ms state', ms(), '(3=PLAYING,2=PAUSED,6=BUFFERING,0=none)', '| wakelock lines', wl(), '| svc', svc())
sh('logcat -c')
sh('input keyevent 127'); time.sleep(2)   # MEDIA_PAUSE
print('MEDIA_PAUSE: plog', plog()[-4:], '| ms', ms(), '| wakelock', wl())
sh('logcat -c')
sh('input keyevent 126'); time.sleep(4)   # MEDIA_PLAY
print('MEDIA_PLAY: plog', plog()[-5:], '| ms', ms(), '| wakelock', wl())
sh('logcat -c')
sh('input keyevent 87'); time.sleep(4)    # MEDIA_NEXT
print('MEDIA_NEXT: plog', plog()[-5:], '| ms', ms(), '| ui', [x for x in [n[0] for n in nodes()] if ' — ' in x][:2])
sh('logcat -c'); ok = tap_text('Стоп'); time.sleep(2)
print('tap Стоп ok=%s: plog %s | ms %s | wakelock %s | svc %s' % (ok, plog()[-4:], ms(), wl(), svc()))
print('crash tech.tenlux lines:', sh("logcat -b crash -d | grep -c 'tech.tenlux'"))
