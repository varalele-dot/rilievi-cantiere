package it.rilievi.cantiere

import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Scrive il file .xlsx: misure in un foglio, foto e schizzi ingranditi in fogli a parte. */
object Excel {
    private const val TITOLO = 1; private const val GRASSETTO = 2; private const val NUM = 3
    private const val NUM_GRASSETTO = 4; private const val A_CAPO = 5; private const val LINK = 6

    private class Foglio {
        val xml = StringBuilder(); var riga = 0
        fun riga(vararg celle: String?, altezza: Int = 15) { riga++; xml.append("<row r=\"$riga\" ht=\"$altezza\" customHeight=\"1\">"); celle.forEach { if (it != null) xml.append(it) }; xml.append("</row>") }
        fun prossima() = riga + 1
        fun t(col: Char, s: String, stile: Int = 0) =
            "<c r=\"$col${prossima()}\" t=\"inlineStr\" s=\"$stile\"><is><t xml:space=\"preserve\">${esc(s)}</t></is></c>"
        fun f(col: Char, formula: String, v: Double, stile: Int = NUM) =
            "<c r=\"$col${prossima()}\" s=\"$stile\"><f>$formula</f><v>${String.format(Locale.US, "%.6f", v)}</v></c>"
    }

    private fun esc(s: String) = s.filter { it >= ' ' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private const val LARGO = 690; private const val ALTO = 520

    /** Larghezza e altezza di un JPEG o di un PNG, lette dall'intestazione. */
    fun dimensioni(b: ByteArray): Pair<Int, Int>? {
        fun u(i: Int) = b[i].toInt() and 255
        if (b.size > 24 && u(0) == 0x89 && u(1) == 0x50) return Pair(u(18) * 256 + u(19), u(22) * 256 + u(23))
        var i = 2
        while (i + 9 < b.size && u(i) == 0xFF) {
            val m = u(i + 1)
            if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) return Pair(u(i + 7) * 256 + u(i + 8), u(i + 5) * 256 + u(i + 6))
            i += 2 + u(i + 2) * 256 + u(i + 3)
        }
        return null
    }

    private const val NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val PREL = "http://schemas.openxmlformats.org/package/2006/relationships"

    /** Nome di foglio accettato da Excel: niente simboli vietati, al massimo 31 caratteri, mai ripetuto. */
    fun nomeFoglio(nome: String, usati: MutableSet<String>, coda: String = ""): String {
        val base = nome.map { if (it in "[]:*?/\\'" || it < ' ') ' ' else it }.joinToString("").replace(Regex(" +"), " ").trim().ifEmpty { "Stanza" }
        var n = 1
        while (true) {
            val fine = coda + if (n > 1) " ($n)" else ""
            val x = base.take(31 - fine.length).trim() + fine
            if (usati.add(x.lowercase())) return x
            n++
        }
    }

    /** "Piano terra", "Cucina" = PT_Cucina. */
    fun nomeStanza(piano: String, stanza: String) = Rilievo.sigla(piano).let { if (it.isEmpty()) stanza else "${it}_$stanza" }

    /** Il contenuto di un foglio: righe, immagini appoggiate alle celle e collegamenti ad altri fogli. */
    private class Pagina(val nome: String, val colonne: List<Int>) {
        val f = Foglio(); val disegno = StringBuilder(); val rel = StringBuilder(); val link = StringBuilder()
        val immagini = mutableListOf<File>(); private var nRel = 0

