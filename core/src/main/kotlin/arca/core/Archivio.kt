package arca.core

import java.io.IOException
import java.util.Base64
import org.json.JSONObject

class FileRemoto(val testo: String, val sha: String)

/** I file del repository privato dei dati, tramite l'API di GitHub. */
class Archivio(private val token: String, private val repo: String = "Newaysfactory/biblioteca-dati",
               private val api: String = "https://api.github.com") {
    private val intestazioni = mapOf("Authorization" to "Bearer $token",
        "Accept" to "application/vnd.github+json", "X-GitHub-Api-Version" to "2022-11-28")

    fun leggi(nome: String): FileRemoto {
        val r = Rete.chiama("$api/repos/$repo/contents/$nome", intestazioni = intestazioni)
        controlla(r)
        val j = JSONObject(r.corpo)
        if (j.optString("encoding") != "base64") throw IOException("$nome è troppo grande per essere letto")
        return FileRemoto(String(Base64.getMimeDecoder().decode(j.getString("content")), Charsets.UTF_8),
            j.getString("sha"))
    }

    /** Restituisce il nuovo sha, oppure null se nel frattempo il file è cambiato. */
    fun scrivi(nome: String, testo: String, sha: String, messaggio: String): String? {
        val corpo = JSONObject().put("message", messaggio).put("sha", sha)
            .put("content", Base64.getEncoder().encodeToString(testo.toByteArray()))
        val r = Rete.chiama("$api/repos/$repo/contents/$nome", "PUT", intestazioni, corpo.toString())
        if (r.codice == 409) return null
        controlla(r)
        return JSONObject(r.corpo).getJSONObject("content").getString("sha")
    }

    private fun controlla(r: Risposta) {
        when (r.codice) {
            200, 201 -> Unit
            401 -> throw ErroreAccesso("La chiave di accesso non è valida o è scaduta")
            403 -> if ("rate limit" in r.corpo) throw IOException("Troppe richieste a GitHub: riprova più tardi")
                   else throw ErroreAccesso("La chiave non ha il permesso di scrivere (Contents: Read and write)")
            404 -> throw ErroreAccesso("La chiave non vede il repository $repo")
            else -> throw IOException("GitHub ha risposto ${r.codice}")
        }
    }
}
