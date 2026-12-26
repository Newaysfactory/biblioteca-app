package arca.app

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import arca.core.scomponi

/** Misura scelta nell'app. Si legge prima che esista la schermata, quindi non sta nel [Modello]. */
object Aspetto {
    const val INGRANDIMENTO = 1.2f
    private fun memoria(c: Context) = c.getSharedPreferences("preferenze", Context.MODE_PRIVATE)
    fun grande(c: Context) = memoria(c).getBoolean("grande", false)
    fun scegli(c: Context, grande: Boolean) = memoria(c).edit().putBoolean("grande", grande).apply()
}

@Composable
fun SchermataImpostazioni(m: Modello, g: Guscio) {
    val contesto = LocalContext.current
    val attivita = LocalActivity.current
    val grande = Aspetto.grande(contesto)
    var nuova by remember { mutableStateOf(false) }
    val quanti = remember(m.indice, m.posizioni) {
        m.indice.libri.groupingBy { scomponi(it.posizione, m.posizioni)?.luogo }.eachCount()
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("Impostazioni", style = MaterialTheme.typography.titleLarge)

            Sezione("Ultima modifica")
            UltimaModifica(m)

            Sezione("Dimensione di testo e pulsanti")
            listOf("Normale" to false, "Grande" to true).forEach { (nome, valore) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(grande == valore, role = Role.RadioButton) {
                    if (grande != valore) {
                        Aspetto.scegli(contesto, valore)
                        attivita?.recreate()
                    }
                }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(grande == valore, null, Modifier.padding(end = 12.dp))
                    Text(nome)
                }
            }

            Sezione(if (g.piuDiUna) "Biblioteche" else "Biblioteca")
            ElencoBiblioteche(m, g)

            Sezione("App")
            Versione()
            m.controllo?.let { Text(it) }
            TextButton(m::cercaAggiornamento) { Text("Cerca aggiornamenti") }

            Sezione("Posizioni")
            OutlinedButton({ nuova = true }) { Text("Nuova posizione") }
            m.posizioni.filter { it.tipo == "luogo" }.forEach { p ->
                val n = quanti[p.sigla] ?: 0
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(p.sigla, fontWeight = FontWeight.Bold)
                    Text(p.descrizione, Modifier.weight(1f))
                    Text(if (n == 1) "1 libro" else "$n libri")
                }
            }
        }
        OutlinedButton({ m.schermata = Schermata.ELENCO }, Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 52.dp)) {
            Text("Torna all'elenco")
        }
    }
    if (nuova) NuovaPosizione(m, { nuova = false }) { nuova = false }
}

/** L'ultima azione e il pulsante per annullarla. Resta a lungo, perciò prima mostra i libri e chiede conferma. */
@Composable
private fun UltimaModifica(m: Modello) {
    val a = m.annullabile
    if (a == null) {
        Text("Niente da annullare")
        return
    }
    var chiedo by remember(a) { mutableStateOf(false) }
    Text(a.testo)
    TextButton({ chiedo = true }) { Text("Annulla ultima modifica") }
    if (chiedo) AlertDialog({ chiedo = false }, title = { Text("Annullare l'ultima modifica?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(a.testo)
                if (a.titoli.isNotEmpty()) Text(a.titoli.take(5).joinToString("\n") { "• $it" } +
                    if (a.titoli.size > 5) "\ne altri ${a.titoli.size - 5}" else "")
                if (a.bozze.isNotEmpty())
                    Text(if (a.bozze.size == 1) "Tornerà nella lista da salvare." else "Torneranno nella lista da salvare.")
            }
        },
        confirmButton = { TextButton({ chiedo = false; m.annulla() }) { Text("Sì, annulla") } },
        dismissButton = { TextButton({ chiedo = false }) { Text("No") } })
}

@Composable
private fun Sezione(titolo: String) {
    HorizontalDivider(Modifier.padding(vertical = 12.dp))
    Text(titolo, Modifier.padding(bottom = 4.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
}
