package arca.core

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Una biblioteca configurata sul telefono: un nome e il repository GitHub con i suoi dati. */
data class Raccolta(val id: String, val nome: String, val repo: String)

/** Legenda di una biblioteca nuova: solo ripiani, file e "non collocato". La stessa di `installa.py`. */
const val LEGENDA_INIZIALE = "sigla,descrizione,tipo\nNC,non collocato,luogo\n" +
    "1,primo ripiano dall'alto,ripiano\n2,secondo ripiano dall'alto,ripiano\n3,terzo ripiano dall'alto,ripiano\n" +
    "4,quarto ripiano dall'alto,ripiano\n5,quinto ripiano dall'alto,ripiano\n/,seconda fila,fila\n//,terza fila,fila\n"

/** "https://github.com/rossi/libri.git" o "rossi/libri" -> "rossi/libri"; null se non è un repository. */
fun normalizzaRepo(testo: String): String? =
    Regex("(?:(?:https?://)?(?:www\\.)?github\\.com/)?([A-Za-z0-9-]+/[A-Za-z0-9._-]+?)(?:\\.git)?/?", RegexOption.IGNORE_CASE)
        .matchEntire(testo.trim())?.groupValues?.get(1)?.takeIf { it.substringAfter('/').any { c -> c != '.' } }

/** Le biblioteche del telefono e quella in uso. [precedente]: quella delle versioni con una biblioteca sola. */
class Raccolte(private val file: File, precedente: () -> Raccolta?) {
    @Volatile var elenco: List<Raccolta> = emptyList()
        private set
    private var idAttiva = ""

    val attiva: Raccolta? get() = elenco.firstOrNull { it.id == idAttiva } ?: elenco.firstOrNull()

    init {
        val t = file.leggi()
        if (t != null) {
            val j = JSONObject(t)
            idAttiva = j.getString("attiva")
            elenco = j.getJSONArray("elenco").let { a -> (0 until a.length()).map(a::getJSONObject) }
                .map { Raccolta(it.getString("id"), it.getString("nome"), it.getString("repo")) }
        } else precedente()?.let { salva(listOf(it), it.id) }
    }

    /** Che cosa impedisce di aggiungerla o di chiamarla così; null se va bene. */
    fun problema(nome: String, repo: String? = null, tranne: String? = null): String? {
        val altre = elenco.filter { it.id != tranne }
        val stessa = altre.firstOrNull { it.repo.equals(repo, ignoreCase = true) }
        return when {
            nome.isBlank() -> "Serve un nome"
            stessa != null -> "Questo repository è già sul telefono: è «${stessa.nome}»"
            altre.any { it.nome.equals(nome, ignoreCase = true) } -> "Hai già una biblioteca con questo nome"
            else -> null
        }
    }

    @Synchronized fun aggiungi(r: Raccolta) = salva(elenco + r, r.id)
    @Synchronized fun scegli(id: String) = salva(elenco, id)
    @Synchronized fun rinomina(id: String, nome: String) =
        salva(elenco.map { if (it.id == id) it.copy(nome = nome) else it }, idAttiva)
    @Synchronized fun togli(id: String) = salva(elenco.filter { it.id != id }, idAttiva)

    private fun salva(nuovo: List<Raccolta>, attiva: String) {
        file.scrivi(JSONObject().put("attiva", attiva).put("elenco", JSONArray(nuovo.map {
            JSONObject().put("id", it.id).put("nome", it.nome).put("repo", it.repo)
        })).toString())
        elenco = nuovo
        idAttiva = attiva
    }
}
