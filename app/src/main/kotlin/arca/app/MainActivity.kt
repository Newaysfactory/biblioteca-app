package arca.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import arca.core.*

class MainActivity : ComponentActivity() {
    private val modello by viewModels<Modello>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(lightColorScheme(primary = Color(0xFF5D4037), secondaryContainer = Color(0xFFEFE3DC),
                primaryContainer = Color(0xFFFFE0B2))) {
                Surface(Modifier.fillMaxSize()) { App(modello) }
            }
        }
    }
}

@Composable
fun App(m: Modello) {
    BackHandler(m.schermata != Schermata.ELENCO && m.schermata != Schermata.CHIAVE) {
        m.schermata = when (m.schermata) {
            Schermata.LIBRO -> Schermata.GRUPPO
            Schermata.FOTO -> Schermata.SCANSIONE
            else -> Schermata.ELENCO
        }
    }
    val tastiera = LocalSoftwareKeyboardController.current
    LaunchedEffect(m.schermata) { tastiera?.hide() }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        when (m.schermata) {
            Schermata.CHIAVE -> SchermataChiave(m)
            Schermata.ELENCO -> SchermataElenco(m)
            Schermata.SCANSIONE -> SchermataScansione(m)
            Schermata.FOTO -> SchermataFoto(m)
            Schermata.GRUPPO -> SchermataGruppo(m)
            Schermata.LIBRO -> SchermataLibro(m)
        }
    }
}

@Composable
fun SchermataChiave(m: Modello) {
    var testo by remember { mutableStateOf("") }
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Biblioteca", style = MaterialTheme.typography.headlineMedium)
        Text("Incolla la chiave di accesso GitHub di questo telefono. Deve valere solo per il repository " +
            "biblioteca-dati, con permesso Contents: Read and write.")
        OutlinedTextField(testo, { testo = it }, Modifier.fillMaxWidth(), label = { Text("Chiave di accesso") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        m.problema?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button({ m.salvaChiave(testo) }, enabled = testo.isNotBlank() && !m.provoChiave) {
                Text(if (m.provoChiave) "Provo..." else "Salva")
            }
            if (m.libri.isNotEmpty()) TextButton({ m.schermata = Schermata.ELENCO }) { Text("Annulla") }
        }
        Versione()
    }
}

@Composable
fun SchermataElenco(m: Modello) {
    var testo by rememberSaveable { mutableStateOf("") }
    var aperto by remember { mutableStateOf<Libro?>(null) }
    // Nuovo a ogni ricerca, così parte dall'inizio: altrimenti resterebbe fermo sul libro che era in cima.
    val elenco = rememberSaveable(testo, saver = LazyListState.Saver) { LazyListState() }
    val trovati = remember(testo, m.indice) { m.indice.cerca(testo) }
    Column(Modifier.fillMaxSize()) {
        m.nuovaVersione?.let { v ->
            Avviso(m.scaricamento?.let { "Scarico la versione ${v.nome}: $it%" } ?: "È disponibile la versione ${v.nome}",
                "Aggiorna", m::installaAggiornamento)
        }
        m.problema?.let { p ->
            Avviso(p, if ("chiave" in p.lowercase()) "Chiave" else "Riprova") {
                if ("chiave" in p.lowercase()) m.schermata = Schermata.CHIAVE else m.sincronizza()
            }
        }
        if (m.inAttesa > 0) Avviso("${m.inAttesa} modifiche da inviare", "Invia", m::sincronizza)
        AvvisoAnnulla(m)
        if (m.bozze.isNotEmpty()) Avviso("${m.bozze.size} libri scansionati da salvare", "Apri") {
            m.schermata = Schermata.GRUPPO
        }
        OutlinedTextField(testo, { testo = it }, Modifier.fillMaxWidth().padding(12.dp, 8.dp), singleLine = true,
            label = { Text("Cerca titolo, autore, editore o posizione") },
            trailingIcon = { if (testo.isNotEmpty()) TextButton({ testo = "" }) { Text("X") } })
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (testo.isBlank()) "${m.libri.size} libri" else "${trovati.size} trovati su ${m.libri.size}",
                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            TextButton(m::sincronizza, enabled = !m.sincronizzo) {
                Text(if (m.sincronizzo) "Aggiorno..." else "Aggiorna")
            }
        }
        if (m.indice.libri.isEmpty() && m.libri.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f), elenco) {
            items(trovati, key = { it.id }) { l ->
                ListItem(
                    headlineContent = { Text(l.titolo) },
                    supportingContent = { Text(listOf(l.autore, l.editore).filter { it.isNotEmpty() }.joinToString(" · ")) },
                    trailingContent = { Text(l.posizione, fontWeight = FontWeight.Bold) },
                    modifier = Modifier.clickable { aperto = l })
                HorizontalDivider()
            }
        }
        Button({ m.piuLibri = false; m.schermata = Schermata.SCANSIONE },
            Modifier.fillMaxWidth().padding(12.dp, 12.dp, 12.dp, 4.dp).height(56.dp)) {
            Text("Scansiona libri")
        }
        Versione(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 4.dp))
    }
    aperto?.let { l ->
        AlertDialog({ aperto = null }, confirmButton = { TextButton({ aperto = null }) { Text("Chiudi") } },
            title = { Text(l.titolo) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dettaglio("Autore", l.autore)
                    Dettaglio("Editore", l.editore)
                    Dettaglio("Posizione", l.posizione + " – " + descrivi(l.posizione, m.posizioni))
                    Dettaglio("Categoria", l.categoria)
                    Dettaglio("ISBN", l.isbn)
                    Dettaglio("Aggiunto il", l.aggiuntoIl)
                }
            })
    }
}

@Composable
private fun Versione(dove: Modifier = Modifier) =
    Text("Versione ${BuildConfig.VERSION_NAME}", dove, style = MaterialTheme.typography.bodySmall)

@Composable
private fun Dettaglio(nome: String, valore: String) {
    if (valore.isNotEmpty()) Text("$nome: $valore")
}

@Composable
fun AvvisoAnnulla(m: Modello) {
    m.annullabile?.let { Avviso(it.testo, "Annulla", m::annulla) }
}

@Composable
private fun Avviso(testo: String, bottone: String, azione: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(testo, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(azione) { Text(bottone) }
        }
    }
}

/** "M/3" -> "Studio Michele, seconda fila, terzo ripiano dall'alto vs basso" */
fun descrivi(codice: String, posizioni: List<Posizione>): String {
    val luogo = posizioni.filter { it.tipo == "luogo" && codice.startsWith(it.sigla) }.maxByOrNull { it.sigla.length }
        ?: return "sconosciuta"
    val resto = codice.removePrefix(luogo.sigla)
    val fila = resto.takeWhile { it == '/' }
    val ripiano = resto.removePrefix(fila)
    return listOfNotNull(luogo.descrizione,
        posizioni.firstOrNull { it.tipo == "fila" && it.sigla == fila }?.descrizione,
        posizioni.firstOrNull { it.tipo == "ripiano" && it.sigla == ripiano }?.descrizione).joinToString(", ")
}
