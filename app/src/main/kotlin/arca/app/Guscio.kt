package arca.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import arca.core.*
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Le biblioteche del telefono. Ognuna ha poi il suo [Modello], con dati, lista e chiave separati. */
class Guscio(app: Application) : AndroidViewModel(app) {
    private val servizi = Servizi.di(app)

    var elenco by mutableStateOf(servizi.raccolte.elenco)
        private set
    var attiva by mutableStateOf(servizi.raccolte.attiva)
        private set
    /** Aperta la schermata per aggiungerne una. */
    var aggiungo by mutableStateOf(false)
        private set
    var provo by mutableStateOf(false)
        private set
    var problema by mutableStateOf<String?>(null)
        private set
    /** Il repository non contiene un catalogo: si chiede se crearlo. */
    var daCreare by mutableStateOf<Contenuto?>(null)

    val piuDiUna get() = elenco.size > 1

    private fun aggiorna() {
        elenco = servizi.raccolte.elenco
        attiva = servizi.raccolte.attiva
    }

    fun scegli(id: String) {
        servizi.raccolte.scegli(id)
        aggiorna()
    }

    fun problemaNome(id: String, nome: String) = servizi.raccolte.problema(nome.trim(), tranne = id)

    fun rinomina(id: String, nome: String) {
        servizi.raccolte.rinomina(id, nome.trim())
        aggiorna()
    }

    fun togli(id: String) {
        servizi.togli(id)
        aggiorna()
    }

    fun apriAggiunta(apri: Boolean) {
        aggiungo = apri
        problema = null
        daCreare = null
    }

    /** Prova repository e chiave; se il repository è senza catalogo lo crea solo con [crea]. */
    fun aggiungi(nome: String, repository: String, chiave: String, crea: Boolean = false) {
        if (provo) return
        daCreare = null
        val repo = normalizzaRepo(repository)
        if (repo == null) {
            problema = "Scrivi il repository come proprietario/nome, oppure incolla il suo indirizzo GitHub"
            return
        }
        val nomeFinale = nome.trim().ifEmpty { repo.substringAfter('/') }
        problema = servizi.raccolte.problema(nomeFinale, repo)
        if (problema != null) return
        provo = true
        viewModelScope.launch {
            problema = try {
                val archivio = Archivio(chiave.trim(), repo)
                val contenuto = withContext(Dispatchers.IO) {
                    if (crea) archivio.crea()
                    archivio.prova()
                }
                if (contenuto.pronto) {
                    servizi.aggiungi(nomeFinale, repo, chiave.trim())
                    aggiungo = false
                    aggiorna()
                } else daCreare = contenuto
                null
            } catch (e: IOException) {
                servizi.perche(e)
            } catch (e: ErroreAccesso) {
                e.message
            }
            provo = false
        }
    }
}
