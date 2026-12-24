package arca.core

object Isbn {
    /** ISBN-13 senza trattini, oppure null se non è un ISBN valido. */
    fun normalizza(testo: String): String? {
        val s = testo.filterNot { it.isWhitespace() || it == '-' || it in '\u2010'..'\u2015' }.uppercase()
        if (Regex("[0-9]{9}[0-9X]").matches(s)) {
            val somma = s.mapIndexed { i, c -> (10 - i) * (if (c == 'X') 10 else c - '0') }.sum()
            if (somma % 11 != 0) return null
            return ("978" + s.take(9)).let { it + controllo(it) }
        }
        return s.takeIf { Regex("97[89][0-9]{10}").matches(it) && controllo(it.take(12)) == it[12] }
    }

    private fun controllo(s: String): Char {
        val somma = s.mapIndexed { i, c -> (c - '0') * (if (i % 2 == 1) 3 else 1) }.sum()
        return '0' + (10 - somma % 10) % 10
    }
}
