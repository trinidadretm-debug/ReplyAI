package com.replyai.domain.model

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class AgentReplyTest {
    @Test fun `separa la cita del texto`() {
        val r = AgentReply.parse("[[CITA|fecha=2027-01-05|hora=9:30|nombre=Ana|servicio=Corte|notas=|reemplaza=sí]]\nListo, Ana.")
        assertEquals("Listo, Ana.", r.text)
        assertEquals(AppointmentRequest("Ana", "Corte", LocalDateTime.of(2027, 1, 5, 9, 30), "", true), r.appointment)
    }

    @Test fun `una marca incompleta o cortada nunca llega al cliente`() {
        listOf("Hola [[CITA|fecha=2027-01-05", "Hola [[OTRA|x=1]]", "Hola [[CITA|fecha=2027-02-31|hora=10:00|nombre=A|servicio=B]]").forEach {
            assertEquals("Hola", AgentReply.parse(it).text)
            assertNull(AgentReply.parse(it).appointment)
        }
        assertTrue(AgentReply.parse("[[CITA|fecha=mañana|hora=10:00|nombre=A|servicio=B]]").invalidAppointment)
    }

    @Test fun `reconoce persona y cancelacion`() {
        assertEquals("queja", AgentReply.parse("[[PERSONA|motivo=queja]] ok").handoff)
        assertTrue(AgentReply.parse("[[CANCELAR_CITA]] ok").cancelAppointment)
    }

    @Test fun `detecta repeticiones pero no datos distintos`() {
        val sent = listOf("¡Hola! El corte cuesta 20 dólares y dura media hora.")
        assertTrue(ReplySimilarity.isRepeat("Hola, el corte cuesta 20 dólares y dura media hora", sent))
        assertFalse(ReplySimilarity.isRepeat("Hola, el corte cuesta 35 dólares y dura media hora", sent))
        assertFalse(ReplySimilarity.isRepeat("Estamos en la avenida Duarte, frente al parque", sent))
        assertFalse(ReplySimilarity.isRepeat("", sent))
    }

    private val monday = LocalDate.of(2027, 1, 4)
    private val now = monday.atTime(10, 15)
    private val s = AppointmentSettings(slotMinutes = 60, startMinute = 9 * 60, endMinute = 13 * 60)
    private fun busy(t: LocalDateTime) = Appointment(1, "c", "A", null, "S", "", AppointmentPlanner.millis(t), 60, AppointmentStatus.SCHEDULED, false, 0)

    @Test fun `las horas libres excluyen pasadas y ocupadas`() {
        assertEquals(listOf(LocalTime.of(12, 0)), AppointmentPlanner.freeSlots(monday, now, s, listOf(busy(monday.atTime(11, 0)))))
    }

    @Test fun `rechaza horas no validas`() {
        fun p(t: LocalDateTime) = AppointmentPlanner.problem(t, now, s, listOf(busy(monday.atTime(11, 0))))
        assertNotNull(p(monday.atTime(9, 0)))
        assertNotNull(p(monday.atTime(11, 30)))
        assertNotNull(p(monday.atTime(12, 30)))
        assertNotNull(p(monday.minusDays(1).plusWeeks(1).atTime(10, 0)))
        assertNull(p(monday.atTime(12, 0)))
    }
}
