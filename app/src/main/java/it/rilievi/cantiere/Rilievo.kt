package it.rilievi.cantiere

import java.util.Locale

/** Per ogni tipo: quali misure servono, nell'ordine, e il valore massimo credibile di ognuna. */
enum class Tipo(val misure: List<String>, val massimi: List<Double>) {
    PARETE(listOf("lunghezza", "altezza"), listOf(50.0, 12.0)),
    PARETE_TRIANGOLO(listOf("lunghezza", "altezza"), listOf(50.0, 50.0)),
    PARETE_TRAPEZIO(listOf("lato maggiore", "lato minore", "altezza"), listOf(50.0, 50.0, 50.0)),
    /** Tante lunghezze con una sola altezza, che è l'ultimo valore. */
    PARETI(emptyList(), emptyList()),
    DETRAZIONE(listOf("larghezza", "altezza"), listOf(20.0, 12.0)),
    SPALLA(listOf("misura"), listOf(10.0)),
    SOFFITTO(listOf("lunghezza", "larghezza"), listOf(50.0, 50.0)),
    DETRAZIONE_SOFFITTO(listOf("lunghezza", "larghezza"), listOf(50.0, 50.0)),
    TRIANGOLO(listOf("primo lato", "secondo lato"), listOf(50.0, 50.0)),
    TRAPEZIO(listOf("lato maggiore", "lato minore", "altezza"), listOf(50.0, 50.0, 50.0)),
    /** Solo di passaggio: diventa la seconda misura dell'ultima spalla, senza entrare nei calcoli. */
    LARGHEZZA(listOf("larghezza"), listOf(10.0)),
    PARASPIGOLI(emptyList(), emptyList()),
    TAGLI(emptyList(), emptyList()),
    ZOCCOLINI(emptyList(), emptyList()),
    TRIM(emptyList(), emptyList()),
    NOTA(emptyList(), emptyList()),
    FOTO(emptyList(), emptyList()),
    SCHIZZO(emptyList(), emptyList());

    val parete get() = this == PARETE || this == PARETE_TRIANGOLO || this == PARETE_TRAPEZIO || this == PARETI
    /** Il tipo delle superfici che si tolgono da questa. */
    val detrazione get() = if (parete) DETRAZIONE else if (soffitto) DETRAZIONE_SOFFITTO else null
    /** Elenchi di sole lunghezze da sommare. */
    val elenco get() = this == PARASPIGOLI || this == TAGLI || this == ZOCCOLINI || this == TRIM
    val soffitto get() = this == SOFFITTO || this == TRIANGOLO || this == TRAPEZIO
}

data class Voce(val tipo: Tipo, val nome: String = "", val valori: List<Double> = emptyList(),
    /** Solo per le note. */
    val titolo: String = "") {
    /** Pareti e soffitti: il materiale, vuoto se generico. */
    val materiale get() = if (tipo.parete || tipo.soffitto) nome else ""

    /** Le misure come testo, per esempio 3.45*2.70 */
    fun testo(): String {
        val v = valori.map { Rilievo.punto(it) }
        return when (tipo) {
            Tipo.PARETE, Tipo.DETRAZIONE, Tipo.SOFFITTO, Tipo.DETRAZIONE_SOFFITTO -> "${v[0]}*${v[1]}"
            Tipo.TRIANGOLO, Tipo.PARETE_TRIANGOLO -> "${v[0]}*${v[1]}/2"
            Tipo.TRAPEZIO, Tipo.PARETE_TRAPEZIO -> "(${v[0]}+${v[1]})/2*${v[2]}"
            Tipo.SPALLA, Tipo.LARGHEZZA -> v[0]
            Tipo.PARETI -> (if (v.size > 2) "(" + v.dropLast(1).joinToString("+") + ")" else v[0]) + "*" + v.last()
            Tipo.PARASPIGOLI, Tipo.TAGLI, Tipo.ZOCCOLINI, Tipo.TRIM -> v.joinToString("+")
            Tipo.NOTA, Tipo.FOTO, Tipo.SCHIZZO -> nome
        }
    }

    fun risultato(): Double = when (tipo) {
        Tipo.PARETE, Tipo.SOFFITTO -> valori[0] * valori[1]
        Tipo.DETRAZIONE, Tipo.DETRAZIONE_SOFFITTO -> -valori[0] * valori[1]
        Tipo.TRIANGOLO, Tipo.PARETE_TRIANGOLO -> valori[0] * valori[1] / 2
        Tipo.TRAPEZIO, Tipo.PARETE_TRAPEZIO -> (valori[0] + valori[1]) / 2 * valori[2]
        Tipo.SPALLA -> valori[0]
        Tipo.PARETI -> valori.dropLast(1).sum() * valori.last()
        Tipo.PARASPIGOLI, Tipo.TAGLI, Tipo.ZOCCOLINI, Tipo.TRIM -> valori.sum()
        Tipo.NOTA, Tipo.FOTO, Tipo.SCHIZZO, Tipo.LARGHEZZA -> 0.0
    }

    fun etichetta(): String = base() + if (materiale.isEmpty()) "" else " in $materiale"

    private fun base(): String = when (tipo) {
        Tipo.PARETI -> "Pareti"
        Tipo.PARASPIGOLI -> "Paraspigoli"
        Tipo.TAGLI -> "Tagli svedesi"
        Tipo.ZOCCOLINI -> "Zoccolini"
        Tipo.TRIM -> "Trim-L"
        Tipo.SCHIZZO -> "Schizzo"
        Tipo.PARETE -> "Parete"
        Tipo.PARETE_TRIANGOLO -> "Parete a triangolo"
        Tipo.PARETE_TRAPEZIO -> "Parete a trapezio"
        Tipo.DETRAZIONE -> "Detrazione $nome".trim()
        Tipo.DETRAZIONE_SOFFITTO -> "Detrazione soffitto"
        Tipo.SPALLA -> "Spalla"
        Tipo.SOFFITTO -> "Soffitto"
        Tipo.TRIANGOLO -> "Soffitto a triangolo"
        Tipo.TRAPEZIO -> "Soffitto a trapezio"
        Tipo.LARGHEZZA -> "Larghezza spalla"
        Tipo.NOTA -> titolo.ifEmpty { "Nota" }
        Tipo.FOTO -> "Foto"
    }

    fun parlato(): String = when {
        tipo == Tipo.NOTA -> "${etichetta()}: $nome"
        tipo == Tipo.FOTO || tipo == Tipo.SCHIZZO -> etichetta()
        tipo == Tipo.PARETI -> etichetta() + " " + valori.dropLast(1).joinToString(" più ") { Rilievo.virgola(it) } + ", altezza ${Rilievo.virgola(valori.last())}"
        tipo.elenco -> etichetta() + " " + valori.joinToString(" più ") { Rilievo.virgola(it) } + if (valori.size > 1) ", totale ${Rilievo.virgola(Math.round(risultato() * 1000) / 1000.0)}" else ""
        tipo == Tipo.SPALLA && valori.size == 2 -> "Spalla ${Rilievo.virgola(valori[0])}, larghezza ${Rilievo.virgola(valori[1])}"
        else -> etichetta() + " " + valori.joinToString(" per ") { Rilievo.virgola(it) }
    }

    /** Null se le misure sono plausibili, altrimenti il motivo. */
    fun errore(): String? {
        if (tipo == Tipo.NOTA || tipo == Tipo.FOTO || tipo == Tipo.SCHIZZO) return null
        if (tipo == Tipo.PARETI || tipo.elenco) {
            if (valori.size < if (tipo == Tipo.PARETI) 2 else 1) return "Mancano delle misure"
            valori.forEachIndexed { i, v ->
                if (v <= 0 || v > if (tipo == Tipo.PARETI && i == valori.size - 1) 12.0 else 50.0) return "Misura strana, ${Rilievo.virgola(v)} metri"
            }
            return null
        }
        // La larghezza della spalla è facoltativa.
        val max = if (tipo == Tipo.SPALLA && valori.size == 2) listOf(10.0, 10.0) else tipo.massimi
        if (valori.size != max.size) return "Mancano delle misure"
        valori.forEachIndexed { i, v -> if (v <= 0 || v > max[i]) return "Misura strana, ${Rilievo.virgola(v)} metri" }
        return null
    }
}

