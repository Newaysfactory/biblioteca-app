package arca.core

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

class Risposta(val codice: Int, val corpo: String, private val intestazioni: Map<String, String> = emptyMap()) {
    fun intestazione(nome: String) = intestazioni[nome.lowercase()]
}

/** Il servizio chiede di aspettare: per [secondi] non va richiamato. */
class TroppeRichieste(val secondi: Long) : IOException("Troppe richieste: riprova più tardi")

/** La chiave di accesso manca, è scaduta o non vede il repository. */
class ErroreAccesso(messaggio: String) : Exception(messaggio)

object Rete {
    private fun apri(url: String, metodo: String, intestazioni: Map<String, String>) =
        (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = metodo
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "biblioteca-app")
            intestazioni.forEach { (k, v) -> setRequestProperty(k, v) }
        }

    fun chiama(url: String, metodo: String = "GET", intestazioni: Map<String, String> = emptyMap(),
               corpo: String? = null): Risposta {
        val c = apri(url, metodo, intestazioni)
        try {
            if (corpo != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(corpo.toByteArray()) }
            }
            val codice = c.responseCode
            val flusso = if (codice < 400) c.inputStream else c.errorStream
            return Risposta(codice, flusso?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "",
                c.headerFields.filterKeys { it != null }.map { (k, v) -> k.lowercase() to v.last() }.toMap())
        } finally {
            c.disconnect()
        }
    }

    fun scarica(url: String, dove: File, avanzamento: (Int) -> Unit) {
        val c = apri(url, "GET", emptyMap())
        try {
            if (c.responseCode != 200) throw IOException("Scaricamento non riuscito (${c.responseCode})")
            val totale = c.contentLength.toLong()
            var letti = 0L
            c.inputStream.use { da ->
                dove.outputStream().use { a ->
                    val blocco = ByteArray(64 * 1024)
                    while (true) {
                        val n = da.read(blocco)
                        if (n < 0) break
                        a.write(blocco, 0, n)
                        letti += n
                        if (totale > 0) avanzamento((letti * 100 / totale).toInt())
                    }
                }
            }
            if (totale > 0 && letti != totale) throw IOException("Scaricamento interrotto")
        } finally {
            c.disconnect()
        }
    }
}
