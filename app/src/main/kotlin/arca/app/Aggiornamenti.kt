package arca.app

import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import arca.core.Rete
import arca.core.piuRecente
import java.io.File
import java.io.IOException
import org.json.JSONObject

data class NuovaVersione(val nome: String, val url: String)

/** A che punto è l'aggiornamento. Se riesce Android chiude l'app, quindi non c'è una fase "fatto". */
sealed interface Fase {
    data object Proposta : Fase
    data class Scarico(val percento: Int) : Fase
    data object Installo : Fase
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

    /**
     * Consegna l'APK ad Android, che rifiuta quelli firmati con un'altra chiave. L'esito arriva a [EsitoInstallazione]:
     * aprendo il file con l'installatore di sistema, invece, era lui a dire "fallita" mentre chiedeva ancora la password.
     */
    fun installa(contesto: Context, apk: File) {
        fase = Fase.Installo
        val installatore = contesto.packageManager.packageInstaller
        installatore.mySessions.forEach { // tentativi precedenti lasciati a metà
            try { installatore.abandonSession(it.sessionId) } catch (_: SecurityException) { }
        }
        val parametri = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        parametri.setAppPackageName(contesto.packageName)
        // L'utente ha già toccato "Aggiorna": dove Android lo permette non serve una seconda conferma.
        if (Build.VERSION.SDK_INT >= 31) parametri.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installatore.createSession(parametri)
        installatore.openSession(id).use { sessione ->
            sessione.openWrite("biblioteca", 0, apk.length()).use { a ->
                apk.inputStream().use { it.copyTo(a) }
                sessione.fsync(a)
            }
            val esito = PendingIntent.getBroadcast(contesto, id, Intent(contesto, EsitoInstallazione::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            sessione.commit(esito.intentSender)
        }
    }
}

class EsitoInstallazione : BroadcastReceiver() {
    override fun onReceive(contesto: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> {}
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let {
                    contesto.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            PackageInstaller.STATUS_FAILURE_STORAGE ->
                Aggiornamenti.fase = Fase.NonRiuscito("Non c'è abbastanza spazio sul telefono.")
            PackageInstaller.STATUS_FAILURE_INVALID, PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                Aggiornamenti.fase = Fase.NonRiuscito("Android ha rifiutato il file dell'aggiornamento.")
            // Può arrivare mentre il telefono sta ancora chiedendo qualcosa: non è detto che sia finita.
            else -> Aggiornamenti.fase = Fase.NonRiuscito("Se il telefono ti sta ancora chiedendo la password, " +
                "confermala e aspetta. Altrimenti tocca Riprova e, se ti propone di analizzare l'app, scegli di analizzarla.")
        }
    }
}
