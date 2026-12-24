package arca.core

/** "v1.10.0" è più recente di "1.9.3". */
fun piuRecente(candidata: String, attuale: String): Boolean {
    fun numeri(s: String) = s.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = numeri(candidata)
    val b = numeri(attuale)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}
