package arca.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import arca.core.Archivio
import arca.core.Biblioteca
import arca.core.Libro
import arca.core.Raccolta
import arca.core.Raccolte
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Oggetti unici per tutta l'app, condivisi con l'invio in secondo piano. */
class Servizi private constructor(private val contesto: Context) {
    /** Fino alla 1.6.1 c'era una biblioteca sola, sempre questa: conserva dati e chiave. */
    val raccolte = Raccolte(File(contesto.filesDir, "biblioteche.json")) {
        if (Chiave(contesto).presente) Raccolta("", "Casa", "Newaysfactory/biblioteca-dati") else null
    }
    private val spazi = mutableMapOf<String, Spazio>()

    @Synchronized
    fun spazio(id: String): Spazio? = raccolte.elenco.firstOrNull { it.id == id }?.let { r ->
        spazi.getOrPut(id) { Spazio(contesto, r) }
    }

    @Synchronized
    fun aggiungi(nome: String, repo: String, chiave: String) {
        val id = Libro.nuovoId()
        Chiave(contesto, id).salva(chiave)
        raccolte.aggiungi(Raccolta(id, nome, repo))
    }

    /** Dal telefono sparisce tutto; su GitHub non cambia nulla. */
    @Synchronized
    fun togli(id: String) {
        val s = spazio(id) ?: return
        raccolte.togli(id)
        spazi -= id
        s.cancella()
    }

    /** Spiega perché GitHub non è stato raggiunto mentre si provava una chiave. */
    fun perche(e: IOException) = if (reteDisponibile()) "GitHub non risponde: la chiave non è stata provata né salvata. Riprova più tardi."
        else "Serve la rete per provare la chiave"

    /** Non chiede che Android l'abbia verificata: la conferma può arrivare minuti dopo che la rete funziona. */
    fun reteDisponibile(): Boolean {
        val reti = contesto.getSystemService(ConnectivityManager::class.java)
        return reti.getNetworkCapabilities(reti.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    companion object {
        @Volatile private var unico: Servizi? = null
        fun di(c: Context) = unico ?: synchronized(this) {
            unico ?: Servizi(c.applicationContext).also { unico = it }
        }
    }
}

/** Dati, chiave e lista da salvare di una biblioteca. Con id vuoto stanno dove li mettevano le versioni fino alla 1.6.1. */
class Spazio(private val contesto: Context, private val raccolta: Raccolta) {
    val repo get() = raccolta.repo
    private val id = raccolta.id
    private val cartella = if (id.isEmpty()) contesto.filesDir else File(contesto.filesDir, "biblioteche/$id")
    private val dati = File(cartella, "dati")
    private val nomeInvio = "invio" + suffisso(id)
    val vocePosizione = "posizione" + suffisso(id)
    val chiave = Chiave(contesto, id)
    val biblioteca = Biblioteca(dati) { chiave.leggi()?.let { Archivio(it, raccolta.repo) } }
    val fileBozze = File(cartella, "bozze.json")

    /** Invia la coda appena c'è rete, anche ad app chiusa. */
    fun inviaAppenaPossibile() {
        val lavoro = OneTimeWorkRequestBuilder<Invio>()
            .setInputData(workDataOf(Invio.BIBLIOTECA to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(contesto).enqueueUniqueWork(nomeInvio, ExistingWorkPolicy.REPLACE, lavoro)
    }

    /** Come sta andando l'invio in secondo piano; null se non ce n'è mai stato uno. */
    fun invio() = WorkManager.getInstance(contesto).getWorkInfosForUniqueWorkFlow(nomeInvio)
        .map { it.firstOrNull()?.state }.distinctUntilChanged()

    fun cancella() {
        WorkManager.getInstance(contesto).cancelUniqueWork(nomeInvio)
        chiave.cancella()
        contesto.getSharedPreferences("preferenze", Context.MODE_PRIVATE).edit().remove(vocePosizione).apply()
        dati.deleteRecursively()
        fileBozze.delete()
        if (id.isNotEmpty()) cartella.deleteRecursively()
    }
}

private fun suffisso(id: String) = if (id.isEmpty()) "" else "_$id"

class Invio(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Senza indicazione è un invio lasciato in coda da una versione con una biblioteca sola.
        val spazio = Servizi.di(applicationContext).spazio(inputData.getString(BIBLIOTECA) ?: "")
            ?: return@withContext Result.success() // tolta nel frattempo
        try {
            spazio.biblioteca.sincronizza()
            Result.success()
        } catch (e: IOException) {
            Result.retry()
        } catch (e: Exception) {
            Result.failure() // chiave da sistemare: lo mostra l'app all'apertura
        }
    }

    companion object {
        const val BIBLIOTECA = "biblioteca"
    }
}

/** La chiave di accesso a GitHub, cifrata con una chiave che non lascia il telefono. */
class Chiave(contesto: Context, id: String = "") {
    private val voce = "chiave" + suffisso(id)
    private val memoria = contesto.getSharedPreferences("accesso", Context.MODE_PRIVATE)

    val presente get() = memoria.contains(voce)

    fun cancella() = memoria.edit().remove(voce).apply()

    fun leggi(): String? {
        val (iv, dati) = memoria.getString(voce, null)?.split(":") ?: return null
        return try {
            val c = Cipher.getInstance(TRASFORMAZIONE)
            c.init(Cipher.DECRYPT_MODE, segreto(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(c.doFinal(Base64.decode(dati, Base64.NO_WRAP)))
        } catch (e: GeneralSecurityException) {
            null // va inserita di nuovo
        }
    }

    fun salva(chiave: String) {
        val c = Cipher.getInstance(TRASFORMAZIONE)
        c.init(Cipher.ENCRYPT_MODE, segreto())
        val dati = Base64.encodeToString(c.doFinal(chiave.toByteArray()), Base64.NO_WRAP)
        memoria.edit().putString(voce, Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + dati).apply()
    }

    private fun segreto(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(NOME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(NOME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    private companion object {
        const val NOME = "accesso_github"
        const val TRASFORMAZIONE = "AES/GCM/NoPadding"
    }
}
