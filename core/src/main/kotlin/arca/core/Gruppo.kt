package arca.core

import org.json.JSONObject

enum class Stato { DA_CERCARE, CERCO, TROVATO, NON_TROVATO, SENZA_RETE, NON_RISPONDE, TROPPE_RICHIESTE, A_MANO;

    /** Nessun catalogo ha ancora potuto rispondere: si riprova da soli. */
    val inSospeso get() = this == SENZA_RETE || this == NON_RISPONDE || this == TROPPE_RICHIESTE
}

/** Libro scansionato o scritto a mano, non ancora salvato in catalogo. */
data class Bozza(
    val id: String, // l'ISBN, se c'è
    val isbn: String = "",
    val titolo: String = "",
    val autore: String = "",
    val editore: String = "",
    val categoria: String = "",
    val stato: Stato = Stato.DA_CERCARE,
    val posizione: String? = null, // null: quella del gruppo
    val scelta: String? = null, // null: decide l'app; NUOVO: libro nuovo; altrimenti l'id del libro in catalogo
    val usaDati: Boolean = false, // per un libro già in catalogo: titolo, autore ed editore diventano questi
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("isbn", isbn).put("titolo", titolo).put("autore", autore)
        .put("editore", editore).put("categoria", categoria).put("stato", stato.name)
        .put("posizione", posizione).put("scelta", scelta) // con null la chiave non viene scritta
        .put("usaDati", usaDati)

    companion object {
        const val NUOVO = ""

        /** Legge anche le bozze salvate dalle versioni fino alla 1.1.0, senza id. */
        fun da(j: JSONObject): Bozza {
            fun facoltativo(nome: String) = if (j.has(nome)) j.getString(nome) else null
            val isbn = j.getString("isbn")
            val stato = Stato.valueOf(j.getString("stato"))
            return Bozza(facoltativo("id") ?: isbn, isbn, j.getString("titolo"), j.getString("autore"),
                j.getString("editore"), j.getString("categoria"), if (stato == Stato.CERCO) Stato.DA_CERCARE else stato,
                facoltativo("posizione"), facoltativo("scelta"), j.optBoolean("usaDati"))
        }
    }
}

/** Che cosa succede salvando una bozza. */
sealed interface Esito {
    /** Pronto da salvare. */
    sealed interface Pronto : Esito
    data object Nuovo : Pronto
    /** In catalogo senza ISBN (o scelto dall'utente): riceve ISBN e posizione. */
    data class Associato(val libro: Libro) : Pronto
    /** In catalogo con lo stesso ISBN: cambia solo la posizione. */
    data class Presente(val libro: Libro) : Pronto
    /** Deve scegliere l'utente. */
    data class Dubbio(val candidati: List<Libro>) : Esito
    data object SenzaTitolo : Esito
    data object InCorso : Esito
}

/** L'esito di ogni bozza del gruppo. Due bozze non vengono mai associate da sole allo stesso libro. */
fun valuta(gruppo: List<Bozza>, indice: Indice): Map<String, Esito> {
    val presi = gruppo.mapNotNull { it.scelta?.ifEmpty { null } }.toMutableSet()
    return gruppo.associate { b -> b.id to esito(b, indice, presi).also { if (it is Esito.Associato) presi += it.libro.id } }
}

private fun esito(b: Bozza, indice: Indice, presi: Set<String>): Esito {
    if (b.scelta == Bozza.NUOVO) return if (b.titolo.isBlank()) Esito.SenzaTitolo else Esito.Nuovo
    b.scelta?.let(indice::conId)?.let { l ->
        return if (b.isbn.isNotEmpty() && l.isbn == b.isbn) Esito.Presente(l) else Esito.Associato(l)
    }
    val copie = if (b.isbn.isEmpty()) emptyList() else indice.conIsbn(b.isbn)
    if (copie.size == 1) return Esito.Presente(copie[0])
    if (copie.size > 1) return Esito.Dubbio(copie)
    if (b.stato == Stato.DA_CERCARE || b.stato == Stato.CERCO) return Esito.InCorso
    if (b.titolo.isBlank()) return Esito.SenzaTitolo
    return when (val r = indice.abbina(b.titolo, b.autore, b.editore, b.isbn.isEmpty(), presi)) {
        is Abbinamento.Sicuro -> Esito.Associato(r.libro)
        is Abbinamento.Dubbio -> Esito.Dubbio(r.candidati)
        Abbinamento.Nessuno -> Esito.Nuovo
    }
}

