package it.rilievi.cantiere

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
        fun riga(vararg celle: String?) { riga++; xml.append("<row r=\"$riga\">"); celle.forEach { if (it != null) xml.append(it) }; xml.append("</row>") }
        fun prossima() = riga + 1
        fun t(col: Char, s: String, stile: Int = 0) =
            "<c r=\"$col${prossima()}\" t=\"inlineStr\" s=\"$stile\"><is><t xml:space=\"preserve\">${esc(s)}</t></is></c>"
        fun f(col: Char, formula: String, v: Double, stile: Int = NUM) =
            "<c r=\"$col${prossima()}\" s=\"$stile\"><f>$formula</f><v>${String.format(Locale.US, "%.6f", v)}</v></c>"
    }

    private fun esc(s: String) = s.filter { it >= ' ' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun scrivi(r: Rilievo, out: OutputStream) {
        val f = Foglio()
        var piano: String? = null
        for (s in r.stanze) {
            if (s.piano != piano) { piano = s.piano; if (piano.isNotEmpty()) f.riga(f.t('A', piano, TITOLO)) }
            f.riga(f.t('A', s.nome, TITOLO))
            f.riga(f.t('A', "Voce", GRASSETTO), f.t('B', "Misure", GRASSETTO), f.t('C', "Risultato", GRASSETTO))

            val pareti = s.voci.filter { it.tipo == Tipo.PARETE || it.tipo == Tipo.DETRAZIONE }
            val p0 = f.prossima(); var n = 0
            for (v in pareti) {
                val nome = if (v.tipo == Tipo.PARETE) "Parete ${++n}" else "   Detrazione" + (if (v.nome.isEmpty()) "" else ": ${v.nome}")
                f.riga(f.t('A', nome), f.t('B', v.testo()), f.f('C', (if (v.tipo == Tipo.DETRAZIONE) "-" else "") + v.testo(), v.risultato()))
            }
            val p1 = f.riga

            val spalle = s.voci.filter { it.tipo == Tipo.SPALLA }
            if (spalle.isNotEmpty()) {
                val somma = spalle.joinToString("+") { it.testo() }
                f.riga(f.t('A', "Spalle o testate (m)"), f.t('B', somma), f.f('C', somma, spalle.sumOf { it.risultato() }))
            }

            val soffitti = s.voci.filter { it.tipo in setOf(Tipo.SOFFITTO, Tipo.TRIANGOLO, Tipo.TRAPEZIO) }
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
            s.voci.filter { it.tipo == Tipo.NOTA }.forEach { f.riga(f.t('A', "Nota"), f.t('B', it.nome, A_CAPO)) }
            f.riga()
        }

        val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val testa = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val ct = "application/vnd.openxmlformats-officedocument.spreadsheetml"
        val file = linkedMapOf(
            "[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"$ct.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"$ct.worksheet+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"$ct.styles+xml\"/></Types>",
            "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
            "xl/workbook.xml" to "<workbook xmlns=\"$ns\" xmlns:r=\"$rel\"><sheets><sheet name=\"Rilievo\" sheetId=\"1\" r:id=\"rId1\"/></sheets><calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>",
            "xl/_rels/workbook.xml.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"$rel/styles\" Target=\"styles.xml\"/></Relationships>",
            "xl/styles.xml" to "<styleSheet xmlns=\"$ns\"><fonts count=\"3\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"14\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"6\"><xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"49\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"49\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/><xf numFmtId=\"2\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/><xf numFmtId=\"2\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\"/><xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment vertical=\"top\" wrapText=\"1\"/></xf></cellXfs></styleSheet>",
            "xl/worksheets/sheet1.xml" to "<worksheet xmlns=\"$ns\"><cols><col min=\"1\" max=\"1\" width=\"38\" customWidth=\"1\"/><col min=\"2\" max=\"2\" width=\"34\" customWidth=\"1\"/><col min=\"3\" max=\"3\" width=\"14\" customWidth=\"1\"/></cols><sheetData>${f.xml}</sheetData></worksheet>")
        ZipOutputStream(out).use { z ->
            file.forEach { (nome, x) -> z.putNextEntry(ZipEntry(nome)); z.write((testa + x).toByteArray(Charsets.UTF_8)); z.closeEntry() }
        }
    }
}
