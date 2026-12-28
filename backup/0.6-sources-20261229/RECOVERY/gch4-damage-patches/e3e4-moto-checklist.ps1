# Dirty-render Moto checklist (part): shift-opt v3a-nozero edge/clamp/overscroll/reverse; band-clip E2 mechanics.
# Moto = TEST DEVICE (owner rule): do NOT restore 0.5.5; leave the test APK (shiftopt v3a) installed, clean test flags after.
param([string]$Tag = "chk")
$ErrorActionPreference = 'Continue'
$M = 'ZY22DZVLMC'
$F = '/storage/emulated/0/Android/data/tech.tenlux.ladybird/files'
$REL = 'E:\Workspace\_work\release-032\release-058\e3e4'
$APK = 'E:\Workspace\_work\release-032\release-058\Limes-057-vc53-shiftopt.apk'
$URL = 'https://tenlux.tech/limes/release-0.5.5/'
$s = (adb -s $M shell 'dumpsys trust | grep -m1 -o "deviceLocked=[0-9]"' 2>&1 | Out-String).Trim()
Write-Host "Moto: $s"
if ($s -ne 'deviceLocked=0') {
    for ($i = 0; $i -lt 3 -and $s -ne 'deviceLocked=0'; $i++) {
        adb -s $M shell 'input keyevent KEYCODE_WAKEUP; sleep 1; input swipe 540 2100 540 700 200; sleep 1.8; input motionevent DOWN 265 1508; input motionevent MOVE 350 1508; input motionevent MOVE 440 1508; input motionevent MOVE 540 1508; input motionevent MOVE 630 1508; input motionevent MOVE 730 1508; input motionevent MOVE 815 1508; sleep 0.1; input motionevent MOVE 720 1620; input motionevent MOVE 620 1700; input motionevent MOVE 540 1783; sleep 0.1; input motionevent MOVE 540 1880; input motionevent MOVE 540 1970; input motionevent MOVE 540 2058; sleep 0.2; input motionevent UP 540 2058; sleep 2; dumpsys trust | grep -m1 -o "deviceLocked=[0-9]"' 2>&1 | Out-Null
        $s = (adb -s $M shell 'dumpsys trust | grep -m1 -o "deviceLocked=[0-9]"' 2>&1 | Out-String).Trim()
        Start-Sleep -Milliseconds 700
    }
    Write-Host "after unlock: $s"
}
adb -s $M shell "svc power stayon true; settings put system screen_off_timeout 1800000" | Out-Null
$o = adb -s $M install -r -d -t $APK 2>&1 | Out-String
Write-Host ('install shiftopt: ' + ($o.Trim() -replace '\s+', ' '))
adb -s $M shell "rm -f $F/perf-stats.flag $F/gpu-sync.flag $F/gpu-diag.flag $F/diag.log $F/renderer-v2-off.flag $F/scroll-shift.flag $F/shift-zero.flag $F/band-clip-bench.flag $F/tiles-cpu-text.flag $F/e4-bench.flag; touch $F/perf-stats.flag $F/gpu-diag.flag $F/scroll-shift.flag; echo 800 > $F/scroll-shift.flag; logcat -c; logcat -b crash -c; am force-stop tech.tenlux.ladybird; sleep 2" | Out-Null

