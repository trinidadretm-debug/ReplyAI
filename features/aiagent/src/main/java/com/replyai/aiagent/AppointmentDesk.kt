package com.replyai.aiagent

import com.replyai.domain.model.*
import com.replyai.domain.repository.AppointmentRepository
import com.replyai.domain.repository.ChatRepository
import com.replyai.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Agenda: explica a la IA qué horas hay, valida lo que propone y registra las citas. */
@Singleton
class AppointmentDesk @Inject constructor(
    private val appointments: AppointmentRepository,
    private val chats: ChatRepository,
    private val settings: SettingsRepository
) {
    /** Evita que dos chats reserven la misma hora a la vez. */
    private val lock = Mutex()

    sealed interface Booking {
        data class Booked(val appointment: Appointment) : Booking
        /** La IA repitió la marca de una cita que ya existe. */
        data object AlreadyBooked : Booking
        data class Rejected(val reason: String) : Booking
    }

    suspend fun book(chatId: String, r: AppointmentRequest): Booking = lock.withLock {
        val s = settings.appointments.first()
        if (!s.enabled) return Booking.Rejected("las citas están desactivadas")
        val all = appointments.upcoming()
        val own = all.filter { chats.isSameContact(it.chatId, chatId) }
        val startsAt = AppointmentPlanner.millis(r.start)
        if (own.any { it.startsAt == startsAt }) return Booking.AlreadyBooked
        val replaced = if (r.replacesPrevious) own.firstOrNull() else null
        val busy = all.filter { it.id != replaced?.id }
        AppointmentPlanner.problem(r.start, LocalDateTime.now(), s, busy)?.let { reason ->
            val free = AppointmentPlanner.freeSlots(r.start.toLocalDate(), LocalDateTime.now(), s, busy)
            return Booking.Rejected(reason + if (free.isEmpty()) "; ese día no quedan horas libres" else "; horas libres ese día: " + free.joinToString())
        }
        val new = Appointment(
            0, chatId, r.name, chats.phoneOf(chatId), r.service, r.notes, startsAt, s.slotMinutes,
            AppointmentStatus.SCHEDULED, forwarded = false, createdAt = System.currentTimeMillis()
        )
        val id = appointments.add(new)
        replaced?.let { appointments.setStatus(it.id, AppointmentStatus.CANCELLED) }
        Booking.Booked(new.copy(id = id))
    }

    /** Cancela la próxima cita del cliente. */
    suspend fun cancelNext(chatId: String): Appointment? = lock.withLock {
        appointments.upcoming().firstOrNull { chats.isSameContact(it.chatId, chatId) }
            ?.also { appointments.setStatus(it.id, AppointmentStatus.CANCELLED) }
    }

    suspend fun markForwarded(id: Long) = appointments.setForwarded(id)

    suspend fun discard(id: Long) = appointments.delete(id)

    /** Instrucciones y disponibilidad que acompañan a cada petición a la IA. */
    suspend fun prompt(chatId: String): String {
        val now = LocalDateTime.now()
        val s = settings.appointments.first()
        val sb = StringBuilder("\n\nFECHA Y HORA ACTUAL: ").append(now.format(FULL)).append('.')
        sb.append("\n\nACCIONES: puedes pedir acciones a la app escribiendo una marca en la primera línea de tu respuesta, seguida del mensaje para el cliente. ")
            .append("El cliente no ve las marcas; no se las menciones ni le ofrezcas escribirlas.\n")
            .append("- Si el cliente pide hablar con una persona, o la situación requiere atención personal: [[PERSONA|motivo=resumen breve]]. Dile que una persona del equipo le atenderá por este medio.\n")
        if (!s.enabled) {
            sb.append("No puedes agendar citas: si el cliente quiere una, usa la marca PERSONA.")
            return sb.toString()
        }
        sb.append("- Para registrar una cita, solo cuando el cliente ya confirmó todos los datos: [[CITA|fecha=AAAA-MM-DD|hora=HH:MM|nombre=...|servicio=...|notas=...]]\n")
            .append("- Para mover su cita a otra hora, la misma marca con |reemplaza=si al final.\n")
            .append("- Para cancelar su cita cuando lo confirme: [[CANCELAR_CITA]]\n")
            .append("No digas que una cita está registrada, cambiada o cancelada sin escribir la marca.\n")
        val days = s.days.sorted().joinToString { DAY_NAMES[it - 1] }
        sb.append("Citas de ").append(s.slotMinutes).append(" minutos, ").append(days).append(", de ")
            .append(AppointmentPlanner.hhmm(s.startMinute)).append(" a ").append(AppointmentPlanner.hhmm(s.endMinute)).append(".\n")
        val upcoming = appointments.upcoming()
        sb.append("Horas libres:\n")
        generateSequence(now.toLocalDate()) { it.plusDays(1) }.take(8).filter { it.dayOfWeek.value in s.days }.forEach { day ->
            val free = AppointmentPlanner.freeSlots(day, now, s, upcoming)
            sb.append(day.format(DAY)).append(": ").append(if (free.isEmpty()) "completo" else free.joinToString()).append('\n')
        }
        sb.append("Para otras fechas, ofrece una hora dentro del horario; la app comprobará si está libre.")
        val own = upcoming.filter { chats.isSameContact(it.chatId, chatId) }
        if (own.isNotEmpty()) {
            sb.append("\nEste cliente ya tiene cita: ").append(own.joinToString("; ") { AppointmentPlanner.format(it.startsAt) + " (" + it.service.oneLine() + ")" })
                .append(". No la registres otra vez.")
        }
        return sb.toString()
    }

    private fun String.oneLine() = replace(Regex("\\s+"), " ")

    private companion object {
        val DAY_NAMES = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
        val FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd HH:mm", Locale("es"))
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE yyyy-MM-dd", Locale("es"))
    }
}
