package arca.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import arca.core.*

@Composable
private fun esiti(m: Modello): Map<String, Esito> =
    remember(m.bozze, m.indice, m.libri) { if (m.pronto) valuta(m.bozze, m.indice) else emptyMap() }

/** I libri della lista già in catalogo e già al loro posto: per loro non c'è niente da salvare. */
@Composable
fun giaAPosto(m: Modello): Set<String> {
    val esiti = esiti(m)
    return remember(m.bozze, esiti, m.posizione) { aPosto(m.bozze, esiti, m.posizione) }
}

/** Tutti i libri scansionati, una riga ciascuno, da salvare insieme. Tenendo premuto se ne scelgono alcuni. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SchermataGruppo(m: Modello, g: Guscio) {
    val esiti = esiti(m)
    var spuntati by remember { mutableStateOf(emptySet<String>()) }
    val scelti = spuntati.filter { id -> m.bozze.any { it.id == id } }.toSet()
    BackHandler(scelti.isNotEmpty()) { spuntati = emptySet() }
    val aPosto = giaAPosto(m)
    val daSalvare = m.bozze.size - aPosto.size
    val pronte = m.bozze.filter { esiti[it.id] is Esito.Pronto && it.id !in aPosto }
    val daVedere = daSalvare - pronte.size
    val indietro = if (daSalvare > 0) m::lasciaLista else m::chiudiLista
    BackHandler(scelti.isEmpty(), indietro)
    Column(Modifier.fillMaxSize()) {
        InBiblioteca(g)
        if (scelti.isEmpty()) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp).heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (daSalvare == 0) "Niente da salvare" else "Da salvare: $daSalvare", Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge)
            BottoneAnnulla(m)
        }
        else Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (scelti.size == 1) "1 scelto" else "${scelti.size} scelti", Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge)
            TextButton({ spuntati = m.bozze.map { it.id }.toSet() }) { Text("Tutti (${m.bozze.size})") }
            TextButton({ spuntati = emptySet() }) { Text("Fine") }
        }
        if (scelti.isEmpty()) SceltaPosizione(m, "Colloca in", m.posizione, false) { m.scegliPosizione(it!!) }
        else {
            val comune = m.bozze.filter { it.id in scelti }.map { it.posizione }.distinct().singleOrNull()
            SceltaPosizione(m, if (scelti.size == 1) "Colloca 1 libro scelto in" else "Colloca ${scelti.size} libri scelti in",
                comune, true) { p -> m.modifica(scelti) { it.copy(posizione = p) } }
        }
        LaunchedEffect(Unit) { m.scorrimentoLista.mostra(m.bozze.indexOfFirst { it.id == m.aperta }) }
        LazyColumn(Modifier.weight(1f), m.scorrimentoLista) {
            items(m.bozze, key = { it.id }) { b ->
                val esito = esiti[b.id] ?: Esito.InCorso
                fun cambia() { spuntati = if (b.id in scelti) scelti - b.id else scelti + b.id }
                val evidenziato = scelti.isEmpty() && b.id == m.aperta
                ListItem(
                    colors = if (evidenziato) ListItemDefaults.colors(containerColor = Color(0xFFFFECB3))
                        else ListItemDefaults.colors(),
                    leadingContent = if (scelti.isEmpty()) null else ({ Checkbox(b.id in scelti, { cambia() }) }),
                    headlineContent = { Text(titolo(b, esito)) },
                    supportingContent = {
                        Column {
                            val l = inCatalogo(esito)?.let { conDatiScelti(it, b) }
                            val sotto = listOf(l?.autore ?: b.autore, l?.editore ?: b.editore).filter { it.isNotBlank() }.joinToString(" · ")
                            if (sotto.isNotEmpty()) Text(sotto)
                            Text(if (!m.pronto) "Un momento..." else if (b.id in aPosto) "Già in catalogo, niente da fare"
                                else descrivi(b, esito), fontWeight = FontWeight.Bold,
                                color = if (esito is Esito.Pronto || esito is Esito.InCorso) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error)
                            Destinazione(b, esito, m.posizione)
                        }
                    },
                    modifier = Modifier.combinedClickable(onLongClickLabel = "Scegli più libri", onLongClick = { cambia() }) {
                        if (scelti.isEmpty()) m.apri(b.id) else cambia()
                    })
                HorizontalDivider()
            }
        }
        if (scelti.isNotEmpty()) {
            OutlinedButton({ m.togli(scelti) }, Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 56.dp)) {
                Text("Togli dalla lista")
            }
        } else {
            if (daVedere > 0 && pronte.isNotEmpty()) Text(
                if (daVedere == 1) "1 libro non è pronto e resta qui." else "$daVedere libri non sono pronti e restano qui.",
                Modifier.padding(16.dp, 8.dp, 16.dp, 0.dp))
            val stessa = pronte.all { it.posizione == null }
            if (daSalvare == 0) {
                if (m.bozze.isNotEmpty()) Text(
                    if (m.bozze.size == 1) "Il libro è già a posto: non c'è niente da fare."
                    else "I libri sono già tutti a posto: non c'è niente da fare.", Modifier.padding(16.dp, 8.dp, 16.dp, 0.dp))
                Button(m::chiudiLista, Modifier.fillMaxWidth().padding(12.dp, 8.dp, 12.dp, 0.dp).heightIn(min = 56.dp)) {
                    Text("OK")
                }
            } else Button(m::salvaGruppo, Modifier.fillMaxWidth().padding(12.dp, 8.dp, 12.dp, 0.dp).heightIn(min = 56.dp),
                enabled = pronte.isNotEmpty()) {
                if (!m.pronto) Text("Un momento...") else Text("Salva " + (if (pronte.size == 1) "1 libro" else "${pronte.size} libri") +
                    if (stessa && pronte.isNotEmpty() && m.posizione != SENZA_POSTO) " in ${m.posizione}" else "")
            }
            Row(Modifier.padding(12.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (daSalvare > 0)
                    OutlinedButton(indietro, Modifier.weight(1f)) { Text("Indietro") }
                OutlinedButton({ m.schermata = Schermata.SCANSIONE }, Modifier.weight(1f)) { Text("Scansiona ancora") }
            }
        }
    }
}

/** Tornando da un libro lo si deve rivedere, anche se intanto le righe sopra sono cresciute con i dati trovati. */
private suspend fun LazyListState.mostra(riga: Int) {
    if (riga < 0) return
    withFrameNanos { } // le misure della lista sono quelle di prima finché non è ridisegnata
    withFrameNanos { }
    val vista = layoutInfo
    val r = vista.visibleItemsInfo.firstOrNull { it.index == riga } ?: return scrollToItem(riga)
    val sotto = r.offset + r.size - vista.viewportEndOffset
    val sopra = r.offset - vista.viewportStartOffset
    if (sotto > 0) scrollBy(sotto.toFloat()) else if (sopra < 0) scrollBy(sopra.toFloat())
}

