#!/usr/bin/env bash
cd /root/lb-b2 || exit 1
python3 /mnt/e/Workspace/_work/release-032/release-058/cand058/bundle_resolve.py || exit 1
git add -A
GIT_EDITOR=true git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" merge --continue >/tmp/bundlecont.log 2>&1
echo "merge rc=$? -> $(git log --oneline -1 | cut -c1-90)"
git add -A && git -c user.name="TenLux Lead" -c user.email="lead@tenlux.local" commit -q -m "0.6.0-test bundle: versionName 0.6.0-test (vc58)" 2>/dev/null
echo "HEAD: $(git rev-parse --short HEAD) $(git log --oneline -1 | cut -c1-70)"
echo "== checks:"
for k in setPrivate resetToCenter setBottomInset exitEditModeIfNeeded cancelEditMode; do echo "  LadybirdActivity.$k = $(grep -c "$k" UI/Android/src/main/java/tech/tenlux/ladybird/LadybirdActivity.kt)"; done
echo "  start_widget_ EN=$(grep -c 'start_widget_' UI/Android/src/main/res/values/strings.xml) RU=$(grep -c 'start_widget_' UI/Android/src/main/res/values-ru/strings.xml)"
echo "  radio_app_name EN=$(grep -c 'name="radio_app_name"' UI/Android/src/main/res/values/strings.xml) RU=$(grep -c 'name="radio_app_name"' UI/Android/src/main/res/values-ru/strings.xml)"
grep -n "viewpager2\|recyclerview\|versionName = " UI/Android/build.gradle.kts | head -8
echo "  StartPageView lines=$(wc -l < UI/Android/src/main/java/tech/tenlux/ladybird/StartPageView.kt) StartLayout=$(wc -l < UI/Android/src/main/java/tech/tenlux/ladybird/StartLayout.kt)"
echo "  RadioActivity lines=$(wc -l < UI/Android/src/main/java/tech/tenlux/ladybird/RadioActivity.kt) RadioPlaybackService=$(wc -l < UI/Android/src/main/java/tech/tenlux/ladybird/RadioPlaybackService.kt)"
echo "  manifest perms: $(grep -c 'FOREGROUND_SERVICE_MEDIA_PLAYBACK\|WAKE_LOCK' UI/Android/src/main/AndroidManifest.xml) radio refs: $(grep -c 'RadioPlaybackService\|RadioActivity' UI/Android/src/main/AndroidManifest.xml)"
echo "  markers: $(grep -rl '^<<<<<<<' UI/Android 2>/dev/null | wc -l)"
