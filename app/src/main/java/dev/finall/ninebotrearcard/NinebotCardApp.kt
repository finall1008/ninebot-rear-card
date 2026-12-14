package dev.finall.ninebotrearcard

import android.app.Application
import android.content.Context
import dev.finall.ninebotrearcard.widget.NinebotWidgetHostManager

class NinebotCardApp : Application() {
    lateinit var widgetManager: NinebotWidgetHostManager
        private set

    override fun onCreate() {
        super.onCreate()
        widgetManager = NinebotWidgetHostManager(this)
        widgetManager.ensureListening()
    }

    companion object {
        fun from(context: Context): NinebotCardApp = context.applicationContext as NinebotCardApp
    }
}
