package io.github.woxakv.koreadercompanion.app.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import dagger.hilt.android.AndroidEntryPoint
import io.github.woxakv.koreadercompanion.domain.usecase.GetMihonCurrentBookUseCase
import javax.inject.Inject

@AndroidEntryPoint
class MihonCurrentlyReadingWidgetReceiver : GlanceAppWidgetReceiver() {

    @Inject
    lateinit var getMihonCurrentBook: GetMihonCurrentBookUseCase

    override val glanceAppWidget: GlanceAppWidget
        get() = MihonCurrentlyReadingGlanceWidget(getMihonCurrentBook)
}
