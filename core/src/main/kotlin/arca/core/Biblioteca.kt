package arca.core

import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** Modifica fatta sul telefono, in coda finché non arriva su GitHub. Applicarla due volte non cambia nulla. */
sealed interface Operazione {
    data class Aggiungi(val libro: Libro) : Operazione
    data class Completa(val id: String, val isbn: String, val posizione: String?, val data: String) : Operazione

    fun applica(libri: List<Libro>): List<Libro> = when (this) {
        is Aggiungi -> if (libri.any { it.id == libro.id }) libri else libri + libro
        is Completa -> libri.map {
            if (it.id != id) it
            else it.copy(isbn = isbn, posizione = posizione ?: it.posizione, modificatoIl = data)
        }
    }

    fun json(): JSONObject = when (this) {
        is Aggiungi -> JSONObject().put("tipo", "aggiungi").put("libro", JSONArray(libro.valori()))
        is Completa -> JSONObject().put("tipo", "completa").put("id", id).put("isbn", isbn)
            .put("posizione", posizione ?: "").put("data", data)
    }

    companion object {
        fun da(j: JSONObject): Operazione = when (val tipo = j.getString("tipo")) {
            "aggiungi" -> j.getJSONArray("libro").let { a -> Aggiungi(Libro.da((0 until a.length()).map(a::getString))) }
            "completa" -> Completa(j.getString("id"), j.getString("isbn"),
                j.getString("posizione").ifEmpty { null }, j.getString("data"))
            else -> error("Operazione sconosciuta: $tipo")
        }
    }
}

/** Copia locale del catalogo più la coda delle modifiche non ancora inviate. */
class Biblioteca(private val cartella: File, private val archivio: () -> Archivio?) {
    private val turno = Any()
    private var remoti: List<Libro>
    private var coda: List<Operazione>
    var posizioni: List<Posizione>
        private set

    init {
        cartella.mkdirs()
        remoti = file(LIBRI).leggi()?.let(Csv::libri) ?: emptyList()
        posizioni = file(POSIZIONI).leggi()?.let(Csv::posizioni) ?: emptyList()
        coda = file(CODA).leggi()?.let { t ->
            JSONArray(t).let { a -> (0 until a.length()).map { Operazione.da(a.getJSONObject(it)) } }
        } ?: emptyList()
    }

    val libri: List<Libro> @Synchronized get() = coda.fold(remoti) { l, op -> op.applica(l) }
    val inAttesa: Int @Synchronized get() = coda.size

    @Synchronized
    fun registra(op: Operazione) = salvaCoda(coda + op)

    /** Scarica i dati e invia la coda. IOException se manca la rete, ErroreAccesso se la chiave non va. */
    fun sincronizza(): Unit = synchronized(turno) {
        val a = archivio() ?: throw ErroreAccesso("Manca la chiave di accesso")
        val pos = a.leggi(POSIZIONI).testo
        val nuovePosizioni = Csv.posizioni(pos)
        repeat(4) {
            val remoto = a.leggi(LIBRI)
            val attuali = Csv.libri(remoto.testo)
            val daInviare = synchronized(this) { coda }
            val nuovi = daInviare.fold(attuali) { l, op -> op.applica(l) }
            val testo = Csv.libri(nuovi)
            if (nuovi == attuali || a.scrivi(LIBRI, testo, remoto.sha, messaggio(daInviare)) != null) {
                synchronized(this) {
                    file(LIBRI).scrivi(testo)
                    file(POSIZIONI).scrivi(pos)
                    remoti = nuovi
                    posizioni = nuovePosizioni
                    salvaCoda(coda.drop(daInviare.size)) // restano quelle aggiunte durante l'invio
                }
                return
            }
        }
        throw IOException("Il catalogo continua a cambiare: riprova tra poco")
    }

    private fun messaggio(ops: List<Operazione>): String {
        val aggiunti = ops.count { it is Operazione.Aggiungi }
        return "App: " + listOf(aggiunti to "aggiunti", ops.size - aggiunti to "completati")
            .filter { it.first > 0 }.joinToString(", ") { "${it.first} ${it.second}" }
    }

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
