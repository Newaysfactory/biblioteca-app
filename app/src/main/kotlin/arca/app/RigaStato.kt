package arca.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val ICONA = 20.dp
private val STACCO = 6.dp
private val MARGINE = 8.dp

/** Quanti libri, stato dei dati (toccandolo si sincronizza) e Annulla, sempre in una riga sola. */
@Composable
fun RigaStato(m: Modello, quanti: String) {
    val stato = statoBreve(m)
    val stile = MaterialTheme.typography.labelLarge
    val misura = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp)) {
        // Con i caratteri più grandi la scritta Annulla può non starci: resta la freccia.
        val conScritta = with(LocalDensity.current) {
            listOf(quanti, stato, "Annulla").sumOf { misura.measure(it, stile, maxLines = 1).size.width }.toDp() +
                (ICONA + STACCO + MARGINE * 2) * 2 <= maxWidth
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(quanti, style = stile, maxLines = 1)
            Comando(if (stato == SINCRONIZZATO) R.drawable.fatto else R.drawable.sincronizza, stato,
                Modifier.weight(1f, fill = false).semantics { onClick("Sincronizza", null) }, azione = m::sincronizzaOra)
            BottoneAnnulla(m, conScritta)
        }
    }
}

@Composable
private fun Comando(icona: Int, testo: String, dove: Modifier = Modifier, conScritta: Boolean = true, azione: () -> Unit) {
    TextButton(azione, dove.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = MARGINE)) {
        Icon(painterResource(icona), if (conScritta) null else testo, Modifier.size(ICONA))
        if (conScritta) Text(testo, Modifier.padding(start = STACCO), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** C'è solo se c'è qualcosa da annullare. Resta a lungo, perciò prima dice di che cosa si tratta. */
@Composable
fun BottoneAnnulla(m: Modello, conScritta: Boolean = true) {
    val a = m.annullabile ?: return
    var chiedo by remember(a) { mutableStateOf(false) }
    Comando(R.drawable.annulla, "Annulla", conScritta = conScritta) { chiedo = true }
    if (chiedo) AlertDialog({ chiedo = false }, title = { Text("Annullare l'ultima azione?") },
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

private const val SINCRONIZZATO = "Sincronizzato"

/** Lo stato dei dati in due parole; per esteso è in [statoDati], nelle impostazioni. */
private fun statoBreve(m: Modello): String = when {
    m.siVedeCheSincronizza -> "Sincronizzo..."
    m.inAttesa > 0 -> "${m.inAttesa} da inviare"
    else -> when (m.collegamento) {
        Collegamento.OK -> SINCRONIZZATO
        Collegamento.SENZA_RETE -> "Senza rete"
        Collegamento.NON_RISPONDE -> "GitHub fermo"
        Collegamento.CHIAVE -> "Non collegato"
        Collegamento.ERRORE -> "Riprova"
    }
}
