# E3/E4 run on Moto (TEST DEVICE — do NOT roll back to 0.5.5; leave test APK, clean flags after).
# Flags: gpu-diag + perf-stats + e4-bench. Installs Limes-057-vc53-e3e4.apk.
# Part 1: tenlux — load + 2 flings (E3 scroll damage; E4-BENCH runs once on the first page paint).
# Part 2: local e3-dom.html via adb reverse tcp:8123 — DOM change (2.5s), CSS animation (5s), insert (8s), bg change (10.5s).
param(
    [string]$Tag = "e3",
    [string]$Apk = "E:\Workspace\_work\release-032\release-058\Limes-057-vc53-e3e4.apk",
    [switch]$NoInstall
)
$ErrorActionPreference = 'Continue'
$M = 'ZY22DZVLMC'
$F = '/storage/emulated/0/Android/data/tech.tenlux.ladybird/files'
$REL = 'E:\Workspace\_work\release-032\release-058\e3e4'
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
if (-not $NoInstall) {
    $o = adb -s $M install -r -d -t $Apk 2>&1 | Out-String
    Write-Host ('install: ' + ($o.Trim() -replace '\s+', ' '))
}
adb -s $M reverse tcp:8123 tcp:8123 | Out-Null
adb -s $M shell "rm -f $F/perf-stats.flag $F/gpu-sync.flag $F/gpu-diag.flag $F/diag.log $F/renderer-v2-off.flag $F/scroll-shift.flag $F/shift-zero.flag $F/band-clip-bench.flag $F/tiles-cpu-text.flag $F/e4-bench.flag; touch $F/gpu-diag.flag $F/perf-stats.flag $F/e4-bench.flag; logcat -c; logcat -b crash -c; am force-stop tech.tenlux.ladybird; sleep 2" | Out-Null
Write-Host ("flags: " + (((adb -s $M shell "ls $F/*.flag 2>/dev/null" | Out-String).Trim()) -replace '\s+', ' '))

# ---- Part 1: tenlux, load + 2 flings ----
adb -s $M shell "am start -a android.intent.action.VIEW -d 'https://tenlux.tech/limes/release-0.5.5/' -n tech.tenlux.ladybird/.LadybirdActivity >/dev/null; sleep 13" | Out-Null
adb -s $M shell "input swipe 540 1900 540 900 80; sleep 2.2; input swipe 540 1900 540 900 80; sleep 2.8" | Out-Null
Start-Sleep -Milliseconds 500
adb -s $M logcat -d -v time > "$REL\moto-$Tag-tenlux-logcat.txt"
cmd /c "adb -s $M shell `"cat $F/diag.log 2>/dev/null`" > `"$REL\moto-$Tag-tenlux-diag.txt`""
$l1 = (Get-Content "$REL\moto-$Tag-tenlux-diag.txt" -ErrorAction SilentlyContinue)
Write-Host ("tenlux diag lines: " + $l1.Count + " | E3-DAM: " + ($l1 | Where-Object { $_ -match '^E3-DAM:' }).Count + " E3-REPAINT: " + ($l1 | Where-Object { $_ -match '^E3-REPAINT:' }).Count)
adb -s $M shell "rm -f $F/diag.log; am force-stop tech.tenlux.ladybird; sleep 1" | Out-Null

# ---- Part 2: local e3-dom.html ----
adb -s $M shell "am start -a android.intent.action.VIEW -d 'http://127.0.0.1:8123/e3-dom.html' -n tech.tenlux.ladybird/.LadybirdActivity >/dev/null; sleep 16" | Out-Null
adb -s $M logcat -d -v time > "$REL\moto-$Tag-dom-logcat.txt"
adb -s $M logcat -b crash -d > "$REL\moto-$Tag-crash.txt"
cmd /c "adb -s $M shell `"cat $F/diag.log 2>/dev/null`" > `"$REL\moto-$Tag-dom-diag.txt`""
$l2 = (Get-Content "$REL\moto-$Tag-dom-diag.txt" -ErrorAction SilentlyContinue)
Write-Host ("dom diag lines: " + $l2.Count + " | E3-DAM: " + ($l2 | Where-Object { $_ -match '^E3-DAM:' }).Count + " E3-REPAINT: " + ($l2 | Where-Object { $_ -match '^E3-REPAINT:' }).Count + " | crash bytes: " + (Get-Item "$REL\moto-$Tag-crash.txt").Length)
Write-Host '--- E4-BENCH:'
Select-String -Path "$REL\moto-$Tag-tenlux-logcat.txt","$REL\moto-$Tag-dom-logcat.txt" -Pattern 'E4-BENCH' | ForEach-Object { $s2 = $_.Line; $i = $s2.IndexOf('E4-BENCH'); $s2.Substring($i, [Math]::Min(160, $s2.Length - $i)) } | Select-Object -First 12
# clean test flags; keep test APK & gpu-compositor-active
adb -s $M shell "rm -f $F/perf-stats.flag $F/gpu-diag.flag $F/diag.log $F/e4-bench.flag; svc power stayon false; settings put system screen_off_timeout 60000" | Out-Null
Write-Host ("flags after: " + (((adb -s $M shell "ls $F/*.flag 2>/dev/null" | Out-String).Trim()) -replace '\s+', ' '))
wsl -e bash -c 'date +%H:%M:%S'
