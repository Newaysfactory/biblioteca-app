package arca.app

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import arca.core.*
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val guscio by viewModels<Guscio>()

    /** Il modello della biblioteca in uso. Ognuna ha il suo e lo conserva: tornandoci si ritrova com'era. */
    fun modello(id: String = guscio.attiva!!.id): Modello = ViewModelProvider(this, viewModelFactory {
        initializer { Modello(application, Servizi.di(application).spazio(id)!!) }
    })["biblioteca $id", Modello::class.java]

    /** Carattere grande: s'ingrandisce tutta l'app, finestre comprese, oltre alla misura scelta nel telefono. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        if (Aspetto.grande(base)) applyOverrideConfiguration(Configuration().apply {
            fontScale = 0f // non impostato: resta quello del telefono
            densityDpi = (base.resources.configuration.densityDpi * Aspetto.INGRANDIMENTO).roundToInt()
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(lightColorScheme(primary = Color(0xFF5D4037), secondaryContainer = Color(0xFFEFE3DC),
                primaryContainer = Color(0xFFFFE0B2))) {
                Surface(Modifier.fillMaxSize()) {
                    val id = guscio.attiva?.id
                    if (id == null || guscio.aggiungo) SchermataNuovaBiblioteca(guscio)
                    else key(id) { App(remember { modello(id) }, guscio) }
                }
            }
        }
    }
}

@Composable
fun App(m: Modello, g: Guscio) {
    DisposableEffect(m) {
        m.entra()
        onDispose(m::esci)
    }
    BackHandler(m.schermata != Schermata.ELENCO && m.schermata != Schermata.CHIAVE) {
        m.schermata = when (m.schermata) {
            Schermata.LIBRO -> Schermata.GRUPPO
            else -> Schermata.ELENCO
        }
    }
    val tastiera = LocalSoftwareKeyboardController.current
    LaunchedEffect(m.schermata) { tastiera?.hide() }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        when (m.schermata) {
            Schermata.CHIAVE -> SchermataChiave(m, g)
            Schermata.ELENCO -> SchermataElenco(m, g)
            Schermata.SCANSIONE -> SchermataScansione(m, g)
            Schermata.GRUPPO -> SchermataGruppo(m, g)
            Schermata.LIBRO -> SchermataLibro(m)
            Schermata.MODIFICA -> SchermataModifica(m)
            Schermata.IMPOSTAZIONI -> SchermataImpostazioni(m, g)
        }
        if (m.finestraAggiornamento) FinestraAggiornamento(m)
    }
}

@Composable
fun SchermataChiave(m: Modello, g: Guscio) {
    var testo by remember { mutableStateOf("") }
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CambiaBiblioteca(m, g)
        Text("Biblioteca", style = MaterialTheme.typography.headlineMedium)
        Text("Incolla la chiave di accesso GitHub di questo telefono. Deve valere solo per il repository " +
            "${m.repo}, con permesso Contents: Read and write.")
        CampoChiave(testo) { testo = it }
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
fun Versione(dove: Modifier = Modifier) =
    Text("Versione ${BuildConfig.VERSION_NAME}", dove, style = MaterialTheme.typography.bodySmall)

/** Barra scura in basso: conferma di ciò che è appena successo. */
@Composable
fun AvvisoAnnulla(m: Modello) {
    val a = m.annullabile ?: return
    Surface(color = MaterialTheme.colorScheme.inverseSurface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(a.testo, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            val colori = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inverseOnSurface)
            TextButton(m::annulla, colors = colori) { Text("Annulla", fontWeight = FontWeight.Bold) }
            TextButton({ m.annullabile = null }, colors = colori) { Text("OK") }
        }
    }
}

@Composable
fun Avviso(testo: String, bottone: String, azione: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(testo, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(azione) { Text(bottone) }
        }
    }
}

/** "M/3" -> "Studio, seconda fila, terzo ripiano dall'alto vs basso" */
fun descrivi(codice: String, posizioni: List<Posizione>): String {
    val p = scomponi(codice, posizioni) ?: return "sconosciuta"
    fun descrizione(tipo: String, sigla: String) = posizioni.firstOrNull { it.tipo == tipo && it.sigla == sigla }?.descrizione
    return listOfNotNull(descrizione("luogo", p.luogo), descrizione("fila", p.fila), descrizione("ripiano", p.ripiano))
        .joinToString(", ")
}
