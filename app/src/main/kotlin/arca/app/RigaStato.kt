package arca.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Quanti libri e stato dei dati (toccandolo si sincronizza), in una riga sola. */
@Composable
fun RigaStato(m: Modello, quanti: String) {
    val stato = statoBreve(m)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(quanti, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        TextButton(m::sincronizzaOra, Modifier.weight(1f, fill = false).heightIn(min = 48.dp).semantics { onClick("Sincronizza", null) },
            contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(painterResource(if (stato == SINCRONIZZATO) R.drawable.fatto else R.drawable.sincronizza), null, Modifier.size(20.dp))
            Text(stato, Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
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
