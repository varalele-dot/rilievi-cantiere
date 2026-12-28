package it.rilievi.cantiere

import java.util.Locale

/** Per ogni tipo: quali misure servono, nell'ordine, e il valore massimo credibile di ognuna. */
enum class Tipo(val misure: List<String>, val massimi: List<Double>) {
    PARETE(listOf("lunghezza", "altezza"), listOf(50.0, 12.0)),
    PARETE_TRIANGOLO(listOf("lunghezza", "altezza"), listOf(50.0, 50.0)),
    PARETE_TRAPEZIO(listOf("lato maggiore", "lato minore", "altezza"), listOf(50.0, 50.0, 50.0)),
    DETRAZIONE(listOf("larghezza", "altezza"), listOf(20.0, 12.0)),
    SPALLA(listOf("misura"), listOf(10.0)),
    SOFFITTO(listOf("lunghezza", "larghezza"), listOf(50.0, 50.0)),
    DETRAZIONE_SOFFITTO(listOf("lunghezza", "larghezza"), listOf(50.0, 50.0)),
    TRIANGOLO(listOf("primo lato", "secondo lato"), listOf(50.0, 50.0)),
    TRAPEZIO(listOf("lato maggiore", "lato minore", "altezza"), listOf(50.0, 50.0, 50.0)),
    /** Solo di passaggio: diventa la seconda misura dell'ultima spalla, senza entrare nei calcoli. */
    LARGHEZZA(listOf("larghezza"), listOf(10.0)),
    NOTA(emptyList(), emptyList()),
    FOTO(emptyList(), emptyList());

    val parete get() = this == PARETE || this == PARETE_TRIANGOLO || this == PARETE_TRAPEZIO
    /** Il tipo delle superfici che si tolgono da questa. */
    val detrazione get() = if (parete) DETRAZIONE else if (soffitto) DETRAZIONE_SOFFITTO else null
    val soffitto get() = this == SOFFITTO || this == TRIANGOLO || this == TRAPEZIO
}

data class Voce(val tipo: Tipo, val nome: String = "", val valori: List<Double> = emptyList()) {
    /** Le misure come testo, per esempio 3.45*2.70 */
    fun testo(): String {
        val v = valori.map { Rilievo.punto(it) }
        return when (tipo) {
            Tipo.PARETE, Tipo.DETRAZIONE, Tipo.SOFFITTO, Tipo.DETRAZIONE_SOFFITTO -> "${v[0]}*${v[1]}"
            Tipo.TRIANGOLO, Tipo.PARETE_TRIANGOLO -> "${v[0]}*${v[1]}/2"
            Tipo.TRAPEZIO, Tipo.PARETE_TRAPEZIO -> "(${v[0]}+${v[1]})/2*${v[2]}"
            Tipo.SPALLA, Tipo.LARGHEZZA -> v[0]
            Tipo.NOTA, Tipo.FOTO -> nome
        }
    }

    fun risultato(): Double = when (tipo) {
        Tipo.PARETE, Tipo.SOFFITTO -> valori[0] * valori[1]
        Tipo.DETRAZIONE, Tipo.DETRAZIONE_SOFFITTO -> -valori[0] * valori[1]
        Tipo.TRIANGOLO, Tipo.PARETE_TRIANGOLO -> valori[0] * valori[1] / 2
        Tipo.TRAPEZIO, Tipo.PARETE_TRAPEZIO -> (valori[0] + valori[1]) / 2 * valori[2]
        Tipo.SPALLA -> valori[0]
        Tipo.NOTA, Tipo.FOTO, Tipo.LARGHEZZA -> 0.0
    }

    fun etichetta(): String = when (tipo) {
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
        Tipo.NOTA -> "Nota"
        Tipo.FOTO -> "Foto"
    }

    fun parlato(): String = when {
        tipo == Tipo.NOTA -> "Nota: $nome"
        tipo == Tipo.FOTO -> "Foto"
        tipo == Tipo.SPALLA && valori.size == 2 -> "Spalla ${Rilievo.virgola(valori[0])}, larghezza ${Rilievo.virgola(valori[1])}"
        else -> etichetta() + " " + valori.joinToString(" per ") { Rilievo.virgola(it) }
    }

    /** Null se le misure sono plausibili, altrimenti il motivo. */
    fun errore(): String? {
        if (tipo == Tipo.NOTA || tipo == Tipo.FOTO) return null
        // La larghezza della spalla è facoltativa.
        val max = if (tipo == Tipo.SPALLA && valori.size == 2) listOf(10.0, 10.0) else tipo.massimi
        if (valori.size != max.size) return "Mancano delle misure"
        valori.forEachIndexed { i, v -> if (v <= 0 || v > max[i]) return "Misura strana, ${Rilievo.virgola(v)} metri" }
        return null
    }
}

class Stanza(var piano: String, var nome: String, val voci: MutableList<Voce> = mutableListOf())

class Rilievo {
    var piano = ""
    val stanze = mutableListOf<Stanza>()

    /** Le detrazioni seguono sempre la loro parete o il loro soffitto, quindi vanno via insieme. */
    fun elimina(s: Stanza, i: Int) {
        val figlie = s.voci.removeAt(i).tipo.detrazione ?: return
        while (i < s.voci.size && s.voci[i].tipo == figlie) s.voci.removeAt(i)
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