# ---------- A: shift v3a-nozero: clamp at top (overscroll), travel to bottom (clamp), reverse at bottom ----------
adb -s $M shell "am start -a android.intent.action.VIEW -d '$URL' -n tech.tenlux.ladybird/.LadybirdActivity >/dev/null; sleep 13" | Out-Null
for ($i = 1; $i -le 3; $i++) { adb -s $M shell "input swipe 540 900 540 1900 80; sleep 1.3" | Out-Null }
cmd /c "adb -s $M exec-out screencap -p > `"$REL\moto-$Tag-edge-top.png`""
for ($i = 1; $i -le 8; $i++) { adb -s $M shell "input swipe 540 1900 540 900 80; sleep 1.2" | Out-Null }
adb -s $M shell "sleep 2" | Out-Null
cmd /c "adb -s $M exec-out screencap -p > `"$REL\moto-$Tag-edge-bottom.png`""
for ($i = 1; $i -le 2; $i++) { adb -s $M shell "input swipe 540 900 540 1900 80; sleep 1.3" | Out-Null }
adb -s $M shell "sleep 1.5" | Out-Null
cmd /c "adb -s $M exec-out screencap -p > `"$REL\moto-$Tag-edge-up.png`""
adb -s $M logcat -d -v time > "$REL\moto-$Tag-shift-logcat.txt"
adb -s $M logcat -b crash -d > "$REL\moto-$Tag-shift-crash.txt"
$l = Get-Content "$REL\moto-$Tag-shift-logcat.txt"
$sh = $l | Select-String -Pattern 'STORE-SHIFT: shifted=(\d+)' | ForEach-Object { if ($_.Line -match 'shifted=(\d+)') { [int]$matches[1] } }
$fb = $l | Select-String -Pattern 'STORE-SHIFT: fallback=(\d+)' | ForEach-Object { if ($_.Line -match 'fallback=(\d+)') { [int]$matches[1] } }
$neg = ($l | Select-String -Pattern 'STORE-SHIFT: shifted=\d+ shiftPx=-\d+').Count
$src1 = ($l | Select-String -Pattern 'src=1').Count
$fatal = ($l | Select-String -Pattern 'FATAL|ANR in').Count
Write-Host ("SHIFT-EDGE: shifted max=" + $(if ($sh) { $sh[-1] } else { 0 }) + " fallback max=" + $(if ($fb) { $fb[-1] } else { 0 }) + " negative-shift lines=" + $neg + " src=1 lines=" + $src1 + " FATAL/ANR=" + $fatal + " crashBytes=" + (Get-Item "$REL\moto-$Tag-shift-crash.txt").Length)
$l | Select-String -Pattern 'STORE-SHIFT: (shifted|fallback)=' | Select-Object -Last 10 | ForEach-Object { $s2 = $_.Line; $i = $s2.IndexOf('STORE-SHIFT'); $s2.Substring($i, [Math]::Min(150, $s2.Length - $i)) }

# ---------- B: band-clip E2 mechanics (band-clip-bench.flag, no shift) ----------
adb -s $M shell "rm -f $F/diag.log $F/scroll-shift.flag; touch $F/band-clip-bench.flag; logcat -c; logcat -b crash -c; am force-stop tech.tenlux.ladybird; sleep 2" | Out-Null
adb -s $M shell "am start -a android.intent.action.VIEW -d '$URL' -n tech.tenlux.ladybird/.LadybirdActivity >/dev/null; sleep 13" | Out-Null
adb -s $M shell "input swipe 540 1900 540 900 80; sleep 2.2; input swipe 540 1900 540 900 80; sleep 2.8" | Out-Null
cmd /c "adb -s $M exec-out screencap -p > `"$REL\moto-$Tag-band.png`""
adb -s $M logcat -d -v time > "$REL\moto-$Tag-band-logcat.txt"
adb -s $M logcat -b crash -d > "$REL\moto-$Tag-band-crash.txt"
$lb = Get-Content "$REL\moto-$Tag-band-logcat.txt"
$lb | Select-String -Pattern 'BAND-CLIP|FATAL|ANR in' | ForEach-Object { $s2 = $_.Line; $i = $s2.IndexOf('BAND-CLIP'); if ($i -lt 0) { $i = [Math]::Max(0, $s2.Length - 120) }; $s2.Substring($i, [Math]::Min(150, $s2.Length - $i)) } | Select-Object -First 3
Write-Host ("BAND: crashBytes=" + (Get-Item "$REL\moto-$Tag-band-crash.txt").Length + " FATAL/ANR=" + ($lb | Select-String -Pattern 'FATAL|ANR in').Count)

# ---------- clean test flags; keep test APK + gpu-compositor-active ----------
adb -s $M shell "rm -f $F/perf-stats.flag $F/gpu-diag.flag $F/scroll-shift.flag $F/band-clip-bench.flag $F/shift-zero.flag $F/diag.log $F/e4-bench.flag; svc power stayon false; settings put system screen_off_timeout 60000" | Out-Null
adb -s $M shell "dumpsys package tech.tenlux.ladybird | grep -E 'versionName' | head -1; ls $F/*.flag 2>/dev/null" 2>&1 | Out-String -Width 120
wsl -e bash -c 'date +%H:%M:%S'
