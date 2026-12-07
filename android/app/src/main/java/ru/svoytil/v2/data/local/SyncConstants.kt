package ru.svoytil.v2.data.local

/**
 * Локальные константы синхронизации (06 §3): каждая сущность несёт колонку sync_state,
 * sync_state (таблица) хранит курсоры по сущностям.
 */
object SyncStates {
    const val SYNCED = "SYNCED"
    const val PENDING_CREATE = "PENDING_CREATE"
    const val PENDING_UPDATE = "PENDING_UPDATE"
    const val PENDING_DELETE = "PENDING_DELETE"
}

object EntityNames {
    const val CONTACTS = "contacts"
    const val CALENDAR_EVENTS = "calendar_events"
    const val CONTENT_MATERIALS = "content_materials"
    const val MEMORY_ENTRIES = "memory_entries"
    const val SETTINGS = "settings"
    const val SECRETS = "secrets"
    const val STORED_FILES = "stored_files"
    const val CONVERSATIONS = "conversations"
    const val MESSAGES = "messages"
}
