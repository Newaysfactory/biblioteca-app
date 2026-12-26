package arca.app

import android.app.Application
import android.os.SystemClock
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

enum class Schermata { ELENCO, SCANSIONE, GRUPPO, LIBRO, MODIFICA, IMPOSTAZIONI, CHIAVE }

/** CHIAVE: serve l'utente. SENZA_RETE e NON_RISPONDE (GitHub): si sistemano da soli. ERRORE: dati scaricati illeggibili. */
enum class Collegamento { OK, SENZA_RETE, NON_RISPONDE, CHIAVE, ERRORE;
    val siSistemaDaSolo get() = this == SENZA_RETE || this == NON_RISPONDE
}

/** L'ultima azione, che si può annullare. [titoli] sono i libri toccati, [bozze] quelli da rimettere nel gruppo. */
class Annullabile(val testo: String, val contrarie: List<Operazione>, val titoli: List<String> = emptyList(),
    val bozze: List<Bozza> = emptyList())

/** Tutto ciò che si vede di una biblioteca. */
class Modello(app: Application, private val spazio: Spazio) : AndroidViewModel(app) {
    private val servizi = Servizi.di(app)
    private val biblioteca = spazio.biblioteca
    val repo get() = spazio.repo
    private val memoria = app.getSharedPreferences("preferenze", Application.MODE_PRIVATE)

    var schermata by mutableStateOf(if (spazio.chiave.leggi() == null) Schermata.CHIAVE else Schermata.ELENCO)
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
    private var chiestoOra by mutableStateOf(false)
    var collegamento by mutableStateOf(Collegamento.OK)
        private set
    var scadenzaChiave by mutableStateOf<LocalDate?>(null)
        private set
    private val attesaDati = Attesa(adesso = SystemClock::elapsedRealtime)
    private val attesaCataloghi = Attesa(adesso = SystemClock::elapsedRealtime)
    private val cataloghi = Cataloghi()
    /** Poche ricerche alla volta: tante insieme farebbero superare il limite dei cataloghi. */
    private val ricerche = Dispatchers.IO.limitedParallelism(3)
    private val inRicerca = mutableSetOf<String>()
    /** Quelle non in uso restano ferme; le loro modifiche partono comunque in secondo piano. */
    private var inUso = true
    /** Spiegazione da mostrare accanto alla chiave di accesso. */
    var problema by mutableStateOf<String?>(null)
    var bozze by mutableStateOf(leggiBozze())
        private set
    var posizione by mutableStateOf(memoria.getString(spazio.vocePosizione, SENZA_POSTO)!!)
        private set
    var nuovaVersione by mutableStateOf<NuovaVersione?>(null)
        private set
    var finestraAggiornamento by mutableStateOf(false)

    fun entra() {
        if (!inUso && schermata != Schermata.CHIAVE) sincronizza()
        inUso = true
    }

    fun esci() {
        inUso = false
    }

    /** Senza risposta l'app riprova da sola ogni tanto: la scritta non deve lampeggiare, a meno che l'abbia chiesto l'utente. */
    val siVedeCheSincronizza get() = sincronizzo && (chiestoOra || !collegamento.siSistemaDaSolo)

    fun sincronizzaOra() {
        chiestoOra = true
        sincronizza()
    }

    fun sincronizza() {
        if (sincronizzo) return
        sincronizzo = true
        viewModelScope.launch {
            problema = null
            collegamento = try {
                withContext(Dispatchers.IO) { biblioteca.sincronizza() }
                attesaDati.riuscito()
                Collegamento.OK
            } catch (e: ErroreAccesso) {
                problema = e.message
                Collegamento.CHIAVE
            } catch (e: IOException) {
                if (biblioteca.inAttesa > 0) spazio.inviaAppenaPossibile()
                attesaDati.guasto()
                if (servizi.reteDisponibile()) Collegamento.NON_RISPONDE else Collegamento.SENZA_RETE
            } catch (e: Exception) {
                Collegamento.ERRORE
            }
            aggiorna()
            sincronizzo = false
            chiestoOra = false
            cercaBozze()
        }
    }

    private fun registra(ops: List<Operazione>) {
        if (ops.isEmpty()) return
        biblioteca.registra(ops)
        aggiorna()
        spazio.inviaAppenaPossibile()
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
        scadenzaChiave = biblioteca.scadenzaChiave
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
        val mossi = libri.filter { it.id in id && it.posizione != dove }
        val ops = mossi.mapNotNull { modifica(it, it.copy(posizione = dove), oggi) }
        esegui(ops, if (ops.size == 1) "Spostato 1 libro in $dove" else "Spostati ${ops.size} libri in $dove", mossi.map { it.titolo })
        scelti = null
    }

