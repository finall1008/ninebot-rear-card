package dev.finall.ninebotrearcard.storage

import android.appwidget.AppWidgetManager
import android.content.Context
import dev.finall.ninebotrearcard.model.VehicleSnapshot

class SnapshotStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getBoundWidgetId(): Int = prefs.getInt(KEY_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)

    fun getBoundComponent(): String? = prefs.getString(KEY_WIDGET_COMPONENT, null)?.takeIf { it.isNotBlank() }

    fun saveBinding(widgetId: Int, componentFlatten: String) {
        prefs.edit()
            .putInt(KEY_WIDGET_ID, widgetId)
            .putString(KEY_WIDGET_COMPONENT, componentFlatten)
            .apply()
    }

    fun clearBinding() {
        prefs.edit()
            .remove(KEY_WIDGET_ID)
            .remove(KEY_WIDGET_COMPONENT)
            .remove(KEY_SNAPSHOT_JSON)
            .apply()
    }

    fun saveSnapshot(snapshot: VehicleSnapshot) {
        prefs.edit()
            .putString(KEY_SNAPSHOT_JSON, snapshot.toJson(includeDebug = true).toString())
            .apply()
    }

    fun loadSnapshot(): VehicleSnapshot? {
        val raw = prefs.getString(KEY_SNAPSHOT_JSON, null) ?: return null
        return runCatching { VehicleSnapshot.fromJson(raw) }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "ninebot_rear_card_store"
        private const val KEY_WIDGET_ID = "bound_widget_id"
        private const val KEY_WIDGET_COMPONENT = "bound_widget_component"
        private const val KEY_SNAPSHOT_JSON = "latest_snapshot_json"
    }
}
