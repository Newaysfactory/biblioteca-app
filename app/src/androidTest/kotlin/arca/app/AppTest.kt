package arca.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
import arca.core.Stato
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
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

    /** Quella delle versioni con una biblioteca sola, convertita al primo avvio. */
    private fun biblioteca() = Servizi.di(contesto).spazio("")!!.biblioteca

    private fun tieniPremuto(testo: String) =
        schermo.onNodeWithText(testo).performSemanticsAction(SemanticsActions.OnLongClick)

    /** Annulla dall'elenco, dopo aver controllato che la conferma parli di [azione]. */
    private fun annulla(azione: String, guarda: () -> Unit = {}) {
        schermo.onNodeWithText("Annulla").performSemanticsAction(SemanticsActions.OnClick)
        aspetta(azione)
        guarda()
        scegli("Sì, annulla")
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

            aspetta("passa alla") // la versione 0.0.1 è sempre superata
            aspetta("Il gattopardo")
            fotografa("1_elenco")
            schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("oceano")
            aspetta("1 di 1503")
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
            Thread.sleep(8000)
            fotografa("2_scansione")
            val ritorno = measureTimeMillis {
                schermo.onNodeWithText("Chiudi").performClick()
                aspetta("1503 libri")
            }
            val ricerca = measureTimeMillis {
                schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("gattopardo")
                aspetta("1 di 1503")
            }
            val libri = biblioteca().libri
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
            val finti = (1..15).map { conControllo("97888999${1000 + it}") }
            attivita.onActivity { a ->
                val m = a.modello()
                m.scansionati(finti)
                // Con i dati già scritti le righe non crescono quando rispondono i cataloghi.
                finti.forEachIndexed { i, isbn -> m.modifica(isbn) {
                    it.copy(titolo = "Libro di prova ${i + 1}", autore = "Autore", editore = "Editore", stato = Stato.A_MANO) } }
            }
            aspetta("Libro di prova 1")
            schermo.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Libro di prova 12"))
            schermo.onNodeWithText("Libro di prova 12").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Torna alla lista")
            // Intanto le righe sopra crescono, come quando arrivano i dati cercati.
            attivita.onActivity { a -> finti.take(11).forEach { isbn -> a.modello().modifica(isbn) {
                it.copy(titolo = it.titolo + ", con un titolo tanto lungo da occupare per forza più di una riga dello schermo") } } }
            schermo.onNodeWithText("Torna alla lista").performClick()
            aspetta("Libro di prova 12")
            schermo.onNodeWithText("Libro di prova 12").assertIsDisplayed()
            schermo.onNodeWithText("Libro di prova 1,", substring = true).assertDoesNotExist()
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
            schermo.waitUntil(120_000) { // due cataloghi, ognuno con le sue attese di rete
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
            aspetta("Colloca 1 libro scelto in")
            schermo.onNodeWithText("Come la lista ▾").performClick()
            scegli("S – salone")
            schermo.onNodeWithText("Ripiano ▾").performClick()
            scegli("2 – secondo ripiano")
            aspetta("Lo metto in S2")
            fotografa("5_gruppo")
            schermo.onNodeWithText("Fine").performClick()
            schermo.onNodeWithText("Salva 3 libri").performClick()

            aspetta("1504 libri")
            schermo.waitUntil(15_000) { // appena inserito: in cima, e si vede
                schermo.onAllNodesWithText("Almanacco del nonno").fetchSemanticsNodes().any { it.boundsInRoot.height > 0 }
            }
            fotografa("6_salvati")
            fun libro(titolo: String) = biblioteca().libri.firstOrNull { it.titolo == titolo }
            assertEquals("SO", libro("1984")?.posizione)
            assertEquals("9788817106108" to "SO", libro("Oceano mare")?.let { it.isbn to it.posizione })
            assertEquals("S2", libro("Almanacco del nonno")?.posizione)
            if (datiNuovi) assertEquals("Mondolibri", libro("Oceano mare")?.editore)

            annulla("Salvati 3 libri") { fotografa("7_conferma") }
            aspetta("Da salvare: 3")
            schermo.onNodeWithText("Annulla").assertDoesNotExist() // non c'è più niente da annullare
            assertEquals("M/3", libro("1984")?.posizione)
            assertEquals("" to "NC", libro("Oceano mare")?.let { it.isbn to it.posizione })
            assertEquals(null, libro("Almanacco del nonno"))
            assertEquals("Rizzoli", libro("Oceano mare")?.editore)
            aspetta("Lo sposto in SO")
            fotografa("7_annullato")

            // Tornando all'elenco la lista si svuota, ma si può riavere; chiudendo la fotocamera resta.
            schermo.onNodeWithText("Indietro").performClick()
            aspetta("Scansiona libri")
            aspetta("1503 libri")
            annulla("Tolti 3 libri dalla lista") { fotografa("7_lista_svuotata") }
            aspetta("Da salvare: 3")
            aspetta("Lo sposto in SO")
            schermo.onNodeWithText("Scansiona ancora").performClick()
            aspetta("Controlla e salva (3)")
            schermo.onNodeWithText("Chiudi").performClick()
            aspetta("Continua: 3 libri da salvare")

            // Elenco: filtro, scelta di più libri, spostamento, eliminazione, modifica, ordine.
            schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("zibaldone")
            schermo.onNode(hasSetTextAction()).performImeAction()
            aspetta("1500 di 1503")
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
            aspetta("Annulla")
            fun quanti(dove: String) = biblioteca().libri.count { it.posizione == dove }
            assertEquals(1499, quanti("M"))
            schermo.onNodeWithText("X").performClick()
            aspetta("1503 libri")
            schermo.onNodeWithText("Tutte le posizioni ▾").performClick()
            scegli("NC – non collocato (2)")
            aspetta("2 di 1503")
            aspetta("Continua: 3 libri da salvare")
            fotografa("9_filtro")
            tieniPremuto("Oceano mare")
            schermo.onNodeWithText("Tutti (2)").performClick()
            schermo.onNodeWithText("Elimina").performClick()
            aspetta("Eliminare 2 libri?")
            fotografa("10_elimina")
            schermo.onNode(hasText("Elimina") and hasAnyAncestor(isDialog())).performSemanticsAction(SemanticsActions.OnClick)
            schermo.waitUntil(15_000) { biblioteca().libri.size == 1501 }
            annulla("Eliminati 2 libri")
            aspetta("2 di 1503")
            schermo.onNodeWithText("Solo NC ▾").performClick()
            scegli("Tutte le posizioni")
            aspetta("1503 libri")

            schermo.onNodeWithText("Ultimi inseriti ▾").performClick()
            scegli("Autore")
            aspetta("Volume 1".lowercase())
            schermo.onNodeWithText("Autore ▾").assertExists()
            schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("gattopardo")
            aspetta("1 di 1503")
            schermo.onNodeWithText("Il gattopardo").performSemanticsAction(SemanticsActions.OnClick)
            schermo.onNode(hasSetTextAction() and hasText("Categoria")).performScrollTo().performTextReplacement("Romanzo")
            schermo.onNodeWithText("Indietro").performClick()
            aspetta("Uscire senza salvare?")
            scegli("Continua a modificare")
            fotografa("11_modifica")
            schermo.onNodeWithText("Salva modifiche").performClick()
            aspetta("1 di 1503")
            assertEquals("Romanzo", libro("Il gattopardo")?.categoria)
            schermo.onNodeWithText("Annulla").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Modificato «Il gattopardo»")
            scegli("No")
            assertEquals("Romanzo", libro("Il gattopardo")?.categoria)

            // Una seconda biblioteca: dati separati, si passa dall'una all'altra e ognuna si ritrova com'era.
            schermo.onNodeWithContentDescription("Impostazioni").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Newaysfactory/biblioteca-dati")
            schermo.onNodeWithText("Aggiungi biblioteca").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            schermo.onNode(hasSetTextAction() and hasText("Repository", substring = true)).performTextInput("senza barra")
            schermo.onNode(hasSetTextAction() and hasText("Chiave di accesso")).performTextInput("chiave-finta")
            schermo.onNodeWithText("Salva").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("proprietario/nome, oppure")
            fotografa("15_nuova_biblioteca")
            schermo.onNodeWithText("Annulla").performSemanticsAction(SemanticsActions.OnClick)
            // La chiave finta non può essere accettata da GitHub: la biblioteca si aggiunge senza passare dalla schermata.
            Servizi.di(contesto).aggiungi("Nonni", "prova/inesistente", "chiave-finta")
            val nonni = Servizi.di(contesto).raccolte.attiva!!.id
            attivita.onActivity { ViewModelProvider(it)[Guscio::class.java].scegli("") }
            schermo.onNodeWithText("Torna all'elenco").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("1 di 1503")
            schermo.onNodeWithText("Casa ▾").performClick()
            scegli("Nonni")
            aspetta("0 libri")
            fotografa("16_altra_biblioteca")
            Servizi.di(contesto).spazio(nonni)!!.let { s ->
                assertEquals(0, s.biblioteca.libri.size)
                assertEquals("chiave-finta", s.chiave.leggi())
            }
            schermo.onNodeWithText("Scansiona libri").performClick()
            aspetta("Biblioteca: Nonni")
            schermo.onNodeWithText("Scrivi a mano").performClick()
            schermo.onNodeWithText("Il libro non ha l'ISBN").performClick()
            schermo.onNode(hasSetTextAction() and hasText("Titolo")).performTextInput("Ricette della nonna")
            schermo.onNodeWithText("Torna alla lista").performClick()
            schermo.onNodeWithText("Salva 1 libro").performClick()
            aspetta("Ricette della nonna")
            aspetta("1 libro")
            assertEquals(1503, biblioteca().libri.size)
            schermo.onNodeWithText("Nonni ▾").performClick()
            fotografa("16_cambio")
            scegli("Casa")
            aspetta("1 di 1503") // la ricerca è rimasta
            aspetta("Continua: 3 libri da salvare")
            schermo.onNodeWithText("Casa ▾").performClick()
            scegli("Nonni")
            aspetta("Ricette della nonna")
            schermo.onNodeWithContentDescription("Impostazioni").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("prova/inesistente")
            fotografa("16_biblioteche")
            schermo.onNodeWithText("Togli dal telefono").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            aspetta("1 modifica non ancora inviata")
            scegli("Togli")
            aspetta("1 di 1503")
            schermo.onNodeWithText("Casa ▾").assertDoesNotExist() // con una sola il menu sparisce
            assertEquals(null, Servizi.di(contesto).spazio(nonni))
            assertEquals(false, File(contesto.filesDir, "biblioteche/$nonni").exists())
            assertEquals(null, Chiave(contesto, nonni).leggi())
            assertEquals(1503, biblioteca().libri.size)

            // Impostazioni: nuova posizione e carattere grande, che deve valere anche nelle finestre.
            schermo.onNodeWithContentDescription("Impostazioni").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Dimensione di testo")
            fotografa("12_impostazioni")
            schermo.onNodeWithText("Cerca aggiornamenti").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Android ti chiede di confermare")
            fotografa("12_aggiornamento")
            scegli("Non ora")
            schermo.onNodeWithText("Nuova posizione").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Dov'è")
            schermo.onNode(hasSetTextAction() and hasText("Sigla")).performTextInput("BOX99")
            schermo.onNode(hasSetTextAction() and hasText("Dov'è")).performTextInput("Scatola di prova")
            scegli("Crea")
            aspetta("Scatola di prova")
            assertTrue(biblioteca().posizioni.any { it.sigla == "BOX99" })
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
            aspetta("1 di 1503")
            // La scritta può non starci, il pulsante sì.
            schermo.onNode(hasText("Annulla") or hasContentDescription("Annulla")).assertIsDisplayed()
            fotografa("14_grande_elenco")
            schermo.onNodeWithText("X").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("1503 libri")
            fotografa("14_grande_elenco_intero")
            schermo.onNodeWithText("Cerca titolo", substring = true).performTextInput("gattopardo")
            aspetta("1 di 1503")
            schermo.onNodeWithText("Il gattopardo").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Salva modifiche")
            fotografa("14_grande_libro")
            schermo.onNodeWithText("Indietro").performSemanticsAction(SemanticsActions.OnClick)
            schermo.onNodeWithText("Continua: 3 libri da salvare").performSemanticsAction(SemanticsActions.OnClick)
            aspetta("Da salvare: 3")
            fotografa("14_grande_gruppo")
        } }
    }

    @Test fun leggeUnCodice() {
        val isbn = conControllo("978881000000")
        val foto = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        Canvas(foto).run {
            drawColor(Color.rgb(120, 90, 70))
            translate(120f, 90f)
            disegna(isbn, this)
        }
        val letti = lettore().use { Tasks.await(it.process(InputImage.fromBitmap(foto, 0))) }
        assertEquals(listOf(isbn), letti.map { it.rawValue })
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
