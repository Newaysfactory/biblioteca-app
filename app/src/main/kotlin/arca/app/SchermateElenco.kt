package arca.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import arca.core.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SchermataElenco(m: Modello, g: Guscio) {
    val ordinati = remember(m.indice, m.ordine, m.posizioni) { m.indice.ordinati(m.ordine, m.posizioni) }
    val luoghi = remember(m.indice, m.posizioni) {
        m.indice.libri.groupingBy { scomponi(it.posizione, m.posizioni)?.luogo }.eachCount()
    }
    val filtrati = remember(ordinati, m.filtro) {
        if (m.filtro == null) ordinati else ordinati.filter { scomponi(it.posizione, m.posizioni)?.luogo == m.filtro }
    }
    val trovati = remember(m.testo, filtrati) { m.indice.cerca(m.testo, filtrati) }
    val scelti = m.scelti
    var sposto by remember { mutableStateOf(false) }
    var elimino by remember { mutableStateOf(false) }
    BackHandler(scelti != null) { m.scelti = null }
    // Mentre si scrive lo spazio serve ai risultati.
    val tastiera = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val fuoco = LocalFocusManager.current

    Column(Modifier.fillMaxSize()) {
        if (scelti == null && !tastiera) {
            Avvisi(m)
            CambiaBiblioteca(m, g, Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp))
        }
        Row(Modifier.padding(start = 12.dp, top = 8.dp, end = if (scelti == null) 4.dp else 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(m.testo, m::cercaTesto, Modifier.weight(1f), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { fuoco.clearFocus() }),
                label = { Text("Cerca titolo, autore, editore o posizione", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = { if (m.testo.isNotEmpty()) TextButton({ m.cercaTesto("") }) { Text("X") } })
            if (scelti == null) IconButton({ m.schermata = Schermata.IMPOSTAZIONI }) {
                Icon(painterResource(R.drawable.impostazioni), "Impostazioni")
            }
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Menu(m.ordine.nome, Ordine.entries.map { o -> o.nome to { m.ordina(o) } }, Modifier.weight(1f))
            Menu(m.filtro?.let { "Solo $it" } ?: "Tutte le posizioni",
                listOf("Tutte le posizioni" to { m.filtra(null) }) + m.posizioni.filter { it.tipo == "luogo" }.map { p ->
                    "${p.sigla} – ${p.descrizione} (${luoghi[p.sigla] ?: 0})" to { m.filtra(p.sigla) }
                }, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(when {
                scelti != null -> if (scelti.size == 1) "1 scelto" else "${scelti.size} scelti"
                m.testo.isBlank() && m.filtro == null -> if (m.libri.size == 1) "1 libro" else "${m.libri.size} libri"
                else -> "${trovati.size} trovati su ${m.libri.size}"
            }, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            if (scelti == null) {
                TextButton(m::sincronizza, enabled = !m.sincronizzo) { Text("Sincronizza") }
            } else {
                TextButton({ m.scelti = scelti + trovati.map { it.id } }) { Text("Tutti (${trovati.size})") }
                TextButton({ m.scelti = null }) { Text("Fine") }
            }
        }
        if (scelti == null) Text(statoDati(m), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
            style = MaterialTheme.typography.bodySmall)
        if (m.indice.libri.isEmpty() && m.libri.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f), m.scorrimento) {
            items(trovati, key = { it.id }) { l ->
                fun cambia() {
                    val s = m.scelti ?: emptySet()
                    m.scelti = (if (l.id in s) s - l.id else s + l.id).ifEmpty { null } // tolto l'ultimo, si esce
                }
                ListItem(
                    leadingContent = if (scelti == null) null else ({ Checkbox(l.id in scelti, { cambia() }) }),
                    headlineContent = { Text(l.titolo) },
                    supportingContent = { Text(listOf(l.autore, l.editore).filter { it.isNotEmpty() }.joinToString(" · ")) },
                    trailingContent = { Text(l.posizione, fontWeight = FontWeight.Bold) },
                    modifier = Modifier.combinedClickable(onLongClickLabel = "Scegli più libri", onLongClick = { cambia() }) {
                        if (scelti == null) m.apriLibro(l.id) else cambia()
                    })
                HorizontalDivider()
            }
        }
        if (scelti == null) {
            if (!tastiera) {
                AvvisoAnnulla(m)
                // Un gruppo lasciato a metà si riprende da qui: da lì si può anche continuare a scansionare.
                val daSalvare = m.bozze.size - giaAPosto(m).size
                Button({
                    if (daSalvare == 0) m.chiudiLista() // restavano solo libri già a posto
                    m.schermata = if (daSalvare == 0) Schermata.SCANSIONE else Schermata.GRUPPO
                }, Modifier.fillMaxWidth().padding(12.dp, 12.dp, 12.dp, 4.dp).heightIn(min = 56.dp)) {
                    Text(when (daSalvare) {
                        0 -> "Scansiona libri"
                        1 -> "Continua: 1 libro da salvare"
                        else -> "Continua: $daSalvare libri da salvare"
                    })
                }
                val v = m.nuovaVersione
                if (v == null) Versione(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp))
                else TextButton(m::installaAggiornamento, Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Versione ${BuildConfig.VERSION_NAME} · passa alla ${v.nome.removePrefix("v")}",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        } else Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ sposto = true }, Modifier.weight(1f).heightIn(min = 56.dp), enabled = scelti.isNotEmpty()) { Text("Cambia posizione") }
            OutlinedButton({ elimino = true }, Modifier.heightIn(min = 56.dp), enabled = scelti.isNotEmpty()) { Text("Elimina") }
        }
    }
    if (scelti != null) {
        if (sposto) SpostaScelti(m, scelti) { sposto = false }
        if (elimino) ConfermaElimina(m, scelti) { elimino = false }
    }
}

/** Al massimo un avviso, il più importante, e solo se tocca all'utente fare qualcosa. Il resto è in [statoDati]. */
@Composable
private fun Avvisi(m: Modello) {
    val v = m.nuovaVersione
    val scade = m.scadenzaChiave
    when {
        m.collegamento == Collegamento.CHIAVE ->
            Avviso("Questo telefono non è più collegato al catalogo", "Ricollega") { m.schermata = Schermata.CHIAVE }
        m.collegamento == Collegamento.ERRORE ->
            Avviso("I dati scaricati non si leggono: vedi l'ultima copia buona", "Riprova", m::sincronizza)
        scade != null && scade <= LocalDate.now().plusDays(14) ->
            Avviso("La chiave di accesso scade il ${giorno(scade)}", "Sostituisci") { m.schermata = Schermata.CHIAVE }
        v != null -> Avviso("È disponibile la versione ${v.nome.removePrefix("v")}", "Aggiorna", m::installaAggiornamento)
    }
}

fun giorno(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d/M/yyyy"))

/** Una riga sola sullo stato dei dati, sempre nello stesso posto. */
fun statoDati(m: Modello): String {
    val n = if (m.inAttesa == 1) "1 modifica" else "${m.inAttesa} modifiche"
    return when {
        // Senza risposta riprova da sola ogni tanto: la scritta non deve lampeggiare.
        m.sincronizzo && !m.collegamento.siSistemaDaSolo -> "Sincronizzo..."
        m.inAttesa > 0 && (m.collegamento == Collegamento.OK || m.collegamento == Collegamento.SENZA_RETE) ->
            "$n: partono da sole appena c'è rete"
        m.inAttesa > 0 && m.collegamento == Collegamento.NON_RISPONDE -> "$n al sicuro: GitHub non risponde, riprovo da sola"
        m.inAttesa > 0 -> "$n al sicuro sul telefono"
        m.collegamento == Collegamento.OK -> "Sincronizzato"
        m.collegamento == Collegamento.SENZA_RETE -> "Senza rete: vedi l'ultima copia"
        m.collegamento == Collegamento.NON_RISPONDE -> "GitHub non risponde: vedi l'ultima copia"
        else -> "Vedi l'ultima copia"
    }
}

@Composable
fun FinestraAggiornamento(m: Modello) {
    val v = m.nuovaVersione ?: return
    val fase = Aggiornamenti.fase
    AlertDialog(m::chiudiAggiornamento,
        title = {
            Text(when (fase) {
                Fase.Proposta -> "Versione ${v.nome.removePrefix("v")}"
                is Fase.Scarico -> "Scarico l'aggiornamento"
                is Fase.NonRiuscito -> "Aggiornamento non riuscito"
            })
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (fase) {
                    Fase.Proposta -> Text("L'app la scarica, poi Android ti chiede di confermare l'installazione.")
                    is Fase.Scarico -> {
                        LinearProgressIndicator({ fase.percento / 100f }, Modifier.fillMaxWidth())
                        Text("${fase.percento}%")
                    }
                    is Fase.NonRiuscito -> Text(fase.perche)
                }
            }
        },
        confirmButton = {
            when (fase) {
                Fase.Proposta -> TextButton(m::installaAggiornamento) { Text("Aggiorna") }
                is Fase.Scarico -> {}
                is Fase.NonRiuscito -> TextButton(m::installaAggiornamento) { Text("Riprova") }
            }
        },
        dismissButton = {
            TextButton(m::chiudiAggiornamento) { Text(when (fase) {
                Fase.Proposta -> "Non ora"
                is Fase.Scarico -> "Annulla"
                is Fase.NonRiuscito -> "Chiudi"
            }) }
        })
}

@Composable
private fun SpostaScelti(m: Modello, scelti: Set<String>, chiudi: () -> Unit) {
    val libri = m.libri.filter { it.id in scelti }
    var dove by remember { mutableStateOf(libri.map { it.posizione }.distinct().singleOrNull() ?: SENZA_POSTO) }
    AlertDialog(chiudi, title = { Text(if (libri.size == 1) "Sposta 1 libro" else "Sposta ${libri.size} libri") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SceltaPosizione(m, "Nuova posizione", dove, false, Modifier) { dove = it!! }
                Text(descrivi(dove, m.posizioni))
            }
        },
        confirmButton = { TextButton({ chiudi(); m.sposta(scelti, dove) }) { Text("Sposta in $dove") } },
        dismissButton = { TextButton(chiudi) { Text("Annulla") } })
}

@Composable
private fun ConfermaElimina(m: Modello, id: Set<String>, chiudi: () -> Unit) {
    val libri = m.libri.filter { it.id in id }
    AlertDialog(chiudi, title = { Text(if (libri.size == 1) "Eliminare 1 libro?" else "Eliminare ${libri.size} libri?") },
        text = {
            Text(libri.take(5).joinToString("\n") { "• ${it.titolo}" } +
                (if (libri.size > 5) "\ne altri ${libri.size - 5}" else "") + "\n\nSubito dopo puoi ancora annullare.")
        },
        confirmButton = {
            TextButton({ chiudi(); m.elimina(id) }, colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error)) { Text("Elimina") }
        },
        dismissButton = { TextButton(chiudi) { Text("Annulla") } })
}

/** Un libro del catalogo: si guarda, si corregge, si elimina. */
@Composable
fun SchermataModifica(m: Modello) {
    // Quello all'apertura: se intanto arriva un aggiornamento si salvano solo i campi cambiati qui.
    val prima = remember(m.libroAperto) { m.libri.firstOrNull { it.id == m.libroAperto } }
    if (prima == null || m.libri.none { it.id == prima.id }) {
        LaunchedEffect(Unit) { m.schermata = Schermata.ELENCO }
        return
    }
    var ora by remember(prima.id) { mutableStateOf(prima) }
    var isbn by remember(prima.id) { mutableStateOf(prima.isbn) }
    var abbandono by remember { mutableStateOf(false) }
    var elimino by remember { mutableStateOf(false) }
    val isbnValido = if (isbn.isBlank()) "" else Isbn.normalizza(isbn) ?: if (isbn == prima.isbn) isbn else null
    val dopo = ora.copy(titolo = pulisci(ora.titolo), autore = pulisci(ora.autore), editore = pulisci(ora.editore),
        categoria = pulisci(ora.categoria), isbn = isbnValido ?: prima.isbn)
    val cambiato = dopo != prima || isbnValido == null
    fun esci() { if (cambiato) abbandono = true else m.schermata = Schermata.ELENCO }
    BackHandler { esci() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(prima.titolo, style = MaterialTheme.typography.titleLarge)
            SceltaPosizione(m, "Posizione", ora.posizione, false, Modifier) { ora = ora.copy(posizione = it!!) }
            Text(descrivi(ora.posizione, m.posizioni))
            if (ora.posizione != prima.posizione) Ricollocazione(prima.posizione, ora.posizione)
            Dato("Titolo", ora.titolo) { ora = ora.copy(titolo = it) }
            Dato("Autore (cognome e nome)", ora.autore) { ora = ora.copy(autore = it) }
            Dato("Editore", ora.editore) { ora = ora.copy(editore = it) }
            Dato("Categoria", ora.categoria) { ora = ora.copy(categoria = it) }
            OutlinedTextField(isbn, { isbn = it }, Modifier.fillMaxWidth(), label = { Text("ISBN") }, singleLine = true,
                isError = isbnValido == null, supportingText = if (isbnValido != null) null else ({ Text("ISBN non valido") }),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
            if (prima.aggiuntoIl.isNotEmpty()) Text("Aggiunto il ${prima.aggiuntoIl}")
            TextButton({ elimino = true }, colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error)) { Text("Elimina dal catalogo") }
        }
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(::esci, Modifier.heightIn(min = 52.dp)) { Text("Indietro") }
            Button({ m.salvaModifiche(prima, dopo) }, Modifier.weight(1f).heightIn(min = 52.dp),
                enabled = dopo != prima && isbnValido != null && dopo.titolo.isNotEmpty()) { Text("Salva modifiche") }
        }
    }
    if (elimino) ConfermaElimina(m, setOf(prima.id)) { elimino = false }
    if (abbandono) AlertDialog({ abbandono = false }, title = { Text("Uscire senza salvare?") },
        text = { Text("Le modifiche a questo libro andranno perse.") },
        confirmButton = { TextButton({ m.schermata = Schermata.ELENCO }) { Text("Esci") } },
        dismissButton = { TextButton({ abbandono = false }) { Text("Continua a modificare") } })
}

@Composable
private fun Dato(nome: String, valore: String, cambia: (String) -> Unit) =
    OutlinedTextField(valore, cambia, Modifier.fillMaxWidth(), label = { Text(nome) })

@Composable
fun Menu(etichetta: String, voci: List<Pair<String, () -> Unit>>, dove: Modifier = Modifier) {
    var aperto by remember { mutableStateOf(false) }
    Box(dove) {
        OutlinedButton({ aperto = true }, if (dove == Modifier) Modifier else Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text("$etichetta ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(aperto, { aperto = false }) {
            voci.forEach { (testo, azione) -> DropdownMenuItem({ Text(testo) }, { aperto = false; azione() }) }
        }
    }
}