class Stanza(var piano: String, var nome: String, val voci: MutableList<Voce> = mutableListOf())

class Rilievo {
    var titolo = ""
    var piano = ""
    val stanze = mutableListOf<Stanza>()

    /** Le detrazioni seguono sempre la loro parete o il loro soffitto, quindi vanno via insieme. */
    fun elimina(s: Stanza, i: Int) {
        val figlie = s.voci.removeAt(i).tipo.detrazione ?: return
        while (i < s.voci.size && s.voci[i].tipo == figlie) s.voci.removeAt(i)
    }

    fun salva(): String = buildString {
        append("T\t").append(pulisci(titolo)).append('\n')
        append("P\t").append(pulisci(piano)).append('\n')
        for (s in stanze) {
            append("S\t").append(pulisci(s.piano)).append('\t').append(pulisci(s.nome)).append('\n')
            for (v in s.voci) append("V\t").append(v.tipo.name).append('\t').append(pulisci(v.nome)).append('\t')
                .append(v.valori.joinToString(";")).append('\t').append(pulisci(v.titolo)).append('\n')
        }
    }

    companion object {
        /** "Piano terra" = PT, "Piano primo" = P1. Vuoto se il piano non è stato detto. */
        fun sigla(piano: String): String {
            val n = piano.lowercase().removePrefix("piano ").trim()
            if (n.isEmpty()) return ""
            val o = listOf("terra", "primo", "secondo", "terzo", "quarto", "quinto", "sesto", "settimo", "ottavo", "nono", "decimo").indexOf(n)
            return when {
                o == 0 -> "PT"
                o > 0 -> "P$o"
                n.toIntOrNull() != null -> "P$n"
                n == "interrato" -> "PI"
                n == "seminterrato" -> "PSI"
                n == "rialzato" -> "PR"
                n == "mansarda" -> "PM"
                n == "sottotetto" -> "PST"
                else -> maiuscola(n)
            }
        }

        fun carica(testo: String): Rilievo {
            val r = Rilievo()
            for (riga in testo.lines()) {
                val c = riga.split('\t')
                when (c[0]) {
                    "T" -> r.titolo = c[1]
                    "P" -> r.piano = c[1]
                    "S" -> r.stanze.add(Stanza(c[1], c[2]))
                    "V" -> r.stanze.last().voci.add(Voce(Tipo.valueOf(c[1]), c[2],
                        c[3].split(';').filter { it.isNotEmpty() }.map { it.toDouble() }, c.getOrElse(4) { "" }))
                }
            }
            return r
        }

        private fun pulisci(s: String) = s.replace('\t', ' ').replace('\n', ' ')
        fun punto(v: Double): String {
            val s = java.math.BigDecimal.valueOf(v).stripTrailingZeros()
            return s.setScale(maxOf(2, s.scale()), java.math.RoundingMode.HALF_UP).toPlainString()
        }
        fun virgola(v: Double): String = punto(v).replace('.', ',')
        fun maiuscola(s: String) = s.replaceFirstChar { it.titlecase(Locale.ITALIAN) }
    }
}