private fun inCatalogo(esito: Esito): Libro? = when (esito) {
    is Esito.Presente -> esito.libro
    is Esito.Associato -> esito.libro
    else -> null
}

/** Il titolo che il libro avrà in catalogo. */
private fun titolo(b: Bozza, esito: Esito) = inCatalogo(esito)?.let { conDatiScelti(it, b).titolo } ?: when {
    b.titolo.isNotBlank() -> b.titolo
    b.isbn.isNotEmpty() -> b.isbn
    else -> "Libro senza ISBN"
}

private fun descrivi(b: Bozza, esito: Esito): String = when (esito) {
    Esito.Nuovo -> "Libro nuovo"
    is Esito.Associato, is Esito.Presente -> {
        val cambia = listOfNotNull("aggiungo l'ISBN".takeIf { esito is Esito.Associato && b.isbn.isNotEmpty() },
            "aggiorno i dati".takeIf { inCatalogo(esito)!!.let { conDatiScelti(it, b) != it } })
        "Già in catalogo" + if (cambia.isEmpty()) "" else ", " + cambia.joinToString(" e ")
    }
    is Esito.Dubbio -> "Forse c'è già: tocca per scegliere"
    Esito.SenzaTitolo -> when (b.stato) {
        Stato.SENZA_RETE -> "Senza rete: cerco i dati appena torna"
        Stato.NON_RISPONDE -> "I cataloghi non rispondono: riprovo da sola"
        Stato.TROPPE_RICHIESTE -> "Troppe ricerche in poco tempo: riprovo da sola"
        else -> "Non trovato: tocca per scrivere il titolo"
    }
    Esito.InCorso -> "Cerco i dati..."
}

