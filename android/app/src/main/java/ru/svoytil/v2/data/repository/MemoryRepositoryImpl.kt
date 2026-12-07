package ru.svoytil.v2.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.entity.MemoryEntryEntity
import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.MemoryEntry
import ru.svoytil.v2.domain.repository.MemoryRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemoryRepositoryImpl @Inject constructor(
    private val api: ApiService,
    private val miscDao: MiscDao,
) : MemoryRepository {

    override fun observeEntries(): Flow<List<MemoryEntry>> =
        miscDao.observeMemory().map { list -> list.map { it.toDomain() } }

    override suspend fun sync(): DomainResult<Unit> =
        apiCall {
            val page = api.listMemory(limit = 200)
            miscDao.upsertMemoryAll(
                page.items.map { m ->
                    MemoryEntryEntity(
                        id = m.id,
                        kind = m.kind,
                        content = m.content,
                        occurredAt = m.occurredAt,
                        createdAt = m.createdAt,
                    )
                },
            )
        }
}
