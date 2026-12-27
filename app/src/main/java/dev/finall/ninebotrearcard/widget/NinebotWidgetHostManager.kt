package dev.finall.ninebotrearcard.widget

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import dev.finall.ninebotrearcard.model.VehicleSnapshot
import dev.finall.ninebotrearcard.storage.SnapshotStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NinebotProviderOption(
    val info: AppWidgetProviderInfo,
    val label: String,
    val shortName: String,
)

data class BridgeNotifyResult(
    val accepted: Boolean,
    val status: String,
    val detail: String,
)

class NinebotWidgetHostManager(context: Context) {
    private val appContext = context.applicationContext
    private val appWidgetManager = AppWidgetManager.getInstance(appContext)
    private val store = SnapshotStore(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val widgetHost = object : AppWidgetHost(appContext, HOST_ID) {
        override fun onCreateView(
            context: Context,
            appWidgetId: Int,
            appWidget: AppWidgetProviderInfo?,
        ): AppWidgetHostView = CapturingAppWidgetHostView(context)
    }

    @Volatile
    private var listening = false

    @Volatile
    private var hostView: CapturingAppWidgetHostView? = null

    @Volatile
    private var refreshButtonView: View? = null

    @Volatile
    private var lastNotifiedFingerprint: String? = null

    @Volatile
    private var lastNotifyMs: Long = 0L

    private val pendingUpdateLatches = CopyOnWriteArrayList<CountDownLatch>()

    private val _snapshotFlow = MutableStateFlow(
        store.loadSnapshot() ?: if (store.getBoundWidgetId() != AppWidgetManager.INVALID_APPWIDGET_ID) {
            VehicleSnapshot(
                bound = true,
                widgetComponent = store.getBoundComponent(),
                statusText = "等待九号小组件推送数据",
                capturedAtMs = System.currentTimeMillis(),
            )
        } else {
            VehicleSnapshot.unbound()
        }
    )
    val snapshotFlow: StateFlow<VehicleSnapshot> = _snapshotFlow.asStateFlow()

    fun isNinebotInstalled(): Boolean = runCatching {
        appContext.packageManager.getPackageInfo(NINEBOT_PACKAGE, 0)
        true
    }.getOrDefault(false)

    fun isBridgeInstalled(): Boolean = runCatching {
        appContext.packageManager.getPackageInfo(BRIDGE_PACKAGE, 0)
        true
    }.getOrDefault(false)

    fun getBoundWidgetId(): Int = store.getBoundWidgetId()

    fun getBoundComponent(): ComponentName? =
        store.getBoundComponent()?.let { ComponentName.unflattenFromString(it) }

    fun listNinebotProviders(): List<NinebotProviderOption> {
        val providers = runCatching {
            appWidgetManager.getInstalledProvidersForPackage(NINEBOT_PACKAGE, null)
        }.getOrDefault(emptyList())
        val priority = listOf(
            "MiddleDeviceAppWidget",
            "MiniDeviceAppWidget",
            "MiddleDeviceTransAppWidget",
            "MiniDeviceTransAppWidget",
        )
        return providers
            .sortedBy { info ->
                val simple = info.provider.shortClassName.substringAfterLast('.')
                val idx = priority.indexOf(simple)
                if (idx >= 0) idx else priority.size
            }
            .map { info ->
                val simple = info.provider.shortClassName.substringAfterLast('.')
                val friendly = when (simple) {
                    "MiddleDeviceAppWidget" -> "中号卡片（推荐：含锁车/电量/续航）"
                    "MiniDeviceAppWidget" -> "小号卡片（含电量/续航）"
                    "MiddleDeviceTransAppWidget" -> "中号透明卡片"
                    "MiniDeviceTransAppWidget" -> "小号透明卡片"
                    else -> info.loadLabel(appContext.packageManager).ifBlank { simple }
                }
                NinebotProviderOption(info = info, label = friendly, shortName = simple)
            }
    }

    fun allocateWidgetId(): Int = widgetHost.allocateAppWidgetId()

    fun deleteAllocatedWidgetId(widgetId: Int) {
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            runCatching { widgetHost.deleteAppWidgetId(widgetId) }
        }
    }

    fun tryBindSilently(widgetId: Int, provider: ComponentName): Boolean =
        runCatching { appWidgetManager.bindAppWidgetIdIfAllowed(widgetId, provider) }.getOrDefault(false)

