$REL = 'E:\Workspace\_work\release-032\release-058'
$D = "$REL\dirtydom\s0raster"
New-Item -ItemType Directory -Force -Path $D | Out-Null
$F = '/storage/emulated/0/Android/data/tech.tenlux.ladybird/files'
$probe = 'E:\Workspace\_work\release-032\perf\scroll_probe.py'
$devices = @(@('moto', 'ZY22DZVLMC'), @('tecno', 'adb-130243749V004997-v7GoAG._adb-tls-connect._tcp'))
foreach ($d in $devices) {
    $tag = $d[0]; $ser = $d[1]
    $st = (adb -s $ser get-state 2>&1 | Out-String).Trim()
    if ($st -ne 'device') { Write-Host "$tag NOT AVAILABLE ($st)"; continue }
    foreach ($cfg in @('075', '100')) {
        $fl = if ($cfg -eq '100') { "touch $F/raster-scale-off.flag" } else { "rm -f $F/raster-scale-off.flag" }
        adb -s $ser shell "rm -f $F/raster-scale.flag $F/raster-scale-off.flag; $fl; am force-stop tech.tenlux.ladybird; sleep 1; logcat -c" | Out-Null
        foreach ($pg in @(@('tenlux', 'https://tenlux.tech/limes/release-0.5.5/'), @('wiki', 'https://en.wikipedia.org/wiki/Main_Page'))) {
            $out = "$D\$tag-$cfg-$($pg[0]).json"
            $o = python -X utf8 -u $probe --serial $ser --browser limes --url $pg[1] --reps 2 --out $out 2>&1 | Out-String
            $sum = ($o -split "`n" | Where-Object { $_ -match 'SUMMARY' } | Select-Object -Last 1)
            Write-Host "$tag $cfg $($pg[0]): $($sum.Trim())"
        }
        $sc = adb -s $ser logcat -d | Select-String 'RASTER-AUTO|ADAPTIVE-SCALE|RASTER-SCALE' | Select-Object -Last 4
        foreach ($l in $sc) { Write-Host "   scale: $($l.Line.Substring(0,[Math]::Min(120,$l.Line.Length)))" }
        adb -s $ser shell "rm -f $F/raster-scale-off.flag $F/raster-scale.flag" | Out-Null
    }
}
