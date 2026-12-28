package it.rilievi.cantiere

import java.util.Locale

/** Per ogni tipo: quali misure servono, nell'ordine, e il valore massimo credibile di ognuna. */
enum class Tipo(val misure: List<String>, val massimi: List<Double>) {
    PARETE(listOf("lunghezza", "altezza"), listOf(50.0, 12.0)),
    DETRAZIONE(listOf("larghezza", "altezza"), listOf(20.0, 12.0)),
    SPALLA(listOf("misura"), listOf(10.0)),
    SOFFITTO(listOf("lunghezza", "larghezza"), listOf(50.0, 50.0)),
    TRIANGOLO(listOf("primo lato", "secondo lato"), listOf(50.0, 50.0)),
    TRAPEZIO(listOf("lato maggiore", "lato minore", "altezza"), listOf(50.0, 50.0, 50.0)),
    NOTA(emptyList(), emptyList())
}

data class Voce(val tipo: Tipo, val nome: String = "", val valori: List<Double> = emptyList()) {
    /** Le misure come testo, per esempio 3.45*2.70 */
    fun testo(): String {
        val v = valori.map { Rilievo.punto(it) }
        return when (tipo) {
            Tipo.PARETE, Tipo.DETRAZIONE, Tipo.SOFFITTO -> "${v[0]}*${v[1]}"
            Tipo.TRIANGOLO -> "${v[0]}*${v[1]}/2"
            Tipo.TRAPEZIO -> "(${v[0]}+${v[1]})*${v[2]}/2"
            Tipo.SPALLA -> v[0]
            Tipo.NOTA -> nome
        }
    }

    fun risultato(): Double = when (tipo) {
        Tipo.PARETE, Tipo.SOFFITTO -> valori[0] * valori[1]
        Tipo.DETRAZIONE -> -valori[0] * valori[1]
        Tipo.TRIANGOLO -> valori[0] * valori[1] / 2
        Tipo.TRAPEZIO -> (valori[0] + valori[1]) * valori[2] / 2
        Tipo.SPALLA -> valori[0]
        Tipo.NOTA -> 0.0
    }

    fun etichetta(): String = when (tipo) {
        Tipo.PARETE -> "Parete"
        Tipo.DETRAZIONE -> "Detrazione $nome"
        Tipo.SPALLA -> "Spalla"
        Tipo.SOFFITTO -> "Soffitto"
        Tipo.TRIANGOLO -> "Soffitto triangolo"
        Tipo.TRAPEZIO -> "Soffitto trapezio"
        Tipo.NOTA -> "Nota"
    }

    fun parlato(): String = if (tipo == Tipo.NOTA) "Nota: $nome" else
        etichetta() + " " + valori.joinToString(" per ") { Rilievo.virgola(it) }

    /** Null se le misure sono plausibili, altrimenti il motivo. */
    fun errore(): String? {
        if (tipo == Tipo.NOTA) return null
        val max = tipo.massimi
        if (valori.size != max.size) return "Mancano delle misure"
        valori.forEachIndexed { i, v -> if (v <= 0 || v > max[i]) return "Misura strana, ${Rilievo.virgola(v)} metri" }
        return null
    }
}

class Stanza(var piano: String, var nome: String, val voci: MutableList<Voce> = mutableListOf())

class Rilievo {
    var piano = ""
    val stanze = mutableListOf<Stanza>()

    /** Le detrazioni seguono sempre la loro parete, quindi vanno via insieme a lei. */
    fun elimina(s: Stanza, i: Int) {
        val eraParete = s.voci.removeAt(i).tipo == Tipo.PARETE
        if (eraParete) while (i < s.voci.size && s.voci[i].tipo == Tipo.DETRAZIONE) s.voci.removeAt(i)
    }

    fun salva(): String = buildString {
        append("P\t").append(pulisci(piano)).append('\n')
        for (s in stanze) {
            append("S\t").append(pulisci(s.piano)).append('\t').append(pulisci(s.nome)).append('\n')
            for (v in s.voci) append("V\t").append(v.tipo.name).append('\t').append(pulisci(v.nome)).append('\t')
                .append(v.valori.joinToString(";")).append('\n')
        }
    }

    companion object {
        fun carica(testo: String): Rilievo {
            val r = Rilievo()
            for (riga in testo.lines()) {
                val c = riga.split('\t')
                when (c[0]) {
                    "P" -> r.piano = c[1]
                    "S" -> r.stanze.add(Stanza(c[1], c[2]))
                    "V" -> r.stanze.last().voci.add(Voce(Tipo.valueOf(c[1]), c[2],
                        c[3].split(';').filter { it.isNotEmpty() }.map { it.toDouble() }))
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