/** Dove andrà il libro salvando, su una riga sua. */
@Composable
private fun Destinazione(b: Bozza, esito: Esito, delGruppo: String) {
    val dove = posizioneFinale(b, esito, delGruppo)
    when (esito) {
        Esito.Nuovo -> Ricollocazione(null, dove)
        is Esito.Associato -> Ricollocazione(esito.libro.posizione, dove)
        is Esito.Presente -> Ricollocazione(esito.libro.posizione, dove)
        else -> {}
    }
}

/** Verde: posto di un libro nuovo. Arancione: il libro si sposta. Grigio: resta dov'è. */
@Composable
fun Ricollocazione(da: String?, a: String) {
    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        when (da) {
            null -> Etichetta("Lo metto in ", a, Color(0xFFC8E6C9), Color(0xFF1B5E20))
            a -> Etichetta("Resta in ", a, Color(0xFFE0E0E0), Color(0xFF424242))
            else -> {
                Etichetta("Ora è in ", da, Color(0xFFE0E0E0), Color(0xFF424242))
                Text("→", fontWeight = FontWeight.Bold)
                Etichetta("Lo sposto in ", a, Color(0xFFFFB74D), Color(0xFF3E2000))
            }
        }
    }
}

@Composable
private fun Etichetta(testo: String, sigla: String, sfondo: Color, colore: Color) =
    Surface(color = sfondo, contentColor = colore, shape = MaterialTheme.shapes.small) {
        Text(buildAnnotatedString {
            append(testo)
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(sigla) }
        }, Modifier.padding(8.dp, 4.dp), softWrap = false)
    }

/** Un libro del gruppo: scelta fra quelli già in catalogo, dati e posizione. */
@Composable
fun SchermataLibro(m: Modello) {
    val b = m.bozze.firstOrNull { it.id == m.aperta }
    if (b == null) {
        LaunchedEffect(Unit) { m.schermata = Schermata.GRUPPO }
        return
    }
    val esito = esiti(m)[b.id] ?: Esito.InCorso
    val inCatalogo = esito is Esito.Presente || esito is Esito.Associato
    // Se i campi c'erano all'apertura restano: scrivendo il titolo il libro può risultare già in catalogo.
    var campi by remember(b.id) { mutableStateOf(!inCatalogo) }
    if (!inCatalogo) campi = true
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(titolo(b, esito), style = MaterialTheme.typography.titleLarge)
            Text(if (b.isbn.isEmpty()) "Senza ISBN" else "ISBN ${b.isbn}")
            when (esito) {
                is Esito.Presente -> {
                    InCatalogo("È già in catalogo:", esito.libro)
                    if (b.scelta != null) SceltaDati(m, b, esito.libro)
                    OutlinedButton({ m.modifica(b.id) { it.copy(scelta = Bozza.NUOVO, usaDati = false) } }) { Text("È un'altra copia") }
                }
                is Esito.Associato -> {
                    InCatalogo(if (b.isbn.isEmpty()) "È questo, già in catalogo:" else "È questo, già in catalogo senza ISBN:", esito.libro)
                    SceltaDati(m, b, esito.libro)
                    OutlinedButton({ m.modifica(b.id) { it.copy(scelta = Bozza.NUOVO, usaDati = false) } }) { Text("No, è un libro nuovo") }
                }
                is Esito.Dubbio -> {
                    Text(if (esito.candidati.size == 1) "È questo, già in catalogo?" else "È uno di questi, già in catalogo?",
                        fontWeight = FontWeight.Bold)
                    esito.candidati.forEach { l ->
                        fun scegli(dati: Boolean) = m.modifica(b.id) { it.copy(scelta = l.id, usaDati = dati) }
                        Differenze(l, b) {
                            if (confronta(l, b).any { it.diverso }) {
                                OutlinedButton({ scegli(false) }, Modifier.fillMaxWidth()) { Text("Sì, tieni i dati del catalogo") }
                                OutlinedButton({ scegli(true) }, Modifier.fillMaxWidth()) { Text("Sì, usa i dati ${origine(b)}") }
                            } else OutlinedButton({ scegli(false) }, Modifier.fillMaxWidth()) { Text("Sì, è questo") }
                        }
                    }
                    OutlinedButton({ m.modifica(b.id) { it.copy(scelta = Bozza.NUOVO) } }, Modifier.fillMaxWidth()) {
                        Text("No, è un libro nuovo", Modifier.fillMaxWidth())
                    }
                }
                Esito.InCorso -> Text("Cerco i dati...")
                Esito.SenzaTitolo -> if (b.stato.inSospeso) {
                    Text(when (b.stato) {
                        Stato.SENZA_RETE -> "Manca la rete."
                        Stato.TROPPE_RICHIESTE -> "I cataloghi hanno ricevuto troppe ricerche in poco tempo e chiedono di aspettare."
                        else -> "I cataloghi non rispondono."
                    } + " Puoi lasciarlo nella lista, l'app riprova da sola, oppure scrivere tu i dati.")
                    OutlinedButton({ m.riprova(b.id) }) { Text("Riprova ora") }
                } else if (b.isbn.isNotEmpty()) Text("Non trovato nei cataloghi: scrivi tu i dati. Basta il titolo.")
                else Text("Basta il titolo, il resto è facoltativo.")
                Esito.Nuovo -> {}
            }
            if (b.scelta != null) TextButton({ m.modifica(b.id) { it.copy(scelta = null, usaDati = false) } }) { Text("Cambia scelta") }
            if (campi) {
                if (inCatalogo) Text(if (b.usaDati) "In catalogo vanno i dati scritti qui sotto."
                    else "Titolo, autore ed editore restano quelli del catalogo.")
                Campo("Titolo", b.titolo) { v -> m.modifica(b.id) { it.copy(titolo = v) } }
                Campo("Autore (cognome e nome)", b.autore) { v -> m.modifica(b.id) { it.copy(autore = v) } }
                Campo("Editore", b.editore) { v -> m.modifica(b.id) { it.copy(editore = v) } }
                Campo("Categoria", b.categoria) { v -> m.modifica(b.id) { it.copy(categoria = v) } }
            }
            SceltaPosizione(m, "Posizione", b.posizione, true, Modifier) { p -> m.modifica(b.id) { it.copy(posizione = p) } }
            Destinazione(b, esito, m.posizione)
            TextButton({ m.togli(setOf(b.id)) }) { Text("Togli dalla lista") }
        }
        Button({ m.schermata = Schermata.GRUPPO }, Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 52.dp)) {
            Text("Torna alla lista")
        }
    }
}

