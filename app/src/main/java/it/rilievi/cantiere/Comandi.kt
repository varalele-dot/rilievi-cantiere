package it.rilievi.cantiere

/** Interpreta i comandi e aggiorna il rilievo. Non dipende da Android. */
class Comandi(var rilievo: Rilievo = Rilievo()) {
    class Esito(val risposta: String, val ok: Boolean = true, val fine: Boolean = false,
        /** Solo un segnale acustico: l'app resta in ascolto senza parlare sopra chi detta. */
        val bip: Boolean = false,
        /** Chiede alla schermata di aprire la fotocamera o il foglio degli schizzi. */
        val foto: Boolean = false, val schizzo: Boolean = false)

    /** Momenti in cui si ascolta testo libero e non comandi. */
    enum class Libero { TITOLO, NOME_NOTA, NOTA }

    private val passati = ArrayDeque<String>()
    @Volatile var libero: Libero? = null
        private set
    private var nomeNota = ""
    private val nota = StringBuilder()

    /** Comando iniziato ma non finito: aspetta senza limiti di tempo. Con tipo nullo aspetta un nome (piano o stanza). */
    private class Attesa(var tipo: Tipo?, var nome: String, val elenco: Boolean = false, val valori: MutableList<Double> = mutableListOf()) {
        var altezza = false
        fun titolo(): String {
            val t = tipo ?: return Rilievo.maiuscola(nome)
            return if (elenco && t == Tipo.SPALLA) "Spalle" else Voce(t, nome).etichetta().trim()
        }
        /** Quello che c'è finora, da mostrare sullo schermo: non è una domanda. */
        fun finora(): String {
            val v = valori.map { Rilievo.virgola(it) }
            return titolo() + when {
                v.isEmpty() -> " …"
                tipo == Tipo.PARETI -> " " + v.joinToString(" + ") + if (altezza) ", altezza …" else " …"
                elenco -> " " + v.joinToString(" + ") + " …"
                else -> " " + v.joinToString(" per ") + " per …"
            }
        }
    }
    private var attesa: Attesa? = null
    val inAttesa get() = attesa != null
    /** "piano" o "stanza", se si aspetta il nome di uno dei due. */
    val nomeAtteso get() = attesa?.takeIf { it.tipo == null }?.nome
    /** Un elenco di lunghezze aperto, da chiudere con "stop". */
    val inElenco get() = attesa?.elenco == true

    private val stanza get() = rilievo.stanze.lastOrNull()

    fun modifica(blocco: () -> Unit) {
        passati.addLast(rilievo.salva())
        if (passati.size > 100) passati.removeFirst()
        blocco()
    }

    fun nuovoRilievo() { passati.clear(); libero = null; nota.setLength(0); attesa = null; ultima = null; rilievo = Rilievo() }

    /** La prossima frase sarà il titolo del rilievo. */
    fun chiediTitolo() { attesa = null; libero = Libero.TITOLO }

    /** Finché il rilievo è vuoto l'app fa le domande iniziali: prima il nome, poi il piano. Null se non c'è niente da chiedere. */
    fun domanda(): String? {
        if (libero == Libero.TITOLO) return CHIEDI_TITOLO
        if (libero != null || rilievo.stanze.isNotEmpty() || rilievo.piano.isNotEmpty()) return null
        if (rilievo.titolo.isEmpty()) { chiediTitolo(); return CHIEDI_TITOLO }
        return chiediPiano()
    }

    /** Da qui basta dire "primo" o "terra". */
    private fun chiediPiano(): String { attesa = Attesa(null, "piano"); return CHIEDI_PIANO }

