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
dopo=$(quando)
echo "prima: $prima - dopo: $dopo"
[ "$prima" != "$dopo" ] || { echo "::error::L'app non si è aggiornata"; exit 1; }
