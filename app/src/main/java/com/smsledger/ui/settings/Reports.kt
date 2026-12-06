package com.smsledger.ui.settings

import com.smsledger.ui.model.Tx
import com.smsledger.ui.model.TxKind
import java.io.OutputStream
import java.math.BigDecimal
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun cells(tx: Tx) = listOf(tx.at.toString(), tx.account, tx.payee, tx.kind.name,
    BigDecimal.valueOf(tx.amountPaise, 2).toPlainString(), tx.categoryId.orEmpty(), tx.note, tx.excluded.toString(), tx.incomePaise?.let { BigDecimal.valueOf(it,2).toPlainString() }.orEmpty())
private val columns = listOf("Time", "Account", "Payee", "Type", "Rupees", "Category", "Note", "Excluded", "Income portion (INR)")

internal fun exportCsv(rows: List<Tx>, stream: OutputStream) {
    stream.bufferedWriter(Charsets.UTF_8).use { out ->
        out.write("\uFEFF")
        fun record(fields: List<String>) {
            out.write(fields.joinToString(",") {
                val safe = if (it.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || it.startsWith('\t')) "'$it" else it
                "\"" + safe.replace("\"", "\"\"") + "\""
            })
            out.write("\r\n")
        }
        record(columns)
        rows.forEach { record(cells(it)) }
    }
}

internal fun exportWorkbook(rows: List<Tx>, stream: OutputStream) {
    require(rows.size < 1_048_576)
    ZipOutputStream(stream).use { zip ->
        fun part(path: String, xml: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(xml.toByteArray())
            zip.closeEntry()
        }
        val sheetNs = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val docRel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val pkgRel = "http://schemas.openxmlformats.org/package/2006/relationships"
        part("[Content_Types].xml", """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
        part("_rels/.rels", """<Relationships xmlns="$pkgRel"><Relationship Id="r1" Type="$docRel/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        part("xl/workbook.xml", """<workbook xmlns="$sheetNs" xmlns:r="$docRel"><sheets><sheet name="Ledger" sheetId="1" r:id="r1"/></sheets></workbook>""")
        part("xl/_rels/workbook.xml.rels", """<Relationships xmlns="$pkgRel"><Relationship Id="r1" Type="$docRel/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
        zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
        val out = zip.bufferedWriter()
        out.write("""<worksheet xmlns="$sheetNs"><sheetData>""")
        fun record(fields: List<String>, header: Boolean) {
            out.write("<row>")
            fields.forEachIndexed { i, v ->
                if ((i == 4 || i == 8) && !header && v.isNotEmpty()) out.write("<c><v>$v</v></c>") else {
                    val text = v.filter { it >= ' ' || it in "\t\r\n" }.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
                    out.write("""<c t="inlineStr"><is><t xml:space="preserve">$text</t></is></c>""")
                }
            }
            out.write("</row>")
        }
        record(columns,true)
        rows.forEach { record(cells(it),false) }
        out.write("</sheetData></worksheet>")
        out.flush()
        zip.closeEntry()
    }
}
