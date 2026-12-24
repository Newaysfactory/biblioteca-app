package arca.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
        Text(if (m.piuLibri) "Foto di più libri" else "Inquadra il codice a barre sul retro del libro",
            Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.titleMedium)
        if (m.piuLibri) Text("1. Metti i libri uno accanto all'altro, con i codici a barre in vista.\n" +
            "2. Inquadrali tutti da vicino e tocca Scatta.\n" +
            "3. Controlla quali codici sono stati letti e conferma i libri.",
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
                OutlinedButton({ aMano = true }, Modifier.weight(1f)) { Text("Scrivi l'ISBN") }
                OutlinedButton({ cambiaModo(true) }, Modifier.weight(1f)) { Text("Foto di più libri") }
            }
        }
        Row(Modifier.padding(horizontal = 12.dp)) {
            if (m.piuLibri) TextButton({ cambiaModo(false) }, enabled = !m.leggoFoto) { Text("Un libro alla volta") }
            Spacer(Modifier.weight(1f))
            TextButton({ m.schermata = Schermata.ELENCO }) { Text("Chiudi") }
        }
    }
    if (aMano) IsbnAMano({ aMano = false }) { aMano = false; m.scansionati(listOf(it)) }
}

/** Legge un codice alla volta dal vivo oppure, con [foto], scatta soltanto: accende solo ciò che serve. */
@Composable
private fun Fotocamera(m: Modello, foto: Boolean, scattata: () -> Unit, pronta: ((() -> Unit)?) -> Unit) {
    val contesto = LocalContext.current
    val ciclo = LocalLifecycleOwner.current
    val esecutore = remember { ContextCompat.getMainExecutor(contesto) }
    val lettore = remember { LettoreDalVivo { m.scansionati(listOf(it)) } }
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
    AndroidView({ PreviewView(it).apply { controller = controllo } }, Modifier.fillMaxSize())
}

@Composable
private fun IsbnAMano(chiudi: () -> Unit, conferma: (String) -> Unit) {
    var testo by remember { mutableStateOf("") }
    val isbn = Isbn.normalizza(testo)
    AlertDialog(chiudi, title = { Text("ISBN") },
        text = {
            OutlinedTextField(testo, { testo = it }, singleLine = true, isError = testo.length >= 10 && isbn == null,
                supportingText = { Text("10 o 13 cifre, i trattini non contano") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
        },
        confirmButton = { TextButton({ conferma(isbn!!) }, enabled = isbn != null) { Text("Cerca") } },
        dismissButton = { TextButton(chiudi) { Text("Annulla") } })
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
            Button({ m.scansionati(foto.codici.map { it.isbn }); m.foto = null }, Modifier.weight(1f),
                enabled = foto.codici.isNotEmpty()) { Text("Continua") }
        }
    }
}

@Composable
fun SchermataBozze(m: Modello) {
    Column(Modifier.fillMaxSize()) {
        Text("Da confermare: ${m.bozze.size}", Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.titleLarge)
        SceltaPosizione(m)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(m.bozze, key = { it.isbn }) { SchedaBozza(m, it) }
        }
        val sicure = remember(m.bozze, m.indice) { m.sicure() }
        if (sicure.size > 1) Button({ sicure.forEach(m::aggiungi) }, Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Text("Aggiungi i ${sicure.size} senza dubbi in ${m.posizione}")
        }
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ m.schermata = Schermata.ELENCO }, Modifier.weight(1f)) { Text("Elenco") }
            Button({ m.schermata = Schermata.SCANSIONE }, Modifier.weight(1f)) { Text("Scansiona ancora") }
        }
    }
}

