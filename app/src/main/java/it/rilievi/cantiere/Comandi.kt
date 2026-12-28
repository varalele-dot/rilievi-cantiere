package it.rilievi.cantiere

/** Interpreta i comandi e aggiorna il rilievo. Non dipende da Android. */
class Comandi(var rilievo: Rilievo = Rilievo()) {
    class Esito(val risposta: String, val ok: Boolean = true, val fine: Boolean = false,
        /** Solo un segnale acustico: l'app resta in ascolto senza parlare sopra chi detta. */
        val bip: Boolean = false,
        /** Chiede alla schermata di aprire la fotocamera. */
        val foto: Boolean = false)

    private val passati = ArrayDeque<String>()
    @Volatile private var nota: StringBuilder? = null
    val inNota get() = nota != null

    /** Comando iniziato ma non finito: aspetta senza limiti di tempo. Con tipo nullo aspetta un nome (piano o stanza). */
    private class Attesa(var tipo: Tipo?, val nome: String, val valori: MutableList<Double> = mutableListOf()) {
        fun titolo() = if (tipo == null) Rilievo.maiuscola(nome) else Voce(tipo!!, nome).etichetta().trim()
        fun manca() = if (tipo == null) "quale?" else tipo!!.misure[valori.size] + "?"
    }
    private var attesa: Attesa? = null
    val inAttesa get() = attesa != null

    private val stanza get() = rilievo.stanze.lastOrNull()

    fun modifica(blocco: () -> Unit) {
        passati.addLast(rilievo.salva())
        if (passati.size > 100) passati.removeFirst()
        blocco()
    }

    fun nuovoRilievo() { passati.clear(); nota = null; attesa = null; rilievo = Rilievo() }