        /** Immagine di w per h pixel nella colonna B, a partire dalla prossima riga. */
        fun immagine(file: File, etichetta: String, w: Int, h: Int, inCella: Boolean, vaiA: String? = null) {
            immagini.add(file)
            val id = immagini.size; val r = f.riga
            nRel++; val rid = nRel
            rel.append("<Relationship Id=\"rId$rid\" Type=\"$REL/image\" Target=\"../media/@@${immagini.size - 1}@@\"/>")
            var clic = ""
            if (vaiA != null) {
                nRel++
                rel.append("<Relationship Id=\"rId$nRel\" Type=\"$REL/hyperlink\" Target=\"#${esc(rif(vaiA)).replace("\"", "&quot;")}\"/>")
                clic = "<a:hlinkClick r:id=\"rId$nRel\" tooltip=\"Apri lo schizzo grande\"/>"
            }
            val da = "<xdr:from><xdr:col>1</xdr:col><xdr:colOff>47625</xdr:colOff><xdr:row>$r</xdr:row><xdr:rowOff>47625</xdr:rowOff></xdr:from>"
            disegno.append(if (inCella) "<xdr:twoCellAnchor editAs=\"twoCell\">$da<xdr:to><xdr:col>1</xdr:col><xdr:colOff>${(w + 5) * 9525}</xdr:colOff><xdr:row>$r</xdr:row><xdr:rowOff>${(h + 5) * 9525}</xdr:rowOff></xdr:to>"
                else "<xdr:oneCellAnchor>$da<xdr:ext cx=\"${w * 9525}\" cy=\"${h * 9525}\"/>")
                .append("<xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\"${id + 1}\" name=\"${esc(etichetta).replace("\"", "&quot;")}\">$clic</xdr:cNvPr><xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr></xdr:nvPicPr><xdr:blipFill><a:blip r:embed=\"rId$rid\"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"${w * 9525}\" cy=\"${h * 9525}\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/>")
                .append(if (inCella) "</xdr:twoCellAnchor>" else "</xdr:oneCellAnchor>")
        }

        /** Rende cliccabile la cella della prossima riga. */
        fun collega(col: Char, vaiA: String) {
            link.append("<hyperlink ref=\"$col${f.prossima()}\" location=\"${esc(rif(vaiA)).replace("\"", "&quot;")}\" display=\"Apri\"/>")
        }

        private fun rif(foglio: String) = "'${foglio.replace("'", "''")}'!A1"

        fun xml() = "<worksheet xmlns=\"$NS\" xmlns:r=\"$REL\"><sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr><cols>" +
            colonne.mapIndexed { i, w -> "<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>" }.joinToString("") +
            "</cols><sheetData>${f.xml}</sheetData>" + (if (link.isEmpty()) "" else "<hyperlinks>$link</hyperlinks>") +
            "<pageSetup paperSize=\"9\" fitToWidth=\"1\" fitToHeight=\"0\"/>" + (if (immagini.isEmpty()) "" else "<drawing r:id=\"rId1\"/>") + "</worksheet>"
    }

    private fun entro(dim: Pair<Int, Int>, largo: Int, alto: Int): Pair<Int, Int> {
        val k = minOf(largo.toDouble() / dim.first, alto.toDouble() / dim.second)
        return maxOf(1, (dim.first * k).toInt()) to maxOf(1, (dim.second * k).toInt())
    }

    /** Una parete o un soffitto con le superfici che gli si tolgono. */
    private class Blocco(val voce: Voce, val detrazioni: MutableList<Voce> = mutableListOf())

    private fun blocchi(s: Stanza, pareti: Boolean): Map<String, List<Blocco>> {
        val out = mutableListOf<Blocco>()
        for (v in s.voci) {
            if (if (pareti) v.tipo.parete else v.tipo.soffitto) out.add(Blocco(v))
            else if (v.tipo == if (pareti) Tipo.DETRAZIONE else Tipo.DETRAZIONE_SOFFITTO) out.lastOrNull()?.detrazioni?.add(v)
        }
        // Prima le generiche, poi un materiale alla volta: mai mescolati.
        return out.groupBy { it.voce.materiale }.toSortedMap(compareBy { if (it.isEmpty()) -1 else Comandi.MATERIALI.indexOf(it) })
    }

    private fun categoria(pareti: Boolean, materiale: String) = when {
        !pareti && materiale == "cartongesso" -> "Soffitti in cartongesso (controsoffitti)"
        else -> (if (pareti) "Pareti" else "Soffitti") + if (materiale.isEmpty()) "" else " in $materiale"
    }

    fun scrivi(r: Rilievo, out: OutputStream, cartella: File? = null) {
        val prima = Pagina("Rilievo", listOf(34, 46, 40, 24)); val f = prima.f
        val usati = mutableSetOf("rilievo")
        val altre = mutableListOf<Pagina>()
        fun file(v: Voce) = cartella?.let { File(it, v.nome) }?.takeIf { it.exists() }
        fun formula(v: Voce) = (if (v.tipo == Tipo.DETRAZIONE || v.tipo == Tipo.DETRAZIONE_SOFFITTO) "-" else "") + v.testo()

        // I fogli delle foto si preparano prima, così vengono subito dopo "Rilievo".
        r.stanze.filter { s -> s.voci.any { it.tipo == Tipo.FOTO } }.groupBy { it.piano to it.nome }.forEach { (chiave, stanze) ->
            val p = Pagina(nomeFoglio(nomeStanza(chiave.first, chiave.second), usati), listOf(24, 100))
            p.f.riga(p.f.t('A', chiave.second, TITOLO), p.f.t('B', chiave.first, TITOLO), altezza = 24)
            stanze.flatMap { it.voci }.filter { it.tipo == Tipo.FOTO }.forEachIndexed { i, v ->
                val x = file(v); val dim = x?.let { dimensioni(it.readBytes()) }
                if (x == null || dim == null) p.f.riga(p.f.t('A', "Foto ${i + 1}"), p.f.t('B', "Foto non trovata"))
                else {
                    val (w, h) = entro(dim, LARGO, ALTO)
                    p.immagine(x, "Foto ${i + 1}", w, h, true)
                    p.f.riga(p.f.t('A', "Foto ${i + 1}"), altezza = ((h + 10) * 3 + 3) / 4)
                }
            }
            altre.add(p)
        }

        class Somma(val s: Stanza, val pareti: Boolean, val materiale: String, val righe: IntRange, val valore: Double)
        val somme = mutableListOf<Somma>()
        if (r.titolo.isNotEmpty()) { f.riga(f.t('A', r.titolo, TITOLO), altezza = 24); f.riga() }
        var piano: String? = null
        for (s in r.stanze) {
            if (s.piano != piano) { piano = s.piano; if (piano.isNotEmpty()) f.riga(f.t('A', piano, TITOLO), altezza = 20) }
            f.riga(f.t('A', s.nome, TITOLO), altezza = 20)
            f.riga(f.t('A', "Voce", GRASSETTO), f.t('B', "Misure", GRASSETTO), f.t('C', "Risultato", GRASSETTO),
                if (s.voci.any { it.tipo == Tipo.SPALLA && it.valori.size == 2 }) f.t('D', "Larghezze spalle", GRASSETTO) else null)

            fun superfici(pareti: Boolean) {
                var n = 0
                for ((materiale, gruppo) in blocchi(s, pareti)) {
                    val inizio = f.prossima(); var somma = 0.0
                    for (b in gruppo) {
                        val v = b.voce
                        val nome = (if (v.tipo == Tipo.PARETI) "Pareti ${++n}" else if (pareti) "Parete ${++n}" else "Soffitto ${++n}") +
                            (if (materiale.isEmpty()) "" else " in $materiale") + when (v.tipo) {
                                Tipo.PARETE_TRIANGOLO, Tipo.TRIANGOLO -> ": triangolo"
                                Tipo.PARETE_TRAPEZIO, Tipo.TRAPEZIO -> ": trapezio"
                                else -> ""
                            }
                        f.riga(f.t('A', nome), f.t('B', v.testo(), capo(v.testo())), f.f('C', formula(v), v.risultato()), altezza = alta(v.testo()))
                        somma += v.risultato()
                        for (d in b.detrazioni) {
                            f.riga(f.t('A', "   " + if (pareti) "Detrazione" + (if (d.nome.isEmpty()) "" else ": ${d.nome}") else "Detrazione soffitto"),
                                f.t('B', d.testo()), f.f('C', formula(d), d.risultato()))
                            somma += d.risultato()
                        }
                    }
                    somme.add(Somma(s, pareti, materiale, inizio..f.riga, somma))
                }
            }
            superfici(true)
            superfici(false)

            val spalle = s.voci.filter { it.tipo == Tipo.SPALLA }
            if (spalle.isNotEmpty()) {
                val somma = spalle.joinToString("+") { it.testo() }
                f.riga(f.t('A', "Spalle o testate (m)"), f.t('B', somma, capo(somma)), f.f('C', somma, spalle.sumOf { it.risultato() }),
                    if (spalle.any { it.valori.size == 2 }) f.t('D', spalle.joinToString(" / ") { v -> v.valori.getOrNull(1)?.let { Rilievo.punto(it) } ?: "-" }, A_CAPO) else null, altezza = alta(somma))
            }
            for ((tipo, nome) in listOf(Tipo.PARASPIGOLI to "Paraspigoli (m)", Tipo.TAGLI to "Tagli svedesi (m)", Tipo.ZOCCOLINI to "Zoccolini (m)", Tipo.TRIM to "Trim-L (m)")) {
                val voci = s.voci.filter { it.tipo == tipo }
                if (voci.isEmpty()) continue
                val somma = voci.joinToString("+") { it.testo() }
                f.riga(f.t('A', nome), f.t('B', somma, capo(somma)), f.f('C', somma, voci.sumOf { it.risultato() }), altezza = alta(somma))
            }

            s.voci.filter { it.tipo == Tipo.NOTA }.forEach { f.riga(f.t('A', it.titolo.ifEmpty { "Nota" }, A_CAPO), f.t('B', it.nome, A_CAPO), altezza = maxOf(alta(it.nome), alta(it.titolo, 28))) }

            s.voci.filter { it.tipo == Tipo.SCHIZZO }.forEachIndexed { i, v ->
                val x = file(v); val dim = x?.let { dimensioni(it.readBytes()) }; val nome = "Schizzo ${i + 1}"
                if (x == null || dim == null) { f.riga(f.t('A', nome), f.t('B', "Schizzo non trovato")); return@forEachIndexed }
                val grande = Pagina(nomeFoglio(nomeStanza(s.piano, s.nome), usati, " schizzo ${i + 1}"), listOf(4, 160))
                grande.collega('B', "Rilievo")
                grande.f.riga(grande.f.t('B', "Torna al rilievo", LINK), altezza = 20)
                val (gw, gh) = entro(dim, 1400, 860)
                grande.immagine(x, nome, gw, gh, false)
                grande.f.riga()
                altre.add(grande)
                val (w, h) = entro(dim, 300, 80)
                prima.immagine(x, nome, w, h, true, grande.nome)
                prima.collega('A', grande.nome); prima.collega('C', grande.nome)
                f.riga(f.t('A', nome, LINK), f.t('C', "Clicca per vederlo grande", LINK), altezza = ((h + 10) * 3 + 3) / 4)
            }
            f.riga()
        }

        // Riassunto unico in fondo, diviso per tipo di superficie, con formule collegate alle misure.
        f.riga(f.t('A', "Riassunto superfici", TITOLO), altezza = 20)
        f.riga(f.t('A', "Piano", GRASSETTO), f.t('B', "Stanza", GRASSETTO), f.t('C', "Tipo", GRASSETTO), f.t('D', "Superficie netta (m²)", GRASSETTO))
        val celle = linkedMapOf<Pair<Boolean, String>, MutableList<Int>>()
        for (x in somme) {
            celle.getOrPut(x.pareti to x.materiale) { mutableListOf() }.add(f.prossima())
            f.riga(f.t('A', x.s.piano), f.t('B', x.s.nome), f.t('C', categoria(x.pareti, x.materiale)), f.f('D', "SUM(C${x.righe.first}:C${x.righe.last})", x.valore))
        }
        f.riga()
        f.riga(f.t('A', "Totale generale", TITOLO), altezza = 20)
        for (pareti in listOf(true, false)) {
            val tipi = celle.keys.filter { it.first == pareti }.sortedBy { if (it.second.isEmpty()) -1 else Comandi.MATERIALI.indexOf(it.second) }
            if (tipi.isEmpty()) continue
            val inizio = f.prossima()
            for (t in tipi) f.riga(f.t('C', categoria(pareti, t.second)), f.f('D', celle.getValue(t).joinToString("+") { "D$it" }, somme.filter { it.pareti == pareti && it.materiale == t.second }.sumOf { it.valore }))
            f.riga(f.t('C', if (pareti) "Totale pareti" else "Totale soffitti", GRASSETTO), f.f('D', "SUM(D$inizio:D${f.riga})", somme.filter { it.pareti == pareti }.sumOf { it.valore }, NUM_GRASSETTO))
        }

        val pagine = listOf(prima) + altre
        // Lo stesso schizzo compare due volte nel file ma si salva una volta sola.
        val media = pagine.flatMap { it.immagini }.distinct().withIndex().associate { (i, x) -> x to "img${i + 1}.${x.extension.lowercase().ifEmpty { "jpg" }}" }

        val testa = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val ct = "application/vnd.openxmlformats-officedocument.spreadsheetml"
        val file = linkedMapOf<String, String>()
        file["[Content_Types].xml"] = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/><Default Extension=\"png\" ContentType=\"image/png\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"$ct.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"$ct.styles+xml\"/>" +
            (1..pagine.size).joinToString("") { "<Override PartName=\"/xl/worksheets/sheet$it.xml\" ContentType=\"$ct.worksheet+xml\"/>" } +
            pagine.indices.filter { pagine[it].immagini.isNotEmpty() }.joinToString("") { "<Override PartName=\"/xl/drawings/drawing${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>" } + "</Types>"
        file["_rels/.rels"] = "<Relationships xmlns=\"$PREL\"><Relationship Id=\"rId1\" Type=\"$REL/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"
        file["xl/workbook.xml"] = "<workbook xmlns=\"$NS\" xmlns:r=\"$REL\"><sheets>" +
            pagine.mapIndexed { i, x -> "<sheet name=\"${esc(x.nome).replace("\"", "&quot;")}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") +
            "</sheets><calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>"
        file["xl/_rels/workbook.xml.rels"] = "<Relationships xmlns=\"$PREL\">" +
            (1..pagine.size).joinToString("") { "<Relationship Id=\"rId$it\" Type=\"$REL/worksheet\" Target=\"worksheets/sheet$it.xml\"/>" } +
            "<Relationship Id=\"rId${pagine.size + 1}\" Type=\"$REL/styles\" Target=\"styles.xml\"/></Relationships>"
        file["xl/styles.xml"] = STILI
        pagine.forEachIndexed { i, x ->
            file["xl/worksheets/sheet${i + 1}.xml"] = x.xml()
            if (x.immagini.isNotEmpty()) {
                file["xl/worksheets/_rels/sheet${i + 1}.xml.rels"] = "<Relationships xmlns=\"$PREL\"><Relationship Id=\"rId1\" Type=\"$REL/drawing\" Target=\"../drawings/drawing${i + 1}.xml\"/></Relationships>"
                file["xl/drawings/drawing${i + 1}.xml"] = "<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"$REL\">${x.disegno}</xdr:wsDr>"
                file["xl/drawings/_rels/drawing${i + 1}.xml.rels"] = "<Relationships xmlns=\"$PREL\">" + x.rel.replace(Regex("@@(\\d+)@@")) { media.getValue(x.immagini[it.groupValues[1].toInt()]) } + "</Relationships>"
            }
        }
        ZipOutputStream(out).use { z ->
            file.forEach { (nome, x) -> z.putNextEntry(ZipEntry(nome)); z.write((testa + x).toByteArray(Charsets.UTF_8)); z.closeEntry() }
            media.forEach { (x, nome) -> z.putNextEntry(ZipEntry("xl/media/$nome")); x.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
    }

    private fun capo(testo: String) = if (alta(testo) > 15) A_CAPO else 0
    private fun alta(testo: String, perRiga: Int = 42) = minOf(400, 15 * (1 + maxOf(0, testo.length - 1) / perRiga))

    private const val STILI = "<styleSheet xmlns=\"$NS\"><fonts count=\"4\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"14\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font><font><u/><sz val=\"11\"/><color rgb=\"FF0563C1\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"7\"><xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"49\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"49\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"2\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"2\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\"/><xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment vertical=\"top\" wrapText=\"1\"/></xf><xf numFmtId=\"0\" fontId=\"3\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/></cellXfs></styleSheet>"
}
