package arca.app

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
    @Test fun siAggiornaDaSola() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("aggiorna") == "si")
        val contesto = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch(MainActivity::class.java).use {
            Aggiornamenti.installa(contesto, File(contesto.applicationInfo.sourceDir))
            Thread.sleep(60_000)
            error("Ancora aperta: ${Aggiornamenti.fase}")
        }
    }
}
