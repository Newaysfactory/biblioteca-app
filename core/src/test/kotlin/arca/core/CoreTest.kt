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
        assertEquals(dati, cercaNeiCataloghi("1", listOf(rotto, c { dati })))
        assertNull(cercaNeiCataloghi("1", listOf(c { null }, c { null })))
        assertFailsWith<IOException> { cercaNeiCataloghi("1", listOf(rotto, c { null })) }
    }

    @Test fun `libri simili`() {
        val l = listOf(Libro("1", titolo = "Se questo è un uomo - La tregua", autore = "Levi Primo"),
            Libro("2", titolo = "La tregua", autore = "Levi Primo"),
            Libro("3", titolo = "Il teatro e il suo doppio", autore = "Artaud Antonin"),
            Libro("4", titolo = "Se questo è un uomo", autore = "Levi Primo", isbn = "9788806219352"))
        assertEquals(listOf("1"), Indice(l).simili("Se questo e un uomo: romanzo", "Levi Primo").map { it.id })
        assertEquals(emptyList(), Indice(l).simili("Il teatro e il suo doppio", "Rossi Mario").map { it.id })
        assertEquals(listOf("3"), Indice(l).simili("Il teatro e il suo doppio", "").map { it.id })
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
        var versione = 1
        var scritture = 0
        var primaDiScrivere: () -> Unit = {}
        var codice = 0
        var perdiRisposta = false
        val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { x ->
                val pos = x.requestURI.path.endsWith("posizioni.csv")
                val (stato, corpo) = when {
                    codice != 0 -> codice to "{}"
                    x.requestMethod == "GET" -> 200 to JSONObject().put("encoding", "base64").put("sha", "$versione")
                        .put("content", Base64.getMimeEncoder().encodeToString(
                            (if (pos) "sigla,descrizione,tipo\nNC,non collocato,luogo\n" else libri).toByteArray())).toString()
                    else -> {
                        primaDiScrivere()
                        val j = JSONObject(x.requestBody.readBytes().toString(Charsets.UTF_8))
                        if (j.getString("sha") != "$versione") 409 to "{}" else {
                            libri = String(Base64.getDecoder().decode(j.getString("content")))
                            versione++; scritture++
                            if (perdiRisposta) { perdiRisposta = false; 502 to "{}" }
                            else 200 to """{"content":{"sha":"$versione"}}"""
                        }
                    }
                }
                val b = corpo.toByteArray()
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
        b.registra(Operazione.Aggiungi(nuovo))
        b.registra(Operazione.Completa("L0001", "9788804668237", "M1", "2026-12-24"))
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
        b.registra(Operazione.Aggiungi(nuovo))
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
        b.registra(Operazione.Aggiungi(nuovo))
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
}
