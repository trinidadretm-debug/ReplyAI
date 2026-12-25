package com.replyai.domain.model

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Agenda de citas y chat de la persona que atiende cuando hace falta. */
@Serializable
data class AppointmentSettings(
    val enabled: Boolean = true,
    val slotMinutes: Int = 30,
    val startMinute: Int = 9 * 60,
    val endMinute: Int = 18 * 60,
    /** ISO: 1 = lunes … 7 = domingo. */
    val days: Set<Int> = (1..6).toSet(),
    /** Chat que recibe las citas y los clientes que piden una persona. La IA nunca responde en él. */
    val responsibleChatId: String? = null,
    val responsibleName: String? = null
)

enum class AppointmentStatus { SCHEDULED, DONE, CANCELLED }

data class Appointment(
    val id: Long,
    val chatId: String,
    val clientName: String,
    val phone: String?,
    val service: String,
    val notes: String,
    val startsAt: Long,
    val minutes: Int,
    val status: AppointmentStatus,
    /** true si el aviso llegó al chat del responsable. */
    val forwarded: Boolean,
    val createdAt: Long
) {
    val endsAt: Long get() = startsAt + minutes * 60_000L
}

/** Lo que el cliente pidió reservar, tal como lo entrega la IA. */
data class AppointmentRequest(
    val name: String, val service: String, val start: LocalDateTime, val notes: String, val replacesPrevious: Boolean
)

/** Reglas de la agenda, sin base de datos ni red. */
object AppointmentPlanner {
    private val spanish = Locale("es")
    private val longDate = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM, HH:mm", spanish)

    fun format(start: LocalDateTime): String = start.format(longDate)

    fun format(startsAt: Long, zone: ZoneId = ZoneId.systemDefault()): String = format(local(startsAt, zone))

    fun local(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)

    fun millis(t: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): Long = t.atZone(zone).toInstant().toEpochMilli()

    /** Motivo por el que no se puede reservar, o null si la hora está libre. [busy] son las citas activas de otros. */
    fun problem(start: LocalDateTime, now: LocalDateTime, s: AppointmentSettings, busy: List<Appointment>): String? {
        val minute = start.hour * 60 + start.minute
        return when {
            !start.isAfter(now) -> "esa fecha y hora ya pasaron"
            start.isAfter(now.plusYears(1)) -> "la fecha está demasiado lejos"
            start.dayOfWeek.value !in s.days -> "ese día no se atienden citas"
            minute < s.startMinute || minute + s.slotMinutes > s.endMinute -> "está fuera del horario de citas (${hhmm(s.startMinute)} a ${hhmm(s.endMinute)})"
            overlaps(start, s.slotMinutes, busy) -> "esa hora ya está ocupada"
            else -> null
        }
    }

    fun freeSlots(day: LocalDate, now: LocalDateTime, s: AppointmentSettings, busy: List<Appointment>): List<LocalTime> {
        val step = s.slotMinutes.coerceAtLeast(5)
        return generateSequence(s.startMinute) { it + step }
            .takeWhile { it + step <= s.endMinute }
            .map { LocalTime.of(it / 60, it % 60) }
            .filter { problem(day.atTime(it), now, s, busy) == null }
            .toList()
    }

    private fun overlaps(start: LocalDateTime, minutes: Int, busy: List<Appointment>): Boolean {
        val from = millis(start)
        val to = from + minutes * 60_000L
        return busy.any { it.startsAt < to && from < it.endsAt }
    }

    fun hhmm(m: Int): String = "%02d:%02d".format(m / 60, m % 60)
}
