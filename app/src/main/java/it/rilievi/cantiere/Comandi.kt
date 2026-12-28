package it.rilievi.cantiere

/** Interpreta i comandi e aggiorna il rilievo. Non dipende da Android. */
class Comandi(var rilievo: Rilievo = Rilievo()) {
    class Esito(val risposta: String, val ok: Boolean = true, val fine: Boolean = false)

    private val passati = ArrayDeque<String>()
    private var nota: StringBuilder? = null
    val inNota get() = nota != null

    private val stanza get() = rilievo.stanze.lastOrNull()

    fun modifica(blocco: () -> Unit) {
        passati.addLast(rilievo.salva())
        if (passati.size > 100) passati.removeFirst()
        blocco()
    }

    fun nuovoRilievo() { passati.clear(); nota = null; rilievo = Rilievo() }

    /** Restituisce una risposta per ogni comando riconosciuto. Le frasi che non sono comandi vengono ignorate. */
    fun esegui(frase: String, voce: Boolean = true): List<Esito> {
        val tokens = frase.lowercase().replace(Regex("(?<=\\d)[*x](?=\\d)"), " per ").replace(Regex("[;:!?]|,(?!\\d)|\\.(?!\\d)"), " ")
            .replace("+", " più ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (inNota) return detta(frase.trim(), tokens)
        val out = mutableListOf<Esito>()
        val pezzi = dividi(tokens)
        for ((i, p) in pezzi.withIndex()) {
            if (p[0] == "aggiungi" && p.getOrNull(1) == "nota") {
                if (stanza == null) { out.add(senzaStanza()); break }
                nota = StringBuilder()
                // A voce il testo dopo il comando non è affidabile: la nota si detta dopo la risposta.
                val resto = Regex("(?i)aggiungi\\s+nota[\\s,:]*").split(frase, 2).getOrElse(1) { "" }.trim()
                if (!voce && resto.isNotEmpty()) {
                    out.addAll(detta(resto, resto.lowercase().split(Regex("\\s+"))))
                    if (inNota) out.addAll(chiudiNota())
                } else out.add(Esito("Dimmi la nota"))
                break
            }
            uno(p)?.let { out.add(it) }
            if (out.lastOrNull()?.fine == true && i < pezzi.size) break
        }
        return out
    }

    private fun dividi(t: List<String>): List<List<String>> {
        val out = mutableListOf<MutableList<String>>()
        for ((i, p) in t.withIndex()) {
            val unito = i > 0 && t[i - 1] in setOf("detrazione", "nuova", "leggi", "aggiungi")
            if (p in CHIAVI && !unito) out.add(mutableListOf(p)) else out.lastOrNull()?.add(p)
        }
        return out
    }

    private fun detta(frase: String, tokens: List<String>): List<Esito> {
        val n = nota!!
        if (tokens.isEmpty()) return emptyList()
        if (n.isNotEmpty()) n.append(' ')
        n.append(frase)
        val m = Regex("(?i)[\\s,.]*\\bfine\\s+nota\\b.*$").find(n) ?: return listOf()
        n.setLength(m.range.first)
        return chiudiNota()
    }

    fun chiudiNota(): List<Esito> {
        val testo = nota?.toString()?.trim().orEmpty()
        nota = null
        if (testo.isEmpty()) return listOf(Esito("Nota vuota, non salvata", false))
        return listOf(aggiungi(Voce(Tipo.NOTA, Rilievo.maiuscola(testo)), "Nota salvata"))
    }

    private fun senzaStanza() = Esito("Prima dimmi la stanza", false)

    private fun aggiungi(v: Voce, risposta: String = v.parlato()): Esito {
        val s = stanza ?: return senzaStanza()
        v.errore()?.let { return Esito("$it. Ripeti", false) }
        if (v.tipo != Tipo.DETRAZIONE) modifica { s.voci.add(v) }
        else {
            val p = s.voci.indexOfLast { it.tipo == Tipo.PARETE }
            if (p < 0) return Esito("Prima dimmi la parete", false)
            var i = p + 1
            while (i < s.voci.size && s.voci[i].tipo == Tipo.DETRAZIONE) i++
            modifica { s.voci.add(i, v) }
        }
        ultima = v
        return Esito(risposta)
    }

    private var ultima: Voce? = null

    private fun misurata(tipo: Tipo, nome: String, t: List<String>): Esito {
        val v = Numeri.misure(t, "per") ?: return Esito("Non ho capito le misure. Ripeti", false)
        return aggiungi(Voce(tipo, nome, v))
    }

    private fun uno(p: List<String>): Esito? {
        val resto = p.drop(1)
        return when (p[0]) {
            "piano" -> {
                val n = nomeValido(resto) ?: return Esito("Non ho capito il piano", false)
                modifica { rilievo.piano = "Piano $n" }
                Esito(rilievo.piano)
            }
            "nuova" -> if (resto.firstOrNull() == "stanza") apri(resto.drop(1)) else null
            "stanza" -> apri(resto)
            "parete" -> misurata(Tipo.PARETE, "", resto)
            "finestra", "porta" -> misurata(Tipo.DETRAZIONE, p[0], resto)
            "detrazione" -> {
                val nome = resto.firstOrNull()?.takeIf { it == "finestra" || it == "porta" }
                misurata(Tipo.DETRAZIONE, nome ?: "", if (nome != null || resto.firstOrNull() == "superficie") resto.drop(1) else resto)
            }
            "spalla", "spalle", "testata", "testate" -> {
                val v = Numeri.misure(resto, "più") ?: return Esito("Non ho capito la misura. Ripeti", false)
                val voci = v.map { Voce(Tipo.SPALLA, "", listOf(it)) }
                val s = stanza ?: return senzaStanza()
                voci.firstNotNullOfOrNull { it.errore() }?.let { return Esito("$it. Ripeti", false) }
                modifica { s.voci.addAll(voci) }
                ultima = voci.last()
                Esito("Spalla " + v.joinToString(" più ") { Rilievo.virgola(it) })
            }
            "soffitto" -> when (resto.firstOrNull()) {
                "triangolo" -> misurata(Tipo.TRIANGOLO, "", resto.drop(1))
                "trapezio" -> misurata(Tipo.TRAPEZIO, "", resto.drop(1))
                "rettangolo" -> misurata(Tipo.SOFFITTO, "", resto.drop(1))
                else -> misurata(Tipo.SOFFITTO, "", resto)
            }
            "annulla" -> {
                val prima = passati.removeLastOrNull() ?: return Esito("Niente da annullare", false)
                rilievo = Rilievo.carica(prima); ultima = stanza?.voci?.lastOrNull()
                Esito("Annullato")
            }
            "ripeti" -> Esito(ultima?.parlato() ?: "Nessuna misura")
            "leggi" -> {
                val s = stanza ?: return senzaStanza()
                Esito(s.nome + ". " + s.voci.joinToString(". ") { it.parlato() }.ifEmpty { "Nessuna misura" })
            }
            "fine" -> if (resto.firstOrNull() == "rilievo")
                if (rilievo.stanze.isEmpty()) Esito("Il rilievo è vuoto", false) else Esito("Rilievo chiuso", fine = true) else null
            else -> null
        }
    }

    private fun nomeValido(t: List<String>): String? {
        if (t.isEmpty() || "[unk]" in t) return null
        return t.joinToString(" ") { p -> Numeri.parole[p]?.takeIf { p != "un" && p != "una" }?.toString() ?: p }
    }

    private fun apri(t: List<String>): Esito {
        val n = nomeValido(t) ?: return Esito("Non ho capito il nome della stanza", false)
        modifica { rilievo.stanze.add(Stanza(rilievo.piano, Rilievo.maiuscola(n))) }
        ultima = null
        return Esito("Stanza $n")
    }

    companion object {
        private val CHIAVI = setOf("piano", "nuova", "stanza", "parete", "finestra", "porta", "detrazione", "spalla", "spalle",
            "testata", "testate", "soffitto", "aggiungi", "annulla", "ripeti", "leggi", "fine")

        /** Le sole parole che il riconoscitore ascolta fuori dalle note. */
        val vocabolario: List<String> = (CHIAVI + listOf("superficie", "triangolo", "trapezio", "rettangolo", "nota", "ultima",
            "rilievo", "per", "più", "e", "virgola", "metri", "metro", "centimetri", "mezzo",
            "terra", "interrato", "seminterrato", "rialzato", "primo", "secondo", "terzo", "quarto", "quinto", "sesto",
            "mansarda", "sottotetto", "cucina", "soggiorno", "salone", "sala", "pranzo", "bagno", "camera", "cameretta",
            "matrimoniale", "singola", "corridoio", "ingresso", "disimpegno", "ripostiglio", "studio", "ufficio", "lavanderia",
            "cantina", "garage", "balcone", "terrazzo", "veranda", "taverna", "scala", "scale", "cabina", "armadio",
            "antibagno", "grande", "piccola", "piccolo", "principale", "ospiti", "servizio", "di", "da", "a", "b", "c") +
            Numeri.parole.filterValues { it < 100 || it % 100 == 0 }.keys).distinct()
    }
}