@Composable
private fun SchedaBozza(m: Modello, b: Bozza) {
    val presente = m.giaPresente(b)
    val simili = remember(b.titolo, b.autore, m.indice) {
        if (presente == null) m.indice.simili(b.titolo, b.autore) else emptyList()
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(b.isbn + when (b.stato) {
                Stato.DA_CERCARE, Stato.CERCO -> " · cerco i dati..."
                Stato.TROVATO -> ""
                Stato.NON_TROVATO -> " · non trovato, scrivi tu i dati"
                Stato.SENZA_RETE -> " · cataloghi non raggiungibili"
            }, style = MaterialTheme.typography.labelLarge)
            if (b.stato == Stato.SENZA_RETE) {
                Text("Puoi lasciarlo qui: i dati si cercano quando torna la rete.")
                TextButton(m::cercaBozze) { Text("Riprova ora") }
            }
            if (presente != null) {
                Text("Ce l'hai già: «${presente.titolo}», posizione ${presente.posizione}", fontWeight = FontWeight.Bold)
            }
            if (simili.isNotEmpty()) {
                Text("È uno di questi, già in catalogo senza ISBN?", fontWeight = FontWeight.Bold)
                simili.forEach { l ->
                    OutlinedButton({ m.completa(b, l) }, Modifier.fillMaxWidth()) {
                        Text("Sì: ${l.titolo} · ${l.autore} · ${l.editore} · ${l.posizione}" +
                            (m.posizionePer(l)?.let { " → $it" } ?: ""))
                    }
                }
            }
            Campo("Titolo", b.titolo) { v -> m.modifica(b.isbn) { it.copy(titolo = v) } }
            Campo("Autore", b.autore) { v -> m.modifica(b.isbn) { it.copy(autore = v) } }
            Campo("Editore", b.editore) { v -> m.modifica(b.isbn) { it.copy(editore = v) } }
            Campo("Categoria", b.categoria) { v -> m.modifica(b.isbn) { it.copy(categoria = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ m.scarta(b.isbn) }) { Text("Scarta") }
                Spacer(Modifier.weight(1f))
                Button({ m.aggiungi(b) }, enabled = b.titolo.isNotBlank()) {
                    Text(when {
                        presente != null -> "Aggiungi un'altra copia"
                        simili.isNotEmpty() -> "No, aggiungi nuovo"
                        else -> "Aggiungi in ${m.posizione}"
                    })
                }
            }
        }
    }
}

@Composable
private fun Campo(nome: String, valore: String, cambia: (String) -> Unit) {
    // Copia locale: scrivendo in fretta il cursore non salta.
    var testo by remember { mutableStateOf(valore) }
    LaunchedEffect(valore) { if (valore != testo) testo = valore }
    OutlinedTextField(testo, { testo = it; cambia(it) }, Modifier.fillMaxWidth(), label = { Text(nome) })
}

@Composable
private fun SceltaPosizione(m: Modello) {
    val luoghi = m.posizioni.filter { it.tipo == "luogo" }
    val luogo = luoghi.filter { m.posizione.startsWith(it.sigla) }.maxByOrNull { it.sigla.length }?.sigla ?: SENZA_POSTO
    val resto = m.posizione.removePrefix(luogo)
    val fila = resto.takeWhile { it == '/' }
    val ripiano = resto.removePrefix(fila)
    fun scegli(l: String, f: String, r: String) = m.scegliPosizione(if (haRipiani(l)) l + f + r else l)
    Column(Modifier.padding(horizontal = 12.dp)) {
        Text("Dove li metti: ${m.posizione}", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Menu(luogo, luoghi.map { it.sigla to "${it.sigla} – ${it.descrizione}" }) { scegli(it, fila, ripiano) }
            if (haRipiani(luogo)) {
                fun voci(tipo: String, vuoto: String) = listOf("" to vuoto) +
                    m.posizioni.filter { it.tipo == tipo }.map { it.sigla to "${it.sigla} – ${it.descrizione}" }
                Menu(ripiano.ifEmpty { "Ripiano" }, voci("ripiano", "Nessun ripiano")) { scegli(luogo, fila, it) }
                Menu(fila.ifEmpty { "Prima fila" }, voci("fila", "Prima fila")) { scegli(luogo, it, ripiano) }
            }
        }
    }
}

@Composable
private fun Menu(etichetta: String, voci: List<Pair<String, String>>, scegli: (String) -> Unit) {
    var aperto by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ aperto = true }) { Text("$etichetta ▾") }
        DropdownMenu(aperto, { aperto = false }) {
            voci.forEach { (valore, testo) ->
                DropdownMenuItem({ Text(testo) }, { aperto = false; scegli(valore) })
            }
        }
    }
}
