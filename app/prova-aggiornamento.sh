#!/bin/sh
# Emulatore: l'app installa sé stessa con lo stesso codice usato per gli aggiornamenti veri.
set -e
app=it.newaysfactory.biblioteca
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell appops set $app REQUEST_INSTALL_PACKAGES allow
quando() { adb shell dumpsys package $app | grep -m1 lastUpdateTime; }
prima=$(quando)
sleep 2
adb shell am instrument -w -e aggiorna si -e class arca.app.AggiornaTest $app.test/androidx.test.runner.AndroidJUnitRunner || true
# Android chiude l'app prima di sostituirla: la data cambia qualche istante dopo.
for i in $(seq 20); do
  dopo=$(quando || true)
  if [ -n "$dopo" ] && [ "$prima" != "$dopo" ]; then echo "Aggiornata: $prima -> $dopo"; exit 0; fi
  sleep 2
done
adb logcat -d | grep -E 'AndroidRuntime|PackageInstaller|PackageManager|ActivityManager: Kill' | tail -60
echo "::error::L'app non si è aggiornata"
exit 1
