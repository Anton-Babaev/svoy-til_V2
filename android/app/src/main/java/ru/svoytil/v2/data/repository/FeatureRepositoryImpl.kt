package ru.svoytil.v2.data.repository

import ru.svoytil.v2.data.remote.api.ApiService
import ru.svoytil.v2.data.remote.dto.CreateFeatureRequestDto
import ru.svoytil.v2.data.remote.dto.FeatureRequestDto
import ru.svoytil.v2.data.remote.dto.UpdateFeatureRequestDto
import ru.svoytil.v2.domain.model.DomainResult
import ru.svoytil.v2.domain.model.FeatureRequest
import ru.svoytil.v2.domain.model.FeatureRequestCategory
import ru.svoytil.v2.domain.repository.FeatureRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FeatureRepositoryImpl @Inject constructor(
    private val api: ApiService,
) : FeatureRepository {

    override suspend fun list(): DomainResult<List<FeatureRequest>> = apiCall {
        api.listFeatureRequests().items.map { it.toDomain() }
    }

    override suspend fun submit(
        category: FeatureRequestCategory,
        title: String,
        description: String?,
    ): DomainResult<Unit> = apiCall {
        api.createFeatureRequest(
            CreateFeatureRequestDto(
                category = category.name,
                title = title,
                description = description,
            ),
        )
    }.asUnit()

    override suspend fun update(
        id: String,
        title: String,
        description: String?,
        status: String?,
    ): DomainResult<Unit> = apiCall {
        api.updateFeatureRequest(
            id,
            UpdateFeatureRequestDto(title = title, description = description, status = status),
        )
    }.asUnit()

    override suspend fun delete(id: String): DomainResult<Unit> =
        apiCall { api.deleteFeatureRequest(id) }.asUnit()

    private fun FeatureRequestDto.toDomain() = FeatureRequest(
        id = id,
        category = runCatching { FeatureRequestCategory.valueOf(category) }.getOrDefault(FeatureRequestCategory.FEATURE),
        title = title,
        description = description ?: "",
        status = status,
        draft = false,
        createdAt = createdAt,
    )
}
