package arca.app

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.lazy.LazyListState
import androidx.work.WorkInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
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

enum class Schermata { ELENCO, SCANSIONE, FOTO, GRUPPO, LIBRO, MODIFICA, IMPOSTAZIONI, CHIAVE }

/** CHIAVE: serve l'utente. SENZA_RETE: si sistema da solo. ERRORE: dati scaricati illeggibili. */
enum class Collegamento { OK, SENZA_RETE, CHIAVE, ERRORE }

/** L'ultima azione, finché si può annullare. [bozze] sono i libri da rimettere nel gruppo. */
class Annullabile(val testo: String, val contrarie: List<Operazione>, val bozze: List<Bozza> = emptyList())

class Modello(app: Application) : AndroidViewModel(app) {
    private val servizi = Servizi.di(app)
    private val biblioteca = servizi.biblioteca
    private val memoria = app.getSharedPreferences("preferenze", Application.MODE_PRIVATE)

    var schermata by mutableStateOf(if (servizi.chiave.leggi() == null) Schermata.CHIAVE else Schermata.ELENCO)
    var libri by mutableStateOf(biblioteca.libri)
        private set
    /** L'indice corrisponde a [libri]: solo allora si può dire quali libri ci sono già. */
    val pronto get() = indice.origine === libri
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
    var collegamento by mutableStateOf(Collegamento.OK)
        private set
    /** Spiegazione da mostrare accanto alla chiave di accesso. */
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
    /** "Non ora": l'avviso sparisce fino alla prossima apertura; resta il collegamento in fondo all'elenco. */
    var rimandato by mutableStateOf(false)
        private set
    var finestraAggiornamento by mutableStateOf(false)

    /** Scansione: foto di più libri invece di un codice alla volta. */
    var piuLibri by mutableStateOf(false)

    init {
        preparaIndice()
        if (schermata != Schermata.CHIAVE) sincronizza()
        viewModelScope.launch {
            // L'invio in secondo piano finisce senza passare da qui: senza ascoltarlo le modifiche
            // risulterebbero ancora da inviare. Il primo valore è l'esito di una volta precedente.
            servizi.invio().drop(1).collect { stato ->
                aggiorna()
                if (stato == WorkInfo.State.SUCCEEDED) collegamento = Collegamento.OK
                if (stato == WorkInfo.State.FAILED) sincronizza() // per sapere che cosa non va
            }
        }
        viewModelScope.launch {
            var versioneCercata = false
            while (true) { // quando torna la rete l'app si rimette in pari da sola
                if (servizi.reteDisponibile()) {
                    if (!versioneCercata) try {
                        nuovaVersione = withContext(Dispatchers.IO) { Aggiornamenti.cerca() }
                        versioneCercata = true
                    } catch (_: Exception) { } // si riprova al prossimo giro
                    if (collegamento == Collegamento.SENZA_RETE) sincronizza()
                }
                delay(15_000)
            }
        }
    }

    fun sincronizza() {
        if (sincronizzo) return
        sincronizzo = true
        viewModelScope.launch {
            problema = null
            collegamento = try {
                withContext(Dispatchers.IO) { biblioteca.sincronizza() }
                Collegamento.OK
            } catch (e: ErroreAccesso) {
                problema = e.message
                Collegamento.CHIAVE
            } catch (e: IOException) {
                if (biblioteca.inAttesa > 0) servizi.inviaAppenaPossibile()
                Collegamento.SENZA_RETE
            } catch (e: Exception) {
                Collegamento.ERRORE
            }
            aggiorna()
            sincronizzo = false
            cercaBozze()
        }
    }

    private fun registra(ops: List<Operazione>) {
        if (ops.isEmpty()) return
        biblioteca.registra(ops)
        aggiorna()
        servizi.inviaAppenaPossibile()
    }

    private fun aggiorna() {
        val nuovi = biblioteca.libri
        if (nuovi != libri) {
            libri = nuovi
            preparaIndice()
        }
        if (posizioni != biblioteca.posizioni) {
            posizioni = biblioteca.posizioni
            scordaSigleVecchie()
        }
        inAttesa = biblioteca.inAttesa
    }

    /** Una sigla rinominata nella legenda non deve tornare in catalogo da una scelta fatta prima. */
    private fun scordaSigleVecchie() {
        if (posizioni.isEmpty()) return
        if (!esiste(posizione, posizioni)) scegliPosizione(SENZA_POSTO)
        if (filtro != null && posizioni.none { it.sigla == filtro }) filtra(null)
        if (bozze.any { b -> b.posizione?.let { !esiste(it, posizioni) } == true })
            salvaBozze(bozze.map { b -> if (b.posizione?.let { esiste(it, posizioni) } == false) b.copy(posizione = null) else b })
    }

    private fun preparaIndice() {
        preparazione?.cancel()
        preparazione = viewModelScope.launch {
            val nuovo = withContext(Dispatchers.Default) { Indice(libri) }
            // Chi è in cima resta in cima, altrimenti i libri appena inseriti finirebbero nascosti sopra.
            if (scorrimento.firstVisibleItemIndex == 0) scorrimento = LazyListState()
            indice = nuovo
        }
    }

