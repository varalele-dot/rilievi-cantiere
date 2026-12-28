package it.rilievi.cantiere

/** Converte le misure dette a voce in metri. "quattro e venti" = 4,20. */
object Numeri {
    private val unita = listOf("zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove",
        "dieci", "undici", "dodici", "tredici", "quattordici", "quindici", "sedici", "diciassette", "diciotto", "diciannove")
    private val decine = listOf("", "", "venti", "trenta", "quaranta", "cinquanta", "sessanta", "settanta", "ottanta", "novanta")

    val parole: Map<String, Int> = buildMap {
        unita.forEachIndexed { i, s -> put(s, i) }
        put("un", 1); put("una", 1)
        for (d in 2..9) {
            put(decine[d], d * 10)
            for (u in 1..9) {
                val base = if (u == 1 || u == 8) decine[d].dropLast(1) else decine[d]
                put(base + unita[u], d * 10 + u)
            }
            put(decine[d] + "tré", d * 10 + 3)
        }
        val sotto = toMap().filterValues { it in 1..99 }
        for (c in 1..9) {
            val cento = if (c == 1) "cento" else unita[c] + "cento"
            put(cento, c * 100)
            sotto.forEach { (p, v) -> if (p != "un" && p != "una") put(cento + p, c * 100 + v) }
        }
    }

    private fun valore(t: String): Int? = parole[t] ?: t.toIntOrNull()

    /** Unisce "trenta cinque" in 35 e "cento venti" in 120. */
    private fun gruppi(t: List<String>): List<Int>? {
        val out = mutableListOf<Int>()
        for (p in t) {
            val v = valore(p) ?: return null
            val u = out.lastOrNull()
            if (u != null && u in 20..99 && u % 10 == 0 && v in 1..9) out[out.size - 1] = u + v
            else if (u != null && u >= 100 && u % 100 == 0 && v in 1..99) out[out.size - 1] = u + v
            else if (u != null && u > 100 && u % 10 == 0 && u % 100 >= 20 && v in 1..9) out[out.size - 1] = u + v
            else out.add(v)
        }
        return out
    }

    private fun intero(t: List<String>): Int? = gruppi(t)?.singleOrNull()

    fun misura(tokens: List<String>): Double? {
        if (tokens.isEmpty()) return null
        if (tokens.last().startsWith("centimetr") && tokens.none { it == "metri" || it == "metro" || it == "e" || it == "virgola" })
            return intero(tokens.dropLast(1))?.let { it / 100.0 }
        var t = tokens.filterNot { it.startsWith("centimetr") }
        if (t.isNotEmpty() && (t.last() == "metri" || t.last() == "metro")) t = t.dropLast(1)
        if (t.isEmpty()) return null
        if (t.size == 1) t[0].replace(',', '.').toDoubleOrNull()?.let { return it }

        val v = t.indexOf("virgola")
        if (v >= 0) {
            val i = intero(t.subList(0, v)) ?: return null
            val dopo = gruppi(t.subList(v + 1, t.size).filterNot { it == "metri" || it == "metro" }) ?: return null
            if (dopo.isEmpty()) return null
            return "$i.${dopo.joinToString("")}".toDoubleOrNull()
        }
        val sep = t.indexOfFirst { it == "e" || it == "metri" || it == "metro" }
        if (sep >= 0) {
            val i = intero(t.subList(0, sep)) ?: return null
            val dopo = t.subList(sep + 1, t.size).filterNot { it == "e" || it == "metri" || it == "metro" }
            if (dopo.isEmpty()) return null
            if (dopo == listOf("mezzo") || dopo == listOf("mezza")) return i + 0.5
            val g = gruppi(dopo) ?: return null
            val c = if (g.size == 2 && g[0] == 0 && g[1] < 10) g[1] else g.singleOrNull() ?: return null
            return if (c < 100) (i * 100 + c) / 100.0 else null
        }
        val g = gruppi(t) ?: return null
        return when {
            g.size == 1 -> g[0].toDouble()
            g.size == 2 && g[1] in 10..99 -> (g[0] * 100 + g[1]) / 100.0
            g.size == 3 && g[1] == 0 && g[2] < 10 -> (g[0] * 100 + g[2]) / 100.0
            else -> null
        }
    }

    fun misure(tokens: List<String>, vararg separatori: String): List<Double>? {
        val parti = mutableListOf(mutableListOf<String>())
        for (t in tokens) if (t in separatori) parti.add(mutableListOf()) else parti.last().add(t)
        return parti.map { misura(it) ?: return null }
    }
}
