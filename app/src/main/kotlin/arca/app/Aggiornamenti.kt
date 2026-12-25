package arca.app

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import arca.core.Rete
import arca.core.piuRecente
import java.io.File
import java.io.IOException
import org.json.JSONObject

data class NuovaVersione(val nome: String, val url: String)

/** A che punto è lo scaricamento. Poi fa tutto l'installazione pacchetti di Android. */
sealed interface Fase {
    data object Proposta : Fase
    data class Scarico(val percento: Int) : Fase
    data class NonRiuscito(val perche: String) : Fase
}

object Aggiornamenti {
    private const val RELEASE = "https://api.github.com/repos/Newaysfactory/biblioteca-app/releases/latest"

    var fase by mutableStateOf<Fase>(Fase.Proposta)
    private var scaricata: String? = null

    fun cerca(): NuovaVersione? {
        val r = Rete.chiama(RELEASE)
        if (r.codice == 404) return null
        if (r.codice != 200) throw IOException("GitHub ha risposto ${r.codice}")
        val j = JSONObject(r.corpo)
        val nome = j.getString("tag_name")
        if (!piuRecente(nome, BuildConfig.VERSION_NAME)) return null
        val allegati = j.getJSONArray("assets")
        val apk = (0 until allegati.length()).map(allegati::getJSONObject)
            .firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
        return NuovaVersione(nome, apk.getString("browser_download_url"))
    }

    /** Riusa il file se è già stato scaricato per intero. */
    fun scarica(contesto: Context, v: NuovaVersione, avanzamento: (Int) -> Unit): File {
        val cartella = File(contesto.cacheDir, "aggiornamenti")
        if (scaricata == v.nome) File(cartella, "biblioteca-${v.nome}.apk").let { if (it.exists()) return it }
        cartella.deleteRecursively()
        cartella.mkdirs()
        return File(cartella, "biblioteca-${v.nome}.apk").also {
            Rete.scarica(v.url, it, avanzamento)
            scaricata = v.nome
        }
    }

    /** Apre l'installazione pacchetti di Android, che chiede conferma e rifiuta un APK firmato con un'altra chiave. */
    fun installa(contesto: Context, apk: File) {
        val uri = FileProvider.getUriForFile(contesto, "${contesto.packageName}.file", apk)
        contesto.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
