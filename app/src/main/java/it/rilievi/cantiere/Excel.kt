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

    private const val LARGO = 416; private const val ALTO = 420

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

    fun scrivi(r: Rilievo, out: OutputStream, cartellaFoto: File? = null) {
        val f = Foglio()
        val foto = mutableListOf<File>(); val ancore = StringBuilder()
        var piano: String? = null
        for (s in r.stanze) {
            if (s.piano != piano) { piano = s.piano; if (piano.isNotEmpty()) f.riga(f.t('A', piano, TITOLO), altezza = 20) }
            f.riga(f.t('A', s.nome, TITOLO), altezza = 20)
            f.riga(f.t('A', "Voce", GRASSETTO), f.t('B', "Misure", GRASSETTO), f.t('C', "Risultato", GRASSETTO),
                if (s.voci.any { it.tipo == Tipo.SPALLA && it.valori.size == 2 }) f.t('D', "Larghezze spalle", GRASSETTO) else null)

            val pareti = s.voci.filter { it.tipo.parete || it.tipo == Tipo.DETRAZIONE }
            val p0 = f.prossima(); var n = 0
            for (v in pareti) {
                val nome = if (v.tipo.parete) "Parete ${++n}" + when (v.tipo) { Tipo.PARETE_TRIANGOLO -> ": triangolo"; Tipo.PARETE_TRAPEZIO -> ": trapezio"; else -> "" } else "   Detrazione" + (if (v.nome.isEmpty()) "" else ": ${v.nome}")
                f.riga(f.t('A', nome), f.t('B', v.testo()), f.f('C', (if (v.tipo == Tipo.DETRAZIONE) "-" else "") + v.testo(), v.risultato()))
            }
            val p1 = f.riga

            val spalle = s.voci.filter { it.tipo == Tipo.SPALLA }
            if (spalle.isNotEmpty()) {
                val somma = spalle.joinToString("+") { it.testo() }
                f.riga(f.t('A', "Spalle o testate (m)"), f.t('B', somma), f.f('C', somma, spalle.sumOf { it.risultato() }),
                    if (spalle.any { it.valori.size == 2 }) f.t('D', spalle.joinToString(" / ") { v -> v.valori.getOrNull(1)?.let { Rilievo.punto(it) } ?: "-" }) else null)
            }

            val soffitti = s.voci.filter { it.tipo.soffitto }
            val s0 = f.prossima()
            soffitti.forEachIndexed { i, v ->
                val forma = when (v.tipo) { Tipo.TRIANGOLO -> "triangolo"; Tipo.TRAPEZIO -> "trapezio"; else -> "rettangolo" }
                f.riga(f.t('A', "Soffitto ${i + 1}: $forma"), f.t('B', v.testo()), f.f('C', v.testo(), v.risultato()))
            }
            val s1 = f.riga

            f.riga(f.t('A', "Riassunto stanza", GRASSETTO))
            f.riga(f.t('A', "Pareti al netto delle detrazioni (m²)", GRASSETTO), if (pareti.isEmpty()) f.f('C', "0", 0.0, NUM_GRASSETTO)
                else f.f('C', "SUM(C$p0:C$p1)", pareti.sumOf { it.risultato() }, NUM_GRASSETTO))
            f.riga(f.t('A', "Totale soffitto (m²)", GRASSETTO), if (soffitti.isEmpty()) f.f('C', "0", 0.0, NUM_GRASSETTO)
                else f.f('C', "SUM(C$s0:C$s1)", soffitti.sumOf { it.risultato() }, NUM_GRASSETTO))
            s.voci.filter { it.tipo == Tipo.NOTA }.forEach { f.riga(f.t('A', "Nota"), f.t('B', it.nome, A_CAPO), altezza = minOf(400, 15 * (1 + it.nome.length / 55))) }
            var nf = 0
            for (v in s.voci.filter { it.tipo == Tipo.FOTO }) {
                val file = cartellaFoto?.let { File(it, v.nome) }?.takeIf { it.exists() }
                val dim = file?.let { dimensioni(it.readBytes()) }
                if (file == null || dim == null) { f.riga(f.t('A', "Foto ${++nf}"), f.t('B', "Foto non trovata")); continue }
                val scala = minOf(LARGO.toDouble() / dim.first, ALTO.toDouble() / dim.second)
                val w = (dim.first * scala).toInt(); val h = (dim.second * scala).toInt()
                foto.add(file); val id = foto.size
                ancore.append("<xdr:oneCellAnchor><xdr:from><xdr:col>1</xdr:col><xdr:colOff>38100</xdr:colOff><xdr:row>${f.riga}</xdr:row><xdr:rowOff>38100</xdr:rowOff></xdr:from><xdr:ext cx=\"${w * 9525}\" cy=\"${h * 9525}\"/><xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\"${id + 1}\" name=\"Foto $id\"/><xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr></xdr:nvPicPr><xdr:blipFill><a:blip r:embed=\"rId$id\"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"${w * 9525}\" cy=\"${h * 9525}\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:oneCellAnchor>")
                f.riga(f.t('A', "Foto ${++nf}"), altezza = (h + 10) * 3 / 4)
            }
            f.riga()
        }

        val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val testa = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val ct = "application/vnd.openxmlformats-officedocument.spreadsheetml"
        val file = linkedMapOf(
            "[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>${if (foto.isEmpty()) "" else "<Override PartName=\"/xl/drawings/drawing1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>"}<Override PartName=\"/xl/workbook.xml\" ContentType=\"$ct.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"$ct.worksheet+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"$ct.styles+xml\"/></Types>",
            "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
            "xl/workbook.xml" to "<workbook xmlns=\"$ns\" xmlns:r=\"$rel\"><sheets><sheet name=\"Rilievo\" sheetId=\"1\" r:id=\"rId1\"/></sheets><calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"$rel/styles\" Target=\"styles.xml\"/></Relationships>",
            "xl/styles.xml" to "<styleSheet xmlns=\"$ns\"><fonts count=\"3\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"14\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"6\"><xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"49\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"49\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"2\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"2\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\"/><xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment vertical=\"top\" wrapText=\"1\"/></xf></cellXfs></styleSheet>",
            "xl/worksheets/sheet1.xml" to "<worksheet xmlns=\"$ns\" xmlns:r=\"$rel\"><sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr><cols><col min=\"1\" max=\"1\" width=\"38\" customWidth=\"1\"/><col min=\"2\" max=\"2\" width=\"62\" customWidth=\"1\"/><col min=\"3\" max=\"3\" width=\"14\" customWidth=\"1\"/><col min=\"4\" max=\"4\" width=\"24\" customWidth=\"1\"/></cols><sheetData>${f.xml}</sheetData><pageSetup paperSize=\"9\" fitToWidth=\"1\" fitToHeight=\"0\"/>${if (foto.isEmpty()) "" else "<drawing r:id=\"rId1\"/>"}</worksheet>")
        if (foto.isNotEmpty()) {
            file["xl/worksheets/_rels/sheet1.xml.rels"] = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/drawing\" Target=\"../drawings/drawing1.xml\"/></Relationships>"
            file["xl/drawings/drawing1.xml"] = "<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"$rel\">$ancore</xdr:wsDr>"
            file["xl/drawings/_rels/drawing1.xml.rels"] = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" + foto.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$rel/image\" Target=\"../media/foto${it + 1}.jpg\"/>" } + "</Relationships>"
        }
        ZipOutputStream(out).use { z ->
            file.forEach { (nome, x) -> z.putNextEntry(ZipEntry(nome)); z.write((testa + x).toByteArray(Charsets.UTF_8)); z.closeEntry() }
            foto.forEachIndexed { i, x -> z.putNextEntry(ZipEntry("xl/media/foto${i + 1}.jpg")); x.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
    }
}
