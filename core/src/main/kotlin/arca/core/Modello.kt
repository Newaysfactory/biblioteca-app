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

    /** Copia con i campi indicati per nome di colonna. */
    fun con(campi: Map<String, String>) = da(CAMPI.zip(valori()) { nome, valore -> campi[nome] ?: valore })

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
    fun valori() = listOf(sigla, descrizione, tipo)

    companion object {
        val CAMPI = listOf("sigla", "descrizione", "tipo")
        fun da(v: List<String>) = Posizione(v[0], v[1], v[2])
    }
}

/** Nei luoghi come le scatole o NC non ci sono ripiani. */
fun haRipiani(luogo: String) = luogo.isNotEmpty() && luogo != SENZA_POSTO && !luogo.last().isDigit()

/** Le parti di un codice: "M/3" è luogo M, fila /, ripiano 3. */
data class Posto(val luogo: String, val fila: String, val ripiano: String)

/** null se il luogo non è nella legenda. */
fun scomponi(codice: String, posizioni: List<Posizione>): Posto? {
    val luogo = posizioni.filter { it.tipo == "luogo" && codice.startsWith(it.sigla) }.maxByOrNull { it.sigla.length }?.sigla
        ?: return null
    val resto = codice.removePrefix(luogo)
    val fila = resto.takeWhile { it == '/' }
    return Posto(luogo, fila, resto.removePrefix(fila))
}

enum class Ordine(val nome: String) {
    RECENTI("Ultimi inseriti"), AUTORE("Autore"), TITOLO("Titolo"), EDITORE("Casa editrice"), POSIZIONE("Posizione")
}

/** Tutti i codici di posizione possibili con questa legenda, in minuscolo. */
private fun codici(posizioni: List<Posizione>): Set<String> {
    fun sigle(tipo: String) = posizioni.filter { it.tipo == tipo }.map { it.sigla }
    return sigle("luogo").flatMap { l ->
        if (!haRipiani(l)) listOf(l)
        else (listOf("") + sigle("fila")).flatMap { f -> (listOf("") + sigle("ripiano")).map { r -> l + f + r } }
    }.map { it.lowercase() }.toSet()
}

/** false se il codice usa una sigla tolta o rinominata nella legenda. */
fun esiste(codice: String, posizioni: List<Posizione>) = codice.lowercase() in codici(posizioni)

/** Perché [sigla] non può diventare un nuovo luogo, oppure null se va bene. */
fun problemaSigla(sigla: String, posizioni: List<Posizione>): String? {
    if (!Regex("\\p{L}[\\p{L}\\p{N}]*").matches(sigla)) return "Solo lettere e numeri, e comincia con una lettera"
    val nuovi = codici(posizioni.filter { it.tipo != "luogo" } + Posizione(sigla, "", "luogo"))
    return if (nuovi.any { it in codici(posizioni) }) "Si confonde con una posizione che esiste già" else null
}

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

/** Senza articoli, salvo che non resti nulla ("Uno" è un titolo). */
private fun parole(s: String): Set<String> {
    val tutte = semplifica(s).split(" ").filter { it.isNotEmpty() }
    return tutte.filter { it !in articoli }.ifEmpty { tutte }.toSet()
}

private val numeroVolume = Regex("^\\d{1,2}: ") // SBN: "1: L'amica geniale"
private fun principale(s: String) =
    parole(s.replace(numeroVolume, "").split(":", " - ", ". ").first()).ifEmpty { parole(s) }

private val genericheEditore = setOf("editore", "editori", "editrice", "editoriale", "edizioni", "edizione", "casa",
    "gruppo", "libri", "libreria", "biblioteca", "tascabili", "del", "della", "dei", "delle", "c", "co", "ed", "s", "p",
    "spa", "srl", "r", "milano", "roma", "torino", "palermo", "firenze", "bologna", "napoli", "venezia", "nuova")

/** Parole che distinguono un editore: "Arnoldo Mondadori Editore (Oscar)" -> arnoldo, mondadori. */
private fun paroleEditore(s: String): Set<String> {
    val tutte = parole(s.replace(Regex("\\([^)]*\\)?"), " ")).ifEmpty { parole(s) }
    return (tutte - genericheEditore).ifEmpty { tutte }
}

sealed interface Abbinamento {
    data object Nessuno : Abbinamento
    data class Sicuro(val libro: Libro) : Abbinamento
    data class Dubbio(val candidati: List<Libro>) : Abbinamento
}

/**
 * Catalogo in ordine di titolo, con i testi già semplificati: è il lavoro lento e si fa una volta sola
 * per catalogo, così ricerche e confronti sono immediati.
 */
class Indice(val origine: List<Libro>) {
    private class Voce(val libro: Libro) {
        val ordine = semplifica(libro.titolo)
        val ordineAutore = semplifica(libro.autore)
        val ordineEditore = semplifica(libro.editore)
        val testo = semplifica(libro.run { "$titolo $autore $editore $categoria $isbn" })
        val titolo = principale(libro.titolo)
        val titoloIntero = parole(libro.titolo)
        val autore = parole(libro.autore)
        val editore = paroleEditore(libro.editore)
    }

