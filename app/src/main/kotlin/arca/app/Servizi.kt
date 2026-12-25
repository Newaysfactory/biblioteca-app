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
import arca.core.Archivio
import arca.core.Biblioteca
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
    val chiave = Chiave(contesto)
    val biblioteca = Biblioteca(File(contesto.filesDir, "dati")) { chiave.leggi()?.let { Archivio(it) } }
    val fileBozze = File(contesto.filesDir, "bozze.json")

    /** Invia la coda appena c'è rete, anche ad app chiusa. */
    fun inviaAppenaPossibile() {
        val lavoro = OneTimeWorkRequestBuilder<Invio>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(contesto).enqueueUniqueWork("invio", ExistingWorkPolicy.REPLACE, lavoro)
    }

    /** Non chiede che Android l'abbia verificata: la conferma può arrivare minuti dopo che la rete funziona. */
    fun reteDisponibile(): Boolean {
        val reti = contesto.getSystemService(ConnectivityManager::class.java)
        return reti.getNetworkCapabilities(reti.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    /** Come sta andando l'invio in secondo piano; null se non ce n'è mai stato uno. */
    fun invio() = WorkManager.getInstance(contesto).getWorkInfosForUniqueWorkFlow("invio")
        .map { it.firstOrNull()?.state }.distinctUntilChanged()

    companion object {
        @Volatile private var unico: Servizi? = null
        fun di(c: Context) = unico ?: synchronized(this) {
            unico ?: Servizi(c.applicationContext).also { unico = it }
        }
    }
}

class Invio(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            Servizi.di(applicationContext).biblioteca.sincronizza()
            Result.success()
        } catch (e: IOException) {
            Result.retry()
        } catch (e: Exception) {
            Result.failure() // chiave da sistemare: lo mostra l'app all'apertura
        }
    }
}

/** La chiave di accesso a GitHub, cifrata con una chiave che non lascia il telefono. */
class Chiave(contesto: Context) {
    private val memoria = contesto.getSharedPreferences("accesso", Context.MODE_PRIVATE)

    fun leggi(): String? {
        val (iv, dati) = memoria.getString("chiave", null)?.split(":") ?: return null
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
        memoria.edit().putString("chiave", Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + dati).apply()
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
