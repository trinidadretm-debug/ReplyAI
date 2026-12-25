package com.replyai.domain.model

import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime

/**
 * Respuesta de la IA separada en el texto para el cliente y las acciones para la app.
 * Las acciones viajan como marcas `[[CITA|fecha=…|hora=…]]` porque así funcionan con cualquier proveedor,
 * tenga o no llamadas a herramientas. Las marcas nunca llegan al cliente, ni siquiera incompletas.
 */
data class AgentReply(
    val text: String,
    val appointment: AppointmentRequest? = null,
    /** La IA quiso reservar, pero faltaban datos o la fecha no se entiende. */
    val invalidAppointment: Boolean = false,
    val cancelAppointment: Boolean = false,
    /** Motivo para pasar el chat a una persona, o null. */
    val handoff: String? = null
) {
    val hasAction: Boolean get() = appointment != null || cancelAppointment || handoff != null

    companion object {
        private val MARK = Regex("\\[\\[(.*?)]]", RegexOption.DOT_MATCHES_ALL)
        private val UNCLOSED = Regex("\\[\\[.*$", RegexOption.DOT_MATCHES_ALL)
        private val DATE = Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})")
        private val TIME = Regex("(\\d{1,2}):(\\d{2})")

        fun parse(raw: String): AgentReply {
            var reply = AgentReply(raw.replace(MARK, "").replace(UNCLOSED, "").replace(Regex("\n{3,}"), "\n\n").trim())
            for (m in MARK.findAll(raw)) {
                val parts = m.groupValues[1].split('|').map { it.trim() }
                val fields = parts.drop(1).associate { plain(it.substringBefore('=')) to it.substringAfter('=', "").trim() }
                when (plain(parts.first())) {
                    "cita" -> request(fields).let { reply = reply.copy(appointment = it, invalidAppointment = it == null) }
                    "cancelar_cita" -> reply = reply.copy(cancelAppointment = true)
                    "persona" -> reply = reply.copy(handoff = fields["motivo"].orEmpty().ifBlank { "Necesita atención personal" }.take(200))
                }
            }
            return reply
        }

        private fun request(f: Map<String, String>): AppointmentRequest? {
            val name = f["nombre"].orEmpty()
            val service = f["servicio"].orEmpty()
            if (name.isBlank() || service.isBlank()) return null
            return runCatching {
                val (y, mo, d) = DATE.find(f["fecha"].orEmpty())!!.destructured
                val (h, mi) = TIME.find(f["hora"].orEmpty())!!.destructured
                AppointmentRequest(
                    name.take(80), service.take(120), LocalDate.of(y.toInt(), mo.toInt(), d.toInt()).atTime(LocalTime.of(h.toInt(), mi.toInt())),
                    f["notas"].orEmpty().take(300), plain(f["reemplaza"].orEmpty()) == "si"
                )
            }.getOrNull()
        }

        private fun plain(s: String) = Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    }
}

/** Detecta respuestas casi iguales a otra ya enviada. */
object ReplySimilarity {
    private const val THRESHOLD = 0.8

    fun isRepeat(text: String, previous: List<String>): Boolean {
        val words = words(text)
        if (words.isEmpty()) return false
        return previous.any { p ->
            val other = words(p)
            words == other || (words.size >= 4 && other.size >= 4 && dice(words, other) >= THRESHOLD && numbers(words) == numbers(other))
        }
    }

    /** Coeficiente de Dice sobre pares de palabras: tolera cambios sueltos, no un reordenado completo. */
    private fun dice(a: List<String>, b: List<String>): Double {
        val x = a.zipWithNext().toSet()
        val y = b.zipWithNext().toSet()
        return 2.0 * x.intersect(y).size / (x.size + y.size)
    }

    /** «Cuesta 20» y «Cuesta 35» se parecen, pero dicen cosas distintas. */
    private fun numbers(w: List<String>) = w.filter { it.any(Char::isDigit) }

    private fun words(s: String): List<String> =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
}
