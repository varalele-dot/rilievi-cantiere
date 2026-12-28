package it.rilievi.cantiere

import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Scrive il file .xlsx: un unico foglio, misure come testo e formula nella cella a fianco. */
object Excel {
    private const val TITOLO = 1; private const val GRASSETTO = 2; private const val NUM = 3
    private const val NUM_GRASSETTO = 4; private const val A_CAPO = 5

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

    /** Larghezza e altezza di un JPEG, lette dall'intestazione. */
    fun dimensioni(b: ByteArray): Pair<Int, Int>? {
        fun u(i: Int) = b[i].toInt() and 255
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
    fun nomeFoglio(nome: String, coda: String, usati: MutableSet<String>): String {
        fun pulisci(s: String) = s.map { if (it in "[]:*?/\\'" || it < ' ') ' ' else it }.joinToString("").replace(Regex(" +"), " ").trim()
        var fine = if (coda.isEmpty()) "" else " - " + pulisci(coda).take(14)
        val base = pulisci(nome).ifEmpty { "Stanza" }
        var n = 1
        while (true) {
            val x = base.take(31 - fine.length).trim() + fine
            if (usati.add(x.lowercase())) return x
            n++
            fine = (if (coda.isEmpty()) "" else " - " + pulisci(coda).take(14)) + " ($n)"
        }
    }

    private class FoglioFoto(val nome: String, val xml: String, val disegno: String, val foto: List<File>)

    private fun foglio(righe: CharSequence, colonne: List<Int>, disegno: Boolean) =
        "<worksheet xmlns=\"$NS\" xmlns:r=\"$REL\"><sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr><cols>" +
            colonne.mapIndexed { i, w -> "<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>" }.joinToString("") +
            "</cols><sheetData>$righe</sheetData><pageSetup paperSize=\"9\" fitToWidth=\"1\" fitToHeight=\"0\"/>" +
            (if (disegno) "<drawing r:id=\"rId1\"/>" else "") + "</worksheet>"

    /** Una foto per riga, in ordine di scatto, ognuna agganciata alla sua cella. */
    private fun foglioFoto(nome: String, piano: String, stanza: String, scatti: List<File?>): FoglioFoto {
        val f = Foglio(); val d = StringBuilder(); val foto = mutableListOf<File>()
        f.riga(f.t('A', stanza, TITOLO), f.t('B', piano, TITOLO), altezza = 24)
        scatti.forEachIndexed { i, file ->
            val dim = file?.let { dimensioni(it.readBytes()) }
            if (file == null || dim == null) { f.riga(f.t('A', "Foto ${i + 1}"), f.t('B', "Foto non trovata")); return@forEachIndexed }
            val scala = minOf(LARGO.toDouble() / dim.first, ALTO.toDouble() / dim.second)
            val w = (dim.first * scala).toInt(); val h = (dim.second * scala).toInt()
            foto.add(file); val id = foto.size; val r = f.riga
            d.append("<xdr:twoCellAnchor editAs=\"twoCell\"><xdr:from><xdr:col>1</xdr:col><xdr:colOff>47625</xdr:colOff><xdr:row>$r</xdr:row><xdr:rowOff>47625</xdr:rowOff></xdr:from>")
                .append("<xdr:to><xdr:col>1</xdr:col><xdr:colOff>${(w + 5) * 9525}</xdr:colOff><xdr:row>$r</xdr:row><xdr:rowOff>${(h + 5) * 9525}</xdr:rowOff></xdr:to>")
                .append("<xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\"${id + 1}\" name=\"Foto ${i + 1}\"/><xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr></xdr:nvPicPr><xdr:blipFill><a:blip r:embed=\"rId$id\"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"${w * 9525}\" cy=\"${h * 9525}\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:twoCellAnchor>")
            f.riga(f.t('A', "Foto ${i + 1}"), altezza = ((h + 10) * 3 + 3) / 4)
        }
        return FoglioFoto(nome, foglio(f.xml, listOf(24, 100), foto.isNotEmpty()), d.toString(), foto)
    }

    fun scrivi(r: Rilievo, out: OutputStream, cartellaFoto: File? = null) {
        val f = Foglio()
        class Somma(val s: Stanza, val pareti: IntRange, val soffitti: IntRange)
        val somme = mutableListOf<Somma>()
        var piano: String? = null
        for (s in r.stanze) {
            if (s.piano != piano) { piano = s.piano; if (piano.isNotEmpty()) f.riga(f.t('A', piano, TITOLO), altezza = 20) }
            f.riga(f.t('A', s.nome, TITOLO), altezza = 20)
            f.riga(f.t('A', "Voce", GRASSETTO), f.t('B', "Misure", GRASSETTO), f.t('C', "Risultato", GRASSETTO),
                if (s.voci.any { it.tipo == Tipo.SPALLA && it.valori.size == 2 }) f.t('D', "Larghezze spalle", GRASSETTO) else null)

            val p0 = f.prossima(); var n = 0
            for (v in s.voci.filter { it.tipo.parete || it.tipo == Tipo.DETRAZIONE }) {
                val nome = if (v.tipo.parete) "Parete ${++n}" + when (v.tipo) { Tipo.PARETE_TRIANGOLO -> ": triangolo"; Tipo.PARETE_TRAPEZIO -> ": trapezio"; else -> "" }
                    else "   Detrazione" + (if (v.nome.isEmpty()) "" else ": ${v.nome}")
                f.riga(f.t('A', nome), f.t('B', v.testo()), f.f('C', (if (v.tipo.parete) "" else "-") + v.testo(), v.risultato()))
            }
            val pareti = p0..f.riga

            val spalle = s.voci.filter { it.tipo == Tipo.SPALLA }
            if (spalle.isNotEmpty()) {
                val somma = spalle.joinToString("+") { it.testo() }
                f.riga(f.t('A', "Spalle o testate (m)"), f.t('B', somma), f.f('C', somma, spalle.sumOf { it.risultato() }),
                    if (spalle.any { it.valori.size == 2 }) f.t('D', spalle.joinToString(" / ") { v -> v.valori.getOrNull(1)?.let { Rilievo.punto(it) } ?: "-" }) else null)
            }

            val s0 = f.prossima(); n = 0
            for (v in s.voci.filter { it.tipo.soffitto || it.tipo == Tipo.DETRAZIONE_SOFFITTO }) {
                val nome = if (v.tipo.soffitto) "Soffitto ${++n}: " + when (v.tipo) { Tipo.TRIANGOLO -> "triangolo"; Tipo.TRAPEZIO -> "trapezio"; else -> "rettangolo" }
                    else "   Detrazione soffitto"
                f.riga(f.t('A', nome), f.t('B', v.testo()), f.f('C', (if (v.tipo.soffitto) "" else "-") + v.testo(), v.risultato()))
            }
            somme.add(Somma(s, pareti, s0..f.riga))
            s.voci.filter { it.tipo == Tipo.NOTA }.forEach { f.riga(f.t('A', "Nota"), f.t('B', it.nome, A_CAPO), altezza = minOf(400, 15 * (1 + it.nome.length / 38))) }
            f.riga()
        }

        // Riassunto unico in fondo, con formule collegate alle misure.
        f.riga(f.t('A', "Riassunto superfici", TITOLO), altezza = 20)
        f.riga(f.t('A', "Piano", GRASSETTO), f.t('B', "Stanza", GRASSETTO), f.t('C', "Pareti nette (m²)", GRASSETTO), f.t('D', "Soffitto netto (m²)", GRASSETTO))
        val r0 = f.prossima()
        fun cella(col: Char, righe: IntRange, v: Double) = if (righe.isEmpty()) f.f(col, "0", 0.0) else f.f(col, "SUM(C${righe.first}:C${righe.last})", v)
        val totP = somme.map { x -> x.s.voci.filter { it.tipo.parete || it.tipo == Tipo.DETRAZIONE }.sumOf { it.risultato() } }
        val totS = somme.map { x -> x.s.voci.filter { it.tipo.soffitto || it.tipo == Tipo.DETRAZIONE_SOFFITTO }.sumOf { it.risultato() } }
        somme.forEachIndexed { i, x -> f.riga(f.t('A', x.s.piano), f.t('B', x.s.nome), cella('C', x.pareti, totP[i]), cella('D', x.soffitti, totS[i])) }
        val r1 = f.riga
        f.riga(f.t('A', "Totale generale", GRASSETTO), f.f('C', "SUM(C$r0:C$r1)", totP.sum(), NUM_GRASSETTO), f.f('D', "SUM(D$r0:D$r1)", totS.sum(), NUM_GRASSETTO))

        // Un foglio di foto per stanza; il piano entra nel nome solo se serve a distinguere due stanze.
        val conFoto = r.stanze.filter { s -> s.voci.any { it.tipo == Tipo.FOTO } }.groupBy { it.piano to it.nome }
        val usati = mutableSetOf("rilievo")
        val fogli = conFoto.map { (chiave, stanze) ->
            val doppio = conFoto.keys.count { it.second.equals(chiave.second, true) } > 1
            foglioFoto(nomeFoglio(chiave.second, if (doppio) chiave.first else "", usati), chiave.first, chiave.second,
                stanze.flatMap { it.voci }.filter { it.tipo == Tipo.FOTO }.map { v -> cartellaFoto?.let { File(it, v.nome) }?.takeIf { it.exists() } })
        }

        val testa = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val ct = "application/vnd.openxmlformats-officedocument.spreadsheetml"
        val file = linkedMapOf<String, String>()
        file["[Content_Types].xml"] = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"$ct.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"$ct.styles+xml\"/>" +
            (1..fogli.size + 1).joinToString("") { "<Override PartName=\"/xl/worksheets/sheet$it.xml\" ContentType=\"$ct.worksheet+xml\"/>" } +
            fogli.indices.filter { fogli[it].foto.isNotEmpty() }.joinToString("") { "<Override PartName=\"/xl/drawings/drawing${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>" } + "</Types>"
        file["_rels/.rels"] = "<Relationships xmlns=\"$PREL\"><Relationship Id=\"rId1\" Type=\"$REL/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"
        file["xl/workbook.xml"] = "<workbook xmlns=\"$NS\" xmlns:r=\"$REL\"><sheets>" +
            (listOf("Rilievo") + fogli.map { it.nome }).mapIndexed { i, x -> "<sheet name=\"${esc(x).replace("\"", "&quot;")}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") +
            "</sheets><calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>"
        file["xl/_rels/workbook.xml.rels"] = "<Relationships xmlns=\"$PREL\">" +
            (1..fogli.size + 1).joinToString("") { "<Relationship Id=\"rId$it\" Type=\"$REL/worksheet\" Target=\"worksheets/sheet$it.xml\"/>" } +
            "<Relationship Id=\"rId${fogli.size + 2}\" Type=\"$REL/styles\" Target=\"styles.xml\"/></Relationships>"
        file["xl/styles.xml"] = STILI
        file["xl/worksheets/sheet1.xml"] = foglio(f.xml, listOf(30, 42, 20, 24), false)
        fogli.forEachIndexed { i, x ->
            file["xl/worksheets/sheet${i + 2}.xml"] = x.xml
            if (x.foto.isNotEmpty()) {
                file["xl/worksheets/_rels/sheet${i + 2}.xml.rels"] = "<Relationships xmlns=\"$PREL\"><Relationship Id=\"rId1\" Type=\"$REL/drawing\" Target=\"../drawings/drawing${i + 1}.xml\"/></Relationships>"
                file["xl/drawings/drawing${i + 1}.xml"] = "<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"$REL\">${x.disegno}</xdr:wsDr>"
                file["xl/drawings/_rels/drawing${i + 1}.xml.rels"] = "<Relationships xmlns=\"$PREL\">" + x.foto.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$REL/image\" Target=\"../media/foto${i + 1}-${it + 1}.jpg\"/>" } + "</Relationships>"
            }
        }
        ZipOutputStream(out).use { z ->
            file.forEach { (nome, x) -> z.putNextEntry(ZipEntry(nome)); z.write((testa + x).toByteArray(Charsets.UTF_8)); z.closeEntry() }
            fogli.forEachIndexed { i, x -> x.foto.forEachIndexed { k, j ->
                z.putNextEntry(ZipEntry("xl/media/foto${i + 1}-${k + 1}.jpg")); j.inputStream().use { it.copyTo(z) }; z.closeEntry()
            } }
        }
    }

    private const val STILI = "<styleSheet xmlns=\"$NS\"><fonts count=\"3\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"14\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"6\"><xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"49\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"49\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"2\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"2\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\"/><xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment vertical=\"top\" wrapText=\"1\"/></xf></cellXfs></styleSheet>"
}
