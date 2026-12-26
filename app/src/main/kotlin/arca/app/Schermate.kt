package arca.app

import android.Manifest
import android.content.pm.PackageManager
import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import arca.core.*

@Composable
fun SchermataScansione(m: Modello, g: Guscio) {
    val contesto = LocalContext.current
    var permesso by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(contesto, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED)
    }
    val chiedi = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permesso = it }
    var aMano by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!permesso) chiedi.launch(Manifest.permission.CAMERA) }

    Column(Modifier.fillMaxSize()) {
        InBiblioteca(g)
        Text("Inquadra i codici a barre, un libro dopo l'altro", Modifier.padding(16.dp, 12.dp),
            style = MaterialTheme.typography.titleMedium)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                aMano -> {} // fotocamera spenta mentre si scrive
                permesso -> Fotocamera(m)
                else -> Button({ chiedi.launch(Manifest.permission.CAMERA) }) { Text("Consenti la fotocamera") }
            }
        }
        val aPosto = giaAPosto(m)
        val ultima = m.bozze.firstOrNull()
        val inCatalogo = ultima?.takeIf { it.id in aPosto }?.let { b -> m.indice.conIsbn(b.isbn).singleOrNull() }
        Text(m.avviso ?: when {
            ultima == null -> "Nessun libro nella lista"
            inCatalogo != null -> "✓ Già a posto in ${inCatalogo.posizione}: ${inCatalogo.titolo}"
            ultima.titolo.isNotBlank() -> "✓ ${ultima.titolo}"
            ultima.stato == Stato.CERCO -> "✓ ${ultima.isbn}, cerco i dati..."
            else -> "✓ ${ultima.isbn}"
        }, Modifier.padding(16.dp, 8.dp, 16.dp, 0.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        OutlinedButton({ aMano = true }, Modifier.fillMaxWidth().padding(12.dp, 8.dp, 12.dp, 0.dp)) { Text("Scrivi a mano") }
        if (m.bozze.isNotEmpty()) Button({ m.schermata = Schermata.GRUPPO },
            Modifier.fillMaxWidth().padding(12.dp, 8.dp, 12.dp, 0.dp).heightIn(min = 52.dp)) {
            val daSalvare = m.bozze.size - aPosto.size
            Text(if (daSalvare == 0) "Vedi la lista (${m.bozze.size})" else "Controlla e salva ($daSalvare)")
        }
        TextButton({ m.schermata = Schermata.ELENCO }, Modifier.align(Alignment.End).padding(horizontal = 12.dp)) { Text("Chiudi") }
    }
    if (aMano) IsbnAMano({ aMano = false }, { aMano = false; m.nuovoSenzaIsbn() }) {
        aMano = false
        m.scansionati(listOf(it))
    }
}

/** Legge i codici dal vivo, uno alla volta. */
@Composable
private fun Fotocamera(m: Modello) {
    val contesto = LocalContext.current
    val ciclo = LocalLifecycleOwner.current
    val esecutore = remember { ContextCompat.getMainExecutor(contesto) }
    val lettore = remember { LettoreDalVivo { if (m.scansionati(listOf(it)) > 0) vibra(contesto) } }
    val controllo = remember {
        LifecycleCameraController(contesto).apply {
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            imageAnalysisResolutionSelector = ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            setImageAnalysisAnalyzer(esecutore, lettore)
        }
    }
    DisposableEffect(ciclo) {
        controllo.bindToLifecycle(ciclo)
        onDispose {
            controllo.clearImageAnalysisAnalyzer()
            controllo.unbind()
            lettore.close()
        }
    }
    AndroidView({
        PreviewView(it).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE // altrimenti può uscire dal riquadro
            controller = controllo
        }
    }, Modifier.fillMaxSize().clipToBounds())
}

@Composable
private fun IsbnAMano(chiudi: () -> Unit, senza: () -> Unit, conferma: (String) -> Unit) {
    var testo by remember { mutableStateOf("") }
    val isbn = Isbn.normalizza(testo)
    AlertDialog(chiudi, title = { Text("ISBN") },
        text = {
            Column {
                OutlinedTextField(testo, { testo = it }, singleLine = true, isError = testo.length >= 10 && isbn == null,
                    supportingText = { Text("10 o 13 cifre, i trattini non contano") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
                TextButton(senza) { Text("Il libro non ha l'ISBN") }
            }
        },
        confirmButton = { TextButton({ conferma(isbn!!) }, enabled = isbn != null) { Text("Cerca") } },
        dismissButton = { TextButton(chiudi) { Text("Annulla") } })
}

private fun vibra(contesto: Context) {
    contesto.getSystemService(Vibrator::class.java)
        ?.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
}
