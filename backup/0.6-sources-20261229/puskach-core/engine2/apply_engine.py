from pathlib import Path
import shutil
R = Path('/root/lb-b2')
J = R / 'UI/Android/src/main/java/tech/tenlux/ladybird'
S = Path('/mnt/e/Workspace/_work/release-032/release-058/puskach-core/engine2')
for n in ['RadioAssetServer.kt', 'RadioActivity.kt']:
    shutil.copyfile(S / n, J / n)
    print('copied', n)
shutil.copyfile(S / 'radio.html', R / 'UI/Android/src/main/assets/radio.html')
print('copied assets/radio.html')

m = R / 'UI/Android/src/main/AndroidManifest.xml'
t = m.read_text(encoding='utf-8')
svc = '''        <!-- 0.6 «Пускач»: фоновое интернет-радио. mediaPlayback FGS, main process, exported=false,
             без автозапуска (START_NOT_STICKY; поднимаем только из UI/кнопки). Page-уведомление 4101
             (MediaActionReceiver/MediaSessionBridge) не трогаем. -->
        <service
            android:name=".RadioPlaybackService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="mediaPlayback" />
'''
assert t.count(svc) == 1
t = t.replace(svc, '', 1)
perm1 = '''    <!-- 0.6 «Пускач»: foreground-сервис воспроизведения интернет-радио (Android 14+ требует отдельное
         разрешение для foregroundServiceType=mediaPlayback). -->
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"/>
'''
perm2 = '''    <!-- 0.6 «Эфир»: PARTIAL_WAKE_LOCK только на время воспроизведения (RadioPlaybackService). -->
    <uses-permission android:name="android.permission.WAKE_LOCK"/>
'''
assert t.count(perm1) == 1 and t.count(perm2) == 1
t = t.replace(perm1, '', 1).replace(perm2, '', 1)
t = t.replace('<!-- 0.6 «Пускач» MVP-1a: минимальный экран-плеер (отдельный ярлык «Пускач»). -->',
              '<!-- 0.6 «Эфир»: ярлык открывает локальную страницу-плеер движка (radio.html, all-via-engine). -->', 1)
m.write_text(t, encoding='utf-8')
print('manifest: RadioPlaybackService service + FGS_MEDIA_PLAYBACK/WAKE_LOCK permissions removed')

g = R / 'UI/Android/build.gradle.kts'
t = g.read_text(encoding='utf-8')
assert 'versionName = "0.6.0-test"' in t
g.write_text(t.replace('versionName = "0.6.0-test"', 'versionName = "0.6.0-engine"', 1), encoding='utf-8')
print('versionName -> 0.6.0-engine')
