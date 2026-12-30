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
        if (tokens.last().startsWith("centimetr") && tokens.none { it == "metri" || it == "metro" }) {
            val cm = tokens.dropLast(1)
            cm.singleOrNull()?.replace(',', '.')?.toDoubleOrNull()?.let { return arrotonda(it / 100) }
            // "due e cinquanta centimetri" sono 2,50 metri; "duecento e cinquanta centimetri" sono 250.
            val inizio = intero(cm.takeWhile { it != "e" && it != "virgola" })
            if ("e" !in cm || (inizio != null && inizio >= 100)) {
                val v = if ("virgola" in cm) misura(cm) else intero(cm.filterNot { it == "e" })?.toDouble()
                return v?.let { arrotonda(it / 100) }
            }
        }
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
        // "quattrocento per duecentosettanta centimetri": l'unità detta alla fine vale anche per chi in metri sarebbe assurdo.
        val cm = parti.last().lastOrNull()?.startsWith("centimetr") == true
        return parti.map { p ->
            val v = misura(p) ?: return null
            if (cm && v > 50 && p.none { it.startsWith("centimetr") || it == "metri" || it == "metro" }) arrotonda(v / 100) else v
        }
    }

    /** Legge più misure dette di seguito, senza parole in mezzo: "tre e venti due quattro e dieci" = 3,20 2 4,10. Null se c'è una parola estranea. */
    fun libere(tokens: List<String>): List<Double>? {
        val t = tokens.filterNot { it in setOf("più", "per", "poi") }
        val out = mutableListOf<Double>()
        var i = 0
        /** Un numero intero che comincia alla posizione j, con quante parole occupa. */
        fun numero(j: Int): Pair<Int, Int>? {
            var n = 0; var g: List<Int>? = null
            while (j + n < t.size) {
                val x = if (valore(t[j + n]) == null) null else gruppi(t.subList(j, j + n + 1))
                if (x == null || x.size != 1) break
                // "venti due" sono due misure: 22 arriva dal riconoscitore come una parola sola.
                if (n > 0 && x[0] < 100) break
                g = x; n++
            }
            return g?.let { it[0] to n }
        }
        fun unita(j: Int) = t.getOrNull(j).let { it == "metri" || it == "metro" }
        while (i < t.size) {
            val scritto = t[i].replace(',', '.')
            if ('.' in scritto) {
                var v = scritto.toDoubleOrNull() ?: return null
                i++
                if (unita(i)) i++ else if (t.getOrNull(i)?.startsWith("centimetr") == true) { v /= 100; i++ }
                out.add(arrotonda(v)); continue
            }
            val (intero, n) = numero(i) ?: return null
            i += n
            var v = intero.toDouble()
            val metri = unita(i)
            if (metri) i++
            val legame = t.getOrNull(i)
            val j = if (legame == "e" || legame == "virgola") i + 1 else i
            if (legame == "e" && t.getOrNull(j) in setOf("mezzo", "mezza")) { v += 0.5; i = j + 1 }
            else {
                var d = numero(j)
                if (d != null && d.first == 0) d = numero(j + 1)?.takeIf { it.first in 1..9 }?.let { it.first to it.second + 1 }
                    ?: if (legame == "virgola") 0 to 1 else null
                val zero = t.getOrNull(j) == "zero"
                val vale = d != null && d.first < 100 && (j > i || zero || (d.first >= 10 && intero < 20))
                if (vale) {
                    v = if (legame == "virgola" && !zero && d!!.first < 10) intero + d.first / 10.0 else intero + d!!.first / 100.0
                    i = j + d.second
                } else if (j > i) return null
            }
            if (t.getOrNull(i)?.startsWith("centimetr") == true) { if (!metri && (v % 1.0 == 0.0 || intero >= 100)) v = if (intero >= 100 && v % 1.0 != 0.0) (intero + Math.round((v - intero) * 100)) / 100.0 else v / 100; i++ }
            else if (unita(i)) i++
            out.add(arrotonda(v))
        }
        return out.ifEmpty { null }
    }

    /** Vero se la frase finisce con un numero intero: forse chi parla sta per dire i centimetri. */
    fun sospesa(tokens: List<String>): Boolean {
        val coda = tokens.takeLastWhile { valore(it) != null || it == "metri" || it == "metro" || it == "e" || it == "virgola" }
        if (coda.isEmpty()) return false
        if (coda.last() == "e" || coda.last() == "virgola") return coda.size > 1
        if (coda.none { valore(it) != null }) return false
        val ultima = libere(coda)?.lastOrNull() ?: return false
        return ultima % 1.0 == 0.0 && ultima < 20 && coda.takeLast(2).none { it == "zero" }
    }

    /** Vero se la frase nuova può essere solo il seguito della misura rimasta in sospeso. */
    fun prosegue(prima: List<String>, dopo: List<String>): Boolean {
        val d = dopo.firstOrNull() ?: return false
        if (!sospesa(prima)) return false
        if (d == "e" || d == "virgola" || prima.last() == "e" || prima.last() == "virgola") return true
        return (valore(d) ?: return false) in 10..99
    }

    private fun arrotonda(v: Double) = Math.round(v * 1000) / 1000.0

    fun tokens(frase: String): List<String> = frase.lowercase()
        .replace(Regex("(?<=\\d)\\s*cm\\b"), " centimetri").replace(Regex("(?<=\\d)\\s*m\\b"), " metri")
        .replace(Regex("(?<=\\d)[*x](?=\\d)"), " per ").replace(Regex("[;:!?]|,(?!\\d)|\\.(?!\\d)"), " ")
        .replace("+", " più ").split(Regex("\\s+")).filter { it.isNotEmpty() }

    /** Le misure come le legge la voce: "4,20" diventa "4 e 20", "5,00" diventa "5". */
    fun perVoce(s: String): String = s.replace(Regex("(\\d+),(\\d{2,3})(?!\\d)")) {
        val (m, d) = it.destructured
        when {
            d.toInt() == 0 -> m
            d.length == 3 -> "$m metri e ${d.toInt()} millimetri"
            d[0] == '0' -> "$m e zero ${d[1]}"
            else -> "$m e $d"
        }
    }
}
