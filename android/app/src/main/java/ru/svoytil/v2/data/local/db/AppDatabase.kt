package ru.svoytil.v2.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import ru.svoytil.v2.data.local.db.dao.CalendarDao
import ru.svoytil.v2.data.local.db.dao.ContactDao
import ru.svoytil.v2.data.local.db.dao.ContentDao
import ru.svoytil.v2.data.local.db.dao.ConversationDao
import ru.svoytil.v2.data.local.db.dao.MiscDao
import ru.svoytil.v2.data.local.db.dao.SyncDao
import ru.svoytil.v2.data.local.db.entity.ApprovalEntity
import ru.svoytil.v2.data.local.db.entity.AttachmentEntity
import ru.svoytil.v2.data.local.db.entity.CalendarEventEntity
import ru.svoytil.v2.data.local.db.entity.ContactEntity
import ru.svoytil.v2.data.local.db.entity.ContactPhoneEntity
import ru.svoytil.v2.data.local.db.entity.ContentMaterialEntity
import ru.svoytil.v2.data.local.db.entity.ConversationEntity
import ru.svoytil.v2.data.local.db.entity.DeviceEntity
import ru.svoytil.v2.data.local.db.entity.MemoryEntryEntity
import ru.svoytil.v2.data.local.db.entity.MessageEntity
import ru.svoytil.v2.data.local.db.entity.PendingChangeEntity
import ru.svoytil.v2.data.local.db.entity.PublicationEntity
import ru.svoytil.v2.data.local.db.entity.SecretEntity
import ru.svoytil.v2.data.local.db.entity.SettingEntity
import ru.svoytil.v2.data.local.db.entity.StoredFileEntity
import ru.svoytil.v2.data.local.db.entity.SyncStateEntity

/**
 * Room — источник истины (offline-first, 06 §3).
 * Имена таблиц — snake_case во множественном числе (эталон серверных таблиц).
 */
@Database(
    entities = [
        DeviceEntity::class,
        ContactEntity::class,
        ContactPhoneEntity::class,
        CalendarEventEntity::class,
        ContentMaterialEntity::class,
        ApprovalEntity::class,
        PublicationEntity::class,
        SecretEntity::class,
        StoredFileEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        AttachmentEntity::class,
        MemoryEntryEntity::class,
        SettingEntity::class,
        SyncStateEntity::class,
        PendingChangeEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun calendarDao(): CalendarDao
    abstract fun contentDao(): ContentDao
    abstract fun contactDao(): ContactDao
    abstract fun conversationDao(): ConversationDao
    abstract fun miscDao(): MiscDao
    abstract fun syncDao(): SyncDao

    companion object {
        const val NAME = "svoy_til.db"
    }
}
