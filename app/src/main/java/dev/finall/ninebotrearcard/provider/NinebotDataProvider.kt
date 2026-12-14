package dev.finall.ninebotrearcard.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log
import dev.finall.ninebotrearcard.NinebotCardApp
import dev.finall.ninebotrearcard.widget.NinebotWidgetHostManager
import org.json.JSONObject

/**
 * Implements rear-card-bridge ExternalDataProviders ContentProvider IPC contract (api_version=1).
 */
class NinebotDataProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return errorBundle("ERROR", "Provider context 不可用。")
        val uid = Binder.getCallingUid()
        val callerPackages = ctx.packageManager.getPackagesForUid(uid).orEmpty()
        val caller = callerPackages.singleOrNull()
        val allowed = caller != null && caller in ALLOWED_CALLERS
        if (!allowed) {
            Log.w(TAG, "Denied provider call method=$method uid=$uid pkgs=${callerPackages.joinToString()}")
            throw SecurityException("仅允许背屏卡片桥访问该数据提供方。")
        }
        Log.i(TAG, "Accepted provider call method=$method module=$arg caller=$caller uid=$uid")

        val apiVersion = extras?.getInt("api_version", 0) ?: 0
        if (apiVersion != API_VERSION) {
            return errorBundle("INVALID_ARGS", "仅支持 api_version=$API_VERSION。")
        }

        val payloadJson = extras?.getString("payload")?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()
        }
        val includeDebug = payloadJson?.optBoolean("includeDebug", false) ?: false
        val forceRefresh = payloadJson?.optBoolean("forceRefresh", false) ?: false
        val waitTimeoutMs = payloadJson?.optLong("waitTimeoutMs", 5000L)?.coerceIn(0L, 12_000L) ?: 5000L

        val identity = Binder.clearCallingIdentity()
        return try {
            val manager = NinebotCardApp.from(ctx).widgetManager
            when (method) {
                "get_snapshot" -> {
                    val snapshot = manager.getLatestSnapshot(
                        forceRefresh = forceRefresh,
                        waitTimeoutMs = waitTimeoutMs,
                    )
                    okBundle(snapshot.toJson(includeDebug = includeDebug).toString())
                }
                "refresh" -> {
                    val snapshot = manager.triggerRefreshAndWait(waitTimeoutMs = waitTimeoutMs)
                    okBundle(snapshot.toJson(includeDebug = includeDebug).toString())
                }
                "status" -> {
                    val snapshot = manager.snapshotFlow.value
                    val statusObj = JSONObject().apply {
                        put("bound", manager.getBoundWidgetId() != -1)
                        put("widgetComponent", manager.getBoundComponent()?.flattenToString() ?: JSONObject.NULL)
                        put("ninebotInstalled", manager.isNinebotInstalled())
                        put("bridgeInstalled", manager.isBridgeInstalled())
                        put("capturedAtMs", snapshot.capturedAtMs)
                        put("hasTelemetry", snapshot.hasCoreTelemetry())
                    }
                    okBundle(statusObj.toString())
                }
                else -> errorBundle("UNSUPPORTED_METHOD", "不支持的方法：$method")
            }
        } catch (t: Throwable) {
            errorBundle("ERROR", t.message ?: "读取九号小组件状态失败。")
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private fun okBundle(payloadJson: String): Bundle = Bundle().apply {
        putBoolean("ok", true)
        putString("payload", payloadJson)
    }

    private fun errorBundle(code: String, message: String): Bundle = Bundle().apply {
        putBoolean("ok", false)
        putString("error_code", code)
        putString("error_message", message)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor = throw UnsupportedOperationException("请使用 ContentResolver.call()")

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    companion object {
        private const val TAG = "NinebotDataProvider"
        private const val API_VERSION = 1
        private val ALLOWED_CALLERS = setOf(
            NinebotWidgetHostManager.BRIDGE_PACKAGE,
            "dev.finall.ninebotrearcard",
        )
    }
}
