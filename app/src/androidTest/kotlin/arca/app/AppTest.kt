package arca.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import arca.core.Csv
import arca.core.Isbn
import arca.core.Libro
import java.io.File
import kotlin.system.measureTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule val schermo = createEmptyComposeRule()
    private val strumenti = InstrumentationRegistry.getInstrumentation()
    private val contesto = strumenti.targetContext

    private fun fotografa(nome: String) {
        schermo.waitForIdle()
        val cartella = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(cartella, "$nome.png").outputStream().use {
            strumenti.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun aspetta(testo: String) = schermo.waitUntil(15_000) {
        schermo.onAllNodesWithText(testo, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    /** Se la prova fallisce salva la schermata e i testi presenti: il registro da solo non basta a capire. */
    private fun documentando(prova: () -> Unit) = try {
        prova()
    } catch (e: Throwable) {
        fotografa("errore")
        InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let {
            File(it, "errore.txt").writeText(schermo.onAllNodes(isRoot()).printToString(60))
        }
        throw e
    }

    @Test fun elencoRicercaEScansione() {
        val dati = File(contesto.filesDir, "dati").apply { mkdirs() }
        File(dati, "libri.csv").writeText(Csv.libri(listOf(
            Libro("L1", "9788804668237", "1984", "Orwell George", "Mondadori", "M/3"),
            Libro("L2", "", "Oceano mare", "Baricco Alessandro", "Rizzoli", "NC"),
            Libro("L3", "", "Il gattopardo", "Tomasi di Lampedusa Giuseppe", "Feltrinelli", "S2", "Arte")) +
            // Un catalogo grande come quello vero, per accorgersi dei rallentamenti.
            (1..1500).map { Libro("P$it", "", "Zibaldone di pensieri, volume $it", "Autore di Prova", "Editore") }))
        File(dati, "posizioni.csv").writeText("sigla,descrizione,tipo\nM,Studio,luogo\nS,salone,luogo\n" +
            "NC,non collocato,luogo\n2,secondo ripiano,ripiano\n3,terzo ripiano,ripiano\n/,seconda fila,fila\n")
        strumenti.uiAutomation.grantRuntimePermission(contesto.packageName, android.Manifest.permission.CAMERA)

        Chiave(contesto).salva("chiave-finta")
        assertEquals("chiave-finta", Chiave(contesto).leggi())

        ActivityScenario.launch(MainActivity::class.java).use { documentando {
            aspetta("1503 libri")
            aspetta("Versione ")
            // Con la chiave finta la sincronizzazione non può riuscire, ma l'elenco resta consultabile.
            schermo.waitUntil(60_000) { schermo.onAllNodesWithText("Aggiorna").fetchSemanticsNodes().isNotEmpty() }
            aspetta("Il gattopardo")
            fotografa("1_elenco")
            schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("oceano")
            aspetta("1 trovati su 1503")
            schermo.onNodeWithText("X").performClick()
            aspetta("Il gattopardo")
            fotografa("1_dopo_la_ricerca")
            schermo.onNodeWithText("1984").performClick()
            aspetta("Studio, seconda fila, terzo ripiano")
            schermo.onNodeWithText("Chiudi").performClick()

            schermo.onNodeWithText("Scansiona libri").performClick()
            aspetta("Inquadra il codice")
            schermo.onNodeWithText("Foto di più libri").performClick()
            // Scatto vero con la fotocamera dell'emulatore, che non inquadra libri.
            val bottone = hasText("Scatta") and isEnabled()
            schermo.waitUntil(30_000) { schermo.onAllNodes(bottone).fetchSemanticsNodes().isNotEmpty() }
            schermo.onNode(bottone).performClick()
            try {
                schermo.waitUntil(60_000) {
                    schermo.onAllNodesWithText("Codici letti: 0").fetchSemanticsNodes().isNotEmpty()
                }
            } finally {
                fotografa("2_dopo_lo_scatto")
            }
            fotografa("2_foto")
            schermo.onNodeWithText("Rifai").performClick()
            aspetta("Scatta")
            Thread.sleep(8000)
            fotografa("2_piu_libri")
            schermo.onNodeWithText("Un libro alla volta").performClick()
            aspetta("Inquadra il codice")
            Thread.sleep(8000)
            fotografa("2_scansione")
            val ritorno = measureTimeMillis {
                schermo.onNodeWithText("Chiudi").performClick()
                aspetta("1503 libri")
            }
            val ricerca = measureTimeMillis {
                schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("gattopardo")
                aspetta("1 trovati su 1503")
            }
            val libri = Servizi.di(contesto).biblioteca.libri
            val indice = measureTimeMillis { arca.core.Indice(libri) }
            InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let {
                File(it, "tempi.txt").writeText("ritorno $ritorno ms, ricerca $ricerca ms, indice $indice ms")
            }
            assertTrue("Ritorno all'elenco lento: $ritorno ms", ritorno < 5000)
            assertTrue("Ricerca lenta: $ricerca ms", ricerca < 5000)
            schermo.onNodeWithText("X").performClick()
            schermo.onNodeWithText("Scansiona libri").performClick()
            schermo.onNodeWithText("Scrivi l'ISBN").performClick()
            schermo.onNode(hasSetTextAction()).performTextInput("88-04-66823-7")
            schermo.onNodeWithText("Cerca").performClick()
            aspetta("Ce l'hai già")
            fotografa("3_gia_presente")
            schermo.onNodeWithText("Scarta").performClick()

            // Libro già in catalogo senza ISBN: propone di completarlo.
            schermo.onNodeWithText("Scansiona ancora").performClick()
            schermo.onNodeWithText("Scrivi l'ISBN").performClick()
            schermo.onNode(hasSetTextAction()).performTextInput("9788817106108")
            schermo.onNodeWithText("Cerca").performClick()
            aspetta("Da confermare: 1")
            schermo.waitUntil(45_000) {
                schermo.onAllNodesWithText("cerco i dati", substring = true).fetchSemanticsNodes().isEmpty()
            }
            schermo.onNode(hasSetTextAction() and hasText("Titolo")).performTextReplacement("Oceano mare")
            schermo.onNode(hasSetTextAction() and hasText("Autore")).performTextReplacement("Baricco Alessandro")
            aspetta("È uno di questi")
            fotografa("4_completa")
            schermo.onNodeWithText("Sì: Oceano mare", substring = true).performScrollTo().performClick()
            aspetta("Da confermare: 0")
            schermo.onNodeWithText("Elenco").performClick()
            aspetta("1 modifiche da inviare")
            aspetta("1503 libri")
            assertEquals("9788817106108", Servizi.di(contesto).biblioteca.libri.first { it.id == "L2" }.isbn)
        } }
    }

    @Test fun fotoConDodiciCodici() {
        val attesi = (0 until 12).map { conControllo("97888${10_000_00 + it * 7919}") }
        val foto = Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888)
        Canvas(foto).run {
            drawColor(Color.rgb(120, 90, 70))
            attesi.forEachIndexed { i, isbn ->
                save()
                translate(150f + (i % 4) * 960, 200f + (i / 4) * 950)
                rotate(listOf(0f, 4f, -5f, 180f)[i % 4], 200f, 150f)
                disegna(isbn, this)
                restore()
            }
        }
        val file = File(contesto.cacheDir, "prova.jpg")
        file.outputStream().use { foto.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        val lette = LettoreFoto.leggi(contesto, Uri.fromFile(file))
        assertEquals(attesi.toSet(), lette.codici.map { it.isbn }.toSet())
    }

    private fun conControllo(s: String) = (0..9).firstNotNullOf { Isbn.normalizza(s + it) }

    /** Disegna un EAN-13 con moduli di 3 pixel. */
    private fun disegna(ean: String, c: Canvas) {
        val l = listOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")
        val parita = listOf("LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL")
        fun inverti(s: String) = s.map { if (it == '0') '1' else '0' }.joinToString("")
        val sinistra = ean.substring(1, 7).mapIndexed { i, d ->
            l[d - '0'].let { if (parita[ean[0] - '0'][i] == 'L') it else inverti(it).reversed() }
        }.joinToString("")
        val destra = ean.substring(7).map { inverti(l[it - '0']) }.joinToString("")
        val barre = "101" + sinistra + "01010" + destra + "101"
        val p = Paint().apply { color = Color.WHITE }
        c.drawRect(0f, 0f, 400f, 300f, p)
        p.color = Color.BLACK
        barre.forEachIndexed { i, b -> if (b == '1') c.drawRect(55f + i * 3, 30f, 58f + i * 3, 250f, p) }
    }
}
