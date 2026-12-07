package ru.svoytil.v2.util

import android.content.Context
import android.provider.ContactsContract
import dagger.hilt.android.qualifiers.ApplicationContext
import ru.svoytil.v2.domain.model.Contact
import ru.svoytil.v2.domain.model.ContactPhone
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Импорт контактов из телефонной книги (PRD 4.5, READ_CONTACTS).
 * Реализация чтения ContactsContract; нормализация номера в E.164 упрощена (TODO).
 */
@Singleton
class ContactsImporter @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun readContacts(): List<Contact> {
        val result = mutableMapOf<String, MutableList<ContactPhone>>()

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
            ),
            null,
            null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numberIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val id = cursor.getString(idIdx)
                val name = cursor.getString(nameIdx) ?: id
                val number = cursor.getString(numberIdx) ?: continue
                val normalized = normalizeNumber(number)
                val phones = result.getOrPut(id) {
                    mutableListOf()
                }
                phones.add(
                    ContactPhone(
                        number = number,
                        normalizedNumber = normalized,
                        label = null,
                        isPrimary = phones.isEmpty(),
                    ),
                )
                // храним displayName отдельно (используем первый контакт как ключ)
                displayNames[id] = name
            }
        }

        return result.map { (contactId, phones) ->
            Contact(
                id = "local-$contactId",
                displayName = displayNames[contactId] ?: "Контакт",
                phones = phones,
            )
        }
    }

    private val displayNames = mutableMapOf<String, String>()

    /** TODO: полноценная нормализация в E.164 (libphonenumber). Публичный — используется и при восстановлении из бэкапа. */
    fun normalizeNumber(number: String): String =
        number.filter { it.isDigit() || it == '+' }.let {
            if (it.startsWith("8")) "+7" + it.drop(1) else if (it.startsWith("+")) it else "+$it"
        }
}
