package it.rilievi.cantiere

object Telefono {
    /** "333 1234567" diventa 393331234567. Null se il numero non è valido. */
    fun internazionale(s: String): String? {
        val piu = s.trim().startsWith("+")
        val n = s.filter { it.isDigit() }
        val x = when {
            piu -> n
            n.startsWith("00") -> n.drop(2)
            n.startsWith("3") && n.length in 9..10 -> "39$n"
            else -> n
        }
        return x.takeIf { it.length in 10..15 }
    }
}
