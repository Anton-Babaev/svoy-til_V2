package ru.svoytil.v2.data.remote.api

import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import ru.svoytil.v2.data.remote.dto.ApprovalRequestDto
import ru.svoytil.v2.data.remote.dto.ApproveResultDto
import ru.svoytil.v2.data.remote.dto.AudioResponseDto
import ru.svoytil.v2.data.remote.dto.CalendarEventCreateDto
import ru.svoytil.v2.data.remote.dto.CalendarEventOutDto
import ru.svoytil.v2.data.remote.dto.CalendarEventUpdateDto
import ru.svoytil.v2.data.remote.dto.CommandRequestDto
import ru.svoytil.v2.data.remote.dto.CommandResponseDto
import ru.svoytil.v2.data.remote.dto.ContactBackupOutDto
import ru.svoytil.v2.data.remote.dto.ContactBackupUpsertDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialCreateDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialOutDto
import ru.svoytil.v2.data.remote.dto.ContentMaterialUpdateDto
import ru.svoytil.v2.data.remote.dto.ContentMediaDto
import ru.svoytil.v2.data.remote.dto.ContentMediaListDto
import ru.svoytil.v2.data.remote.dto.ConversationPageDto
import ru.svoytil.v2.data.remote.dto.DeviceOutDto
import ru.svoytil.v2.data.remote.dto.DueAckOutDto
import ru.svoytil.v2.data.remote.dto.DueAckRequestDto
import ru.svoytil.v2.data.remote.dto.FileListOutDto
import ru.svoytil.v2.data.remote.dto.FileMetaOutDto
import ru.svoytil.v2.data.remote.dto.RenameFileRequestDto
import ru.svoytil.v2.data.remote.dto.FeatureRequestDto
import ru.svoytil.v2.data.remote.dto.FeatureRequestListOutDto
import ru.svoytil.v2.data.remote.dto.CreateFeatureRequestDto
import ru.svoytil.v2.data.remote.dto.UpdateFeatureRequestDto
import ru.svoytil.v2.data.remote.dto.MemoryEntryCreateDto
import ru.svoytil.v2.data.remote.dto.MemoryEntryOutDto
import ru.svoytil.v2.data.remote.dto.MemoryPageDto
import ru.svoytil.v2.data.remote.dto.MessagePageDto
import ru.svoytil.v2.data.remote.dto.PageDto
import ru.svoytil.v2.data.remote.dto.PublishRequestDto
import ru.svoytil.v2.data.remote.dto.PublishResultDto
import ru.svoytil.v2.data.remote.dto.RegisterRequestDto
import ru.svoytil.v2.data.remote.dto.RegisterResponseDto
import ru.svoytil.v2.data.remote.dto.SearchResponseDto
import ru.svoytil.v2.data.remote.dto.SecretDetailOutDto
import ru.svoytil.v2.data.remote.dto.SecretListOutDto
import ru.svoytil.v2.data.remote.dto.SecretOutDto
import ru.svoytil.v2.data.remote.dto.SecretUpsertDto
import ru.svoytil.v2.data.remote.dto.SettingOutDto
import ru.svoytil.v2.data.remote.dto.SettingValueDto
import ru.svoytil.v2.data.remote.dto.SyncAckRequestDto
import ru.svoytil.v2.data.remote.dto.SyncChangesOutDto
import ru.svoytil.v2.data.remote.dto.ReadFileResponseDto
import ru.svoytil.v2.data.remote.dto.TranscribeResponseDto
import ru.svoytil.v2.data.remote.dto.TtsRequestDto
import ru.svoytil.v2.data.remote.dto.UpdatesLatestOutDto

/**
 * Retrofit-контракт строго по backend/openapi.json (единственный источник правды).
 * Базовый путь /api/v1 задаётся через BuildConfig.API_BASE_URL.
 * Имена полей JSON — snake_case (задаются @SerialName в DTO).
 */
interface ApiService {

    // ===================== health =====================
    @GET("health")
    suspend fun health(): JsonObject

