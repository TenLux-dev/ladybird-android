param([string]$Tag = 'off', [int]$Runs = 2, [switch]$FlagOn)
$T = 'adb-130243749V004997-v7GoAG._adb-tls-connect._tcp'
$REL = 'E:\Workspace\_work\release-032\release-058'
$D = "$REL\dirtydom\wobble\w4"
$F = '/storage/emulated/0/Android/data/tech.tenlux.ladybird/files'
New-Item -ItemType Directory -Force -Path $D | Out-Null
for ($i = 1; $i -le $Runs; $i++) {
    $flag = if ($FlagOn) { "touch $F/scrollbar-wait-content.flag" } else { "rm -f $F/scrollbar-wait-content.flag" }
    adb -s $T shell "rm -f $F/diag.log; touch $F/gpu-diag.flag $F/perf-stats.flag; $flag; logcat -c; am force-stop tech.tenlux.ladybird; sleep 1; am start -a android.intent.action.VIEW -d 'http://127.0.0.1:8137/en.wikipedia.org/wiki/The_X-Files.html' -n tech.tenlux.ladybird/.LadybirdActivity >/dev/null; sleep 26" | Out-Null
    $rec = "/sdcard/w4_${Tag}_${i}.mp4"
    $sr = Start-Process -FilePath 'adb' -ArgumentList '-s', $T, 'shell', 'screenrecord', '--bit-rate', '30000000', '--time-limit', '10', $rec -WindowStyle Hidden -PassThru
    Start-Sleep -Milliseconds 1500
    adb -s $T shell 'input swipe 540 1900 540 700 160; sleep 0.75; input swipe 540 1900 540 700 160; sleep 0.75; input swipe 540 1900 540 700 160; sleep 0.75; input swipe 540 1900 540 700 160; sleep 2' | Out-Null
    $sr.WaitForExit(12000) | Out-Null
    Start-Sleep -Milliseconds 400
    adb -s $T pull $rec "$D\w4_${Tag}_${i}.mp4" 2>&1 | Select-Object -Last 1 | Out-Null
    cmd /c "adb -s $T logcat -d -v time > `"$D\w4-${Tag}-${i}-logcat.txt`""
    cmd /c "adb -s $T shell `"cat $F/diag.log 2>/dev/null`" > `"$D\w4-${Tag}-${i}-diag.txt`""
    adb -s $T shell "rm -f $rec $F/gpu-diag.flag $F/perf-stats.flag $F/scrollbar-wait-content.flag" | Out-Null
    Write-Host "recorded w4 tag=$Tag run $i (flagon=$FlagOn)"
}