    private val voci = origine.map(::Voce).sortedBy { it.ordine }
    val libri = voci.map { it.libro }
    private val perId = origine.associateBy { it.id }
    private val perIsbn = origine.filter { it.isbn.isNotEmpty() }.groupBy { it.isbn }

    fun conId(id: String) = perId[id]
    fun conIsbn(isbn: String) = perIsbn[isbn] ?: emptyList()

    private val vociPerId = voci.associateBy { it.libro.id }

    /** Tutto il catalogo nell'ordine scelto; a parità, per titolo. Chi non ha il dato va in fondo. */
    fun ordinati(ordine: Ordine, posizioni: List<Posizione>): List<Libro> = when (ordine) {
        Ordine.TITOLO -> voci
        Ordine.AUTORE -> voci.sortedWith(compareBy({ it.ordineAutore.isEmpty() }, { it.ordineAutore }))
        Ordine.EDITORE -> voci.sortedWith(compareBy({ it.ordineEditore.isEmpty() }, { it.ordineEditore }))
        Ordine.POSIZIONE -> {
            val posti = origine.map { it.posizione }.distinct().associateWith { scomponi(it, posizioni) }
            fun posto(v: Voce) = posti[v.libro.posizione]
            voci.sortedWith(compareBy({ posto(it) == null || posto(it)?.luogo == SENZA_POSTO },
                { posto(it)?.luogo?.lowercase() }, { posto(it)?.ripiano }, { posto(it)?.fila }))
        }
        Ordine.RECENTI -> {
            // I libri del catalogo iniziale non hanno data: vengono dopo, per titolo.
            val riga = origine.withIndex().associate { (i, l) -> l.id to i }
            val (conData, senza) = voci.partition { it.libro.aggiuntoIl.isNotEmpty() }
            conData.sortedWith(compareByDescending<Voce> { it.libro.aggiuntoIl }.thenByDescending { riga[it.libro.id] }) + senza
        }
    }.map { it.libro }

    fun cerca(testo: String, fra: List<Libro> = libri): List<Libro> {
        val cercate = semplifica(testo).split(" ").filter { it.isNotEmpty() }
        val sigla = testo.trim()
        if (sigla.isEmpty()) return fra
        return fra.mapNotNull { vociPerId[it.id] }.filter { v ->
            v.libro.posizione.equals(sigla, ignoreCase = true) ||
                cercate.isNotEmpty() && cercate.all { it in v.testo }
        }.map { it.libro }
    }

    /**
     * Cerca fra i libri senza ISBN quello con questi dati. È sicuro solo se titolo e autore coincidono e
     * l'editore è lo stesso (o manca) per un solo libro; altrimenti decide l'utente fra i più simili.
     * Un libro inserito a mano, [senzaIsbn], si confronta con tutto il catalogo e chiede sempre.
     */
    fun abbina(titolo: String, autore: String, editore: String, senzaIsbn: Boolean = false,
               esclusi: Set<String> = emptySet()): Abbinamento {
        val t = principale(titolo)
        val intero = parole(titolo)
        val a = parole(autore).filter { it.length > 2 }.toSet()
        val e = paroleEditore(editore)
        if (t.isEmpty()) return Abbinamento.Nessuno
        val simili = voci.filter { senzaIsbn || it.libro.isbn.isEmpty() }.mapNotNull { v ->
            val comuni = t.count { it in v.titolo }
            if (comuni == 0 || v.libro.id in esclusi) return@mapNotNull null
            val somiglianza = comuni.toDouble() / (t.size + v.titolo.size - comuni)
            val stessoAutore = a.any { it in v.autore }
            val autoreIgnoto = a.isEmpty() || v.autore.isEmpty()
            val punti = when {
                stessoAutore && somiglianza >= 0.5 -> somiglianza + 1
                autoreIgnoto && somiglianza >= 0.8 -> somiglianza
                else -> return@mapNotNull null
            }
            v to punti
        }
        if (simili.isEmpty()) return Abbinamento.Nessuno
        val uguali = simili.map { it.first }.filter { v ->
            a.any { it in v.autore } && (intero == v.titoloIntero || t == v.titolo && soloSottotitolo(intero - t, v.titoloIntero - v.titolo))
        }
        val stessoEditore = uguali.filter { v -> e.any { it in v.editore } }
        val sicuro = stessoEditore.singleOrNull()
            ?: uguali.singleOrNull()?.takeIf { e.isEmpty() || it.editore.isEmpty() }
        if (sicuro != null && !senzaIsbn) return Abbinamento.Sicuro(sicuro.libro)
        // Prima quelli con lo stesso editore, a parità di somiglianza.
        return Abbinamento.Dubbio(simili.sortedByDescending { (v, punti) -> punti + if (v in stessoEditore) 0.1 else 0.0 }
            .take(5).map { it.first.libro })
    }

    /** Un solo titolo ha il sottotitolo, e non è il numero di un volume. */
    private fun soloSottotitolo(a: Set<String>, b: Set<String>) =
        (a.isEmpty() || b.isEmpty()) && (a + b).none { p -> p.any(Char::isDigit) || p.startsWith("vol") || p in numeri }

    private companion object {
        val numeri = setOf("ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x", "primo", "prima", "secondo", "seconda",
            "terzo", "terza", "quarto", "quarta", "tomo", "parte", "libro")
    }
}
