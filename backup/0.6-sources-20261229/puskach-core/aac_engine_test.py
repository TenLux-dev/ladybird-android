# -*- coding: utf-8 -*-
"""Engine AAC test: open local page with <audio> AAC streams in Limes on Tecno; read page status, media_session 4101, logs."""
import subprocess, re, time
T = 'adb-130243749V004997-v7GoAG._adb-tls-connect._tcp'
PKG = 'tech.tenlux.ladybird'
def sh(cmd, timeout=40):
    r = subprocess.run(['adb', '-s', T, 'shell', cmd], capture_output=True, timeout=timeout)
    return (r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace')).strip()
def texts():
    for _ in range(3):
        sh('uiautomator dump /sdcard/ui.xml >/dev/null 2>&1')
        x = sh('cat /sdcard/ui.xml')
        out = [m.group(1) for m in re.finditer(r'<node [^>]*text="([^"]*)"', x) if m.group(1).strip()]
        if out: return out
        time.sleep(0.7)
    return []
sh('input keyevent KEYCODE_WAKEUP; sleep 1; logcat -c')
sh(f"am start -a android.intent.action.VIEW -d 'http://127.0.0.1:8140/aac-test.html' -n {PKG}/.LadybirdActivity >/dev/null")
time.sleep(6)
tx = texts()
print('== t6 page status:')
for t in tx:
    if 'a1' in t or 'PLAYING' in t or 'waiting' in t or 'ERROR' in t:
        print('  ', t[:300])
time.sleep(8)
tx = texts()
print('== t14 page status:')
for t in tx:
    if 'a1' in t or 'PLAYING' in t or 'waiting' in t or 'ERROR' in t:
        print('  ', t[:300])
print('== other page texts:', [t for t in tx if t not in ('', )][:6])
print('== media_session:')
print(sh("dumpsys media_session | grep -E 'LadybirdPage|PuskachRadio|state=PlaybackState' | head -6"))
print('== notification 4101:')
print(sh("dumpsys notification --noredact | grep -E 'id=4101|id=4102|media-playback|radio-playback|MediaStyle' | head -8"))
print('== audio state:')
print(sh("dumpsys audio | grep -iE 'players|isMusicActive|AudioPlaybackConfiguration' | head -6"))
print('== logs (audio/AAC/ADTS/decoder):')
lg = sh("logcat -d | grep -iE 'AAC|ADTS|LibMedia|MediaCodec|tenlux-mediacodec|audio.*decoder|audio.*error|MediaSession|AACTEST' | grep -v adbd | tail -14")
for l in lg.splitlines():
    print('  ', l[:170])
print('== crash tech.tenlux:', sh("logcat -b crash -d | grep -c 'tech.tenlux'"))
