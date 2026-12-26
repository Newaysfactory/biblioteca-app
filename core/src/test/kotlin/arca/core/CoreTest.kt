package arca.core

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.Base64
import kotlin.io.path.createTempDirectory
import kotlin.test.*
import org.json.JSONObject

class CoreTest {
    private val python = javaClass.getResource("/da_python.csv")!!.readText()

    @Test fun `CSV identico a quello di Python`() {
        val libri = Csv.libri(python)
        assertEquals(4, libri.size)
        assertEquals("Ed, \"uno\"", libri[0].editore)
        assertEquals("\"Tutto\" tra virgolette", libri[2].titolo)
        assertEquals(python, Csv.libri(libri))
    }

    @Test fun `CSV rovinato rifiutato`() {
        assertFails { Csv.libri("a,b\n") }
        assertFails { Csv.libri(python + "L9,solo due\n") }
        assertFails { Csv.libri(python.dropLast(1) + "\nL0001,,x,,,NC,,,\n") }
    }

    @Test fun isbn() {
        assertEquals("9788804668237", Isbn.normalizza("978-88-04-66823-7"))
        assertEquals("9788804668237", Isbn.normalizza("8804668237"))
        assertEquals("9788806219352", Isbn.normalizza("8806219359"))
        for (s in listOf("9788804668238", "4006381333931", "", "abc", "8804668238")) assertNull(Isbn.normalizza(s))
    }

    @Test fun `SBN riportato allo stile del catalogo`() {
        val j = """{"briefRecords":[{"titolo":"Il *signore degli anelli : trilogia / John Tolkien ; a cura di X",
            "autorePrincipale":"Levi, Primo <1919-1987>","pubblicazione":"Milano : Bompiani, [2014]"}]}"""
        assertEquals(DatiLibro("Il signore degli anelli: trilogia", "Levi Primo", "Bompiani", "SBN"), Sbn.interpreta(j))
        assertNull(Sbn.interpreta("""{"numFound":0,"briefRecords":[]}"""))
    }

    @Test fun `Open Library`() {
        val j = """{"ISBN:1":{"title":"Oceano Mare","authors":[{"name":"Alessandro Baricco"}],"publishers":[{"name":"Rizzoli"}]}}"""
        assertEquals(DatiLibro("Oceano Mare", "Baricco Alessandro", "Rizzoli", "Open Library"), OpenLibrary.interpreta(j))
        assertNull(OpenLibrary.interpreta("{}"))
    }

    @Test fun `cataloghi in ordine e guasti`() {
        fun c(f: () -> DatiLibro?) = object : Catalogo { override fun cerca(isbn: String) = f() }
        val dati = DatiLibro("T", "", "", "")
        val rotto = c { throw IOException() }
        assertEquals(dati, Cataloghi(listOf(rotto, c { dati })).cerca("1"))
        assertNull(Cataloghi(listOf(c { null }, c { null })).cerca("1"))
        assertFailsWith<IOException> { Cataloghi(listOf(rotto, c { null })).cerca("1") }
    }

    @Test fun `catalogo con troppe richieste lasciato in pace`() {
        var ora = 0L
        var chiamate = 0
        val pieno = object : Catalogo {
            override fun cerca(isbn: String): DatiLibro? { chiamate++; throw TroppeRichieste(30) }
        }
        val rotto = object : Catalogo { override fun cerca(isbn: String) = throw IOException() }
        val c = Cataloghi(listOf(pieno, rotto)) { ora }
        repeat(5) { assertFailsWith<TroppeRichieste> { c.cerca("1") } }
        assertEquals(1, chiamate)
        ora = 30_000
        assertFailsWith<TroppeRichieste> { c.cerca("1") }
        assertEquals(2, chiamate)
        // L'altro catalogo continua a rispondere.
        val dati = DatiLibro("T", "", "", "")
        val conAltro = Cataloghi(listOf(pieno, object : Catalogo { override fun cerca(isbn: String) = dati })) { ora }
        repeat(2) { assertEquals(dati, conAltro.cerca("1")) }
        assertEquals(3, chiamate)
    }