private fun origine(b: Bozza) = if (b.stato == Stato.TROVATO) "della scansione" else "scritti da te"

/** Per un libro riconosciuto: che cosa cambia rispetto al catalogo e quali dati tenere. */
@Composable
private fun SceltaDati(m: Modello, b: Bozza, l: Libro) {
    if (confronta(l, b).none { it.diverso }) return
    Differenze(l, b) {
        Text("Quali dati tengo?", fontWeight = FontWeight.Bold)
        Column(Modifier.selectableGroup()) {
            listOf(false to "Quelli del catalogo", true to "Quelli ${origine(b)}").forEach { (usa, testo) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(b.usaDati == usa, role = Role.RadioButton) { m.modifica(b.id) { it.copy(usaDati = usa) } },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RadioButton(b.usaDati == usa, null)
                    Text(testo)
                }
            }
        }
    }
}

/** I dati in catalogo accanto a quelli della bozza, con le parole diverse evidenziate; sotto, la scelta. */
@Composable
private fun Differenze(l: Libro, b: Bozza, scelta: @Composable ColumnScope.() -> Unit) =
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            confronta(l, b).forEach { c ->
                if (c.diverso) Column {
                    Text(c.nome, style = MaterialTheme.typography.labelLarge)
                    Text(evidenziate("Catalogo: ", c.catalogo, c.nuovo))
                    Text(evidenziate(if (b.stato == Stato.TROVATO) "Scansione: " else "Scritto da te: ", c.nuovo, c.catalogo))
                } else if (c.catalogo.isNotEmpty()) Text("${c.nome}: ${c.catalogo}")
            }
            Text("Posizione: ${l.posizione}")
            scelta()
        }
    }

