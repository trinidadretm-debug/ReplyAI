package com.replyai.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentRulesTest {
    private val handoff = AgentRules().handoffKeywords

    @Test fun `el agente nuevo empieza apagado`() = assertFalse(AgentSettings().enabled)

    @Test fun `preguntas normales no transfieren`() {
        listOf("¿Precio por persona?", "Quiero uno personalizado", "Somos 4 personas", "recursos humanos", "").forEach {
            assertFalse(it, KeywordMatcher.matches(it, handoff))
        }
    }

    @Test fun `pedir una persona transfiere sin importar acentos ni mayusculas`() {
        listOf("Quiero HABLAR con una persona, por favor", "atencion humana!!", "¿puedo hablar con alguien?").forEach {
            assertTrue(it, KeywordMatcher.matches(it, handoff))
        }
    }

    @Test fun `solo coincide con palabras completas`() {
        assertFalse(KeywordMatcher.matches("nonstop", listOf("stop")))
        assertTrue(KeywordMatcher.matches("STOP.", listOf("stop")))
        assertFalse(KeywordMatcher.matches("hola", listOf("", "  ", "?")))
    }

    @Test fun `las palabras antiguas por defecto se migran y las del usuario se respetan`() {
        assertEquals(handoff, AgentRules(handoffKeywords = listOf("humano", "persona", "asesor")).migrated().handoffKeywords)
        assertEquals(listOf("gerente"), AgentRules(handoffKeywords = listOf("gerente")).migrated().handoffKeywords)
    }
}
