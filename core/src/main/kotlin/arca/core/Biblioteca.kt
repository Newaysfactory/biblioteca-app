package arca.core

import java.io.File
import java.io.IOException
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** Modifica fatta sul telefono, in coda finché non arriva su GitHub. Applicare due volte la coda non cambia nulla. */
sealed interface Operazione {
    data class Aggiungi(val libro: Libro) : Operazione
    /** [campi] usa i nomi delle colonne del CSV. */
    data class Modifica(val id: String, val campi: Map<String, String>) : Operazione
    data class Elimina(val id: String) : Operazione
    data class NuovaPosizione(val posizione: Posizione) : Operazione

    fun applica(libri: List<Libro>): List<Libro> = when (this) {
        is Aggiungi -> if (libri.any { it.id == libro.id }) libri else libri + libro
        is Modifica -> libri.map { if (it.id == id) it.con(campi) else it }
        is Elimina -> libri.filter { it.id != id }
        is NuovaPosizione -> libri
    }

    fun applicaPosizioni(posizioni: List<Posizione>): List<Posizione> =
        if (this !is NuovaPosizione || posizioni.any { it.sigla == posizione.sigla }) posizioni
        else posizioni + posizione

    fun json(): JSONObject = when (this) {
        is Aggiungi -> JSONObject().put("tipo", "aggiungi").put("libro", JSONArray(libro.valori()))
        is Modifica -> JSONObject().put("tipo", "modifica").put("id", id).put("campi", JSONObject(campi))
        is Elimina -> JSONObject().put("tipo", "elimina").put("id", id)
        is NuovaPosizione -> JSONObject().put("tipo", "posizione").put("posizione", JSONArray(posizione.valori()))
    }

    companion object {
        fun da(j: JSONObject): Operazione = when (val tipo = j.getString("tipo")) {
            "aggiungi" -> Aggiungi(Libro.da(testi(j.getJSONArray("libro"))))
            "modifica" -> Modifica(j.getString("id"), j.getJSONObject("campi").let { c ->
                c.keys().asSequence().associateWith(c::getString)
            })
            "elimina" -> Elimina(j.getString("id"))
            "posizione" -> NuovaPosizione(Posizione.da(testi(j.getJSONArray("posizione"))))
            // Scritta dalle versioni fino alla 1.1.0: può essere ancora in coda dopo l'aggiornamento.
            "completa" -> Modifica(j.getString("id"), buildMap {
                put("isbn", j.getString("isbn"))
                j.getString("posizione").ifEmpty { null }?.let { put("posizione", it) }
                put("modificato_il", j.getString("data"))
            })
            else -> error("Operazione sconosciuta: $tipo")
        }

        private fun testi(a: JSONArray) = (0 until a.length()).map(a::getString)

        /** Le operazioni che riportano [libri] com'era prima di [ops]. */
        fun contrarie(ops: List<Operazione>, libri: List<Libro>): List<Operazione> {
            var attuali = libri
            return ops.mapNotNull { op ->
                val contraria = when (op) {
                    is Aggiungi -> Elimina(op.libro.id)
                    is Modifica -> attuali.firstOrNull { it.id == op.id }?.let { l ->
                        val prima = Libro.CAMPI.zip(l.valori()).toMap()
                        Modifica(op.id, op.campi.keys.associateWith(prima::getValue))
                    }
                    is Elimina -> attuali.firstOrNull { it.id == op.id }?.let(::Aggiungi)
                    is NuovaPosizione -> null // una posizione in più non dà fastidio
                }
                attuali = op.applica(attuali)
                contraria
            }.reversed()
        }
    }
}

/** Le modifiche per portare un libro da [prima] a [dopo]; null se non cambia nulla. */
fun modifica(prima: Libro, dopo: Libro, oggi: String): Operazione? {
    val campi = Libro.CAMPI.zip(prima.valori().zip(dopo.valori())).filter { (_, v) -> v.first != v.second }
        .associate { (nome, v) -> nome to v.second }
    return if (campi.isEmpty()) null else Operazione.Modifica(prima.id, campi + ("modificato_il" to oggi))
}

/** Copia locale del catalogo più la coda delle modifiche non ancora inviate. */
class Biblioteca(private val cartella: File, private val archivio: () -> Archivio?) {
    private val turno = Any()
    private var remoti: List<Libro>
    private var posizioniRemote: List<Posizione>
    private var coda: List<Operazione>