private fun evidenziate(inizio: String, testo: String, altro: String) = buildAnnotatedString {
    append(inizio)
    val diverso = SpanStyle(background = Color(0xFFFFD54F), color = Color(0xFF3E2000), fontWeight = FontWeight.Bold)
    if (testo.isEmpty()) withStyle(diverso) { append("(vuoto)") }
    paroleDiverse(testo, altro).forEachIndexed { i, (parola, evidenzia) ->
        if (i > 0) append(" ")
        if (evidenzia) withStyle(diverso) { append(parola) } else append(parola)
    }
}

@Composable
private fun InCatalogo(testo: String, l: Libro) {
    Text(testo, fontWeight = FontWeight.Bold)
    Text(riga(l))
}

private fun riga(l: Libro) = listOf(l.titolo, l.autore, l.editore, l.posizione).filter { it.isNotEmpty() }.joinToString(" · ")

@Composable
private fun Campo(nome: String, valore: String, cambia: (String) -> Unit) {
    // Copia locale: scrivendo in fretta il cursore non salta.
    var testo by remember { mutableStateOf(valore) }
    LaunchedEffect(valore) { if (valore != testo) testo = valore }
    OutlinedTextField(testo, { testo = it; cambia(it) }, Modifier.fillMaxWidth(), label = { Text(nome) })
}

/** Luogo, ripiano e fila. Con [comeGruppo], null vuol dire la posizione del gruppo. */
@Composable
fun SceltaPosizione(m: Modello, titolo: String, valore: String?, comeGruppo: Boolean,
                            dove: Modifier = Modifier.padding(horizontal = 12.dp), scegli: (String?) -> Unit) {
    var nuova by remember { mutableStateOf(false) }
    val luoghi = m.posizioni.filter { it.tipo == "luogo" }
    val attuale = valore ?: m.posizione
    val (luogo, fila, ripiano) = scomponi(attuale, m.posizioni) ?: Posto(SENZA_POSTO, "", "")
    fun componi(l: String, f: String, r: String) = scegli(if (haRipiani(l)) l + f + r else l)
    Column(dove) {
        Text("$titolo: $attuale", fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Menu(if (valore == null) "Come la lista" else luogo, buildList {
                if (comeGruppo) add("Come la lista" to { scegli(null) })
                luoghi.forEach { p -> add("${p.sigla} – ${p.descrizione}" to { componi(p.sigla, "", "") }) }
                add("Nuova posizione..." to { nuova = true })
            })
            if (valore != null && haRipiani(luogo)) {
                fun voci(tipo: String, vuoto: String, cambia: (String) -> Unit) = listOf(vuoto to { cambia("") }) +
                    m.posizioni.filter { it.tipo == tipo }.map { p -> "${p.sigla} – ${p.descrizione}" to { cambia(p.sigla) } }
                Menu(ripiano.ifEmpty { "Ripiano" }, voci("ripiano", "Nessun ripiano") { componi(luogo, fila, it) })
                Menu(fila.ifEmpty { "Prima fila" }, voci("fila", "Prima fila") { componi(luogo, it, ripiano) })
            }
        }
    }
    if (nuova) NuovaPosizione(m, { nuova = false }) { nuova = false; scegli(it) }
}

@Composable
fun NuovaPosizione(m: Modello, chiudi: () -> Unit, creata: (String) -> Unit) {
    var sigla by remember { mutableStateOf("") }
    var descrizione by remember { mutableStateOf("") }
    val problema = if (sigla.isBlank()) null else problemaSigla(sigla.trim(), m.posizioni)
    AlertDialog(chiudi, title = { Text("Nuova posizione") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(sigla, { sigla = it }, singleLine = true, isError = problema != null,
                    label = { Text("Sigla") }, supportingText = {
                        Text(problema ?: "Breve, per esempio SO o BOX23. Se finisce con un numero non ha ripiani.")
                    })
                OutlinedTextField(descrizione, { descrizione = it }, singleLine = true, label = { Text("Dov'è") })
            }
        },
        confirmButton = {
            TextButton({ m.creaPosizione(sigla.trim(), descrizione); creata(sigla.trim()) },
                enabled = sigla.isNotBlank() && problema == null && descrizione.isNotBlank()) { Text("Crea") }
        },
        dismissButton = { TextButton(chiudi) { Text("Annulla") } })
}
