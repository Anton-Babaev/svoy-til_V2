package ru.svoytil.v2.domain.model

/**
 * Канонические перечисления из 00-Контекст-и-допущения.md §4.1 (UPPER_SNAKE_CASE).
 * Домен чистый Kotlin, без Android/фреймворк-зависимостей.
 */

enum class CalendarEventType { EVENT, TASK, REMINDER, BIRTHDAY }

enum class ContentMaterialType { NEWS, EVENT, PROJECT, SUPPORT_MEASURE, TEAM_MEMBER }

enum class ContentStatus { DRAFT, ON_APPROVAL, APPROVED, REJECTED, PUBLISHED }

enum class ApprovalDecision { APPROVE, REJECT }

enum class PublicationPlatform { SITE, VK, OK, MAX }

enum class PublicationStatus { PENDING, PUBLISHED, FAILED }

enum class MessageRole { USER, ASSISTANT, SYSTEM }

enum class MemoryEntryKind { DAILY_SUMMARY, FACT, AGREEMENT }

enum class AttachmentKind { LINK, FILE }

enum class SyncOperation { CREATE, UPDATE, DELETE }

/** Статус голосового ассистента (07 §5, диаграмма состояний). */
enum class AssistantStatus { OFF, LOADING, LISTENING, SPEAKING, RECORDING, PROCESSING }

/** Трёхпозиционная тема (00 §10, решение 7): SYSTEM / LIGHT / DARK. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Категория запроса на доработку (00 §10, решение 5). */
enum class FeatureRequestCategory { BUG, FEATURE }
