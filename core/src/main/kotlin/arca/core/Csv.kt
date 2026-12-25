package arca.core

/** Stesso formato del modulo csv di Python: virgola, LF, virgolette solo se servono. */
object Csv {
    fun scrivi(campi: List<String>, righe: List<List<String>>): String = buildString {
        for (r in listOf(campi) + righe) {
            r.forEachIndexed { i, v ->
                if (i > 0) append(',')
                if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                    append('"').append(v.replace("\"", "\"\"")).append('"')
                } else append(v)
            }
            append('\n')
        }
    }

    fun leggi(testo: String, campi: List<String>): List<List<String>> {
        val righe = analizza(testo)
        require(righe.firstOrNull() == campi) { "Intestazione CSV inattesa" }
        val dati = righe.drop(1)
        dati.forEachIndexed { i, r -> require(r.size == campi.size) { "CSV, record ${i + 2}: ${r.size} campi" } }
        require(dati.map { it[0] }.toSet().size == dati.size) { "CSV: chiavi ripetute" }
        return dati
    }

    private fun analizza(t: String): List<List<String>> {
        val righe = mutableListOf<List<String>>()
        var riga = mutableListOf<String>()
        val campo = StringBuilder()
        var traVirgolette = false
        var i = 0
        fun chiudiRiga() {
            riga.add(campo.toString()); campo.clear()
            righe.add(riga); riga = mutableListOf()
        }
        while (i < t.length) {
            val c = t[i]
            when {
                traVirgolette && c == '"' && t.getOrNull(i + 1) == '"' -> { campo.append('"'); i++ }
                traVirgolette && c == '"' -> traVirgolette = false
                traVirgolette -> campo.append(c)
                c == '"' && campo.isEmpty() -> traVirgolette = true
                c == ',' -> { riga.add(campo.toString()); campo.clear() }
                c == '\r' && t.getOrNull(i + 1) == '\n' -> Unit
                c == '\n' -> chiudiRiga()
                else -> campo.append(c)
            }
            i++
        }
        require(!traVirgolette) { "CSV interrotto" }
        if (campo.isNotEmpty() || riga.isNotEmpty()) chiudiRiga()
        return righe
    }

    fun libri(testo: String): List<Libro> = leggi(testo, Libro.CAMPI).map(Libro::da)
    fun libri(l: List<Libro>): String = scrivi(Libro.CAMPI, l.map { it.valori() })
    fun posizioni(testo: String): List<Posizione> = leggi(testo, Posizione.CAMPI).map(Posizione::da)
    fun posizioni(p: List<Posizione>): String = scrivi(Posizione.CAMPI, p.map { it.valori() })
}
