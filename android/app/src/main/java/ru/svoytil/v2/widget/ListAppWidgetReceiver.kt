package ru.svoytil.v2.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** Receiver виджета-списка дел (зарегистрирован в AndroidManifest). */
class ListAppWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ListAppWidget()
}
