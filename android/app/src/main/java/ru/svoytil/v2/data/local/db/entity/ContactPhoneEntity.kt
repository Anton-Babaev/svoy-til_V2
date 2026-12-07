package ru.svoytil.v2.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.svoytil.v2.domain.model.ContactPhone

/** Телефон контакта (00 §4.4). */
@Entity(
    tableName = "contact_phones",
    foreignKeys = [
        ForeignKey(
            entity = ContactEntity::class,
            parentColumns = ["id"],
            childColumns = ["contact_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("contact_id"), Index("normalized_number")],
)
data class ContactPhoneEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "contact_id") val contactId: String,
    val number: String,
    @ColumnInfo(name = "normalized_number") val normalizedNumber: String,
    val label: String? = null,
    @ColumnInfo(name = "is_primary") val isPrimary: Boolean = false,
) {
    fun toDomain() = ContactPhone(
        id = id,
        number = number,
        normalizedNumber = normalizedNumber,
        label = label,
        isPrimary = isPrimary,
    )

    companion object {
        fun fromDomain(contactId: String, p: ContactPhone) = ContactPhoneEntity(
            // Стабильный id (контакт + нормализованный номер) — повторный импорт не плодит дубли,
            // а @Upsert перезаписывает тот же телефон. Раньше был случайный UUID → дубли при ре-импорте.
            id = p.id ?: "phone-$contactId-${p.normalizedNumber}",
            contactId = contactId,
            number = p.number,
            normalizedNumber = p.normalizedNumber,
            label = p.label,
            isPrimary = p.isPrimary,
        )
    }
}