    /** Restituisce una risposta per ogni comando riconosciuto. Le frasi che non sono comandi vengono ignorate. */
    fun esegui(frase: String, voce: Boolean = true): List<Esito> {
        if (libero != null) return detta(frase.trim())
        val tokens = normalizza(Numeri.tokens(frase))
        val out = mutableListOf<Esito>()
        val pezzi = dividi(tokens)
        val testa = tokens.take(tokens.size - pezzi.sumOf { it.size })
        // Altre misure subito dopo "spalla": il riconoscitore ha sentito il singolare al posto di "spalle".
        if (dopoSpalla && !inAttesa && Numeri.libere(testa) != null) attesa = Attesa(Tipo.SPALLA, "", true)
        if (pezzi.isNotEmpty() || inAttesa) dopoSpalla = false
        if (testa.isNotEmpty() && inAttesa) continua(testa)?.let { out.add(it) }
        for (p in pezzi) {
            val a = attesa
            if (p[0] == "annulla" && a != null) { out.add(annullaAttesa()); continue }
            if (p[0] == "stop") { if (a != null) out.add(ferma()); continue }
            if (p[0] in LETTURA) { uno(p)?.let { out.add(it) }; continue }
            // Tante lunghezze già dettate non si buttano via per una parola capita male.
            if (a?.tipo == Tipo.PARETI && a.valori.size == 2 && !a.altezza && a.valori[1] <= 12) {
                // Due misure sole e poi un altro comando: era "parete", sentito al plurale.
                attesa = null
                out.add(aggiungi(Voce(Tipo.PARETE, a.nome, a.valori.toList())))
            } else if (a?.tipo == Tipo.PARETI && a.valori.isNotEmpty()) { out.add(Esito("Manca l'altezza delle pareti", false)); continue }
            if (p[0] == "larghezza" && a?.tipo == Tipo.SPALLA) {
                out.add(Esito(if (a.elenco) "Prima chiudi le spalle con stop" else "Prima la lunghezza della spalla", false)); continue
            }
            // "Detrazione" ... pausa ... "soffitto".
            if (p[0] in SOFFITTI && a != null && a.tipo == Tipo.DETRAZIONE && a.nome.isEmpty() && a.valori.isEmpty()) {
                attesa = null
                uno(listOf("detrazione") + p)?.let { out.add(it) }
                continue
            }
            lascia()?.let { out.add(it) }
            if (p[0] == "aggiungi" && "nota" in p.take(3)) {
                if (stanza == null) { out.add(senzaStanza()); break }
                val resto = Regex("(?i)aggiungi\\s+(una\\s+)?nota[\\s,:]*").split(frase, 2).getOrElse(1) { "" }.trim()
                if (!voce && resto.isNotEmpty()) {
                    // Scritta: "aggiungi nota finestre: da sostituire".
                    val nome = if (':' in resto) resto.substringBefore(':').trim() else ""
                    out.add(aggiungi(Voce(Tipo.NOTA, Rilievo.maiuscola(resto.substringAfter(':').trim()), titolo = Rilievo.maiuscola(nome)), "Nota salvata"))
                } else { libero = Libero.NOME_NOTA; out.add(Esito("Come si chiama la nota?")) }
                break
            }
            uno(p)?.let { out.add(it) }
            if (out.lastOrNull()?.fine == true) break
        }
        return out
    }

