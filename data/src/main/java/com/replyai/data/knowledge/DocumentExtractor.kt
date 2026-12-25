package com.replyai.data.knowledge

import android.content.Context
import android.util.Xml
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.ss.usermodel.DataFormatter
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/** Resultado de extraer el texto de un documento de la biblioteca. */
data class Extracted(
    val text: String,
    val pages: Int? = null,
    val sheets: Int? = null,
    val rows: Int? = null
) {
    val words: Int get() = text.split(Regex("\\s+")).count { it.isNotBlank() }
}

/**
 * Convierte PDF / Excel a texto plano estructurado.
 * - PDF: PdfBox-Android, página a página.
 * - XLSX: lectura directa del ZIP OOXML (sharedStrings + hojas) con XmlPullParser, sin dependencias pesadas.
 * - XLS (formato antiguo): Apache POI HSSF.
 * Cada fila de Excel se escribe como "Hoja · Encabezado: valor | …" para que cada fragmento conserve su contexto.
 */
class DocumentExtractor(private val context: Context) {

    fun extractPdf(file: File, onProgress: (Int) -> Unit): Extracted {
        PDFBoxResourceLoader.init(context)
        PDDocument.load(file).use { doc ->
            val pages = doc.numberOfPages
            val stripper = PDFTextStripper()
            val sb = StringBuilder()
            for (page in 1..pages) {
                stripper.startPage = page
                stripper.endPage = page
                sb.append(stripper.getText(doc).trim()).append("\n\n")
                onProgress(page * 100 / pages.coerceAtLeast(1))
            }
            val text = sb.toString().trim()
            if (text.isBlank()) throw IllegalStateException("El PDF no contiene texto seleccionable (¿es un escaneo?)")
            return Extracted(text, pages = pages)
        }
    }

    fun extractExcel(file: File, onProgress: (Int) -> Unit): Extracted {
        val isXlsx = file.inputStream().use { it.read() == 'P'.code } // los .xlsx son ZIP ("PK")
        return if (isXlsx) extractXlsx(file, onProgress) else file.inputStream().use { extractXls(it, onProgress) }
    }

    private fun extractXls(input: InputStream, onProgress: (Int) -> Unit): Extracted {
        HSSFWorkbook(input).use { wb ->
            val formatter = DataFormatter()
            val sheets = mutableListOf<Pair<String, List<List<String>>>>()
            for (i in 0 until wb.numberOfSheets) {
                val sheet = wb.getSheetAt(i)
                val rows = mutableListOf<List<String>>()
                for (row in sheet) {
                    val last = row.lastCellNum.toInt().coerceAtLeast(0)
                    rows += (0 until last).map { c -> row.getCell(c)?.let { formatter.formatCellValue(it) }?.trim().orEmpty() }
                }
                sheets += sheet.sheetName to rows
                onProgress((i + 1) * 100 / wb.numberOfSheets.coerceAtLeast(1))
            }
            return sheetsToText(sheets)
        }
    }

    private fun extractXlsx(file: File, onProgress: (Int) -> Unit): Extracted {
        ZipFile(file).use { zip ->
            val shared = zip.getEntry("xl/sharedStrings.xml")?.let { e -> zip.getInputStream(e).use { parseSharedStrings(it) } } ?: emptyList()
            val rels = zip.getEntry("xl/_rels/workbook.xml.rels")?.let { e -> zip.getInputStream(e).use { parseRels(it) } } ?: emptyMap()
            val sheetRefs = zip.getEntry("xl/workbook.xml")?.let { e -> zip.getInputStream(e).use { parseWorkbook(it) } }
                ?: throw IllegalStateException("Archivo Excel no válido")
            val sheets = mutableListOf<Pair<String, List<List<String>>>>()
            sheetRefs.forEachIndexed { index, (name, relId) ->
                val target = rels[relId] ?: "worksheets/sheet${index + 1}.xml"
                val path = if (target.startsWith("/")) target.removePrefix("/") else "xl/" + target.removePrefix("./")
                val entry = zip.getEntry(path) ?: return@forEachIndexed
                sheets += name to zip.getInputStream(entry).use { parseSheet(it, shared) }
                onProgress((index + 1) * 100 / sheetRefs.size.coerceAtLeast(1))
            }
            return sheetsToText(sheets)
        }
    }

