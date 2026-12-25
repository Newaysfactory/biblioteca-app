package arca.app

import android.graphics.Rect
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
        ActivityScenario.launch(MainActivity::class.java).use {
            Aggiornamenti.installa(contesto, apk)
            val fine = SystemClock.elapsedRealtime() + 60_000
            var visto = "niente"
            while (SystemClock.elapsedRealtime() < fine) {
                val finestra = schermo.rootInActiveWindow
                if (finestra != null && finestra.packageName != contesto.packageName) {
                    val nodi = nodi(finestra)
                    visto = "${finestra.packageName}: " + nodi.filter { it.text != null }
                        .map { "${it.text} ${it.className} attivo=${it.isEnabled} toccabile=${it.isClickable}" }
                    // Un tocco vero, come quello dell'utente. L'emulatore è in inglese.
                    nodi.firstOrNull { it.isClickable && it.isEnabled && it.text?.toString()?.lowercase() in setOf("update", "install") }
                        ?.let { n ->
                            val r = Rect().also(n::getBoundsInScreen)
                            schermo.executeShellCommand("input tap ${r.centerX()} ${r.centerY()}").close()
                            Thread.sleep(4000)
                        }
                }
                Thread.sleep(1000)
            }
            error("Ancora aperta. Ultima finestra di Android: $visto")
        }
    }

    private fun nodi(n: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        listOf(n) + (0 until n.childCount).mapNotNull(n::getChild).flatMap(::nodi)
}