    /** Restituisce una risposta per ogni comando riconosciuto. Le frasi che non sono comandi vengono ignorate. */
    fun esegui(frase: String, voce: Boolean = true): List<Esito> {
        val tokens = Numeri.tokens(frase)
        if (inNota) return detta(frase.trim(), tokens)
        val out = mutableListOf<Esito>()
        val pezzi = dividi(tokens)
        val testa = tokens.take(tokens.size - pezzi.sumOf { it.size })
        if (testa.isNotEmpty() && inAttesa) continua(testa)?.let { out.add(it) }
        for ((i, p) in pezzi.withIndex()) {
            if (p[0] == "aggiungi" && p.getOrNull(1) == "nota") {
                lascia()?.let { out.add(it) }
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
            if (p[0] == "larghezza" && attesa?.tipo == Tipo.SPALLA) { out.add(Esito("Prima la lunghezza della spalla", false)); continue }
            if (p[0] == "annulla" && inAttesa) { out.add(annullaAttesa()); continue }
            // "Detrazione" ... pausa ... "soffitto".
            if (p[0] == "soffitto" && attesa?.let { it.tipo == Tipo.DETRAZIONE && it.nome.isEmpty() && it.valori.isEmpty() } == true) {
                attesa = null
                uno(listOf("detrazione") + p)?.let { out.add(it) }
                continue
            }
            if (p[0] !in setOf("annulla", "ripeti", "leggi")) lascia()?.let { out.add(it) }
            uno(p)?.let { out.add(it) }
            if (out.lastOrNull()?.fine == true && i < pezzi.size) break
        }
        return out
    }

    private fun dividi(t: List<String>): List<List<String>> {
        val out = mutableListOf<MutableList<String>>()
        for ((i, p) in t.withIndex()) {
            // "Larghezza" è un comando solo per le spalle; altrove è il nome della misura che si sta dettando.
            val aperto = out.lastOrNull()?.get(0)
            val misuraAltrui = p == "larghezza" && (if (aperto != null) aperto !in SPALLE
                else attesa?.tipo.let { it != null && it != Tipo.SPALLA })
            val unito = misuraAltrui || i > 0 && t[i - 1] in setOf("detrazione", "nuova", "leggi", "aggiungi")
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

    fun scartaNota() { nota = null }

    fun chiudiNota(): List<Esito> {
        val testo = nota?.toString()?.trim().orEmpty()
        nota = null
        if (testo.isEmpty()) return listOf(Esito("Nota vuota, non salvata", false))
        return listOf(aggiungi(Voce(Tipo.NOTA, Rilievo.maiuscola(testo)), "Nota salvata"))
    }

    private fun senzaStanza() = Esito("Prima dimmi la stanza", false)

    private fun aggiungi(v: Voce, risposta: String = v.parlato()): Esito {
        val s = stanza ?: return senzaStanza()
        if (v.tipo == Tipo.LARGHEZZA) {
            val i = s.voci.indexOfLast { it.tipo == Tipo.SPALLA }
            if (i < 0) return Esito("Prima dimmi la spalla", false)
            val nuova = s.voci[i].copy(valori = listOf(s.voci[i].valori[0], v.valori[0]))
            modifica { s.voci[i] = nuova }
            ultima = nuova
            return Esito(nuova.parlato())
        }
        v.errore()?.let { return Esito("$it. Ripeti", false) }
        if (v.tipo != Tipo.DETRAZIONE && v.tipo != Tipo.DETRAZIONE_SOFFITTO) modifica { s.voci.add(v) }
        else {
            val p = s.voci.indexOfLast { it.tipo.detrazione == v.tipo }
            if (p < 0) return Esito("Prima dimmi " + if (v.tipo == Tipo.DETRAZIONE) "la parete" else "il soffitto", false)
            var i = p + 1
            while (i < s.voci.size && s.voci[i].tipo == v.tipo) i++
            modifica { s.voci.add(i, v) }
        }
        ultima = v
        return Esito(risposta)
    }

    private var ultima: Voce? = null

    private fun misurata(tipo: Tipo, nome: String, t: List<String>): Esito {
        val s = stanza ?: return senzaStanza()
        if (tipo == Tipo.DETRAZIONE && s.voci.none { it.tipo.parete || (nome.isEmpty() && t.isEmpty() && it.tipo.soffitto) }) return Esito("Prima dimmi la parete", false)
        if (tipo == Tipo.DETRAZIONE_SOFFITTO && s.voci.none { it.tipo.soffitto }) return Esito("Prima dimmi il soffitto", false)
        if (tipo == Tipo.LARGHEZZA && s.voci.none { it.tipo == Tipo.SPALLA }) return Esito("Prima dimmi la spalla", false)
        val a = Attesa(tipo, nome)
        attesa = a
        return continua(t) ?: Esito("${a.titolo()}: ${a.manca()}", bip = true)
    }

    /** Un comando nuovo sostituisce quello in attesa; avvisa se una misura era già stata presa. */
    private fun lascia(): Esito? {
        val a = attesa ?: return null
        attesa = null
        return if (a.valori.isEmpty()) null else Esito("${a.titolo()} non completa, scartata", false)
    }

    private fun annullaAttesa(): Esito {
        val a = attesa!!
        if (a.valori.isEmpty()) { attesa = null; return Esito("${a.titolo()} annullata") }
        a.valori.removeAt(a.valori.size - 1)
        return Esito("Ripeti ${a.tipo!!.misure[a.valori.size]}")
    }

    /** Aggiunge le parole appena sentite al comando in attesa. Null se non c'entrano: si continua ad aspettare. */
    private fun continua(parole: List<String>): Esito? {
        val a = attesa ?: return null
        var t = parole.dropWhile { it == "[unk]" }.dropLastWhile { it == "[unk]" }
        if (t.isEmpty()) return null
        val tipo = a.tipo
        if (tipo == null) {
            if ("[unk]" in t) return Esito("Non ho capito il nome. Ripeti", false)
            attesa = null
            return uno(listOf(a.nome) + t)
        }
        if ((tipo.parete || tipo.soffitto) && a.valori.isEmpty()) {
            val f = if (t[0] == "a") t.drop(1) else t
            val forma = when (f.firstOrNull()) {
                "triangolo", "triangolare" -> if (tipo.parete) Tipo.PARETE_TRIANGOLO else Tipo.TRIANGOLO
                "trapezio" -> if (tipo.parete) Tipo.PARETE_TRAPEZIO else Tipo.TRAPEZIO
                "rettangolo" -> if (tipo.parete) Tipo.PARETE else Tipo.SOFFITTO
                else -> null
            }
            if (forma != null) {
                a.tipo = forma
                return continua(f.drop(1)) ?: Esito("${a.titolo()}: ${a.manca()}", bip = true)
            }
        }
        if (t.none { Numeri.parole.containsKey(it) || it.any(Char::isDigit) }) return null

        // Si può dire anche il nome della misura: "larghezza uno e venti altezza uno e quaranta".
        val attesaOra = tipo.misure[a.valori.size]
        if (t[0] in NOMI && t[0] != attesaOra && attesaOra in NOMI) return Esito("Prima la $attesaOra", false)
        val sep = if (tipo == Tipo.SPALLA) "più" else "per"
        t = t.filterNot { it in setOf("maggiore", "minore", "primo", "secondo") }.map { if (it in NOMI || it == "lato") sep else it }
        t = t.filterIndexed { i, p -> p != sep || (i > 0 && t[i - 1] != sep) }

        // Una pausa dentro la misura: "quattro" ... "e venti".
        val prima = a.valori.lastOrNull()
        val unisci = prima != null && prima % 1.0 == 0.0 && (t[0] == "e" || t[0] == "virgola")
        if (unisci) t = listOf(prima!!.toInt().toString()) + t
        t = t.dropWhile { it == sep }.dropLastWhile { it == sep }
        val nuove = Numeri.misure(t, sep) ?: return Esito("Non ho capito. Ripeti ${a.tipo!!.misure[a.valori.size]}", false)
        val tutte = (if (unisci) a.valori.dropLast(1) else a.valori) + nuove
        if (tipo == Tipo.SPALLA) return spalle(tutte)
        if (tutte.size > tipo.misure.size) return Esito("Troppe misure. Ripeti ${tipo.misure[a.valori.size]}", false)
        tutte.forEachIndexed { i, v ->
            if (v <= 0 || v > tipo.massimi[i]) return Esito("Misura strana, ${Rilievo.virgola(v)} metri. Ripeti ${tipo.misure[a.valori.size]}", false)
        }
        a.valori.clear(); a.valori.addAll(tutte)
        if (tutte.size < tipo.misure.size) return Esito("${Rilievo.virgola(tutte.last())}. ${Rilievo.maiuscola(a.manca())}")
        attesa = null
        return aggiungi(Voce(tipo, a.nome, tutte))
    }

    private fun spalle(v: List<Double>): Esito {
        val s = stanza ?: return senzaStanza()
        val voci = v.map { Voce(Tipo.SPALLA, "", listOf(it)) }
        voci.firstNotNullOfOrNull { it.errore() }?.let { return Esito("$it. Ripeti", false) }
        attesa = null
        modifica { s.voci.addAll(voci) }
        ultima = voci.last()
        return Esito("Spalla " + v.joinToString(" più ") { Rilievo.virgola(it) })
    }

    private fun aspettaNome(cosa: String): Esito { attesa = Attesa(null, cosa); return Esito("${Rilievo.maiuscola(cosa)}: quale?", bip = true) }

    private fun uno(p: List<String>): Esito? {
        val resto = p.drop(1)
        return when (p[0]) {
            "piano" -> {
                if (resto.isEmpty()) return aspettaNome("piano")
                val n = nomeValido(resto) ?: return Esito("Non ho capito il piano", false)
                modifica { rilievo.piano = "Piano $n" }
                Esito(rilievo.piano)
            }
            "nuova" -> if (resto.firstOrNull() == "stanza") apri(resto.drop(1)) else null
            "stanza" -> apri(resto)
            "parete" -> misurata(Tipo.PARETE, "", resto)
            "finestra", "porta" -> misurata(Tipo.DETRAZIONE, p[0], resto)
            "detrazione" -> if (resto.firstOrNull() == "soffitto") misurata(Tipo.DETRAZIONE_SOFFITTO, "", resto.drop(1)) else {
                val nome = resto.firstOrNull()?.takeIf { it == "finestra" || it == "porta" }
                misurata(Tipo.DETRAZIONE, nome ?: "", if (nome != null || resto.firstOrNull() == "superficie") resto.drop(1) else resto)
            }
            "larghezza" -> misurata(Tipo.LARGHEZZA, "", resto)
            "aggiungi" -> if ("foto" !in resto.take(2)) null
                else if (stanza == null) senzaStanza() else Esito("Fotocamera", foto = true)
            "spalla", "spalle", "testata", "testate" -> misurata(Tipo.SPALLA, "", resto)
            "soffitto" -> misurata(Tipo.SOFFITTO, "", resto)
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
        if (t.isEmpty()) return aspettaNome("stanza")
        val n = nomeValido(t) ?: return Esito("Non ho capito il nome della stanza", false)
        modifica { rilievo.stanze.add(Stanza(rilievo.piano, Rilievo.maiuscola(n))) }
        ultima = null
        return Esito("Stanza $n")
    }

    /** Aggiunge una foto già salvata alla stanza in cui è stata scattata. */
    fun aggiungiFoto(indiceStanza: Int, file: String): Boolean {
        val s = rilievo.stanze.getOrNull(indiceStanza) ?: return false
        modifica { s.voci.add(Voce(Tipo.FOTO, file)) }
        return true
    }

    companion object {
        private val SPALLE = setOf("spalla", "spalle", "testata", "testate")
        private val NOMI = setOf("lunghezza", "larghezza", "altezza")
        private val CHIAVI = setOf("piano", "nuova", "stanza", "parete", "finestra", "porta", "detrazione", "spalla", "spalle",
            "testata", "testate", "soffitto", "larghezza", "aggiungi", "annulla", "ripeti", "leggi", "fine")

        /** Le sole parole che il riconoscitore ascolta fuori dalle note. */
        val vocabolario: List<String> = (CHIAVI + listOf("superficie", "triangolo", "trapezio", "rettangolo", "triangolare", "lunghezza", "altezza", "lato", "maggiore",
            "minore", "foto", "nota", "ultima",
            "rilievo", "per", "più", "e", "virgola", "metri", "metro", "centimetri", "mezzo",
            "terra", "interrato", "seminterrato", "rialzato", "primo", "secondo", "terzo", "quarto", "quinto", "sesto",
            "mansarda", "sottotetto", "cucina", "soggiorno", "salone", "sala", "pranzo", "bagno", "camera", "cameretta",
            "matrimoniale", "singola", "corridoio", "ingresso", "disimpegno", "ripostiglio", "studio", "ufficio", "lavanderia",
            "cantina", "garage", "balcone", "terrazzo", "veranda", "taverna", "scala", "scale", "cabina", "armadio",
            "antibagno", "grande", "piccola", "piccolo", "principale", "ospiti", "servizio", "di", "da", "a", "b", "c") +
            Numeri.parole.filterValues { it < 100 || it % 100 == 0 }.keys).distinct()
    }
}
