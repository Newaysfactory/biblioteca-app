package arca.app

import android.Manifest
import android.content.pm.PackageManager
import android.content.Context
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import arca.core.*
import java.io.File

@Composable
fun SchermataScansione(m: Modello) {
    val contesto = LocalContext.current
    var permesso by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(contesto, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED)
    }
    val chiedi = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permesso = it }
    val galleria = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) m.leggiFoto(uri)
    }
    var aMano by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!permesso) chiedi.launch(Manifest.permission.CAMERA) }

    var scatta by remember { mutableStateOf<(() -> Unit)?>(null) } // null finché la fotocamera non è pronta
    var scatto by remember { mutableStateOf(false) }
    fun cambiaModo(piu: Boolean) {
        scatto = false
        m.problemaFoto = null
        m.piuLibri = piu
    }
    BackHandler(m.piuLibri) { cambiaModo(false) }

    Column(Modifier.fillMaxSize()) {
        Text(if (m.piuLibri) "Foto di più libri" else "Inquadra i codici a barre, un libro dopo l'altro",
            Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.titleMedium)
        if (m.piuLibri) Text("1. Metti i libri uno accanto all'altro, con i codici a barre in vista.\n" +
            "2. Inquadrali tutti da vicino e tocca Scatta.\n" +
            "3. Controlla quali codici sono stati letti e aggiungi i libri alla lista.",
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                m.leggoFoto -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text("Cerco i codici nella foto...", Modifier.padding(16.dp))
                }
                aMano -> {} // fotocamera spenta mentre si scrive
                permesso -> key(m.piuLibri) { Fotocamera(m, m.piuLibri, { scatto = false }) { scatta = it } }
                else -> Button({ chiedi.launch(Manifest.permission.CAMERA) }) { Text("Consenti la fotocamera") }
            }
        }
        val aPosto = giaAPosto(m)
        if (!m.piuLibri) {
            val ultima = m.bozze.firstOrNull()
            val inCatalogo = ultima?.takeIf { it.id in aPosto }?.let { b -> m.indice.conIsbn(b.isbn).singleOrNull() }
            Text(m.avviso ?: when {
                ultima == null -> "Nessun libro nella lista"
                inCatalogo != null -> "✓ Già a posto in ${inCatalogo.posizione}: ${inCatalogo.titolo}"
                ultima.titolo.isNotBlank() -> "✓ ${ultima.titolo}"
                ultima.stato == Stato.CERCO -> "✓ ${ultima.isbn}, cerco i dati..."
                else -> "✓ ${ultima.isbn}"
            }, Modifier.padding(16.dp, 8.dp, 16.dp, 0.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        m.problemaFoto?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
        Row(Modifier.padding(12.dp, 8.dp, 12.dp, 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (m.piuLibri) {
                Button({ scatto = true; scatta?.invoke() }, Modifier.weight(1f),
                    enabled = scatta != null && !scatto && !m.leggoFoto) {
                    Text(if (scatto) "Tieni fermo..." else "Scatta")
                }
                OutlinedButton({ galleria.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = !scatto && !m.leggoFoto) { Text("Galleria") }
            } else {
                OutlinedButton({ aMano = true }, Modifier.weight(1f)) { Text("Scrivi a mano") }
                OutlinedButton({ cambiaModo(true) }, Modifier.weight(1f)) { Text("Foto di più libri") }
            }
        }
        if (!m.piuLibri && m.bozze.isNotEmpty()) Button({ m.schermata = Schermata.GRUPPO },
            Modifier.fillMaxWidth().padding(12.dp, 8.dp, 12.dp, 0.dp).heightIn(min = 52.dp)) {
            val daSalvare = m.bozze.size - aPosto.size
            Text(if (daSalvare == 0) "Vedi la lista (${m.bozze.size})" else "Controlla e salva ($daSalvare)")
        }
        Row(Modifier.padding(horizontal = 12.dp)) {
            if (m.piuLibri) TextButton({ cambiaModo(false) }, enabled = !m.leggoFoto) { Text("Un libro alla volta") }
            Spacer(Modifier.weight(1f))
            TextButton({ m.schermata = Schermata.ELENCO }) { Text("Chiudi") }
        }
    }
    if (aMano) IsbnAMano({ aMano = false }, { aMano = false; m.nuovoSenzaIsbn() }) {
        aMano = false
        m.scansionati(listOf(it))
    }
}

/** Legge un codice alla volta dal vivo oppure, con [foto], scatta soltanto: accende solo ciò che serve. */
@Composable
private fun Fotocamera(m: Modello, foto: Boolean, scattata: () -> Unit, pronta: ((() -> Unit)?) -> Unit) {
    val contesto = LocalContext.current
    val ciclo = LocalLifecycleOwner.current
    val esecutore = remember { ContextCompat.getMainExecutor(contesto) }
    val lettore = remember { LettoreDalVivo { if (m.scansionati(listOf(it)) > 0) vibra(contesto) } }
    val controllo = remember {
        LifecycleCameraController(contesto).apply {
            setEnabledUseCases(if (foto) CameraController.IMAGE_CAPTURE else CameraController.IMAGE_ANALYSIS)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            imageAnalysisResolutionSelector = ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            if (!foto) setImageAnalysisAnalyzer(esecutore, lettore)
        }
    }
    DisposableEffect(ciclo) {
        var chiusa = false
        fun scatta() {
            val file = File(contesto.cacheDir, "foto.jpg")
            controllo.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), esecutore,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                        scattata()
                        if (!chiusa) m.leggiFoto(Uri.fromFile(file))
                    }
                    override fun onError(e: ImageCaptureException) {
                        scattata()
                        if (!chiusa) m.problemaFoto = "Foto non riuscita: ${e.message}"
                    }
                })
        }
        controllo.bindToLifecycle(ciclo)
        controllo.initializationFuture.addListener({ if (!chiusa) pronta(::scatta) }, esecutore)
        onDispose {
            chiusa = true
            pronta(null)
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

@Composable
fun SchermataFoto(m: Modello) {
    val foto = m.foto ?: return
    Column(Modifier.fillMaxSize()) {
        Text("Codici letti: ${foto.codici.size}", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
        Text("Se un libro non ha il riquadro verde, il suo codice non è stato letto: scansionalo da solo.",
            Modifier.padding(horizontal = 16.dp))
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            val proporzioni = foto.immagine.width.toFloat() / foto.immagine.height
            Box(Modifier.aspectRatio(proporzioni)) {
                Image(foto.immagine.asImageBitmap(), null, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    val k = size.width / foto.immagine.width
                    foto.codici.forEach { c ->
                        drawRect(Color(0xFF00C853), Offset(c.dove.left * k, c.dove.top * k),
                            androidx.compose.ui.geometry.Size(c.dove.width() * k, c.dove.height() * k),
                            style = Stroke(4.dp.toPx()))
                    }
                }
            }
        }
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ m.foto = null; m.schermata = Schermata.SCANSIONE }, Modifier.weight(1f)) { Text("Rifai") }
            Button({ m.scansionati(foto.codici.map { it.isbn }); m.foto = null; m.schermata = Schermata.GRUPPO }, Modifier.weight(1f),
                enabled = foto.codici.isNotEmpty()) { Text("Continua") }
        }
    }
}
