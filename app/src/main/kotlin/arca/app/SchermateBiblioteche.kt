package arca.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** Primo avvio, oppure una biblioteca in più. */
@Composable
fun SchermataNuovaBiblioteca(g: Guscio) {
    var nome by remember { mutableStateOf("") }
    var repo by remember { mutableStateOf("") }
    var chiave by remember { mutableStateOf("") }
    BackHandler(g.elenco.isNotEmpty()) { g.apriAggiunta(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(if (g.elenco.isEmpty()) "Biblioteca" else "Aggiungi biblioteca", style = MaterialTheme.typography.headlineMedium)
        Text("I libri stanno in un repository GitHub privato. Serve una chiave di accesso che valga solo per quello, " +
            "con permesso Contents: Read and write.")
        OutlinedTextField(nome, { nome = it }, Modifier.fillMaxWidth(), label = { Text("Nome (per esempio Casa)") }, singleLine = true)
        OutlinedTextField(repo, { repo = it }, Modifier.fillMaxWidth(), label = { Text("Repository (proprietario/nome)") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        CampoChiave(chiave) { chiave = it }
        g.problema?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button({ g.aggiungi(nome, repo, chiave) }, enabled = repo.isNotBlank() && chiave.isNotBlank() && !g.provo) {
                Text(if (g.provo) "Provo..." else "Salva")
            }
            if (g.elenco.isNotEmpty()) TextButton({ g.apriAggiunta(false) }) { Text("Annulla") }
        }
        Versione()
    }
    g.daCreare?.let { c ->
        AlertDialog({ g.daCreare = null }, title = { Text("Creare un catalogo vuoto?") },
            text = {
                Text("Nel repository «${repo.trim()}» non c'è ancora un catalogo. Ci metto i due file che servono; il resto non viene toccato." +
                    if (c.pubblico) "\n\nAttenzione: il repository è pubblico, chiunque potrà vedere i libri." else "")
            },
            confirmButton = { TextButton({ g.aggiungi(nome, repo, chiave, crea = true) }) { Text("Crea") } },
            dismissButton = { TextButton({ g.daCreare = null }) { Text("Annulla") } })
    }
}

@Composable
fun CampoChiave(testo: String, cambia: (String) -> Unit) =
    OutlinedTextField(testo, cambia, Modifier.fillMaxWidth(), label = { Text("Chiave di accesso") },
        singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))

/** Quella che si lascia torna all'elenco: al ritorno si riparte da lì. */
private fun passa(m: Modello, g: Guscio, id: String) {
    if (id == g.attiva?.id) return
    if (m.schermata != Schermata.CHIAVE) m.schermata = Schermata.ELENCO
    g.scegli(id)
}

/** Menu per passare da una biblioteca all'altra; con una sola non serve. */
@Composable
fun CambiaBiblioteca(m: Modello, g: Guscio, dove: Modifier = Modifier) {
    if (g.piuDiUna) Menu(g.attiva!!.nome,
        g.elenco.map { r -> (if (r.id == g.attiva?.id) "✓ ${r.nome}" else r.nome) to { passa(m, g, r.id) } } +
            ("Aggiungi biblioteca..." to { g.apriAggiunta(true) }), dove.fillMaxWidth())
}

/** Con più biblioteche, in quale si sta scrivendo. */
@Composable
fun InBiblioteca(g: Guscio) {
    if (g.piuDiUna) Text("Biblioteca: ${g.attiva!!.nome}", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
        style = MaterialTheme.typography.bodySmall)
}

/** Parte delle impostazioni: sotto la biblioteca in uso ci sono il suo stato e che cosa si può farne. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ElencoBiblioteche(m: Modello, g: Guscio) {
    val attiva = g.attiva ?: return
    var rinomino by remember { mutableStateOf(false) }
    var tolgo by remember { mutableStateOf(false) }
    g.elenco.forEach { r ->
        val riga = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        Row(if (g.piuDiUna) riga.selectable(r == attiva, role = Role.RadioButton) { passa(m, g, r.id) } else riga,
            verticalAlignment = Alignment.CenterVertically) {
            if (g.piuDiUna) RadioButton(r == attiva, null, Modifier.padding(end = 12.dp))
            Column {
                Text(r.nome)
                Text(r.repo, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (r == attiva) Column(Modifier.padding(start = if (g.piuDiUna) 32.dp else 0.dp, bottom = 8.dp)) {
            Text(statoDati(m))
            m.scadenzaChiave?.let { Text("La chiave di accesso scade il ${giorno(it)}") }
            FlowRow {
                TextButton(m::sincronizzaOra, enabled = !m.siVedeCheSincronizza) { Text("Sincronizza ora") }
                TextButton({ m.schermata = Schermata.CHIAVE }) { Text("Cambia chiave") }
                TextButton({ rinomino = true }) { Text("Rinomina") }
                TextButton({ tolgo = true }) { Text("Togli dal telefono") }
            }
        }
    }
    OutlinedButton({ g.apriAggiunta(true) }) { Text("Aggiungi biblioteca") }
    if (rinomino) {
        var nome by remember { mutableStateOf(attiva.nome) }
        val problema = g.problemaNome(attiva.id, nome)
        AlertDialog({ rinomino = false }, title = { Text("Rinomina biblioteca") },
            text = {
                OutlinedTextField(nome, { nome = it }, singleLine = true, label = { Text("Nome") }, isError = problema != null,
                    supportingText = { problema?.let { Text(it) } })
            },
            confirmButton = { TextButton({ g.rinomina(attiva.id, nome); rinomino = false }, enabled = problema == null) { Text("Rinomina") } },
            dismissButton = { TextButton({ rinomino = false }) { Text("Annulla") } })
    }
    if (tolgo) AlertDialog({ tolgo = false }, title = { Text("Togliere «${attiva.nome}»?") },
        text = {
            val perse = listOfNotNull(
                m.inAttesa.takeIf { it > 0 }?.let { if (it == 1) "1 modifica non ancora inviata" else "$it modifiche non ancora inviate" },
                m.bozze.size.takeIf { it > 0 }?.let { if (it == 1) "1 libro ancora da salvare" else "$it libri ancora da salvare" })
            Text("I libri restano su GitHub. Dal telefono si cancellano la copia e la chiave di accesso: per rimetterla servirà di nuovo una chiave." +
                if (perse.isEmpty()) "" else "\n\nAttenzione, vanno persi: ${perse.joinToString(" e ")}.")
        },
        confirmButton = { TextButton({ tolgo = false; g.togli(attiva.id) }) { Text("Togli") } },
        dismissButton = { TextButton({ tolgo = false }) { Text("Annulla") } })
}