    @Test fun `tentativi sempre più radi`() {
        var ora = 0L
        val a = Attesa(15, 50) { ora }
        assertTrue(a.scaduta)
        fun durata(): Long { val da = ora; repeat(3) { a.guasto() }; while (!a.scaduta) ora++; return ora - da }
        assertEquals(listOf(15L, 30L, 50L, 50L), List(4) { durata() })
        a.riuscito()
        assertEquals(15L, durata())
    }

    @Test fun `libri simili`() {
        val l = listOf(Libro("1", titolo = "Se questo è un uomo - La tregua", autore = "Levi Primo"),
            Libro("2", titolo = "La tregua", autore = "Levi Primo"),
            Libro("3", titolo = "Il teatro e il suo doppio", autore = "Artaud Antonin"),
            Libro("4", titolo = "Se questo è un uomo", autore = "Levi Primo", isbn = "9788806219352"))
        assertEquals(listOf("1"), trova(l, "Se questo e un uomo: romanzo", "Levi Primo"))
        assertEquals(emptyList(), trova(l, "Il teatro e il suo doppio", "Rossi Mario"))
        assertEquals(listOf("3"), trova(l, "Il teatro e il suo doppio", ""))
    }

    @Test fun ricerca() {
        val l = Csv.libri(python)
        assertEquals(listOf("L0001"), Indice(l).cerca("perche zeta").map { it.id })
        assertEquals(listOf("L0001"), Indice(l).cerca("m/3").map { it.id })
        assertEquals(4, Indice(l).cerca(" ").size)
    }

    @Test fun versioni() {
        assertTrue(piuRecente("v1.10.0", "1.9.3"))
        assertFalse(piuRecente("v1.0.0", "1.0.0"))
        assertFalse(piuRecente("v0.9", "1.0.0"))
    }

