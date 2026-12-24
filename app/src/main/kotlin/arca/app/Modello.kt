package arca.app

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import arca.core.*
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class Stato { DA_CERCARE, CERCO, TROVATO, NON_TROVATO, SENZA_RETE }

/** Libro scansionato ma non ancora confermato. Resta salvato anche chiudendo l'app. */
data class Bozza(val isbn: String, val titolo: String = "", val autore: String = "", val editore: String = "",
                 val categoria: String = "", val stato: Stato = Stato.DA_CERCARE)

enum class Schermata { ELENCO, SCANSIONE, FOTO, BOZZE, CHIAVE }

class Modello(app: Application) : AndroidViewModel(app) {
    private val servizi = Servizi.di(app)
    private val biblioteca = servizi.biblioteca
    private val memoria = app.getSharedPreferences("preferenze", Application.MODE_PRIVATE)

    var schermata by mutableStateOf(if (servizi.chiave.leggi() == null) Schermata.CHIAVE else Schermata.ELENCO)
    var libri by mutableStateOf(biblioteca.libri)
        private set
    /** Segue [libri] con un attimo di ritardo: si prepara fuori dallo schermo. */
    var indice by mutableStateOf(Indice(emptyList()))
        private set
    private var preparazione: Job? = null
    var posizioni by mutableStateOf(biblioteca.posizioni)
        private set
    var inAttesa by mutableStateOf(biblioteca.inAttesa)
        private set
    var sincronizzo by mutableStateOf(false)
        private set
    var problema by mutableStateOf<String?>(null)
    var problemaFoto by mutableStateOf<String?>(null)
    var bozze by mutableStateOf(leggiBozze())
        private set
    var posizione by mutableStateOf(memoria.getString("posizione", SENZA_POSTO)!!)
        private set
    var foto by mutableStateOf<FotoLetta?>(null)
    var leggoFoto by mutableStateOf(false)
        private set
    var nuovaVersione by mutableStateOf<NuovaVersione?>(null)
        private set
    var scaricamento by mutableStateOf<Int?>(null)
        private set

    /** Scansione: foto di più libri invece di un codice alla volta. */
    var piuLibri by mutableStateOf(false)

    init {
        preparaIndice()
        if (schermata != Schermata.CHIAVE) sincronizza()
        viewModelScope.launch {
            nuovaVersione = try {
                withContext(Dispatchers.IO) { Aggiornamenti.cerca() }
            } catch (e: Exception) {
                null // si riprova alla prossima apertura
            }
        }
    }

    fun sincronizza() {
        if (sincronizzo) return
        sincronizzo = true
        viewModelScope.launch {
            problema = try {
                withContext(Dispatchers.IO) { biblioteca.sincronizza() }
                null
            } catch (e: ErroreAccesso) {
                e.message
            } catch (e: IOException) {
                if (biblioteca.inAttesa > 0) servizi.inviaAppenaPossibile()
                "Senza collegamento: vedi l'ultima copia scaricata"
            } catch (e: Exception) {
                "Dati non leggibili: ${e.message}"
            }
            aggiorna()
            sincronizzo = false
            cercaBozze()
        }
    }

    private fun aggiorna() {
        val nuovi = biblioteca.libri
        if (nuovi != libri) {
            libri = nuovi
            preparaIndice()
        }
        posizioni = biblioteca.posizioni
        inAttesa = biblioteca.inAttesa
    }

    private fun preparaIndice() {
        preparazione?.cancel()
        preparazione = viewModelScope.launch { indice = withContext(Dispatchers.Default) { Indice(libri) } }
    }

    // --- Chiave di accesso

    var provoChiave by mutableStateOf(false)
        private set

    fun salvaChiave(testo: String) {
        provoChiave = true
        viewModelScope.launch {
            problema = try {
                withContext(Dispatchers.IO) { Archivio(testo.trim()).leggi("posizioni.csv") }
                servizi.chiave.salva(testo.trim())
                schermata = Schermata.ELENCO
                sincronizza()
                null
            } catch (e: IOException) {
                "Serve la rete per provare la chiave"
            } catch (e: Exception) {
                e.message
            }
            provoChiave = false
        }
    }

    // --- Scansione e bozze

    fun scegliPosizione(p: String) {
        posizione = p
        memoria.edit().putString("posizione", p).apply()
    }

    fun scansionati(isbn: List<String>) {
        val nuovi = isbn.distinct().filter { i -> bozze.none { it.isbn == i } }
        salvaBozze(nuovi.map { Bozza(it) } + bozze)
        schermata = Schermata.BOZZE
        cercaBozze()
    }

