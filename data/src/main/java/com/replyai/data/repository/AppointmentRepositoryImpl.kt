package com.replyai.data.repository

import com.replyai.data.db.AppointmentEntity
import com.replyai.data.db.ReplyDatabase
import com.replyai.domain.model.Appointment
import com.replyai.domain.model.AppointmentStatus
import com.replyai.domain.repository.AppointmentRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppointmentRepositoryImpl @Inject constructor(private val db: ReplyDatabase) : AppointmentRepository {

    private val dao get() = db.appointmentDao()

    override fun all(): Flow<List<Appointment>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun get(id: Long): Appointment? = dao.get(id)?.toDomain()

    override suspend fun upcoming(): List<Appointment> =
        dao.scheduledEndingAfter(System.currentTimeMillis()).map { it.toDomain() }

    override suspend fun add(appointment: Appointment): Long = with(appointment) {
        dao.insert(AppointmentEntity(0, chatId, clientName, phone, service, notes, startsAt, minutes, status.name, forwarded, createdAt))
    }

    override suspend fun setStatus(id: Long, status: AppointmentStatus) = dao.setStatus(id, status.name)

    override suspend fun setForwarded(id: Long) = dao.setForwarded(id)

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun clearAll() = dao.deleteAll()

    private fun AppointmentEntity.toDomain() = Appointment(
        id, chatId, clientName, phone, service, notes, startsAt, minutes, AppointmentStatus.valueOf(status), forwarded, createdAt
    )
}