    // ===================== auth =====================
    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequestDto): RegisterResponseDto

    @GET("auth/me")
    suspend fun me(): DeviceOutDto

    @POST("auth/rotate")
    suspend fun rotate(): RegisterResponseDto

    // ===================== content-materials =====================
    @POST("content-materials")
    suspend fun createMaterial(
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: ContentMaterialCreateDto,
    ): ContentMaterialOutDto

    @GET("content-materials")
    suspend fun listMaterials(
        @Query("status") status: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50,
    ): PageDto<ContentMaterialOutDto>

    @GET("content-materials/{material_id}")
    suspend fun getMaterial(@Path("material_id") materialId: String): ContentMaterialOutDto

    @PATCH("content-materials/{material_id}")
    suspend fun patchMaterial(
        @Path("material_id") materialId: String,
        @Body body: ContentMaterialUpdateDto,
    ): ContentMaterialOutDto

    @DELETE("content-materials/{material_id}")
    suspend fun deleteMaterial(@Path("material_id") materialId: String): Response<Unit>

    @POST("content-materials/{material_id}/approve")
    suspend fun approveMaterial(
        @Path("material_id") materialId: String,
        @Body body: ApprovalRequestDto,
    ): ApproveResultDto

    @POST("content-materials/{material_id}/publish")
    suspend fun publishMaterial(
        @Path("material_id") materialId: String,
        @Body body: PublishRequestDto,
    ): PublishResultDto

    @POST("content-materials/{material_id}/retry")
    suspend fun retryMaterial(@Path("material_id") materialId: String): PublishResultDto

    @Multipart
    @POST("content-materials/{material_id}/media")
    suspend fun uploadContentMedia(
        @Path("material_id") materialId: String,
        @Part("field") field: okhttp3.RequestBody,
        @Part file: MultipartBody.Part,
    ): ContentMediaDto

    @GET("content-materials/{material_id}/media")
    suspend fun listContentMedia(@Path("material_id") materialId: String): ContentMediaListDto

    @GET("content-materials/{material_id}/media/{media_id}")
    suspend fun downloadContentMedia(
        @Path("material_id") materialId: String,
        @Path("media_id") mediaId: String,
    ): ResponseBody

    // ===================== calendar-events =====================
    @POST("calendar-events")
    suspend fun createEvent(@Body body: CalendarEventCreateDto): CalendarEventOutDto

    @GET("calendar-events")
    suspend fun listEvents(
        @Query("type") type: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50,
    ): PageDto<CalendarEventOutDto>

    @GET("calendar-events/due")
    suspend fun dueEvents(@Query("limit") limit: Int = 50): PageDto<CalendarEventOutDto>

    @POST("calendar-events/due/ack")
    suspend fun ackDue(@Body body: DueAckRequestDto): DueAckOutDto

    @GET("calendar-events/{event_id}")
    suspend fun getEvent(@Path("event_id") eventId: String): CalendarEventOutDto

    @PATCH("calendar-events/{event_id}")
    suspend fun patchEvent(
        @Path("event_id") eventId: String,
        @Body body: CalendarEventUpdateDto,
    ): CalendarEventOutDto

    @DELETE("calendar-events/{event_id}")
    suspend fun deleteEvent(@Path("event_id") eventId: String): Response<Unit>

    // ===================== contacts (zero-knowledge backup) =====================
    @GET("contacts/backup")
    suspend fun getContactsBackup(): ContactBackupOutDto

    @POST("contacts/backup")
    suspend fun upsertContactsBackup(@Body body: ContactBackupUpsertDto): ContactBackupOutDto

    @DELETE("contacts/backup")
    suspend fun deleteContactsBackup(): Response<Unit>

    // ===================== secrets =====================
    @POST("secrets")
    suspend fun createSecret(@Body body: SecretUpsertDto): SecretOutDto

    @GET("secrets")
    suspend fun listSecrets(
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50,
    ): SecretListOutDto

    @GET("secrets/{secret_id}")
    suspend fun getSecret(@Path("secret_id") secretId: String): SecretDetailOutDto

    @PUT("secrets/{secret_id}")
    suspend fun updateSecret(
        @Path("secret_id") secretId: String,
        @Body body: SecretUpsertDto,
    ): SecretOutDto

    @DELETE("secrets/{secret_id}")
    suspend fun deleteSecret(@Path("secret_id") secretId: String): Response<Unit>

    // ===================== files =====================
    @Multipart
    @POST("files")
    suspend fun uploadFile(
        @Part("name") name: String,
        @Part file: MultipartBody.Part,
        @Part("scope") scope: okhttp3.RequestBody,
    ): FileMetaOutDto

    @GET("files")
    suspend fun listFiles(
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50,
    ): FileListOutDto

    @GET("files/{file_id}")
    suspend fun downloadFile(@Path("file_id") fileId: String): ResponseBody

    @PATCH("files/{file_id}")
    suspend fun renameFile(
        @Path("file_id") fileId: String,
        @Body body: RenameFileRequestDto,
    ): FileMetaOutDto

    @DELETE("files/{file_id}")
    suspend fun deleteFile(@Path("file_id") fileId: String): Response<Unit>

    // ===================== assistant =====================
    @POST("assistant/command")
    suspend fun command(@Body body: CommandRequestDto): CommandResponseDto

    @GET("assistant/conversations")
    suspend fun listConversations(
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 20,
    ): ConversationPageDto

    @GET("assistant/conversations/{conversation_id}/messages")
    suspend fun listMessages(
        @Path("conversation_id") conversationId: String,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50,
    ): MessagePageDto

    @Multipart
    @POST("assistant/audio")
    suspend fun audio(
        @Part file: MultipartBody.Part,
        // B-В1: continuation существующего диалога (иначе каждая фраза — новая сессия)
        @Part("conversation_id") conversationId: okhttp3.RequestBody? = null,
    ): AudioResponseDto

    @Multipart
    @POST("assistant/transcribe")
    suspend fun transcribe(@Part file: MultipartBody.Part): TranscribeResponseDto

    @Multipart
    @POST("assistant/read-file")
    suspend fun readFile(@Part file: MultipartBody.Part): ReadFileResponseDto

    // ===================== diagnostics =====================
    @Multipart
    @POST("diagnostics")
    suspend fun sendDiagnostics(
        @Part("log_text") logText: okhttp3.RequestBody,
        @Part audio: MultipartBody.Part? = null,
    ): JsonObject

    @POST("assistant/tts")
    suspend fun tts(@Body body: TtsRequestDto): ResponseBody

    // ===================== memory =====================
    @POST("memory")
    suspend fun createMemory(@Body body: MemoryEntryCreateDto): MemoryEntryOutDto

    @GET("memory")
    suspend fun listMemory(
        @Query("kind") kind: String? = null,
        @Query("occurred_at_from") occurredAtFrom: String? = null,
        @Query("occurred_at_to") occurredAtTo: String? = null,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50,
    ): MemoryPageDto

    @DELETE("memory/{entry_id}")
    suspend fun deleteMemory(@Path("entry_id") entryId: String): Response<Unit>

    // ===================== search =====================
    @GET("search")
    suspend fun search(
        @Query("q") q: String,
        @Query("scope") scope: String = "calendar,content,memory",
        @Query("limit") limit: Int = 20,
    ): SearchResponseDto

    // ===================== sync =====================
    @GET("sync")
    suspend fun syncChanges(
        @Query("entity") entity: String,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 100,
    ): SyncChangesOutDto

    @POST("sync/ack")
    suspend fun syncAck(@Body body: SyncAckRequestDto): JsonObject

    // ===================== updates =====================
    @GET("updates/latest")
    suspend fun latestUpdate(): UpdatesLatestOutDto

    // ===================== settings =====================
    @GET("settings")
    suspend fun getSettings(): Map<String, String>

    @PUT("settings/{key}")
    suspend fun putSetting(
        @Path("key") key: String,
        @Body body: SettingValueDto,
    ): SettingOutDto

    // ===================== feature-requests =====================
    @GET("feature-requests")
    suspend fun listFeatureRequests(
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50,
    ): FeatureRequestListOutDto

    @POST("feature-requests")
    suspend fun createFeatureRequest(@Body body: CreateFeatureRequestDto): FeatureRequestDto

    @PATCH("feature-requests/{id}")
    suspend fun updateFeatureRequest(
        @Path("id") id: String,
        @Body body: UpdateFeatureRequestDto,
    ): FeatureRequestDto

    @DELETE("feature-requests/{id}")
    suspend fun deleteFeatureRequest(@Path("id") id: String)
}