/** Dove finisce il libro. Senza una posizione scelta (NC) quelli già in catalogo restano dove sono. */
fun posizioneFinale(b: Bozza, esito: Esito, delGruppo: String): String {
    val scelta = b.posizione ?: delGruppo
    val libro = when (esito) {
        is Esito.Associato -> esito.libro
        is Esito.Presente -> esito.libro
        else -> return scelta
    }
    return if (scelta == SENZA_POSTO) libro.posizione else scelta
}

/** Il libro in catalogo con i dati scelti dall'utente: i suoi o quelli della bozza. Un dato mancante non cancella nulla. */
fun conDatiScelti(l: Libro, b: Bozza): Libro {
    fun scegli(suo: String, nuovo: String) = if (b.usaDati) pulisci(nuovo).ifEmpty { suo } else suo
    return l.copy(titolo = scegli(l.titolo, b.titolo), autore = scegli(l.autore, b.autore),
        editore = scegli(l.editore, b.editore), categoria = scegli(l.categoria, b.categoria))
}

/** Un dato com'è in catalogo e com'è nella bozza. */
data class Confronto(val nome: String, val catalogo: String, val nuovo: String) {
    val diverso get() = nuovo.isNotEmpty() && nuovo != catalogo
}

fun confronta(l: Libro, b: Bozza): List<Confronto> = listOf(
    Confronto("Titolo", l.titolo, pulisci(b.titolo)), Confronto("Autore", l.autore, pulisci(b.autore)),
    Confronto("Editore", l.editore, pulisci(b.editore)), Confronto("Categoria", l.categoria, pulisci(b.categoria)))

/** Le parole di [testo]; true per quelle che in [altro] non ci sono. Se cambia solo l'ordine, true per tutte. */
fun paroleDiverse(testo: String, altro: String): List<Pair<String, Boolean>> {
    fun parole(s: String) = s.split(' ').filter { it.isNotEmpty() }
    val mie = parole(testo)
    if (testo != altro && mie.sorted() == parole(altro).sorted()) return mie.map { it to true }
    val restanti = parole(altro).toMutableList()
    return mie.map { it to !restanti.remove(it) }
}

/** Le bozze di libri già in catalogo per cui salvare non cambierebbe nulla. */
fun aPosto(gruppo: List<Bozza>, esiti: Map<String, Esito>, delGruppo: String): Set<String> =
    gruppo.filter { esiti[it.id] is Esito.Pronto && operazioni(listOf(it), esiti, delGruppo, "").isEmpty() }
        .map { it.id }.toSet()

/** Le modifiche al catalogo per salvare le bozze pronte. */
fun operazioni(gruppo: List<Bozza>, esiti: Map<String, Esito>, delGruppo: String, oggi: String): List<Operazione> =
    gruppo.mapNotNull { b ->
        val esito = esiti[b.id] ?: return@mapNotNull null
        val posizione = posizioneFinale(b, esito, delGruppo)
        fun modifica(l: Libro, isbn: String): Operazione? {
            val dopo = conDatiScelti(l, b)
            val campi = buildMap {
                if (dopo.titolo != l.titolo) put("titolo", dopo.titolo)
                if (dopo.autore != l.autore) put("autore", dopo.autore)
                if (dopo.editore != l.editore) put("editore", dopo.editore)
                if (dopo.categoria != l.categoria) put("categoria", dopo.categoria)
                if (isbn.isNotEmpty() && isbn != l.isbn) put("isbn", isbn)
                if (posizione != l.posizione) put("posizione", posizione)
            }
            return if (campi.isEmpty()) null else Operazione.Modifica(l.id, campi + ("modificato_il" to oggi))
        }
        when (esito) {
            is Esito.Nuovo -> Operazione.Aggiungi(Libro(Libro.nuovoId(), b.isbn, pulisci(b.titolo), pulisci(b.autore),
                pulisci(b.editore), posizione, pulisci(b.categoria), oggi, oggi))
            is Esito.Associato -> modifica(esito.libro, b.isbn)
            is Esito.Presente -> modifica(esito.libro, "")
            else -> null
        }
    }