    // --- Elenco. Sta qui e non nella schermata, così tornando da un libro si ritrova tutto com'era.

    var testo by mutableStateOf("")
        private set
    var ordine by mutableStateOf(Ordine.entries.firstOrNull { it.name == memoria.getString("ordine", null) } ?: Ordine.RECENTI)
        private set
    /** Sigla del luogo, null per tutti. */
    var filtro by mutableStateOf<String?>(null)
        private set
    /** Punto dell'elenco: nuovo a ogni ricerca, così riparte dall'inizio. */
    var scorrimento by mutableStateOf(LazyListState())
        private set
    /** Libri scelti; null quando non si sta scegliendo. */
    var scelti by mutableStateOf<Set<String>?>(null)
    var libroAperto by mutableStateOf<String?>(null)
        private set

    fun cercaTesto(t: String) {
        testo = t
        scorrimento = LazyListState()
    }

    fun ordina(o: Ordine) {
        ordine = o
        scorrimento = LazyListState()
        memoria.edit().putString("ordine", o.name).apply()
    }

    fun filtra(luogo: String?) {
        filtro = luogo
        scorrimento = LazyListState()
    }

    fun apriLibro(id: String) {
        libroAperto = id
        schermata = Schermata.MODIFICA
    }

    fun salvaModifiche(prima: Libro, dopo: Libro) {
        esegui(listOfNotNull(modifica(prima, dopo, LocalDate.now().toString())), "Modificato «${dopo.titolo}»")
        schermata = Schermata.ELENCO
    }

    fun sposta(id: Set<String>, dove: String) {
        val oggi = LocalDate.now().toString()
        val ops = libri.filter { it.id in id }.mapNotNull { modifica(it, it.copy(posizione = dove), oggi) }
        esegui(ops, if (ops.size == 1) "Spostato 1 libro in $dove" else "Spostati ${ops.size} libri in $dove")
        scelti = null
    }

    fun elimina(id: Set<String>) {
        val ops = libri.filter { it.id in id }.map { Operazione.Elimina(it.id) }
        esegui(ops, if (ops.size == 1) "Eliminato 1 libro" else "Eliminati ${ops.size} libri")
        scelti = null
        schermata = Schermata.ELENCO
    }

