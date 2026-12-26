package arca.core

import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Base64
import org.json.JSONException
import org.json.JSONObject

class FileRemoto(val testo: String, val sha: String)

/** [pronto]: il repository contiene già un catalogo. */
class Contenuto(val pronto: Boolean, val pubblico: Boolean)

/** I file di un repository di dati, tramite l'API di GitHub. */
class Archivio(private val token: String, private val repo: String,
               private val api: String = "https://api.github.com") {
    private val intestazioni = mapOf("Authorization" to "Bearer $token",
        "Accept" to "application/vnd.github+json", "X-GitHub-Api-Version" to "2022-11-28")

    /** Quando scade la chiave, se GitHub l'ha detto. */
    @Volatile var scadenza: LocalDate? = null
        private set

    /** Controlla che la chiave possa leggere e scrivere, senza cambiare nulla. */
    fun prova(): Contenuto {
        if (token.any { it !in '!'..'~' }) throw ErroreAccesso("La chiave contiene spazi o caratteri non validi: copiala di nuovo")
        // Una scrittura che GitHub deve rifiutare, perché parte da una versione che non esiste:
        // senza il permesso risponde 403, con il permesso 409.
        val pubblico = comprensibile {
            val r = Rete.chiama("$api/repos/$repo", intestazioni = intestazioni)
            controlla(r)
            !JSONObject(r.corpo).getBoolean("private")
        }
        val attuale = leggiSeEsiste("posizioni.csv")
        if (attuale == null || leggiSeEsiste("libri.csv") == null) return Contenuto(false, pubblico)
        scrivi("posizioni.csv", attuale.testo, "0".repeat(40), "Prova della chiave")
        return Contenuto(true, pubblico)
    }

    /** Mette i file di un catalogo vuoto. Quelli che ci sono già restano come sono. */
    fun crea() {
        for ((nome, testo) in listOf("posizioni.csv" to LEGENDA_INIZIALE, "libri.csv" to Csv.libri(emptyList<Libro>())))
            if (leggiSeEsiste(nome) == null) scrivi(nome, testo, null, "Catalogo nuovo")
    }

    fun leggi(nome: String): FileRemoto = leggiSeEsiste(nome) ?: throw ErroreAccesso("La chiave non vede i dati in $repo")

    private fun leggiSeEsiste(nome: String): FileRemoto? = comprensibile {
        val r = Rete.chiama("$api/repos/$repo/contents/$nome", intestazioni = intestazioni)
        if (r.codice == 404) return@comprensibile null
        controlla(r)
        scadenza = r.intestazione("github-authentication-token-expiration")?.let {
            try { LocalDate.parse(it.take(10)) } catch (_: DateTimeParseException) { null }
        }
        val j = JSONObject(r.corpo)
        if (j.optString("encoding") != "base64") throw IOException("$nome è troppo grande per essere letto")
        FileRemoto(String(Base64.getMimeDecoder().decode(j.getString("content")), Charsets.UTF_8),
            j.getString("sha"))
    }

    /** Restituisce il nuovo sha, oppure null se nel frattempo il file è cambiato. */
    fun scrivi(nome: String, testo: String, sha: String?, messaggio: String): String? = comprensibile {
        val corpo = JSONObject().put("message", messaggio).put("sha", sha) // con null la chiave non viene scritta
            .put("content", Base64.getEncoder().encodeToString(testo.toByteArray()))
        val r = Rete.chiama("$api/repos/$repo/contents/$nome", "PUT", intestazioni, corpo.toString())
        if (r.codice == 409) return@comprensibile null
        controlla(r)
        JSONObject(r.corpo).getJSONObject("content").getString("sha")
    }

    /** Durante un guasto può arrivare una pagina qualunque al posto dei dati: vale come nessuna risposta. */
    private inline fun <T> comprensibile(chiamata: () -> T): T = try {
        chiamata()
    } catch (e: JSONException) {
        throw IOException("Risposta di GitHub non comprensibile", e)
    } catch (e: IllegalArgumentException) { // base64 rovinato
        throw IOException("Risposta di GitHub non comprensibile", e)
    }

    private fun controlla(r: Risposta) {
        when (r.codice) {
            200, 201 -> Unit
            401 -> throw ErroreAccesso("La chiave di accesso non è valida o è scaduta")
            403 -> if (r.corpo.contains("rate limit", ignoreCase = true)) throw IOException("Troppe richieste a GitHub: riprova più tardi")
                   else throw ErroreAccesso("La chiave non ha il permesso di scrivere (Contents: Read and write)")
            404 -> throw ErroreAccesso("La chiave non vede il repository $repo")
            else -> throw IOException("GitHub ha risposto ${r.codice}")
        }
    }
}
