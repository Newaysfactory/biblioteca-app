package arca.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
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

    /** Voce di un menu o di una finestra: appena aperti l'emulatore a volte non riesce a toccarli davvero. */
    private fun scegli(testo: String) {
        schermo.waitUntil(15_000) { schermo.onAllNodesWithText(testo).fetchSemanticsNodes().isNotEmpty() }
        schermo.onNodeWithText(testo).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun tieniPremuto(testo: String) =
        schermo.onNodeWithText(testo).performSemanticsAction(SemanticsActions.OnLongClick)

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

        // Sigla che nella legenda non c'è più: si riparte da NC.
        contesto.getSharedPreferences("preferenze", 0).edit().putString("posizione", "ST").commit()
        Chiave(contesto).salva("chiave-finta")
        assertEquals("chiave-finta", Chiave(contesto).leggi())

        ActivityScenario.launch(MainActivity::class.java).use { attivita -> documentando {
            aspetta("1503 libri")
            aspetta("Versione ")
            // Con la chiave finta la sincronizzazione non può riuscire, ma l'elenco resta consultabile.
            schermo.waitUntil(60_000) { schermo.onAllNodesWithText("Ricollega").fetchSemanticsNodes().isNotEmpty() }
            schermo.onNodeWithText("Aggiorna").assertDoesNotExist() // un avviso alla volta

            // La versione 0.0.1 è sempre superata: si apre la finestra, poi si consegna ad Android un file guasto.
            aspetta("passa alla")
            schermo.onNodeWithText("passa alla", substring = true).performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Non ora")
            fotografa("0_aggiornamento")
            val guasto = File(contesto.cacheDir, "guasto.apk").apply { writeText("non è un APK") }
            Aggiornamenti.installa(contesto, guasto)
            aspetta("Android ha rifiutato il file")
            fotografa("0_non_riuscito")
            scegli("Chiudi")
            aspetta("Il gattopardo")
            fotografa("1_elenco")
            schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("oceano")
            aspetta("1 trovati su 1503")
            schermo.onNodeWithText("X").performClick()
            aspetta("Il gattopardo")
            fotografa("1_dopo_la_ricerca")
            // Non un tocco sulle coordinate: l'avviso di una nuova versione può arrivare ora e spostare l'elenco.
            schermo.onNodeWithText("1984").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Studio, seconda fila, terzo ripiano")
            fotografa("1_libro")
            schermo.onNodeWithText("Indietro").performClick()
            aspetta("1503 libri")

            schermo.onNodeWithText("Scansiona libri").performClick()
            aspetta("Inquadra i codici")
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
            aspetta("Inquadra i codici")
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
            schermo.onNode(hasSetTextAction()).performImeAction() // chiude la tastiera
            assertTrue("Ricerca lenta: $ricerca ms", ricerca < 5000)
            schermo.onNodeWithText("X").performClick()
            schermo.onNodeWithText("Scansiona libri").performClick()
            // Gruppo di tre libri senza uscire dalla scansione: uno presente, uno senza ISBN in catalogo, uno nuovo.
            fun scrivi(isbn: String, attesa: String) {
                schermo.onNodeWithText("Scrivi a mano").performClick()
                schermo.onNode(hasSetTextAction()).performTextInput(isbn)
                schermo.onNodeWithText("Cerca").performClick()
                aspetta(attesa)
            }
            // Già in catalogo e già al suo posto: non c'è niente da salvare.
            scrivi("88-04-66823-7", "Vedi la lista (1)")
            aspetta("Già a posto in M/3: 1984")
            fotografa("3_scansione_a_posto")
            schermo.onNodeWithText("Vedi la lista (1)").performClick()
            aspetta("Niente da salvare")
            aspetta("non c'è niente da fare")
            schermo.onNodeWithText("Salva", substring = true).assertDoesNotExist()
            fotografa("3_niente_da_fare")
            // Lista lunga: tornando da un libro si resta dov'era, con il libro evidenziato.
            attivita.onActivity { a ->
                val m = ViewModelProvider(a)[Modello::class.java]
                val finti = (1..15).map { conControllo("97888999${1000 + it}") }
                m.scansionati(finti)
                finti.forEachIndexed { i, isbn -> m.modifica(isbn) { it.copy(titolo = "Libro di prova ${i + 1}") } }
            }
            aspetta("Libro di prova 1")
            schermo.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Libro di prova 12"))
            schermo.onNodeWithText("Libro di prova 12").performSemanticsAction(SemanticsActions.OnClick)
            schermo.onNodeWithText("Torna alla lista").performClick()
            aspetta("Libro di prova 12")
            schermo.onNodeWithText("Libro di prova 12").assertIsDisplayed()
            schermo.onNodeWithText("Libro di prova 1").assertDoesNotExist()
            fotografa("3_ritorno_alla_lista")
            tieniPremuto("Libro di prova 12")
            schermo.onNodeWithText("Tutti (16)").performClick()
            schermo.onNodeWithText("Togli dalla lista").performClick()
            aspetta("Niente da salvare")
            schermo.onNodeWithText("OK").performClick()
            aspetta("1503 libri")
            schermo.onNodeWithText("Scansiona libri").performClick()
            scrivi("88-04-66823-7", "Vedi la lista (1)")
            scrivi("9788817106108", "Controlla e salva (1)")
            schermo.onNodeWithText("Scrivi a mano").performClick()
            schermo.onNodeWithText("Il libro non ha l'ISBN").performClick()
            aspetta("Basta il titolo")
            schermo.onNode(hasSetTextAction() and hasText("Titolo")).performTextInput("Almanacco del nonno")
            fotografa("3_senza_isbn")
            schermo.onNodeWithText("Torna alla lista").performClick()
            aspetta("Da salvare: 2")
            aspetta("Resta in M/3")
            aspetta("Lo metto in NC")
            schermo.waitUntil(45_000) {
                schermo.onAllNodesWithText("Cerco i dati", substring = true).fetchSemanticsNodes().isEmpty()
            }

            // L'emulatore può non raggiungere i cataloghi: i dati si scrivono comunque a mano.
            schermo.onAllNodes(hasClickAction() and (hasText("tocca per", substring = true) or
                hasText("aggiungo l'ISBN", substring = true)))[0].performClick()
            aspetta("ISBN 9788817106108")
            var datiNuovi = false
            if (schermo.onAllNodes(hasSetTextAction() and hasText("Titolo")).fetchSemanticsNodes().isNotEmpty()) {
                schermo.onNode(hasSetTextAction() and hasText("Titolo")).performScrollTo().performTextReplacement("Oceano mare")
                schermo.onNode(hasSetTextAction() and hasText("Autore", substring = true)).performScrollTo()
                    .performTextReplacement("Baricco Alessandro")
                schermo.onNode(hasSetTextAction() and hasText("Editore")).performScrollTo().performTextReplacement("Mondolibri")
                aspetta("È questo, già in catalogo?")
                aspetta("Catalogo: Rizzoli")
                schermo.onNodeWithText("Sì, tieni i dati del catalogo").assertExists()
                fotografa("4_dubbio")
                schermo.onNodeWithText("Sì, usa i dati", substring = true).performScrollTo().performClick()
                aspetta("Quali dati tengo?")
                datiNuovi = true
            }
            aspetta("È questo, già in catalogo senza ISBN")
            fotografa("4_scelta_dati")
            schermo.onNodeWithText("Torna alla lista").performClick()

            // Posizione nuova per tutti, diversa per il primo della lista (l'almanacco).
            aspetta("Da salvare: 2")
            schermo.onNodeWithText("NC ▾").performClick()
            scegli("Nuova posizione...")
            schermo.onNode(hasSetTextAction() and hasText("Sigla")).performTextInput("SO")
            schermo.onNode(hasSetTextAction() and hasText("Dov'è")).performTextInput("soffitta")
            scegli("Crea")
            aspetta("Ora è in M/3")
            aspetta("Ora è in NC")
            aspetta("Lo sposto in SO")
            assertEquals(0, schermo.onAllNodes(isToggleable()).fetchSemanticsNodes().size) // caselle solo tenendo premuto
            tieniPremuto("Almanacco del nonno")
            aspetta("Posizione per 1 libro scelto")
            schermo.onNodeWithText("Come la lista ▾").performClick()
            scegli("S – salone")
            schermo.onNodeWithText("Ripiano ▾").performClick()
            scegli("2 – secondo ripiano")
            aspetta("Lo metto in S2")
            fotografa("5_gruppo")
            schermo.onNodeWithText("Fine").performClick()
            schermo.onNodeWithText("Salva 3 libri").performClick()

            aspetta("Salvati 3 libri")
            aspetta("1504 libri")
            schermo.waitUntil(15_000) { // appena inserito: in cima, e si vede
                schermo.onAllNodesWithText("Almanacco del nonno").fetchSemanticsNodes().any { it.boundsInRoot.height > 0 }
            }
            fotografa("6_salvati")
            fun libro(titolo: String) = Servizi.di(contesto).biblioteca.libri.firstOrNull { it.titolo == titolo }
            assertEquals("SO", libro("1984")?.posizione)
            assertEquals("9788817106108" to "SO", libro("Oceano mare")?.let { it.isbn to it.posizione })
            assertEquals("S2", libro("Almanacco del nonno")?.posizione)
            if (datiNuovi) assertEquals("Mondolibri", libro("Oceano mare")?.editore)

            schermo.onNodeWithText("Annulla").performClick()
            aspetta("Da salvare: 3")
            assertEquals("M/3", libro("1984")?.posizione)
            assertEquals("" to "NC", libro("Oceano mare")?.let { it.isbn to it.posizione })
            assertEquals(null, libro("Almanacco del nonno"))
            assertEquals("Rizzoli", libro("Oceano mare")?.editore)
            aspetta("Lo sposto in SO")
            fotografa("7_annullato")

            // Elenco: filtro, scelta di più libri, spostamento, eliminazione, modifica, ordine.
            schermo.onNodeWithText("Indietro").performClick()
            schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("zibaldone")
            schermo.onNode(hasSetTextAction()).performImeAction()
            aspetta("1500 trovati su 1503")
            tieniPremuto("Zibaldone di pensieri, volume 1")
            aspetta("1 scelto")
            schermo.onNodeWithText("Tutti (1500)").performClick()
            aspetta("1500 scelti")
            schermo.onAllNodes(isToggleable())[0].performClick()
            aspetta("1499 scelti")
            fotografa("8_scelti")
            schermo.onNodeWithText("Cambia posizione").performClick()
            schermo.onNodeWithText("NC ▾").performClick()
            scegli("M – Studio")
            scegli("Sposta in M")
            aspetta("Spostati 1499 libri in M")
            fun quanti(dove: String) = Servizi.di(contesto).biblioteca.libri.count { it.posizione == dove }
            assertEquals(1499, quanti("M"))
            schermo.onNodeWithText("X").performClick()
            aspetta("1503 libri")
            schermo.onNodeWithText("Tutte le posizioni ▾").performClick()
            scegli("NC – non collocato (2)")
            aspetta("2 trovati su 1503")
            aspetta("Continua: 3 libri da salvare")
            fotografa("9_filtro")
            tieniPremuto("Oceano mare")
            schermo.onNodeWithText("Tutti (2)").performClick()
            schermo.onNodeWithText("Elimina").performClick()
            aspetta("Eliminare 2 libri?")
            fotografa("10_elimina")
            schermo.onNode(hasText("Elimina") and hasAnyAncestor(isDialog())).performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Eliminati 2 libri")
            assertEquals(1501, Servizi.di(contesto).biblioteca.libri.size)
            schermo.onNodeWithText("Annulla").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("2 trovati su 1503")
            schermo.onNodeWithText("Solo NC ▾").performClick()
            scegli("Tutte le posizioni")
            aspetta("1503 libri")

            schermo.onNodeWithText("Ultimi inseriti ▾").performClick()
            scegli("Autore")
            aspetta("Volume 1".lowercase())
            schermo.onNodeWithText("Autore ▾").assertExists()
            schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("gattopardo")
            aspetta("1 trovati su 1503")
            schermo.onNodeWithText("Il gattopardo").performSemanticsAction(SemanticsActions.OnClick)
            schermo.onNode(hasSetTextAction() and hasText("Categoria")).performScrollTo().performTextReplacement("Romanzo")
            schermo.onNodeWithText("Indietro").performClick()
            aspetta("Uscire senza salvare?")
            scegli("Continua a modificare")
            fotografa("11_modifica")
            schermo.onNodeWithText("Salva modifiche").performClick()
            aspetta("Modificato «Il gattopardo»")
            aspetta("1 trovati su 1503")
            assertEquals("Romanzo", libro("Il gattopardo")?.categoria)

            // Impostazioni: nuova posizione e carattere grande, che deve valere anche nelle finestre.
            schermo.onNodeWithContentDescription("Impostazioni").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Dimensione di testo")
            fotografa("12_impostazioni")
            schermo.onNodeWithText("Nuova posizione").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Dov'è")
            schermo.onNode(hasSetTextAction() and hasText("Sigla")).performTextInput("BOX99")
            schermo.onNode(hasSetTextAction() and hasText("Dov'è")).performTextInput("Scatola di prova")
            scegli("Crea")
            aspetta("Scatola di prova")
            assertTrue(Servizi.di(contesto).biblioteca.posizioni.any { it.sigla == "BOX99" })
            fun altezza() = schermo.onNodeWithText("Torna all'elenco").fetchSemanticsNode().size.height
            val normale = altezza()
            schermo.onNodeWithText("Grande").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            schermo.waitUntil(15_000) { runCatching { altezza() > normale * 1.1 }.getOrDefault(false) }
            fotografa("13_grande")
            // Il caso peggiore: anche il telefono ha il carattere ingrandito.
            strumenti.uiAutomation.executeShellCommand("settings put system font_scale 1.3").close()
            Thread.sleep(4000)
            aspetta("Torna all'elenco")
            fotografa("14_grande_impostazioni")
            schermo.onNodeWithText("Torna all'elenco").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("1 trovati su 1503")
            fotografa("14_grande_elenco")
            schermo.onNodeWithText("Il gattopardo").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Salva modifiche")
            fotografa("14_grande_libro")
            schermo.onNodeWithText("Indietro").performSemanticsAction(SemanticsActions.OnClick)
            schermo.onNodeWithText("Continua: 3 libri da salvare").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Da salvare: 3")
            fotografa("14_grande_gruppo")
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