    private fun esegui(ops: List<Operazione>, descrizione: String) {
        if (ops.isEmpty()) return
        proponiAnnulla(Annullabile(descrizione, Operazione.contrarie(ops, libri)))
        registra(ops)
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

    // --- Gruppo di libri scansionati

    /** Bozza aperta nella schermata LIBRO; tornando alla lista resta evidenziata. */
    var aperta by mutableStateOf<String?>(null)
        private set
    /** Punto a cui si era arrivati nella lista. */
    var scorrimentoLista by mutableStateOf(LazyListState())
        private set

    /** La lista è cambiata: si riparte dall'inizio, dove stanno gli ultimi libri. */
    private fun listaDaCapo() {
        aperta = null
        scorrimentoLista = LazyListState()
    }

    /** Ultimo risultato della scansione, mostrato sotto la fotocamera. */
    var avviso by mutableStateOf<String?>(null)
        private set
    var annullabile by mutableStateOf<Annullabile?>(null)
    private var scadenza: Job? = null

    /** Si può annullare per mezzo minuto, poi la barra sparisce da sola. */
    private fun proponiAnnulla(a: Annullabile) {
        annullabile = a
        scadenza?.cancel()
        scadenza = viewModelScope.launch {
            delay(30_000)
            annullabile = null
        }
    }

    fun scegliPosizione(p: String) {
        posizione = p
        memoria.edit().putString("posizione", p).apply()
    }

    fun creaPosizione(sigla: String, descrizione: String) =
        registra(listOf(Operazione.NuovaPosizione(Posizione(sigla, pulisci(descrizione), "luogo"))))

    /** Aggiunge gli ISBN al gruppo e dice quanti sono nuovi. */
    fun scansionati(isbn: List<String>): Int {
        val nuovi = isbn.distinct().filter { i -> bozze.none { it.id == i } }
        avviso = when {
            nuovi.isEmpty() -> "Già nella lista"
            nuovi.size == 1 -> null
            else -> "Aggiunti ${nuovi.size} libri"
        }
        if (nuovi.isEmpty()) return 0
        annullabile = null
        salvaBozze(nuovi.map { Bozza(it, it) } + bozze)
        listaDaCapo()
        cercaBozze()
        return nuovi.size
    }

    fun nuovoSenzaIsbn() {
        val b = Bozza(Libro.nuovoId(), stato = Stato.A_MANO)
        annullabile = null
        salvaBozze(listOf(b) + bozze)
        listaDaCapo()
        apri(b.id)
    }

    fun apri(id: String) {
        aperta = id
        schermata = Schermata.LIBRO
    }

    fun cercaBozze() {
        bozze.filter { it.stato == Stato.DA_CERCARE || it.stato == Stato.SENZA_RETE }.forEach { b ->
            modifica(b.id) { it.copy(stato = Stato.CERCO) }
            viewModelScope.launch {
                val esito = try {
                    withContext(Dispatchers.IO) { cercaNeiCataloghi(b.isbn) }
                } catch (e: IOException) {
                    modifica(b.id) { it.copy(stato = Stato.SENZA_RETE) }
                    return@launch
                }
                // Ciò che è già stato scritto a mano resta.
                modifica(b.id) {
                    if (esito == null) it.copy(stato = Stato.NON_TROVATO)
                    else it.copy(titolo = it.titolo.ifBlank { esito.titolo }, autore = it.autore.ifBlank { esito.autore },
                        editore = it.editore.ifBlank { esito.editore }, stato = Stato.TROVATO)
                }
            }
        }
    }

    fun modifica(id: String, cambia: (Bozza) -> Bozza) = modifica(setOf(id), cambia)

    fun modifica(id: Set<String>, cambia: (Bozza) -> Bozza) =
        salvaBozze(bozze.map { if (it.id in id) cambia(it) else it })

    fun togli(id: Set<String>) = salvaBozze(bozze.filter { it.id !in id })

    /** Salva i libri pronti e toglie quelli già a posto; quelli da controllare restano nel gruppo. */
    fun salvaGruppo() {
        if (!pronto) return
        val esiti = valuta(bozze, indice)
        val pronte = bozze.filter { esiti[it.id] is Esito.Pronto }
        val salvati = pronte.size - aPosto(pronte, esiti, posizione).size
        val ops = operazioni(pronte, esiti, posizione, LocalDate.now().toString())
        val contrarie = Operazione.contrarie(ops, libri)
        registra(ops)
        togli(pronte.map { it.id }.toSet())
        listaDaCapo()
        proponiAnnulla(Annullabile(if (salvati == 1) "Salvato 1 libro" else "Salvati $salvati libri", contrarie, pronte))
        avviso = null
        if (bozze.isEmpty()) {
            // I libri appena salvati devono vedersi in cima, non nascosti da una ricerca precedente.
            cercaTesto("")
            filtra(null)
            schermata = Schermata.ELENCO
        }
    }

    /** Tutti i libri della lista sono già a posto: la svuota e basta. */
    fun chiudiLista() {
        salvaBozze(emptyList())
        avviso = null
        schermata = Schermata.ELENCO
    }

    /** Riporta il catalogo a prima dell'ultima azione; se era un salvataggio rimette i libri nel gruppo. */
    fun annulla() {
        val a = annullabile ?: return
        annullabile = null
        registra(a.contrarie)
        if (a.bozze.isEmpty()) return
        salvaBozze(a.bozze + bozze.filter { b -> a.bozze.none { it.id == b.id } })
        listaDaCapo()
        schermata = Schermata.GRUPPO
    }

    // Una scrittura alla volta, fuori dallo schermo; non si interrompe se la schermata si chiude.
    private val scrittura = CoroutineScope(Dispatchers.IO.limitedParallelism(1))

    init { scordaSigleVecchie() } // qui e non sopra: usa anche le proprietà dichiarate dopo

    private fun salvaBozze(nuove: List<Bozza>) {
        bozze = nuove
        scrittura.launch {
            if (bozze !== nuove) return@launch // c'è già una versione più recente in arrivo
            servizi.fileBozze.scrivi(JSONArray(nuove.map { it.json() }).toString())
        }
    }

    private fun leggiBozze(): List<Bozza> {
        val a = JSONArray(servizi.fileBozze.leggi() ?: return emptyList())
        return (0 until a.length()).map { Bozza.da(a.getJSONObject(it)) }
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

    /** Esito del controllo chiesto dalle impostazioni. */
    var controllo by mutableStateOf<String?>(null)
        private set

    fun cercaAggiornamento() {
        controllo = "Controllo..."
        viewModelScope.launch {
            controllo = try {
                nuovaVersione = withContext(Dispatchers.IO) { Aggiornamenti.cerca() }
                finestraAggiornamento = nuovaVersione != null
                if (nuovaVersione == null) "Hai già l'ultima versione" else null
            } catch (_: Exception) {
                "Non riesco a controllare: riprova più tardi"
            }
        }
    }

    fun installaAggiornamento() {
        val v = nuovaVersione ?: return
        if (Aggiornamenti.fase is Fase.Scarico) return
        Aggiornamenti.fase = Fase.Scarico(0)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val apk = Aggiornamenti.scarica(getApplication(), v) { Aggiornamenti.fase = Fase.Scarico(it) }
                    Aggiornamenti.installa(getApplication(), apk)
                }
            } catch (e: IOException) {
                Aggiornamenti.fase = Fase.NonRiuscito("Scaricamento interrotto: controlla la rete e riprova.")
            } catch (e: Exception) {
                Aggiornamenti.fase = Fase.NonRiuscito("Android non ha accettato l'aggiornamento: ${e.message}")
            }
        }
    }

    fun chiudiAggiornamento() {
        finestraAggiornamento = false
        rimandato = true
        if (Aggiornamenti.fase is Fase.NonRiuscito) Aggiornamenti.fase = Fase.Proposta
    }
}