    init {
        cartella.mkdirs()
        remoti = file(LIBRI).leggi()?.let(Csv::libri) ?: emptyList()
        posizioniRemote = file(POSIZIONI).leggi()?.let(Csv::posizioni) ?: emptyList()
        coda = file(CODA).leggi()?.let { t ->
            JSONArray(t).let { a -> (0 until a.length()).map { Operazione.da(a.getJSONObject(it)) } }
        } ?: emptyList()
    }

    val libri: List<Libro> @Synchronized get() = coda.fold(remoti) { l, op -> op.applica(l) }
    val posizioni: List<Posizione> @Synchronized get() = coda.fold(posizioniRemote) { p, op -> op.applicaPosizioni(p) }
    val inAttesa: Int @Synchronized get() = coda.size

    /** Quando scade la chiave di accesso; null finché GitHub non lo dice. */
    @Volatile var scadenzaChiave: LocalDate? = null
        private set

    @Synchronized
    fun registra(ops: List<Operazione>) = salvaCoda(coda + ops)

    /** Scarica i dati e invia la coda. IOException se manca la rete, ErroreAccesso se la chiave non va. */
    fun sincronizza(): Unit = synchronized(turno) {
        val a = archivio() ?: throw ErroreAccesso("Manca la chiave di accesso")
        val daInviare = synchronized(this) { coda }
        // Prima le posizioni: nessun libro deve usarne una che nella legenda non c'è.
        val nuovePosizioni = invia(a, POSIZIONI, Csv::posizioni, Csv::posizioni, daInviare) { op, p -> op.applicaPosizioni(p) }
        val nuoviLibri = invia(a, LIBRI, Csv::libri, Csv::libri, daInviare) { op, l -> op.applica(l) }
        scadenzaChiave = a.scadenza
        synchronized(this) {
            file(LIBRI).scrivi(Csv.libri(nuoviLibri))
            file(POSIZIONI).scrivi(Csv.posizioni(nuovePosizioni))
            remoti = nuoviLibri
            posizioniRemote = nuovePosizioni
            salvaCoda(coda.drop(daInviare.size)) // restano quelle aggiunte durante l'invio
        }
    }

    /** Applica le operazioni alla versione su GitHub e la scrive solo se cambia qualcosa. */
    private fun <T> invia(a: Archivio, nome: String, leggi: (String) -> List<T>, scrivi: (List<T>) -> String,
                          ops: List<Operazione>, applica: (Operazione, List<T>) -> List<T>): List<T> {
        repeat(4) {
            val remoto = a.leggi(nome)
            val attuali = leggi(remoto.testo)
            val nuovi = ops.fold(attuali) { v, op -> applica(op, v) }
            if (nuovi == attuali || a.scrivi(nome, scrivi(nuovi), remoto.sha, messaggio(ops)) != null) return nuovi
        }
        throw IOException("Il catalogo continua a cambiare: riprova tra poco")
    }

    private fun messaggio(ops: List<Operazione>) = "App: " + listOf(
        ops.count { it is Operazione.Aggiungi } to "aggiunti",
        ops.count { it is Operazione.Modifica } to "modificati",
        ops.count { it is Operazione.Elimina } to "eliminati",
        ops.count { it is Operazione.NuovaPosizione } to "posizioni nuove",
    ).filter { it.first > 0 }.joinToString(", ") { "${it.first} ${it.second}" }

    private fun salvaCoda(nuova: List<Operazione>) {
        file(CODA).scrivi(JSONArray(nuova.map { it.json() }).toString())
        coda = nuova
    }

    private fun file(nome: String) = File(cartella, nome)

    private companion object {
        const val LIBRI = "libri.csv"
        const val POSIZIONI = "posizioni.csv"
        const val CODA = "coda.json"
    }
}

fun File.leggi(): String? = if (exists()) readText() else null

/** Scrittura completa o nulla: se il telefono si spegne resta la versione precedente. */
fun File.scrivi(testo: String) {
    val provvisorio = File(parentFile, "$name.tmp")
    provvisorio.outputStream().use { it.write(testo.toByteArray()); it.fd.sync() }
    if (!provvisorio.renameTo(this)) {
        delete()
        if (!provvisorio.renameTo(this)) throw IOException("Impossibile salvare $name")
    }
}
