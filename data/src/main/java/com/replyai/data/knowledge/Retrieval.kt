package com.replyai.data.knowledge

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import kotlin.math.ln

/**
 * Divide el texto en fragmentos de ~[size] caracteres con [overlap] de solapamiento,
 * cortando preferentemente en saltos de línea o fin de frase para no partir ideas.
 */
object Chunker {
    fun chunk(text: String, size: Int = 900, overlap: Int = 180): List<String> {
        val clean = text.replace("\r", "").replace(Regex("[ \\t]+"), " ").replace(Regex("\n{3,}"), "\n\n").trim()
        if (clean.length <= size) return listOf(clean).filter { it.isNotBlank() }
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < clean.length) {
            var end = (start + size).coerceAtMost(clean.length)
            if (end < clean.length) {
                val window = clean.substring(start, end)
                val cut = listOf(window.lastIndexOf("\n\n"), window.lastIndexOf('\n'), window.lastIndexOf(". "))
                    .firstOrNull { it > size / 2 }
                if (cut != null) end = start + cut + 1
            }
            chunks += clean.substring(start, end).trim()
            if (end >= clean.length) break
            start = (end - overlap).coerceAtLeast(start + 1)
            // Empezar el siguiente fragmento al inicio de una palabra.
            while (start < clean.length && !clean[start].isWhitespace() && start > 0 && !clean[start - 1].isWhitespace()) start++
        }
        return chunks.filter { it.isNotBlank() }
    }
}

/** Construye la consulta FTS4 y calcula BM25 a partir de matchinfo('pcnalx'). */
object Bm25 {
    private val stopwords = setOf(
        "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "al", "a", "en", "y", "o", "u", "que", "qué", "por",
        "para", "con", "sin", "se", "su", "sus", "mi", "mis", "tu", "tus", "es", "son", "esta", "este", "esto", "eso", "hay",
        "me", "te", "le", "les", "lo", "nos", "como", "cómo", "cuando", "donde", "dónde", "muy", "mas", "más", "pero", "si",
        "sí", "ya", "hola", "buenas", "buenos", "dias", "días", "tardes", "noches", "gracias", "favor", "quiero", "quisiera",
        "puedo", "pueden", "tienen", "tiene", "saber", "algo", "estoy", "the", "and", "for", "you", "are", "what", "how", "is",
        "of", "to", "in", "it", "do", "does", "can", "hello", "hi", "please", "want"
    )

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun terms(query: String): List<String> =
        normalize(query).split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it !in stopwords.map(::normalize) }
            .distinct()
            .take(12)

    /** Cada término como prefijo (`precio*`) unido con OR para tolerar plurales y variantes. */
    fun matchExpression(terms: List<String>): String =
        terms.joinToString(" OR ") { if (it.length >= 4) "${it.dropLast(1)}*" else it }

    fun score(info: ByteArray, k1: Double = 1.2, b: Double = 0.75): Double {
        val buf = ByteBuffer.wrap(info).order(ByteOrder.nativeOrder())
        val ints = IntArray(info.size / 4) { buf.getInt(it * 4) }
        if (ints.size < 5) return 0.0
        val phrases = ints[0]
        val cols = ints[1]
        val n = ints[2].toDouble()
        val avgdl = ints[3].toDouble().coerceAtLeast(1.0)
        val dl = ints[3 + cols].toDouble()
        val xBase = 3 + 2 * cols
        var score = 0.0
        for (i in 0 until phrases) {
            val idx = xBase + 3 * (i * cols)
            if (idx + 2 >= ints.size) break
            val tf = ints[idx].toDouble()
            val docsWithHit = ints[idx + 2].toDouble()
            if (tf <= 0) continue
            val idf = ln((n - docsWithHit + 0.5) / (docsWithHit + 0.5) + 1.0)
            score += idf * (tf * (k1 + 1)) / (tf + k1 * (1 - b + b * dl / avgdl))
        }
        return score
    }
}
