package arca.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** L'app reinstalla sé stessa e Android la chiude: la lancia e la controlla prova-aggiornamento.sh, non Gradle. */
@RunWith(AndroidJUnit4::class)
class AggiornaTest {
    @Test fun siAggiornaConLInstallazionePacchetti() {
        val strumenti = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("aggiorna") == "si")
        val contesto = strumenti.targetContext
        val apk = File(contesto.cacheDir, "aggiornamenti/prova.apk")
        File(contesto.applicationInfo.sourceDir).copyTo(apk, overwrite = true)
        val schermo = strumenti.uiAutomation
        schermo.serviceInfo = schermo.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS }
        ActivityScenario.launch(MainActivity::class.java).use {
            Aggiornamenti.installa(contesto, apk)
            val fine = SystemClock.elapsedRealtime() + 60_000
            var visto = "niente"
            while (SystemClock.elapsedRealtime() < fine) {
                val finestra = schermo.rootInActiveWindow
                if (finestra != null && finestra.packageName != contesto.packageName) {
                    visto = "${finestra.packageName}: ${testi(finestra)}"
                    // Il pulsante di conferma della finestra di Android, qualunque sia la lingua.
                    finestra.findAccessibilityNodeInfosByViewId("android:id/button1")
                        .firstOrNull { it.isEnabled && it.isVisibleToUser }?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                Thread.sleep(1000)
            }
            error("Ancora aperta. Ultima finestra di Android: $visto")
        }
    }

    private fun testi(n: AccessibilityNodeInfo): List<String> =
        listOfNotNull(n.text?.toString()) + (0 until n.childCount).mapNotNull(n::getChild).flatMap(::testi)
}