    /** Imita GitHub: accetta la scrittura solo con lo sha attuale. */
    private class FintoGitHub(var libri: String) : AutoCloseable {
        var posizioni = LEGENDA
        var versionePosizioni = 1
        var versione = 1
        var scritture = 0
        val messaggi = mutableListOf<String>()
        var primaDiScrivere: () -> Unit = {}
        var codice = 0
        var perdiRisposta = false
        var corpoGuasto = "{}"
        var solaLettura = false
        val mancanti = mutableSetOf<String>()
        var scadenza: String? = null
        val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                val pos = x.requestURI.path.endsWith("posizioni.csv")
                val attuale = if (pos) versionePosizioni else versione
                val (stato, corpo) = when {
                    codice != 0 -> codice to corpoGuasto
                    solaLettura && x.requestMethod == "PUT" -> 403 to """{"message":"Resource not accessible by personal access token"}"""
                    x.requestURI.path == "/repos/a/b" -> 200 to """{"private":true}"""
                    x.requestMethod == "GET" && x.requestURI.path.substringAfterLast('/') in mancanti -> 404 to "{}"
                    x.requestMethod == "GET" -> 200 to JSONObject().put("encoding", "base64").put("sha", "$attuale")
                        .put("content", Base64.getMimeEncoder().encodeToString(
                            (if (pos) posizioni else libri).toByteArray())).toString()
                    else -> {
                        if (!pos) primaDiScrivere()
                        val j = JSONObject(x.requestBody.readBytes().toString(Charsets.UTF_8))
                        val testo = String(Base64.getDecoder().decode(j.getString("content")))
                        messaggi += j.getString("message")
                        val nuovo = mancanti.remove(x.requestURI.path.substringAfterLast('/'))
                        if (nuovo == j.has("sha")) 422 to "{}"
                        else if (!nuovo && j.getString("sha") != "${if (pos) versionePosizioni else versione}") 409 to "{}"
                        else if (pos) {
                            posizioni = testo
                            versionePosizioni++
                            200 to """{"content":{"sha":"$versionePosizioni"}}"""
                        } else {
                            libri = testo
                            versione++; scritture++
                            if (perdiRisposta) { perdiRisposta = false; 502 to "{}" }
                            else 200 to """{"content":{"sha":"$versione"}}"""
                        }
                    }
                }
                val b = corpo.toByteArray()
                scadenza?.let { x.responseHeaders.add("GitHub-Authentication-Token-Expiration", it) }
                x.sendResponseHeaders(stato, b.size.toLong())
                x.responseBody.use { it.write(b) }
            }
            start()
        }
        val archivio get() = Archivio("prova", "a/b", "http://127.0.0.1:${server.address.port}")
        override fun close() = server.stop(0)
    }

    private fun cartella(): File = createTempDirectory("arca").toFile().apply { deleteOnExit() }
    private val nuovo = Libro("Lnuovo", titolo = "Nuovo")

    @Test fun `aggiunta senza rete inviata dopo, anche a app riavviata`() = FintoGitHub(python).use { g ->
        val dir = cartella()
        Biblioteca(dir) { g.archivio }.sincronizza()
        g.codice = 503
        val b = Biblioteca(dir) { g.archivio }
        b.registra(listOf(Operazione.Aggiungi(nuovo)))
        b.registra(listOf(Operazione.Modifica("L0001", mapOf("isbn" to "9788804668237", "posizione" to "M1"))))
        assertFailsWith<IOException> { b.sincronizza() }
        g.codice = 0
        val riavviata = Biblioteca(dir) { g.archivio }
        assertEquals(2, riavviata.inAttesa)
        assertEquals(5, riavviata.libri.size)
        riavviata.sincronizza()
        assertEquals(0, riavviata.inAttesa)
        assertEquals(1, g.scritture)
        val remoti = Csv.libri(g.libri)
        assertEquals(nuovo, remoti.last())
        assertEquals("9788804668237" to "M1", remoti[0].isbn to remoti[0].posizione)
        riavviata.sincronizza()
        assertEquals(1, g.scritture)
    }

    @Test fun `file cambiato durante l'invio`() = FintoGitHub(python).use { g ->
        val b = Biblioteca(cartella()) { g.archivio }
        b.registra(listOf(Operazione.Aggiungi(nuovo)))
        g.primaDiScrivere = {
            g.primaDiScrivere = {}
            g.libri = Csv.libri(Csv.libri(g.libri) + Libro("Laltro", titolo = "Altro"))
            g.versione++
        }
        b.sincronizza()
        assertEquals(listOf("Laltro", "Lnuovo"), Csv.libri(g.libri).takeLast(2).map { it.id })
        assertEquals(Csv.libri(g.libri), b.libri)
    }

    @Test fun `risposta persa non crea doppioni`() = FintoGitHub(python).use { g ->
        val b = Biblioteca(cartella()) { g.archivio }
        b.registra(listOf(Operazione.Aggiungi(nuovo)))
        g.perdiRisposta = true
        assertFailsWith<IOException> { b.sincronizza() }
        b.sincronizza()
        assertEquals(1, Csv.libri(g.libri).count { it.id == "Lnuovo" })
        assertEquals(0, b.inAttesa)
    }

    @Test fun `chiave non valida`() = FintoGitHub(python).use { g ->
        g.codice = 401
        assertFailsWith<ErroreAccesso> { Biblioteca(cartella()) { g.archivio }.sincronizza() }
        assertFailsWith<ErroreAccesso> { Biblioteca(cartella()) { null }.sincronizza() }
        Unit
    }

    @Test fun `prova della chiave senza cambiare nulla`() = FintoGitHub(python).use { g ->
        g.archivio.prova()
        g.solaLettura = true
        assertTrue("scrivere" in assertFailsWith<ErroreAccesso> { g.archivio.prova() }.message!!)
        assertFailsWith<ErroreAccesso> { Archivio("ab\ncd", "a/b").prova() } // rifiutata prima di chiamare GitHub
        assertEquals(1 to LEGENDA, g.versionePosizioni to g.posizioni)
        assertEquals(0, g.scritture)
    }

    @Test fun `catalogo nuovo in un repository vuoto`() = FintoGitHub(python).use { g ->
        g.mancanti += listOf("libri.csv", "posizioni.csv")
        assertEquals(false, g.archivio.prova().pronto)
        assertFailsWith<ErroreAccesso> { Biblioteca(cartella()) { g.archivio }.sincronizza() }
        g.archivio.crea()
        assertEquals(LEGENDA_INIZIALE, g.posizioni)
        assertEquals(true, g.archivio.prova().pronto)
        val b = Biblioteca(cartella()) { g.archivio }
        b.registra(listOf(Operazione.Aggiungi(nuovo)))
        b.sincronizza()
        assertEquals(listOf(nuovo), Csv.libri(g.libri))
        g.archivio.crea() // ripetuta: non tocca ciò che c'è
        assertEquals(listOf(nuovo), Csv.libri(g.libri))
        // Creazione interrotta a metà: si completa senza perdere il resto.
        g.mancanti += "posizioni.csv"
        assertEquals(false, g.archivio.prova().pronto)
        g.archivio.crea()
        assertEquals(listOf(nuovo), Csv.libri(g.libri))
    }

    @Test fun `indirizzo del repository`() {
        for (t in listOf("rossi/libri", " https://github.com/rossi/libri ", "github.com/rossi/libri.git", "https://github.com/rossi/libri/"))
            assertEquals("rossi/libri", normalizzaRepo(t))
        assertEquals("Rossi-1/i.miei_libri", normalizzaRepo("Rossi-1/i.miei_libri"))
        for (t in listOf("", "libri", "rossi/", "rossi/..", "a/b/c", "https://esempio.it/rossi/libri", "rossi/li bri"))
            assertNull(normalizzaRepo(t), t)
    }

    @Test fun `più biblioteche sullo stesso telefono`() {
        val f = java.io.File(cartella(), "biblioteche.json")
        val casa = Raccolta("", "Casa", "a/b")
        assertNull(Raccolte(f) { null }.attiva)
        assertEquals(casa, Raccolte(f) { casa }.attiva)
        val r = Raccolte(f) { error("già convertito") }
        val nonni = Raccolta("x", "Nonni", "nonni/libri")
        r.aggiungi(nonni)
        assertEquals(nonni, Raccolte(f) { null }.attiva)
        assertTrue("Nonni" in r.problema("Altro", "Nonni/Libri")!!)
        assertTrue(r.problema("casa", "c/d") != null && r.problema(" ") != null)
        assertNull(r.problema("Nonni", tranne = "x"))
        r.scegli("")
        r.rinomina("", "Noi")
        assertEquals("Noi", Raccolte(f) { null }.attiva?.nome)
        r.togli("")
        assertEquals(listOf(nonni) to nonni, Raccolte(f) { null }.let { it.elenco to it.attiva })
        r.togli("x")
        assertNull(Raccolte(f) { casa }.attiva) // tolta l'ultima, quella di prima non ricompare
    }

    @Test fun `scadenza della chiave`() = FintoGitHub(python).use { g ->
        val b = Biblioteca(cartella()) { g.archivio }
        b.sincronizza()
        assertNull(b.scadenzaChiave)
        for (s in listOf("2027-01-05 10:20:30 UTC", "2027-01-05 10:20:30 +0100")) {
            g.scadenza = s
            b.sincronizza()
            assertEquals(java.time.LocalDate.of(2027, 1, 5), b.scadenzaChiave)
        }
        g.scadenza = "mai"
        b.sincronizza()
        assertNull(b.scadenzaChiave)
    }

    @Test fun `risposta incomprensibile vale come un guasto passeggero`() = FintoGitHub(python).use { g ->
        val b = Biblioteca(cartella()) { g.archivio }
        b.registra(listOf(Operazione.Aggiungi(nuovo)))
        g.codice = 200
        for (corpo in listOf("<html>guasto</html>", "{}", "")) {
            g.corpoGuasto = corpo
            assertFailsWith<IOException>(corpo) { b.sincronizza() }
            assertEquals(1, b.inAttesa)
        }
        g.codice = 0
        b.sincronizza()
        assertEquals(0, b.inAttesa)
    }

    // --- Gruppo di libri scansionati

    /** "sicuro 1", "dubbio 1,2" oppure "nessuno". */
    private fun abbina(l: List<Libro>, titolo: String, autore: String, editore: String = "") =
        when (val r = Indice(l).abbina(titolo, autore, editore)) {
            is Abbinamento.Sicuro -> "sicuro " + r.libro.id
            is Abbinamento.Dubbio -> "dubbio " + r.candidati.joinToString(",") { it.id }
            Abbinamento.Nessuno -> "nessuno"
        }

    private fun trova(l: List<Libro>, titolo: String, autore: String) =
        abbina(l, titolo, autore).substringAfter(" ", "").split(",").filter { it.isNotEmpty() }

    private val catalogo = listOf(
        Libro("1", titolo = "La mossa del cavallo", autore = "Camilleri Andrea", editore = "Sellerio", posizione = "M1"),
        Libro("2", titolo = "La mossa del cavallo", autore = "Camilleri Andrea", editore = "Superpocket", posizione = "CA"),
        Libro("3", titolo = "Il nome della rosa", autore = "Eco Umberto", editore = "Bompiani", posizione = "NC"),
        Libro("4", titolo = "Oceano mare", autore = "Baricco Alessandro", editore = "", posizione = "S2"),
        Libro("5", titolo = "Alla ricerca del tempo perduto", autore = "Proust Marcel", editore = "Mondadori (I Meridiani)"),
        Libro("6", titolo = "Alla ricerca del tempo perduto", autore = "Proust Marcel", editore = "Mondadori (I Meridiani)"),
        Libro("7", titolo = "1984", autore = "Orwell George", editore = "Oscar Mondadori", posizione = "M/3", isbn = "9788804668237"))

    @Test fun `associa da solo solo con lo stesso editore`() {
        assertEquals("sicuro 1", abbina(catalogo, "La mossa del cavallo", "Camilleri Andrea", "Sellerio editore"))
        assertEquals("sicuro 2", abbina(catalogo, "La mossa del cavallo: romanzo", "Camilleri Andrea", "Superpocket"))
        assertEquals("dubbio 1,2", abbina(catalogo, "La mossa del cavallo", "Camilleri Andrea", "Mondolibri"))
        assertEquals("dubbio 1,2", abbina(catalogo, "La mossa del cavallo", "Camilleri Andrea"))
        assertEquals("dubbio 3", abbina(catalogo, "Il nome della rosa", "Eco Umberto", "Gruppo editoriale L'Espresso"))
        assertEquals("sicuro 4", abbina(catalogo, "Oceano mare", "Baricco Alessandro", "Feltrinelli"))
        assertEquals("dubbio 5,6", abbina(catalogo, "Alla ricerca del tempo perduto", "Proust Marcel", "A. Mondadori"))
        assertEquals("dubbio 5,6", abbina(catalogo, "Alla ricerca del tempo perduto. 2", "Proust Marcel", "A. Mondadori"))
        assertEquals("nessuno", abbina(catalogo, "Pastorale americana", "Roth Philip", "Einaudi"))
        assertEquals("dubbio 3", abbina(catalogo, "1: Il nome della rosa", "Eco Umberto", "Bompiani"))
        assertEquals("sicuro 9", abbina(listOf(Libro("9", titolo = "Uno", autore = "Bach Richard")), "Uno", "Bach Richard", "Rizzoli"))
        // Autore ignoto: decide l'utente.
        assertEquals("dubbio 3", abbina(catalogo, "Il nome della rosa", "", "Bompiani"))
        // Volumi diversi della stessa opera.
        val volumi = listOf(Libro("8", titolo = "Harry Potter. La pietra filosofale", autore = "Rowling J.K.", editore = "Salani"))
        assertEquals("dubbio 8", abbina(volumi, "Harry Potter. Il calice di fuoco", "Rowling J.K.", "Salani"))
    }

    private fun bozza(isbn: String, titolo: String, autore: String, editore: String, posizione: String? = null,
                      scelta: String? = null) =
        Bozza(isbn, isbn, titolo, autore, editore, stato = Stato.TROVATO, posizione = posizione, scelta = scelta)

    @Test fun `salvataggio di un gruppo e annullamento`() {
        val gruppo = listOf(
            bozza("a", "Pastorale americana", "Roth Philip", "Einaudi"),
            bozza("b", "La mossa del cavallo", "Camilleri Andrea", "Sellerio"),
            bozza("9788804668237", "1984", "Orwell George", "Mondadori", posizione = "S1"),
            bozza("c", "Il nome della rosa", "Eco Umberto", "Mondolibri"),
            bozza("d", "", "", ""),
            Bozza("e", "e"))
        val esiti = valuta(gruppo, Indice(catalogo))
        assertEquals(listOf("Nuovo", "Associato", "Presente", "Dubbio", "SenzaTitolo", "InCorso"),
            gruppo.map { esiti.getValue(it.id)::class.simpleName })
        val ops = operazioni(gruppo, esiti, "P2", "2026-12-25")
        val dopo = ops.fold(catalogo) { l, op -> op.applica(l) }
        assertEquals(catalogo.size + 1, dopo.size)
        assertEquals("a" to "P2", dopo.last().isbn to dopo.last().posizione)
        assertEquals("b" to "P2", dopo[0].isbn to dopo[0].posizione)
        assertEquals("S1", dopo[6].posizione)
        assertEquals(catalogo.subList(1, 6), dopo.subList(1, 6))
        val contrarie = Operazione.contrarie(ops, catalogo)
        assertEquals(catalogo, contrarie.fold(dopo) { l, op -> op.applica(l) })
        // Rifare tutta la coda (risposta di GitHub persa) dà lo stesso risultato.
        assertEquals(catalogo, (ops + contrarie).fold(catalogo) { l, op -> op.applica(l) })
        assertEquals(dopo, ops.map { Operazione.da(it.json()) }.fold(dopo) { l, op -> op.applica(l) })
    }

    @Test fun `scelte dell'utente nel gruppo`() {
        val i = Indice(catalogo)
        fun uno(b: Bozza) = valuta(listOf(b), i).getValue(b.id)
        // Un'altra copia di un libro già presente.
        assertEquals(Esito.Nuovo, uno(bozza("9788804668237", "1984", "Orwell George", "Mondadori", scelta = Bozza.NUOVO)))
        assertEquals(Esito.Associato(catalogo[2]), uno(bozza("x", "Il nome della rosa", "Eco Umberto", "Altro", scelta = "3")))
        // Due edizioni scansionate insieme non finiscono sullo stesso libro.
        val due = listOf(bozza("x", "Oceano mare", "Baricco Alessandro", "Rizzoli"), bozza("y", "Oceano mare", "Baricco Alessandro", "Bur"))
        assertEquals(listOf(Esito.Associato(catalogo[3]), Esito.Nuovo), valuta(due, i).values.toList())
        // Senza ISBN: avvisa anche se il libro in catalogo l'ISBN ce l'ha.
        val aMano = Bozza("m", titolo = "1984", autore = "Orwell", stato = Stato.A_MANO)
        assertEquals(Esito.Dubbio(listOf(catalogo[6])), uno(aMano))
        assertEquals(Esito.Nuovo, uno(aMano.copy(titolo = "Libro antico")))
    }

    @Test fun `senza posizione scelta i libri in catalogo restano dove sono`() {
        val b = bozza("9788804668237", "", "", "")
        val esiti = valuta(listOf(b), Indice(catalogo))
        assertEquals("M/3", posizioneFinale(b, esiti.getValue(b.id), SENZA_POSTO))
        assertEquals(emptyList(), operazioni(listOf(b), esiti, SENZA_POSTO, "2026-12-25"))
        assertEquals(emptyList(), operazioni(listOf(b), esiti, "M/3", "2026-12-25"))
    }

    @Test fun `dati del catalogo o della scansione`() {
        val b = bozza("x", "Il nome  della Rosa", "Eco, Umberto", "", posizione = "NC", scelta = "3")
        fun dopo(b: Bozza): Libro {
            val ops = operazioni(listOf(b), valuta(listOf(b), Indice(catalogo)), "NC", "2026-12-25")
            val nuovi = ops.fold(catalogo) { l, op -> op.applica(l) }
            assertEquals(catalogo, Operazione.contrarie(ops, catalogo).fold(nuovi) { l, op -> op.applica(l) })
            return nuovi[2].copy(modificatoIl = "")
        }
        assertEquals(catalogo[2].copy(isbn = "x"), dopo(b))
        // L'editore non trovato non cancella quello in catalogo.
        assertEquals(catalogo[2].copy(isbn = "x", titolo = "Il nome della Rosa", autore = "Eco, Umberto"), dopo(b.copy(usaDati = true)))
        assertEquals(b.copy(usaDati = true), Bozza.da(JSONObject(b.copy(usaDati = true).json().toString())))
        // Con lo stesso ISBN, dati nuovi vuol dire che qualcosa da salvare c'è.
        val presente = bozza("9788804668237", "Millenovecentottantaquattro", "Orwell George", "", scelta = "7")
        fun sistemato(b: Bozza) = aPosto(listOf(b), valuta(listOf(b), Indice(catalogo)), "NC").isNotEmpty()
        assertTrue(sistemato(presente))
        assertFalse(sistemato(presente.copy(usaDati = true)))
        assertEquals(listOf("Titolo", "Autore"), confronta(catalogo[2], b).filter { it.diverso }.map { it.nome })
        assertEquals(listOf("Il" to false, "nome" to false, "della" to false, "Rosa" to true),
            paroleDiverse("Il nome della Rosa", "Il nome della rosa"))
        assertEquals(listOf("Umberto" to true, "Eco" to true), paroleDiverse("Umberto Eco", "Eco Umberto"))
        assertEquals(listOf("a" to false, "a" to true), paroleDiverse("a a", "a"))
        assertEquals(listOf("Eco" to false), paroleDiverse("Eco", "Eco Umberto"))
    }

    @Test fun `niente da fare solo se salvare non cambia nulla`() {
        val gruppo = listOf(
            bozza("9788804668237", "", "", ""), // stesso ISBN
            bozza("b", "La mossa del cavallo", "Camilleri Andrea", "Sellerio", posizione = "M1"), // riceve l'ISBN
            Bozza("m", titolo = "Oceano mare", autore = "Baricco Alessandro", stato = Stato.A_MANO, posizione = "S2", scelta = "4"),
            bozza("c", "Il nome della rosa", "Eco Umberto", "Mondolibri"), // dubbio
            bozza("a", "Pastorale americana", "Roth Philip", "Einaudi"),
            Bozza("e", "e"))
        val esiti = valuta(gruppo, Indice(catalogo))
        assertEquals(setOf("9788804668237", "m"), aPosto(gruppo, esiti, "M/3"))
        assertEquals(setOf("9788804668237", "m"), aPosto(gruppo, esiti, SENZA_POSTO))
        assertEquals(setOf("m"), aPosto(gruppo, esiti, "P2"))
        assertEquals(emptySet(), aPosto(gruppo, emptyMap(), "M/3"))
    }

    @Test fun `bozze salvate e rilette`() {
        for (b in listOf(bozza("x", "T", "A", "E", "S1", ""), Bozza("m", titolo = "T", stato = Stato.A_MANO)))
            assertEquals(b, Bozza.da(JSONObject(b.json().toString())))
        val vecchia = """{"isbn":"9788804668237","titolo":"","autore":"","editore":"","categoria":"","stato":"CERCO"}"""
        assertEquals(Bozza("9788804668237", "9788804668237"), Bozza.da(JSONObject(vecchia)))
    }

    @Test fun `coda scritta dalla versione precedente`() {
        val j = JSONObject("""{"tipo":"completa","id":"3","isbn":"x","posizione":"","data":"2026-12-24"}""")
        val l = Operazione.da(j).applica(catalogo)[2]
        assertEquals(Triple("x", "NC", "2026-12-24"), Triple(l.isbn, l.posizione, l.modificatoIl))
    }

    @Test fun `posizione nuova inviata prima dei libri`() = FintoGitHub(python).use { g ->
        val b = Biblioteca(cartella()) { g.archivio }
        val soffitta = Posizione("SO", "soffitta, a destra", "luogo")
        b.registra(listOf(Operazione.NuovaPosizione(soffitta), Operazione.Aggiungi(nuovo.copy(posizione = "SO"))))
        assertEquals(soffitta, b.posizioni.last())
        b.sincronizza()
        assertEquals(LEGENDA + "SO,\"soffitta, a destra\",luogo\n", g.posizioni)
        assertEquals("SO", Csv.libri(g.libri).last().posizione)
        assertEquals("App: 1 aggiunti, 1 posizioni nuove", g.messaggi.first())
        b.sincronizza()
        assertEquals(2, g.messaggi.size)
        assertEquals(0, b.inAttesa)
    }

    @Test fun `sigle nuove che si confondono`() {
        val p = Csv.posizioni(LEGENDA + "M,Studio,luogo\nBOX22,scatola,luogo\n1,primo,ripiano\n/,seconda,fila\n")
        for (s in listOf("SO", "BOX23", "M22", "cantina")) assertNull(problemaSigla(s, p), s)
        for (s in listOf("", "m", "M1", "nc", "box22", "A/B", "1A", "a b")) assertNotNull(problemaSigla(s, p), s)
    }

    @Test fun `sigle rinominate nella legenda`() {
        val p = Csv.posizioni(LEGENDA + "Mi,Studio,luogo\nP,pranzo,luogo\nS,salone,luogo\nBOX22,scatola,luogo\n1,primo,ripiano\n/,seconda,fila\n")
        for (s in listOf("Mi", "Mi/1", "P1", "S/", "BOX22")) assertTrue(esiste(s, p), s)
        for (s in listOf("M", "M/1", "Pi", "Pi1", "ST", "BOX221", "")) assertFalse(esiste(s, p), s)
    }

    @Test fun `ordini dell'elenco`() {
        val p = Csv.posizioni(LEGENDA + "M,Studio,luogo\nCA,alto,luogo\nC,corridoio,luogo\n1,primo,ripiano\n2,secondo,ripiano\n/,seconda,fila\n")
        val l = listOf(
            Libro("a", titolo = "Zeta", autore = "Rossi", editore = "Adelphi", posizione = "M/1"),
            Libro("b", titolo = "Èta", autore = "", editore = "einaudi", posizione = "NC"),
            Libro("c", titolo = "Beta", autore = "Bianchi", editore = "", posizione = "M2", aggiuntoIl = "2026-12-24"),
            Libro("d", titolo = "Alfa", autore = "Àvila", editore = "Bur", posizione = "M1", aggiuntoIl = "2026-12-25"),
            Libro("e", titolo = "Gamma", autore = "Bianchi", editore = "Bur", posizione = "CA", aggiuntoIl = "2026-12-25"))
        val i = Indice(l)
        fun ordine(o: Ordine) = i.ordinati(o, p).joinToString("") { it.id }
        assertEquals("edcba", ordine(Ordine.RECENTI))
        assertEquals("dcbea", ordine(Ordine.TITOLO))
        assertEquals("dceab", ordine(Ordine.AUTORE))
        assertEquals("adebc", ordine(Ordine.EDITORE))
        assertEquals("edacb", ordine(Ordine.POSIZIONE))
        assertEquals(listOf("e", "c"), i.cerca("bianchi", i.ordinati(Ordine.RECENTI, p)).map { it.id })
        assertEquals(Posto("M", "/", "1"), scomponi("M/1", p))
        assertEquals("CA", scomponi("CA", p)?.luogo)
        assertNull(scomponi("X1", p))
    }

    @Test fun `modifica ed eliminazione annullabili`() {
        val l = catalogo[0]
        assertNull(modifica(l, l, "2026-12-25"))
        val ops = listOf(modifica(l, l.copy(titolo = "Altro", posizione = "NC"), "2026-12-25")!!, Operazione.Elimina("3"))
        assertEquals(mapOf("titolo" to "Altro", "posizione" to "NC", "modificato_il" to "2026-12-25"),
            (ops[0] as Operazione.Modifica).campi)
        val dopo = ops.map { Operazione.da(it.json()) }.fold(catalogo) { c, op -> op.applica(c) }
        assertEquals(catalogo.size - 1, dopo.size)
        assertEquals("Altro", dopo[0].titolo)
        val annullato = Operazione.contrarie(ops, catalogo).fold(dopo) { c, op -> op.applica(c) }
        assertEquals(catalogo.toSet(), annullato.toSet())
    }

    private companion object {
        const val LEGENDA = "sigla,descrizione,tipo\nNC,non collocato,luogo\n"
    }
}
