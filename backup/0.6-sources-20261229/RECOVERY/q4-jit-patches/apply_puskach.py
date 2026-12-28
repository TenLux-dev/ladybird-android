#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Apply Puskach MVP-1a core to /root/lb-b2 (feat/060-puskach)."""
import json, os, shutil
from pathlib import Path

REPO = Path('/root/lb-b2')
SRC = Path('/mnt/e/Workspace/_work/release-032/release-058/puskach-core')
JAVA = REPO / 'UI/Android/src/main/java/tech/tenlux/ladybird'

for name in ['RadioStations.kt', 'RadioPlayer.kt', 'RadioPlaybackService.kt', 'RadioActivity.kt']:
    shutil.copyfile(SRC / name, JAVA / name)
    print('copied', name)

# assets/radio_presets.json from release-058/radio-stations.json
src_json = json.loads(Path('/mnt/e/Workspace/_work/release-032/release-058/radio-stations.json').read_text(encoding='utf-8'))
stations = []
for s in src_json['stations']:
    stations.append({
        'id': s['id'], 'name': s['name'], 'url': s['url'], 'codec': s.get('codec', ''),
        'bitrate_kbps': s.get('bitrate_kbps', 0), 'lang': s.get('lang', ''), 'genre': s.get('genre', ''),
    })
assets = REPO / 'UI/Android/src/main/assets'
assets.mkdir(parents=True, exist_ok=True)
(assets / 'radio_presets.json').write_text(json.dumps({'version': 1, 'stations': stations}, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
print('assets/radio_presets.json:', len(stations), 'stations')

# ---- manifest
m = REPO / 'UI/Android/src/main/AndroidManifest.xml'
t = m.read_text(encoding='utf-8')
anchor_perm = '    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE"/>\n'
assert t.count(anchor_perm) == 1
if 'FOREGROUND_SERVICE_MEDIA_PLAYBACK' not in t:
    t = t.replace(anchor_perm, anchor_perm + '''
    <!-- 0.6 «Пускач»: foreground-сервис воспроизведения интернет-радио (Android 14+ требует отдельное
         разрешение для foregroundServiceType=mediaPlayback). -->
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"/>
''', 1)
anchor_recv = '        <receiver\n            android:name=".NotificationDismissReceiver"'
assert t.count(anchor_recv) == 1
if 'RadioPlaybackService' not in t:
    t = t.replace(anchor_recv, '''        <!-- 0.6 «Пускач»: фоновое интернет-радио. mediaPlayback FGS, main process, exported=false,
             без автозапуска (START_NOT_STICKY; поднимаем только из UI/кнопки). Page-уведомление 4101
             (MediaActionReceiver/MediaSessionBridge) не трогаем. -->
        <service
            android:name=".RadioPlaybackService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="mediaPlayback" />
''' + anchor_recv, 1)
anchor_end = '    </application>\n'
assert t.count(anchor_end) == 1
if 'RadioActivity' not in t:
    t = t.replace(anchor_end, '''        <!-- 0.6 «Пускач» MVP-1a: минимальный экран-плеер (отдельный ярлык «Пускач»). -->
        <activity
            android:name=".RadioActivity"
            android:label="@string/radio_app_name"
            android:exported="true"
            android:launchMode="singleTop"
            android:theme="@style/Theme_Ladybird"
            android:configChanges="orientation|uiMode|screenLayout|screenSize|smallestScreenSize|layoutDirection|locale|fontScale|keyboard|keyboardHidden|navigation|mcc|mnc|density" />
''' + anchor_end, 1)
m.write_text(t, encoding='utf-8')
print('manifest patched')

# ---- strings
EN = '''    <!-- 0.6 «Пускач» MVP-1a: интернет-радио -->
    <string name="radio_app_name">Пускач</string>
    <string name="radio_subtitle">Internet radio</string>
    <string name="radio_play">Play</string>
    <string name="radio_pause">Pause</string>
    <string name="radio_stop">Stop</string>
    <string name="radio_prev">Previous</string>
    <string name="radio_next">Next</string>
    <string name="radio_state_idle">Ready — pick a station</string>
    <string name="radio_state_connecting">Connecting…</string>
    <string name="radio_state_playing">Playing</string>
    <string name="radio_state_paused">Paused</string>
    <string name="radio_state_error">Stream error — tap Play to retry</string>
    <string name="radio_state_stopped">Stopped</string>
    <string name="radio_no_stations">No stations</string>
    <string name="radio_channel_name">Puskach — playback</string>
    <string name="radio_channel_desc">Internet radio playback controls</string>
'''
RU = '''    <!-- 0.6 «Пускач» MVP-1a: интернет-радио -->
    <string name="radio_app_name">Пускач</string>
    <string name="radio_subtitle">Интернет-радио</string>
    <string name="radio_play">Играть</string>
    <string name="radio_pause">Пауза</string>
    <string name="radio_stop">Стоп</string>
    <string name="radio_prev">Пред.</string>
    <string name="radio_next">След.</string>
    <string name="radio_state_idle">Готово — выберите станцию</string>
    <string name="radio_state_connecting">Подключение…</string>
    <string name="radio_state_playing">Играет</string>
    <string name="radio_state_paused">Пауза</string>
    <string name="radio_state_error">Ошибка потока — нажмите «Играть»</string>
    <string name="radio_state_stopped">Остановлено</string>
    <string name="radio_no_stations">Нет станций</string>
    <string name="radio_channel_name">Пускач — воспроизведение</string>
    <string name="radio_channel_desc">Управление интернет-радио</string>
'''
for rel, block in [('UI/Android/src/main/res/values/strings.xml', EN), ('UI/Android/src/main/res/values-ru/strings.xml', RU)]:
    p = REPO / rel
    s = p.read_text(encoding='utf-8')
    if 'name="radio_app_name"' not in s:
        assert s.count('</resources>') == 1
        s = s.replace('</resources>', block + '</resources>', 1)
        p.write_text(s, encoding='utf-8')
        print('strings patched', rel)

# ---- build.gradle versionName
g = REPO / 'UI/Android/build.gradle.kts'
t = g.read_text(encoding='utf-8')
if '0.6-q2-merge' in t:
    g.write_text(t.replace('versionName = "0.6-q2-merge"', 'versionName = "0.6-puskach-mvp1"', 1), encoding='utf-8')
    print('versionName -> 0.6-puskach-mvp1')
else:
    print('WARN: versionName 0.6-q2-merge not found')
print('done')