    private fun sheetsToText(sheets: List<Pair<String, List<List<String>>>>): Extracted {
        val sb = StringBuilder()
        var totalRows = 0
        for ((name, rows) in sheets) {
            val nonEmpty = rows.filter { r -> r.any { it.isNotBlank() } }
            if (nonEmpty.isEmpty()) continue
            val headers = nonEmpty.first()
            sb.append("Hoja: ").append(name).append('\n')
            for (row in nonEmpty.drop(1)) {
                val cells = row.mapIndexedNotNull { i, v ->
                    if (v.isBlank()) null else {
                        val h = headers.getOrNull(i)?.takeIf { it.isNotBlank() } ?: "Columna ${i + 1}"
                        "$h: $v"
                    }
                }
                if (cells.isNotEmpty()) {
                    sb.append(name).append(" · ").append(cells.joinToString(" | ")).append('\n')
                    totalRows++
                }
            }
            if (nonEmpty.size == 1) {
                sb.append(name).append(" · ").append(headers.filter { it.isNotBlank() }.joinToString(" | ")).append('\n')
                totalRows++
            }
            sb.append('\n')
        }
        val text = sb.toString().trim()
        if (text.isBlank()) throw IllegalStateException("La hoja de cálculo está vacía")
        return Extracted(text, sheets = sheets.size, rows = totalRows)
    }

    private fun parser(input: InputStream): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(input, "UTF-8")
    }

    private fun parseSharedStrings(input: InputStream): List<String> {
        val p = parser(input)
        val out = mutableListOf<String>()
        var current: StringBuilder? = null
        var inText = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "si" -> current = StringBuilder()
                    "t" -> inText = true
                    "rPh" -> inText = false
                }
                XmlPullParser.TEXT -> if (inText) current?.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "t" -> inText = false
                    "si" -> { out += current?.toString().orEmpty(); current = null }
                }
            }
        }
        return out
    }

    private fun parseRels(input: InputStream): Map<String, String> {
        val p = parser(input)
        val out = mutableMapOf<String, String>()
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "Relationship") {
                val id = p.getAttributeValue(null, "Id")
                val target = p.getAttributeValue(null, "Target")
                if (id != null && target != null) out[id] = target
            }
        }
        return out
    }

    private fun parseWorkbook(input: InputStream): List<Pair<String, String>> {
        val p = parser(input)
        val out = mutableListOf<Pair<String, String>>()
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "sheet") {
                val name = p.getAttributeValue(null, "name") ?: "Hoja ${out.size + 1}"
                val rid = p.getAttributeValue(null, "r:id") ?: ""
                out += name to rid
            }
        }
        return out
    }

    private fun parseSheet(input: InputStream, shared: List<String>): List<List<String>> {
        val p = parser(input)
        val rows = mutableListOf<List<String>>()
        var row: MutableMap<Int, String>? = null
        var cellCol = 0
        var cellType: String? = null
        var value = StringBuilder()
        var capture = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> row = mutableMapOf()
                    "c" -> {
                        cellCol = columnIndex(p.getAttributeValue(null, "r")) ?: (row?.size ?: 0)
                        cellType = p.getAttributeValue(null, "t")
                        value = StringBuilder()
                    }
                    "v", "t" -> capture = true
                }
                XmlPullParser.TEXT -> if (capture) value.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "v", "t" -> capture = false
                    "c" -> {
                        val raw = value.toString()
                        val text = when (cellType) {
                            "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                            "b" -> if (raw == "1") "Sí" else "No"
                            else -> raw.removeSuffix(".0")
                        }
                        row?.set(cellCol, text.trim())
                    }
                    "row" -> {
                        row?.let { r ->
                            val max = (r.keys.maxOrNull() ?: -1) + 1
                            rows += (0 until max).map { r[it].orEmpty() }
                        }
                        row = null
                    }
                }
            }
        }
        return rows
    }

    private fun columnIndex(ref: String?): Int? {
        if (ref.isNullOrEmpty()) return null
        var col = 0
        for (ch in ref) {
            if (!ch.isLetter()) break
            col = col * 26 + (ch.uppercaseChar() - 'A' + 1)
        }
        return (col - 1).takeIf { it >= 0 }
    }
}