    fun cercaBozze() {
        bozze.filter { it.stato == Stato.DA_CERCARE || it.stato == Stato.SENZA_RETE }.forEach { b ->
            modifica(b.isbn) { it.copy(stato = Stato.CERCO) }
            viewModelScope.launch {
                val esito = try {
                    withContext(Dispatchers.IO) { cercaNeiCataloghi(b.isbn) }
                } catch (e: IOException) {
                    modifica(b.isbn) { it.copy(stato = Stato.SENZA_RETE) }
                    return@launch
                }
                // Ciò che è già stato scritto a mano resta.
                modifica(b.isbn) {
                    if (esito == null) it.copy(stato = Stato.NON_TROVATO)
                    else it.copy(titolo = it.titolo.ifBlank { esito.titolo }, autore = it.autore.ifBlank { esito.autore },
                        editore = it.editore.ifBlank { esito.editore }, stato = Stato.TROVATO)
                }
            }
        }
    }

    fun modifica(isbn: String, cambia: (Bozza) -> Bozza) =
        salvaBozze(bozze.map { if (it.isbn == isbn) cambia(it) else it })

    fun scarta(isbn: String) = salvaBozze(bozze.filter { it.isbn != isbn })

    fun giaPresente(b: Bozza) = libri.firstOrNull { it.isbn == b.isbn }

    fun aggiungi(b: Bozza) {
        val oggi = LocalDate.now().toString()
        registra(b, Operazione.Aggiungi(Libro(Libro.nuovoId(), b.isbn, pulisci(b.titolo), pulisci(b.autore),
            pulisci(b.editore), posizione, pulisci(b.categoria), oggi, oggi)))
    }

    /** Posizione da scrivere sul libro esistente: solo se finora non era collocato. */
    fun posizionePer(l: Libro) = posizione.takeIf { l.posizione == SENZA_POSTO && it != SENZA_POSTO }

    fun completa(b: Bozza, l: Libro) =
        registra(b, Operazione.Completa(l.id, b.isbn, posizionePer(l), LocalDate.now().toString()))

    /** Quelle senza dubbi: titolo presente, ISBN nuovo, nessun libro simile già in catalogo. */
    fun sicure() = bozze.filter {
        it.titolo.isNotBlank() && it.stato != Stato.CERCO && giaPresente(it) == null &&
            indice.simili(it.titolo, it.autore).isEmpty()
    }

    private fun registra(b: Bozza, op: Operazione) {
        biblioteca.registra(op)
        scarta(b.isbn)
        aggiorna()
        servizi.inviaAppenaPossibile()
    }

    // Una scrittura alla volta, fuori dallo schermo; non si interrompe se la schermata si chiude.
    private val scrittura = CoroutineScope(Dispatchers.IO.limitedParallelism(1))

    private fun salvaBozze(nuove: List<Bozza>) {
        bozze = nuove
        scrittura.launch {
            if (bozze !== nuove) return@launch // c'è già una versione più recente in arrivo
            servizi.fileBozze.scrivi(JSONArray(nuove.map {
                JSONObject().put("isbn", it.isbn).put("titolo", it.titolo).put("autore", it.autore)
                    .put("editore", it.editore).put("categoria", it.categoria).put("stato", it.stato.name)
            }).toString())
        }
    }

    private fun leggiBozze(): List<Bozza> {
        val a = JSONArray(servizi.fileBozze.leggi() ?: return emptyList())
        return (0 until a.length()).map(a::getJSONObject).map {
            val stato = Stato.valueOf(it.getString("stato"))
            Bozza(it.getString("isbn"), it.getString("titolo"), it.getString("autore"), it.getString("editore"),
                it.getString("categoria"), if (stato == Stato.CERCO) Stato.DA_CERCARE else stato)
        }
    }

    // --- Foto di più libri

    fun leggiFoto(uri: Uri) {
        leggoFoto = true
        problemaFoto = null
        viewModelScope.launch {
            try {
                val letta = withContext(Dispatchers.Default) { LettoreFoto.leggi(getApplication(), uri) }
                if (schermata == Schermata.SCANSIONE) { // altrimenti nel frattempo è stata chiusa
                    foto = letta
                    schermata = Schermata.FOTO
                }
            } catch (e: Exception) {
                problemaFoto = "Foto non leggibile: ${e.message}"
            }
            leggoFoto = false
        }
    }

    // --- Aggiornamento

    fun installaAggiornamento() {
        val v = nuovaVersione ?: return
        if (scaricamento != null) return
        scaricamento = 0
        viewModelScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    Aggiornamenti.scarica(getApplication(), v) { scaricamento = it }
                }
                Aggiornamenti.installa(getApplication(), apk)
            } catch (e: Exception) {
                problema = "Aggiornamento non riuscito: ${e.message}"
            }
            scaricamento = null
        }
    }
}
