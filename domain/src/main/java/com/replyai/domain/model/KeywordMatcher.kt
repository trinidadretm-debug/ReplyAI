package com.replyai.domain.model

import java.text.Normalizer

/**
 * Busca palabras o frases completas, sin distinguir mayúsculas, acentos ni signos.
 * «persona» coincide con «una persona», pero no con «personalizado».
 */
object KeywordMatcher {
    fun matches(text: String, keywords: List<String>): Boolean {
        val haystack = " " + normalize(text) + " "
        return keywords.any { k -> normalize(k).let { it.isNotEmpty() && " $it " in haystack } }
    }

    private fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
}