    fun createBindIntent(widgetId: Int, provider: ComponentName): Intent =
        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
        }

    fun completeBind(widgetId: Int, provider: ComponentName) {
        val oldId = store.getBoundWidgetId()
        if (oldId != AppWidgetManager.INVALID_APPWIDGET_ID && oldId != widgetId) {
            runCatching { widgetHost.deleteAppWidgetId(oldId) }
        }
        store.saveBinding(widgetId, provider.flattenToString())
        recreateHostViewOnMain(forceRecreate = true)
        triggerRefreshAsync()
    }

    fun unbind() {
        val oldId = store.getBoundWidgetId()
        store.clearBinding()
        runOnMainSync {
            hostView = null
            refreshButtonView = null
            if (listening) {
                runCatching { widgetHost.stopListening() }
                listening = false
            }
            if (oldId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { widgetHost.deleteAppWidgetId(oldId) }
            }
        }
        _snapshotFlow.value = VehicleSnapshot.unbound()
    }

    fun ensureListening(): AppWidgetHostView? {
        if (store.getBoundWidgetId() == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        return recreateHostViewOnMain(forceRecreate = false)
    }

    fun getCurrentHostView(): AppWidgetHostView? = ensureListening()

    fun getLatestSnapshot(forceRefresh: Boolean = false, waitTimeoutMs: Long = 5000L): VehicleSnapshot {
        val widgetId = store.getBoundWidgetId()
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            return VehicleSnapshot.unbound()
        }
        ensureListening()
        if (!forceRefresh) {
            val cached = _snapshotFlow.value
            if (cached.bound && cached.capturedAtMs > 0L) return cached
        }
        return triggerRefreshAndWait(waitTimeoutMs)
    }

    fun triggerRefreshAsync() {
        ioExecutor.execute { triggerRefreshAndWait(5000L) }
    }

    fun triggerRefreshAndWait(waitTimeoutMs: Long = 5000L): VehicleSnapshot {
        val widgetId = store.getBoundWidgetId()
        val component = getBoundComponent()
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID || component == null) {
            return VehicleSnapshot.unbound()
        }

        ensureListening()
        val latch = CountDownLatch(1)
        pendingUpdateLatches.add(latch)
        try {
            val clicked = runOnMainSync {
                val btn = refreshButtonView
                if (btn != null && btn.isAttachedToWindow) {
                    runCatching { btn.performClick() }.getOrDefault(false)
                } else if (btn != null) {
                    runCatching { btn.performClick() }.getOrDefault(false)
                } else {
                    false
                }
            }

            // Always send explicit CLICK_REFRESH & APPWIDGET_UPDATE as fallback/nudge
            sendRefreshBroadcast(widgetId, component)
            Log.i(TAG, "Triggered Ninebot widget refresh (clicked=$clicked, widgetId=$widgetId)")

            if (waitTimeoutMs > 0) {
                latch.await(waitTimeoutMs, TimeUnit.MILLISECONDS)
            }
        } finally {
            pendingUpdateLatches.remove(latch)
        }

        return _snapshotFlow.value.copy(refreshTriggered = true)
    }

    fun notifyBridgeNow(): BridgeNotifyResult {
        if (!isBridgeInstalled()) {
            return BridgeNotifyResult(false, "NOT_INSTALLED", "未检测到背屏卡片桥（$BRIDGE_PACKAGE）")
        }
        return runCatching {
            val result = appContext.contentResolver.call(
                Uri.parse("content://$BRIDGE_PACKAGE.update"),
                "notify_provider_updated",
                null,
                Bundle().apply {
                    putInt("api_version", 2)
                    putString("authority", VehicleSnapshot.PROVIDER_AUTHORITY)
                },
            )
            val status = result?.getString("status") ?: "NULL_RESPONSE"
            val message = result?.getString("message").orEmpty()
            Log.i(TAG, "notify_provider_updated status=$status message=$message")
            BridgeNotifyResult(
                accepted = status == "ACCEPTED",
                status = status,
                detail = if (message.isNotBlank()) "$status: $message" else status,
            )
        }.getOrElse { err ->
            val msg = err.message ?: err.javaClass.simpleName
            Log.w(TAG, "notify_provider_updated failed: $msg")
            BridgeNotifyResult(false, "EXCEPTION", msg)
        }
    }

    private fun sendRefreshBroadcast(widgetId: Int, component: ComponentName) {
        val clickIntent = Intent(ACTION_NINEBOT_CLICK_REFRESH).apply {
            this.component = component
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(widgetId))
        }
        runCatching { appContext.sendBroadcast(clickIntent) }
            .onFailure { Log.w(TAG, "CLICK_REFRESH broadcast failed: ${it.message}") }
    }

    private fun recreateHostViewOnMain(forceRecreate: Boolean): AppWidgetHostView? {
        val widgetId = store.getBoundWidgetId()
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null

        return runOnMainSync {
            if (!listening) {
                runCatching { widgetHost.startListening() }
                    .onSuccess { listening = true }
                    .onFailure { Log.e(TAG, "startListening failed: ${it.message}") }
            }
            if (!forceRecreate && hostView != null) {
                return@runOnMainSync hostView
            }
            val info = appWidgetManager.getAppWidgetInfo(widgetId)
            if (info == null) {
                Log.w(TAG, "No AppWidgetProviderInfo for bound widgetId=$widgetId")
                return@runOnMainSync null
            }
            val created = widgetHost.createView(appContext, widgetId, info) as CapturingAppWidgetHostView
            created.setAppWidget(widgetId, info)
            // Provide reasonable default bounds so Ninebot RemoteViews lays out and sizes images cleanly
            val minW = maxOf(info.minWidth, 320)
            val minH = maxOf(info.minHeight, 160)
            created.updateAppWidgetSize(Bundle(), minW, minH, minW, minH)
            hostView = created
            created
        }
    }

    private fun handleViewUpdated(view: CapturingAppWidgetHostView) {
        val ninebotRes = runCatching {
            appContext.packageManager.getResourcesForApplication(NINEBOT_PACKAGE)
        }.getOrNull()

        // Measure and layout off-screen if not attached to an Activity window so view sizes are populated
        if (view.width == 0 || view.height == 0) {
            val dm = appContext.resources.displayMetrics
            val wPx = (340 * dm.density).toInt()
            val hPx = (180 * dm.density).toInt()
            val wSpec = View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.AT_MOST)
            runCatching {
                view.measure(wSpec, hSpec)
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            }
        }

        val extraction = NinebotWidgetParser.extractFromView(
            root = view,
            ninebotResources = ninebotRes,
            widgetComponent = store.getBoundComponent(),
            capturedAtMs = System.currentTimeMillis(),
        )
        refreshButtonView = extraction.refreshButtonView

        val previous = _snapshotFlow.value
        val merged = if (!extraction.snapshot.hasCoreTelemetry() && previous.bound && previous.hasCoreTelemetry()) {
            // Keep last valid vehicle image/telemetry if transient loading skeleton arrives
            extraction.snapshot.copy(
                vehicleName = extraction.snapshot.vehicleName ?: previous.vehicleName,
                batteryPercent = extraction.snapshot.batteryPercent ?: previous.batteryPercent,
                mileageText = extraction.snapshot.mileageText ?: previous.mileageText,
                mileageKm = extraction.snapshot.mileageKm ?: previous.mileageKm,
                vehicleImageDataUrl = extraction.snapshot.vehicleImageDataUrl ?: previous.vehicleImageDataUrl,
            )
        } else {
            extraction.snapshot
        }

        store.saveSnapshot(merged)
        _snapshotFlow.value = merged

        val hadWaitingCallers = pendingUpdateLatches.isNotEmpty()
        pendingUpdateLatches.forEach { it.countDown() }

        val fp = merged.fingerprint()
        val now = System.currentTimeMillis()
        if (hadWaitingCallers) {
            // Update was triggered by a synchronous refresh call; update baseline without echoing back.
            lastNotifiedFingerprint = fp
            lastNotifyMs = now
        } else if (fp != lastNotifiedFingerprint && now - lastNotifyMs >= NOTIFY_DEBOUNCE_MS) {
            lastNotifiedFingerprint = fp
            lastNotifyMs = now
            ioExecutor.execute { notifyBridgeNow() }
        }
    }

    private fun <T> runOnMainSync(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val result = AtomicReference<T>()
        val error = AtomicReference<Throwable>()
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                result.set(block())
            } catch (t: Throwable) {
                error.set(t)
            } finally {
                latch.countDown()
            }
        }
        latch.await(5, TimeUnit.SECONDS)
        error.get()?.let { throw it }
        return result.get()
    }

    private inner class CapturingAppWidgetHostView(context: Context) : AppWidgetHostView(context) {
        override fun updateAppWidget(remoteViews: RemoteViews?) {
            super.updateAppWidget(remoteViews)
            if (remoteViews == null) return
            // Post to let RemoteViews finish binding drawables/text
            mainHandler.post { handleViewUpdated(this) }
        }
    }

    companion object {
        private const val TAG = "NinebotWidgetHost"
        private const val HOST_ID = 0x4E425243 // "NBRC"
        const val NINEBOT_PACKAGE = "cn.ninebot.ninebot"
        const val BRIDGE_PACKAGE = "dev.finall.rearcardbridge"
        private const val ACTION_NINEBOT_CLICK_REFRESH = "cn.ninebot.appwidget.action.CLICK_REFRESH"
        private const val NOTIFY_DEBOUNCE_MS = 30_000L
    }
}
