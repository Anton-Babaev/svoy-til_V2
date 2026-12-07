package ru.svoytil.v2.widget

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ru.svoytil.v2.data.local.db.dao.CalendarDao

/**
 * Точка входа Hilt для виджетов Glance.
 * Виджеты создаются системой вне activity, поэтому Hilt-граф получаем через
 * EntryPointAccessors, а не через @AndroidEntryPoint.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun calendarDao(): CalendarDao
}
