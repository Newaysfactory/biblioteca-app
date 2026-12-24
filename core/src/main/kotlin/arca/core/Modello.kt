package arca.core

import java.security.SecureRandom
import java.text.Normalizer

const val SENZA_POSTO = "NC"

data class Libro(
    val id: String,
    val isbn: String = "",
    val titolo: String = "",
    val autore: String = "",
    val editore: String = "",
    val posizione: String = SENZA_POSTO,
    val categoria: String = "",
    val aggiuntoIl: String = "",
    val modificatoIl: String = "",
) {
    fun valori() = listOf(id, isbn, titolo, autore, editore, posizione, categoria, aggiuntoIl, modificatoIl)

    companion object {
        val CAMPI = listOf("id", "isbn", "titolo", "autore", "editore", "posizione", "categoria",
            "aggiunto_il", "modificato_il")

        fun da(v: List<String>) = Libro(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8])

        fun nuovoId(): String {
            val alfabeto = "abcdefghjkmnpqrstuvwxyz23456789"
            val caso = SecureRandom()
            return "L" + (1..10).map { alfabeto[caso.nextInt(alfabeto.length)] }.joinToString("")
        }
    }
}

data class Posizione(val sigla: String, val descrizione: String, val tipo: String) {
    companion object {
        val CAMPI = listOf("sigla", "descrizione", "tipo")
        fun da(v: List<String>) = Posizione(v[0], v[1], v[2])
    }
}

/** Nei luoghi come le scatole o NC non ci sono ripiani. */
fun haRipiani(luogo: String) = luogo.isNotEmpty() && luogo != SENZA_POSTO && !luogo.last().isDigit()

fun pulisci(s: String) = s.split(Regex("[\\s\\u00A0\\u2000-\\u200A\\u202F\\u3000]+")).filter { it.isNotEmpty() }.joinToString(" ")

/** Minuscole, senza accenti né punteggiatura: per ricerche e confronti. */
fun semplifica(s: String): String =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

fun cerca(libri: List<Libro>, testo: String): List<Libro> {
    val parole = semplifica(testo).split(" ").filter { it.isNotEmpty() }
    val sigla = testo.trim()
    if (parole.isEmpty() && sigla.isEmpty()) return libri
    return libri.filter { l ->
        l.posizione.equals(sigla, ignoreCase = true) || parole.isNotEmpty() &&
            semplifica("${l.titolo} ${l.autore} ${l.editore} ${l.categoria} ${l.isbn}").let { t -> parole.all { it in t } }
    }
}

private val articoli = setOf("il", "lo", "la", "i", "gli", "le", "l", "un", "uno", "una", "the", "a", "di", "e")

/** Libri senza ISBN che potrebbero essere quello appena scansionato, dal più simile. */
fun simili(libri: List<Libro>, titolo: String, autore: String): List<Libro> {
    fun parole(s: String) = semplifica(s).split(" ").filter { it.isNotEmpty() && it !in articoli }.toSet()
    fun principale(s: String) = parole(s.split(":", " - ", ". ").first()).ifEmpty { parole(s) }
    val t = principale(titolo)
    val a = parole(autore).filter { it.length > 2 }.toSet()
    if (t.isEmpty()) return emptyList()
    return libri.filter { it.isbn.isEmpty() }.mapNotNull { l ->
        val t2 = principale(l.titolo)
        if (t2.isEmpty()) return@mapNotNull null
        val somiglianza = t.intersect(t2).size.toDouble() / t.union(t2).size
        val stessoAutore = a.intersect(parole(l.autore)).isNotEmpty()
        val autoreIgnoto = a.isEmpty() || l.autore.isEmpty()
        val punti = when {
            stessoAutore && somiglianza >= 0.5 -> somiglianza + 1
            autoreIgnoto && somiglianza >= 0.8 -> somiglianza
            else -> return@mapNotNull null
        }
        l to punti
    }.sortedByDescending { it.second }.take(3).map { it.first }
}