    fun elimina(id: Set<String>) {
        val tolti = libri.filter { it.id in id }
        val ops = tolti.map { Operazione.Elimina(it.id) }
        esegui(ops, if (ops.size == 1) "Eliminato 1 libro" else "Eliminati ${ops.size} libri", tolti.map { it.titolo })
        scelti = null
        schermata = Schermata.ELENCO
    }

    private fun esegui(ops: List<Operazione>, descrizione: String, titoli: List<String> = emptyList()) {
        if (ops.isEmpty()) return
        annullabile = Annullabile(descrizione, Operazione.contrarie(ops, libri), titoli)
        registra(ops)
    }

    // --- Chiave di accesso

    var provoChiave by mutableStateOf(false)
        private set

    fun salvaChiave(testo: String) {
        provoChiave = true
        viewModelScope.launch {
            problema = try {
                if (withContext(Dispatchers.IO) { Archivio(testo.trim(), repo).prova() }.pronto) {
                    spazio.chiave.salva(testo.trim())
                    schermata = Schermata.ELENCO
                    sincronizza()
                    null
                } else "Nel repository $repo non ci sono più i dati della biblioteca"
            } catch (e: IOException) {
                servizi.perche(e)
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
    /** Resta fino all'azione successiva o alla chiusura dell'app. */
    var annullabile by mutableStateOf<Annullabile?>(null)
        private set

    fun scegliPosizione(p: String) {
        posizione = p
        memoria.edit().putString(spazio.vocePosizione, p).apply()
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
        salvaBozze(nuovi.map { Bozza(it, it) } + bozze)
        listaDaCapo()
        cercaBozze()
        return nuovi.size
    }

    fun nuovoSenzaIsbn() {
        val b = Bozza(Libro.nuovoId(), stato = Stato.A_MANO)
        salvaBozze(listOf(b) + bozze)
        listaDaCapo()
        apri(b.id)
    }

    fun apri(id: String) {
        aperta = id
        schermata = Schermata.LIBRO
    }

    /** Cerca i libri appena scansionati. Quelli rimasti in sospeso li riprova il giro periodico. */
    private fun cercaBozze() = cerca(bozze.filter { it.stato == Stato.DA_CERCARE }, visibile = true)

    fun riprova(id: String) = cerca(bozze.filter { it.id == id }, visibile = true)

    /** [visibile]: mostra che sta cercando. I tentativi automatici non devono far cambiare la schermata a ogni giro. */
    private fun cerca(quali: List<Bozza>, visibile: Boolean = false) {
        val nuove = quali.filter { it.id !in inRicerca }
        if (nuove.isEmpty()) return
        inRicerca += nuove.map { it.id }
        if (visibile) modifica(nuove.map { it.id }.toSet()) { it.copy(stato = Stato.CERCO) }
        nuove.forEach { b ->
            viewModelScope.launch {
                val esito = try {
                    withContext(ricerche) { cataloghi.cerca(b.isbn) }
                } catch (e: IOException) {
                    attesaCataloghi.guasto()
                    val stato = when {
                        !servizi.reteDisponibile() -> Stato.SENZA_RETE
                        e is TroppeRichieste -> Stato.TROPPE_RICHIESTE
                        else -> Stato.NON_RISPONDE
                    }
                    if (bozze.any { it.id == b.id && it.stato != stato }) modifica(b.id) { it.copy(stato = stato) }
                    return@launch
                } finally {
                    inRicerca -= b.id
                }
                attesaCataloghi.riuscito()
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
        val toccati = ops.mapNotNull { (it as? Operazione.Aggiungi)?.libro?.id ?: (it as? Operazione.Modifica)?.id }.toSet()
        val titoli = libri.filter { it.id in toccati }.map { it.titolo }
        togli(pronte.map { it.id }.toSet())
        listaDaCapo()
        annullabile = Annullabile(if (salvati == 1) "Salvato 1 libro" else "Salvati $salvati libri", contrarie, titoli, pronte)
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

    /** Si torna all'elenco senza salvare: la lista si svuota, ma annullando dalle impostazioni si può riavere. */
    fun lasciaLista() {
        val lasciate = bozze
        chiudiLista()
        listaDaCapo()
        annullabile = Annullabile(if (lasciate.size == 1) "Tolto 1 libro dalla lista" else "Tolti ${lasciate.size} libri dalla lista",
            emptyList(), lasciate.map { b -> b.titolo.ifBlank { b.isbn.ifEmpty { "Libro senza ISBN" } } }, lasciate)
    }

    /** Riporta il catalogo a prima dell'ultima azione e rimette nel gruppo i libri che ne erano usciti. */
    fun annulla() {
        val a = annullabile ?: return
        annullabile = null
        registra(a.contrarie)
        schermata = Schermata.ELENCO
        if (a.bozze.isEmpty()) return
        salvaBozze(a.bozze + bozze.filter { b -> a.bozze.none { it.id == b.id } })
        // Una ricerca finita mentre la lista era vuota non ha lasciato traccia: si rifà.
        cerca(a.bozze.filter { it.stato == Stato.CERCO || it.stato == Stato.DA_CERCARE }, visibile = true)
        listaDaCapo()
        schermata = Schermata.GRUPPO
    }

    // Una scrittura alla volta, fuori dallo schermo; non si interrompe se la schermata si chiude.
    private val scrittura = CoroutineScope(Dispatchers.IO.limitedParallelism(1))

    private fun salvaBozze(nuove: List<Bozza>) {
        bozze = nuove
        scrittura.launch {
            if (bozze !== nuove) return@launch // c'è già una versione più recente in arrivo
            spazio.fileBozze.scrivi(JSONArray(nuove.map { it.json() }).toString())
        }
    }

    private fun leggiBozze(): List<Bozza> {
        val a = JSONArray(spazio.fileBozze.leggi() ?: return emptyList())
        return (0 until a.length()).map { Bozza.da(a.getJSONObject(it)) }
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

    /** Scarica e poi passa la mano ad Android, a meno che nel frattempo non si sia annullato. */
    fun installaAggiornamento() {
        val v = nuovaVersione ?: return
        finestraAggiornamento = true
        if (Aggiornamenti.fase is Fase.Scarico) return
        Aggiornamenti.fase = Fase.Scarico(0)
        viewModelScope.launch {
            Aggiornamenti.fase = try {
                val apk = withContext(Dispatchers.IO) {
                    Aggiornamenti.scarica(getApplication(), v) { Aggiornamenti.fase = Fase.Scarico(it) }
                }
                if (finestraAggiornamento) Aggiornamenti.installa(getApplication(), apk)
                finestraAggiornamento = false
                Fase.Proposta
            } catch (e: IOException) {
                Fase.NonRiuscito("Scaricamento interrotto: controlla la rete e riprova.")
            } catch (e: Exception) {
                Fase.NonRiuscito("Android non ha aperto l'installazione: ${e.message}")
            }
        }
    }

    fun chiudiAggiornamento() {
        finestraAggiornamento = false
        if (Aggiornamenti.fase is Fase.NonRiuscito) Aggiornamenti.fase = Fase.Proposta
    }

    // In fondo alla classe: il lavoro parte subito e usa anche le proprietà dichiarate fin qui.
    init {
        preparaIndice()
        if (schermata != Schermata.CHIAVE) sincronizza()
        viewModelScope.launch {
            // L'invio in secondo piano finisce senza passare da qui: senza ascoltarlo le modifiche
            // risulterebbero ancora da inviare. Il primo valore è l'esito di una volta precedente.
            spazio.invio().drop(1).collect { stato ->
                aggiorna()
                if (stato == WorkInfo.State.SUCCEEDED) collegamento = Collegamento.OK
                if (stato == WorkInfo.State.FAILED) sincronizza() // per sapere che cosa non va
            }
        }
        viewModelScope.launch {
            var versioneCercata = false
            while (true) { // quando torna la rete l'app si rimette in pari da sola
                if (inUso && servizi.reteDisponibile()) {
                    if (!versioneCercata) try {
                        nuovaVersione = withContext(Dispatchers.IO) { Aggiornamenti.cerca() }
                        versioneCercata = true
                    } catch (_: Exception) { } // si riprova al prossimo giro
                    if (collegamento == Collegamento.SENZA_RETE ||
                        collegamento == Collegamento.NON_RISPONDE && attesaDati.scaduta) sincronizza()
                    if (attesaCataloghi.scaduta || bozze.any { it.stato == Stato.SENZA_RETE })
                        cerca(bozze.filter { it.stato.inSospeso })
                }
                delay(15_000)
            }
        }
        scordaSigleVecchie()
    }
}
