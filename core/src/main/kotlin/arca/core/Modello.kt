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

/** Minuscole, senza accenti né punteggiatura: per ricerche e confronti. Senza Regex, lente su Android. */
fun semplifica(s: String): String = buildString(s.length) {
    var spazio = false
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).codePoints().forEach { c ->
        when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> {}
            Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
            Character.MODIFIER_LETTER, Character.OTHER_LETTER,
            Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> {
                if (spazio && isNotEmpty()) append(' ')
                spazio = false
                appendCodePoint(c)
            }
            else -> spazio = true
        }
    }
}

private val articoli = setOf("il", "lo", "la", "i", "gli", "le", "l", "un", "uno", "una", "the", "a", "di", "e")

private fun parole(s: String) = semplifica(s).split(" ").filter { it.isNotEmpty() && it !in articoli }.toSet()
private fun principale(s: String) = parole(s.split(":", " - ", ". ").first()).ifEmpty { parole(s) }

/**
 * Catalogo in ordine di titolo, con i testi già semplificati: è il lavoro lento e si fa una volta sola
 * per catalogo, così ricerche e confronti sono immediati.
 */
class Indice(libri: List<Libro>) {
    private class Voce(val libro: Libro) {
        val ordine = semplifica(libro.titolo)
        val testo = semplifica(libro.run { "$titolo $autore $editore $categoria $isbn" })
        val titolo = if (libro.isbn.isEmpty()) principale(libro.titolo) else emptySet()
        val autore = if (libro.isbn.isEmpty()) parole(libro.autore) else emptySet()
    }

    private val voci = libri.map(::Voce).sortedBy { it.ordine }
    val libri = voci.map { it.libro }

    fun cerca(testo: String): List<Libro> {
        val cercate = semplifica(testo).split(" ").filter { it.isNotEmpty() }
        val sigla = testo.trim()
        if (sigla.isEmpty()) return libri
        return voci.filter { v ->
            v.libro.posizione.equals(sigla, ignoreCase = true) ||
                cercate.isNotEmpty() && cercate.all { it in v.testo }
        }.map { it.libro }
    }

    /** Libri senza ISBN che potrebbero essere quello appena scansionato, dal più simile. */
    fun simili(titolo: String, autore: String): List<Libro> {
        val t = principale(titolo)
        val a = parole(autore).filter { it.length > 2 }.toSet()
        if (t.isEmpty()) return emptyList()
        return voci.mapNotNull { v ->
            val comuni = t.count { it in v.titolo }
            if (comuni == 0) return@mapNotNull null
            val somiglianza = comuni.toDouble() / (t.size + v.titolo.size - comuni)
            val stessoAutore = a.any { it in v.autore }
            val autoreIgnoto = a.isEmpty() || v.libro.autore.isEmpty()
            val punti = when {
                stessoAutore && somiglianza >= 0.5 -> somiglianza + 1
                autoreIgnoto && somiglianza >= 0.8 -> somiglianza
                else -> return@mapNotNull null
            }
            v.libro to punti
        }.sortedByDescending { it.second }.take(3).map { it.first }
    }
}
