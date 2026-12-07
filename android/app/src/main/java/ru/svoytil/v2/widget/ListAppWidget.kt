package ru.svoytil.v2.widget

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dagger.hilt.android.EntryPointAccessors
import ru.svoytil.v2.MainActivity
import ru.svoytil.v2.domain.model.CalendarEventType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Виджет-список ближайших задач/мероприятий/напоминаний/дней рождения (из Room). */
class ListAppWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val events = fetchEvents(context)
        provideContent {
            GlanceTheme {
                ListContent(context, events)
            }
        }
    }

    private suspend fun fetchEvents(context: Context): List<WidgetEvent> {
        return try {
            val now = Instant.now().toString()
            val entryPoint = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
            entryPoint.calendarDao().getUpcoming(now).map { e ->
                WidgetEvent(
                    title = e.title,
                    startAt = e.startAt,
                    type = runCatching { CalendarEventType.valueOf(e.type) }.getOrDefault(CalendarEventType.EVENT),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    @androidx.compose.runtime.Composable
    private fun ListContent(context: Context, events: List<WidgetEvent>) {
        Column(
            modifier = GlanceModifier.fillMaxSize()
                .background(ColorProvider(Color(0xFF1C1B1F)))
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                "Ближайшие дела",
                style = TextStyle(fontSize = 16.sp, color = ColorProvider(Color(0xFF9A82DB))),
            )

            if (events.isEmpty()) {
                Text(
                    "Пока пусто",
                    modifier = GlanceModifier.padding(top = 8.dp),
                    style = TextStyle(fontSize = 14.sp, color = ColorProvider(Color(0xFF938F99))),
                )
            } else {
                for (event in events.take(6)) {
                    Column(
                        modifier = GlanceModifier.fillMaxWidth()
                            .clickable(actionStartActivity(Intent(context, MainActivity::class.java)))
                            .padding(vertical = 6.dp),
                    ) {
                        Text(
                            event.title,
                            maxLines = 2,
                            style = TextStyle(fontSize = 14.sp, color = ColorProvider(Color(0xFFE6E1E5))),
                        )
                        Text(
                            formatEventDateTime(event.startAt),
                            style = TextStyle(fontSize = 12.sp, color = ColorProvider(Color(0xFF938F99))),
                        )
                    }
                }
            }
        }
    }

    private data class WidgetEvent(val title: String, val startAt: String?, val type: CalendarEventType)

    private companion object {
        /** «дд.мм.гггг ЧЧ:мм» (в часовом поясе устройства). */
        fun formatEventDateTime(startAt: String?): String {
            if (startAt.isNullOrBlank()) return ""
            return runCatching {
                val zdt = Instant.parse(startAt).atZone(ZoneId.systemDefault())
                zdt.format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
            }.getOrDefault("")
        }
    }
}
