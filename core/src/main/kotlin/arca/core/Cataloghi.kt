package arca.core

import java.io.IOException
import org.json.JSONException
import org.json.JSONObject

data class DatiLibro(val titolo: String, val autore: String, val editore: String, val fonte: String)

interface Catalogo {
    /** null se il catalogo non conosce l'ISBN; IOException se non risponde. */
    fun cerca(isbn: String): DatiLibro?
}

object Sbn : Catalogo {
    override fun cerca(isbn: String) =
        interroga("https://opac.sbn.it/opacmobilegw/search.json?isbn=$isbn", ::interpreta)

    fun interpreta(json: String): DatiLibro? {
        val schede = JSONObject(json).optJSONArray("briefRecords") ?: return null
        return (0 until schede.length()).map { schede.getJSONObject(it) }.map {
            DatiLibro(titolo(it.optString("titolo")), autore(it.optString("autorePrincipale")),
                editore(it.optString("pubblicazione")), "SBN")
        }.filter { it.titolo.isNotEmpty() }
            .maxByOrNull { listOf(it.autore, it.editore).count(String::isNotEmpty) }
    }

    // "Il *signore degli anelli : trilogia / J. R. R. Tolkien ; ..." -> "Il signore degli anelli: trilogia"
    private fun titolo(s: String) = pulisci(s.substringBefore(" / ").replace("*", "").replace(" : ", ": "))

    // "Levi, Primo <1919-1987>" -> "Levi Primo", come nel catalogo esistente
    private fun autore(s: String) = pulisci(s.replace(Regex("<[^>]*>"), "").replace(",", " ").replace(" : ", " "))

    // "Milano : Bompiani, [2014]" -> "Bompiani"
    private fun editore(s: String) =
        if (" : " in s) pulisci(s.substringAfter(" : ").replace(Regex(",[^,]*\\d{2}[^,]*$"), "")) else ""
}

object OpenLibrary : Catalogo {
    override fun cerca(isbn: String) =
        interroga("https://openlibrary.org/api/books?bibkeys=ISBN:$isbn&format=json&jscmd=data", ::interpreta)

    fun interpreta(json: String): DatiLibro? {
        val radice = JSONObject(json)
        val scheda = radice.keys().asSequence().firstOrNull()?.let(radice::optJSONObject) ?: return null
        fun nomi(campo: String) = scheda.optJSONArray(campo)
            ?.let { a -> (0 until a.length()).map { pulisci(a.getJSONObject(it).optString("name")) } } ?: emptyList()
        val sottotitolo = pulisci(scheda.optString("subtitle"))
        val titolo = pulisci(scheda.optString("title")) + if (sottotitolo.isEmpty()) "" else ": $sottotitolo"
        if (titolo.isEmpty()) return null
        return DatiLibro(titolo, nomi("authors").joinToString(", ") { cognomePrima(it) },
            nomi("publishers").firstOrNull() ?: "", "Open Library")
    }

    private fun cognomePrima(nome: String) =
        if (" " in nome) nome.substringAfterLast(" ") + " " + nome.substringBeforeLast(" ") else nome
}

private fun interroga(url: String, interpreta: (String) -> DatiLibro?): DatiLibro? {
    val r = Rete.chiama(url)
    if (r.codice == 404) return null
    if (r.codice != 200) throw IOException("Il catalogo ha risposto ${r.codice}")
    return try {
        interpreta(r.corpo)
    } catch (e: JSONException) {
        throw IOException("Risposta del catalogo non comprensibile", e)
    }
}

/** Primo risultato utile; se nessuno lo trova e almeno uno non ha risposto, IOException. */
fun cercaNeiCataloghi(isbn: String, cataloghi: List<Catalogo> = listOf(Sbn, OpenLibrary)): DatiLibro? {
    var guasto: IOException? = null
    for (c in cataloghi) {
        try {
            c.cerca(isbn)?.let { return it }
        } catch (e: IOException) {
            guasto = e
        }
    }
    guasto?.let { throw it }
    return null
}