    /** Riunisce le parole che il riconoscitore spezza e porta i sinonimi a un nome solo. */
    private fun normalizza(t: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < t.size) {
            val p = t[i]; val q = t.getOrNull(i + 1)
            var usate = 1
            val x = when {
                p == "para" && (q == "spigoli" || q == "spigolo") -> { usate = 2; "paraspigoli" }
                p in setOf("spigoli", "spigolo", "paraspigolo", "paraspigoli") -> "paraspigoli"
                (p == "tagli" || p == "taglio") -> { if (q == "svedesi" || q == "svedese") usate = 2; "tagli" }
                p == "svedesi" || p == "svedese" -> "tagli"
                p in setOf("zoccolini", "zoccolino", "zoccoli", "zoccolo", "battiscopa") -> "zoccolini"
                p == "contro" && (q == "soffitto" || q == "soffitti") -> { usate = 2; "controsoffitto" }
                p == "controsoffitti" -> "controsoffitto"
                (p == "carton" || p == "cartone") && q == "gesso" -> { usate = 2; "cartongesso" }
                p == "calce" && q == "struzzo" -> { usate = 2; "calcestruzzo" }
                p == "cemento" -> { if (q == "armato") usate = 2; "calcestruzzo" }
                p == "beton" || p == "betón" || p == "ca" || p == "c.a" || p == "c.a." -> "calcestruzzo"
                p == "mattone" || p == "mattoni" -> "cotto"
                p == "disegno" -> "schizzo"
                (p == "tre" || p == "tri") && q in setOf("mel", "melle", "lino") -> { usate = 2; "trim" }
                // "Trimmel" non esiste nel vocabolario: il riconoscitore lo sente come una di queste parole.
                p in TRIM -> { if (q in setOf("lino", "elle", "mel", "melle", "l")) usate = 2; "trim" }
                p in ORDINALI && q == "piano" && out.lastOrNull() != "piano" -> { usate = 2; out.add("piano"); p }
                else -> p
            }
            out.add(x); i += usate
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

    private fun detta(frase: String): List<Esito> {
        if (frase.isEmpty()) return emptyList()
        val pulita = frase.trim(' ', '.', ',', ':')
        when (libero) {
            Libero.TITOLO -> {
                libero = null
                if (pulita.lowercase() in setOf("annulla", "stop")) return listOf(Esito("Nessun nome. ${chiediPiano()}"))
                modifica { rilievo.titolo = Rilievo.maiuscola(pulita) }
                return listOf(Esito("${rilievo.titolo}. ${chiediPiano()}"))
            }
            Libero.NOME_NOTA -> {
                if (pulita.lowercase() in setOf("annulla", "stop", "fine nota")) { scarta(); return listOf(Esito("Nota annullata")) }
                nomeNota = Rilievo.maiuscola(pulita)
                libero = Libero.NOTA
                return listOf(Esito("$nomeNota. Detta pure"))
            }
            else -> {
                if (nota.isNotEmpty()) nota.append(' ')
                nota.append(frase)
                val m = Regex("(?i)[\\s,.]*(\\b(ne|fin|fini|e) not[ae]\\s+)?\\bfin[ei]\\s+(la\\s+)?not[ae]\\b.*$").find(nota)
                if (m != null) nota.setLength(m.range.first)
                else if (pulita.lowercase() == "stop") nota.setLength(maxOf(0, nota.length - frase.length))
                else return emptyList()
                val testo = nota.toString().trim(); val nome = nomeNota
                scarta()
                if (testo.isEmpty()) return listOf(Esito("Nota vuota, non salvata", false))
                return listOf(aggiungi(Voce(Tipo.NOTA, Rilievo.maiuscola(testo), titolo = nome), "Nota salvata"))
            }
        }
    }

    /** Lascia perdere il titolo o la nota che si stava dettando. */
    fun scarta() { libero = null; nota.setLength(0); nomeNota = "" }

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
            // "Detrazione controsoffitto" cerca l'ultimo controsoffitto, non l'ultimo soffitto qualsiasi.
            val materiale = if (v.tipo == Tipo.DETRAZIONE_SOFFITTO) v.nome else ""
            val p = s.voci.indexOfLast { it.tipo.detrazione == v.tipo && (materiale.isEmpty() || it.materiale == materiale) }
            if (p < 0) return Esito("Prima dimmi " + if (v.tipo == Tipo.DETRAZIONE) "la parete" else "il soffitto", false)
            var i = p + 1
            while (i < s.voci.size && s.voci[i].tipo == v.tipo) i++
            modifica { s.voci.add(i, if (materiale.isEmpty()) v else v.copy(nome = "")) }
        }
        ultima = v
        return Esito(risposta)
    }

    private var ultima: Voce? = null
    private var dopoSpalla = false

    private fun misurata(tipo: Tipo, nome: String, t: List<String>, elenco: Boolean = false): Esito {
        val s = stanza ?: return senzaStanza()
        if (tipo == Tipo.DETRAZIONE && s.voci.none { it.tipo.parete || (nome.isEmpty() && t.isEmpty() && it.tipo.soffitto) }) return Esito("Prima dimmi la parete", false)
        if (tipo == Tipo.DETRAZIONE_SOFFITTO && s.voci.none { it.tipo.soffitto }) return Esito("Prima dimmi il soffitto", false)
        if (tipo == Tipo.LARGHEZZA && s.voci.none { it.tipo == Tipo.SPALLA }) return Esito("Prima dimmi la spalla", false)
        val a = Attesa(tipo, nome, elenco)
        attesa = a
        return continua(t) ?: Esito(a.finora(), bip = true)
    }

    /** Un comando nuovo chiude quello in attesa: gli elenchi si salvano, una misura rimasta a metà si scarta con un avviso. */
    private fun lascia(): Esito? {
        val a = attesa ?: return null
        if (a.elenco && a.valori.isNotEmpty()) return chiudiElenco(a)
        attesa = null
        return if (a.valori.isEmpty()) null else Esito("${a.titolo()} non completa, scartata", false)
    }

    /** "Stop". */
    private fun ferma(): Esito {
        val a = attesa!!
        if (a.tipo == Tipo.PARETI && a.valori.isNotEmpty()) return Esito("Manca l'altezza delle pareti", false)
        if (a.elenco && a.valori.isNotEmpty()) return chiudiElenco(a)
        return lascia() ?: Esito("${a.titolo()}, niente da salvare", false)
    }

    private fun chiudiElenco(a: Attesa): Esito {
        val s = stanza ?: return senzaStanza()
        attesa = null
        if (a.tipo != Tipo.SPALLA) return aggiungi(Voce(a.tipo!!, "", a.valori.toList()))
        val voci = a.valori.map { Voce(Tipo.SPALLA, "", listOf(it)) }
        modifica { s.voci.addAll(voci) }
        ultima = voci.last()
        dopoSpalla = !a.elenco
        return Esito((if (voci.size > 1) "Spalle " else "Spalla ") + a.valori.joinToString(" più ") { Rilievo.virgola(it) })
    }

    private fun annullaAttesa(): Esito {
        val a = attesa!!
        if (a.altezza) { a.altezza = false; return Esito(a.finora(), bip = true) }
        if (a.valori.isEmpty()) { attesa = null; return Esito("${a.titolo()}, annullato") }
        val v = a.valori.removeAt(a.valori.size - 1)
        return Esito("Tolto ${Rilievo.virgola(v)}")
    }

    /** Forma e materiale detti dopo "parete" o "soffitto", in qualsiasi ordine. Restituisce le parole che restano. */
    private fun qualita(a: Attesa, parole: List<String>): List<String> {
        var t = parole
        while (true) {
            val x = t.dropWhile { it == "a" || it == "in" || it == "di" }
            val parete = a.tipo!!.parete
            val materiale = when {
                x.isEmpty() -> null
                x[0] in MATERIALI -> x[0] to 1
                (x[0] == "c" || x[0] == "ci") && x.getOrNull(1) == "a" -> "calcestruzzo" to 2
                else -> null
            }
            val forma = when (x.firstOrNull()) {
                "triangolo", "triangolare" -> if (parete) Tipo.PARETE_TRIANGOLO else Tipo.TRIANGOLO
                "trapezio" -> if (parete) Tipo.PARETE_TRAPEZIO else Tipo.TRAPEZIO
                "rettangolo" -> if (parete) Tipo.PARETE else Tipo.SOFFITTO
                else -> null
            }
            if (materiale != null) { a.nome = materiale.first; t = x.drop(materiale.second) }
            else if (forma != null && a.tipo != Tipo.PARETI && a.tipo != Tipo.DETRAZIONE_SOFFITTO) { a.tipo = forma; t = x.drop(1) }
            else return t
        }
    }

    /** Aggiunge le parole appena sentite al comando in attesa. Null se non c'entrano: si continua ad aspettare. */
    private fun continua(parole: List<String>): Esito? {
        val a = attesa ?: return null
        var t = parole.dropWhile { it == "[unk]" }.dropLastWhile { it == "[unk]" }
        if (t.isEmpty()) return null
        if (a.tipo == null) {
            if ("[unk]" in t) return Esito("Non ho capito il nome. Ripeti", false)
            // Una parola qualsiasi non è un piano: si continua ad aspettare.
            if (a.nome == "piano" && t[0] !in PIANI && t[0] !in ORDINALI && !numerica(t[0])) return Esito("Non ho capito il piano. Ripeti", false)
            attesa = null
            return uno(listOf(a.nome) + t)
        }
        if ((a.tipo!!.parete || a.tipo!!.soffitto) && a.valori.isEmpty()) {
            val resto = qualita(a, t)
            if (resto.size < t.size && resto.none { numerica(it) }) return Esito(a.finora(), bip = true)
            t = resto
        }
        val tipo = a.tipo!!
        if (tipo == Tipo.PARETI) return pareti(a, t)
        if (t.none { numerica(it) }) return null

        if (a.elenco) {
            val (unite, prima) = riprendi(a, t.filterNot { it in NOMI })
            val nuove = Numeri.libere(unite) ?: return Esito("Non ho capito. Ripeti l'ultima", false)
            val max = if (tipo == Tipo.SPALLA) 10.0 else 50.0
            nuove.firstOrNull { it <= 0 || it > max }?.let { return Esito("Misura strana, ${Rilievo.virgola(it)} metri. Ripeti", false) }
            a.valori.clear(); a.valori.addAll(prima + nuove)
            return Esito(a.finora(), bip = true)
        }

        // Si può dire anche il nome della misura: "larghezza uno e venti altezza uno e quaranta".
        val attesaOra = tipo.misure[a.valori.size]
        if (t[0] in NOMI && t[0] != attesaOra && attesaOra in NOMI) return Esito("Prima la $attesaOra", false)
        val sep = if (tipo == Tipo.SPALLA) "più" else "per"
        t = t.filterNot { it in setOf("maggiore", "minore", "primo", "secondo") }.map { if (it in NOMI || it == "lato") sep else it }
        t = t.filterIndexed { i, p -> p != sep || (i > 0 && t[i - 1] != sep) }
        val (unite, prima) = riprendi(a, t)
        t = unite.dropWhile { it == sep }.dropLastWhile { it == sep }
        val nuove = Numeri.misure(t, sep) ?: Numeri.libere(t)
            ?: return Esito("Non ho capito. Ripeti ${tipo.misure[a.valori.size]}", false)
        val tutte = prima + nuove
        if (tipo == Tipo.SPALLA) {
            if (tutte.size > 1 && sep !in t) return Esito("Una misura sola. Per dirne tante di' spalle", false)
            tutte.firstOrNull { it <= 0 || it > 10 }?.let { return Esito("Misura strana, ${Rilievo.virgola(it)} metri. Ripeti", false) }
            a.valori.clear(); a.valori.addAll(tutte)
            return chiudiElenco(a)
        }
        if (tutte.size > tipo.misure.size) return Esito("Troppe misure. Ripeti ${tipo.misure[a.valori.size]}", false)
        tutte.forEachIndexed { i, v ->
            if (v <= 0 || v > tipo.massimi[i]) return Esito("Misura strana, ${Rilievo.virgola(v)} metri. Ripeti ${tipo.misure[a.valori.size]}", false)
        }
        a.valori.clear(); a.valori.addAll(tutte)
        if (tutte.size < tipo.misure.size) return Esito(a.finora(), bip = true)
        attesa = null
        return aggiungi(Voce(tipo, a.nome, tutte))
    }

    /** Una pausa dentro la misura: "quattro" ... "e venti". Restituisce le parole complete e le misure già sicure. */
    private fun riprendi(a: Attesa, t: List<String>): Pair<List<String>, List<Double>> {
        val u = a.valori.lastOrNull(); val p = t.firstOrNull()
        // Anche "due" ... "settanta" è 2,70: una misura da 70 metri non esiste.
        val centimetri = (Numeri.parole[p] ?: 0) in 20..99 && t.getOrNull(1).let { it != "metri" && it?.startsWith("centimetr") != true }
        return if (u != null && u % 1.0 == 0.0 && u < 20 && (p == "e" || p == "virgola" || centimetri))
            (listOf(u.toInt().toString()) + t) to a.valori.dropLast(1) else t to a.valori.toList()
    }

    /** "Pareti": tante lunghezze, poi "altezza" una volta sola. */
    private fun pareti(a: Attesa, t: List<String>): Esito? {
        val k = t.indexOf("altezza")
        val lunghezze = if (a.altezza) emptyList() else (if (k >= 0) t.take(k) else t).filterNot { it == "lunghezza" || it == "larghezza" }
        val alta = if (k >= 0) t.drop(k + 1) else if (a.altezza) t else emptyList()
        if (k < 0 && t.none { numerica(it) }) return null
        // "Pareti quattro per tre" è una parete sola.
        if (k < 0 && !a.altezza && a.valori.isEmpty() && "per" in t) Numeri.misure(t, "per")?.takeIf { it.size == 2 && it[1] <= 12 }?.let {
            attesa = null
            return aggiungi(Voce(Tipo.PARETE, a.nome, it))
        }
        if (lunghezze.any { numerica(it) }) {
            val (unite, prima) = riprendi(a, lunghezze)
            val nuove = Numeri.libere(unite) ?: return Esito("Non ho capito. Ripeti l'ultima lunghezza", false)
            nuove.firstOrNull { it <= 0 || it > 50 }?.let { return Esito("Misura strana, ${Rilievo.virgola(it)} metri. Ripeti", false) }
            a.valori.clear(); a.valori.addAll(prima + nuove)
        }
        if (k < 0 && !a.altezza) return Esito(a.finora(), bip = true)
        if (a.valori.isEmpty()) return Esito("Prima le lunghezze delle pareti", false)
        if (alta.none { numerica(it) }) { a.altezza = true; return Esito(a.finora(), bip = true) }
        val h = Numeri.libere(alta)?.singleOrNull()
        a.altezza = true
        if (h == null) return Esito("Non ho capito l'altezza. Ripeti", false)
        if (h <= 0 || h > 12) return Esito("Altezza strana, ${Rilievo.virgola(h)} metri. Ripeti", false)
        attesa = null
        return aggiungi(Voce(Tipo.PARETI, a.nome, a.valori + h))
    }

    private fun numerica(p: String) = Numeri.parole.containsKey(p) || p.any(Char::isDigit)

    private fun aspettaNome(cosa: String): Esito { attesa = Attesa(null, cosa); return Esito("${Rilievo.maiuscola(cosa)} …", bip = true) }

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
            "pareti" -> misurata(Tipo.PARETI, "", resto, true)
            "finestra", "porta" -> misurata(Tipo.DETRAZIONE, p[0], resto)
            "detrazione" -> when (val d = resto.firstOrNull()) {
                in SOFFITTI -> {
                    val a = Attesa(Tipo.DETRAZIONE_SOFFITTO, if (d == "controsoffitto") "cartongesso" else "")
                    val misure = qualita(a, resto.drop(1))
                    misurata(Tipo.DETRAZIONE_SOFFITTO, a.nome, misure)
                }
                "finestra", "porta" -> misurata(Tipo.DETRAZIONE, d!!, resto.drop(1))
                "parete", "superficie" -> misurata(Tipo.DETRAZIONE, "", resto.drop(1))
                else -> misurata(Tipo.DETRAZIONE, "", resto)
            }
            "larghezza" -> misurata(Tipo.LARGHEZZA, "", resto)
            "aggiungi" -> when {
                "foto" in resto.take(2) -> if (stanza == null) senzaStanza() else Esito("Fotocamera", foto = true)
                "schizzo" in resto.take(2) -> if (stanza == null) senzaStanza() else Esito("Schizzo", schizzo = true)
                else -> null
            }
            "spalla", "testata" -> misurata(Tipo.SPALLA, "", resto)
            "spalle", "testate" -> misurata(Tipo.SPALLA, "", resto, true)
            "paraspigoli" -> misurata(Tipo.PARASPIGOLI, "", resto, true)
            "tagli" -> misurata(Tipo.TAGLI, "", resto, true)
            "zoccolini" -> misurata(Tipo.ZOCCOLINI, "", resto, true)
            "trim" -> misurata(Tipo.TRIM, "", resto, true)
            "soffitto" -> misurata(Tipo.SOFFITTO, "", resto)
            "controsoffitto" -> misurata(Tipo.SOFFITTO, "cartongesso", resto)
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

    fun aggiungiSchizzo(indiceStanza: Int, file: String): Boolean {
        val s = rilievo.stanze.getOrNull(indiceStanza) ?: return false
        modifica { s.voci.add(Voce(Tipo.SCHIZZO, file)) }
        return true
    }

    companion object {
        const val CHIEDI_TITOLO = "Come si chiama il rilievo?"
        const val CHIEDI_PIANO = "Che piano?"
        private val PIANI = setOf("terra", "interrato", "seminterrato", "rialzato", "mansarda", "sottotetto")
        private val TRIM = setOf("trim", "trimmer", "rimmel", "kimmel", "trimmel", "trimel", "trimmellino", "trim-l", "triml")
        val MATERIALI = listOf("cotto", "calcestruzzo", "cartongesso", "legno")
        private val SPALLE = setOf("spalla", "spalle", "testata", "testate")
        private val SOFFITTI = setOf("soffitto", "controsoffitto")
        /** Comandi che non toccano quello che si sta dettando. */
        private val LETTURA = setOf("ripeti", "leggi")
        private val ORDINALI = setOf("primo", "secondo", "terzo", "quarto", "quinto", "sesto", "settimo", "ottavo", "nono", "decimo")
        private val NOMI = setOf("lunghezza", "larghezza", "altezza")
        private val CHIAVI = setOf("piano", "nuova", "stanza", "parete", "pareti", "finestra", "porta", "detrazione", "spalla", "spalle",
            "testata", "testate", "soffitto", "controsoffitto", "paraspigoli", "tagli",
            "zoccolini", "trim", "larghezza", "aggiungi", "annulla", "stop", "ripeti", "leggi", "fine")

        /** Le sole parole che il riconoscitore ascolta fuori dalle note. */
        val vocabolario: List<String> = (CHIAVI - "paraspigoli" + (TRIM.take(4)) + listOf("mel", "melle", "elle", "lino") + ORDINALI + MATERIALI + listOf("para", "spigoli", "spigolo", "taglio", "svedesi", "svedese",
            "zoccoli", "zoccolo", "battiscopa", "contro", "carton", "gesso", "cemento", "armato", "beton", "ca", "ci", "mattone", "mattoni", "in",
            "schizzo", "disegno", "superficie", "triangolo", "trapezio", "rettangolo", "triangolare", "lunghezza", "altezza", "lato", "maggiore",
            "minore", "foto", "nota", "ultima",
            "rilievo", "per", "più", "e", "virgola", "metri", "metro", "centimetri", "mezzo",
            "terra", "interrato", "seminterrato", "rialzato", "primo", "secondo", "terzo", "quarto", "quinto", "sesto",
            "mansarda", "sottotetto", "cucina", "soggiorno", "salone", "sala", "pranzo", "bagno", "camera", "cameretta",
            "matrimoniale", "singola", "corridoio", "ingresso", "disimpegno", "ripostiglio", "studio", "ufficio", "lavanderia",
            "cantina", "garage", "balcone", "terrazzo", "veranda", "taverna", "scala", "scale", "cabina", "armadio",
            "antibagno", "grande", "piccola", "piccolo", "principale", "ospiti", "servizio", "di", "da", "a", "b", "c") +
            Numeri.parole.filterValues { it < 100 || it % 100 == 0 }.keys).distinct()

        /** Vocabolario più i modi tipici di dire una misura: così "tre e venti" viene riconosciuto intero. */
        val grammatica: List<String> = run {
            val interi = Numeri.parole.filterValues { it in 0..12 }.keys - "una" - "un"
            val centimetri = Numeri.parole.filterValues { it in 10..99 }.keys
            vocabolario + interi.flatMap { i -> centimetri.map { "$i e $it" } + listOf("$i e zero cinque", "$i metri", "$i per", "per $i") }
        }
    }
}
