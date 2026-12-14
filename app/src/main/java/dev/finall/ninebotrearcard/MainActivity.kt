package dev.finall.ninebotrearcard

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.finall.ninebotrearcard.model.VehicleSnapshot
import dev.finall.ninebotrearcard.widget.NinebotProviderOption
import dev.finall.ninebotrearcard.widget.NinebotWidgetHostManager
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {

    private lateinit var widgetManager: NinebotWidgetHostManager
    private var pendingWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingProvider: ComponentName? = null
    private val statusNotice = mutableStateOf<String?>(null)

    private val bindWidgetLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val widgetId = pendingWidgetId
        val provider = pendingProvider
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        pendingProvider = null

        if (result.resultCode == Activity.RESULT_OK &&
            widgetId != AppWidgetManager.INVALID_APPWIDGET_ID &&
            provider != null
        ) {
            widgetManager.completeBind(widgetId, provider)
            statusNotice.value = "已绑定九号小组件，正在等待首次数据推送…"
        } else {
            widgetManager.deleteAllocatedWidgetId(widgetId)
            statusNotice.value = "已取消绑定小组件。"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetManager = NinebotCardApp.from(this).widgetManager
        widgetManager.ensureListening()

        setContent {
            val theme = remember { ThemeController() }
            val snapshot by widgetManager.snapshotFlow.collectAsState()
            val notice by statusNotice
            val providers = remember(snapshot.bound) { widgetManager.listNinebotProviders() }
            val scope = rememberCoroutineScope()

            MiuixTheme(controller = theme) {
                MainScreen(
                    snapshot = snapshot,
                    notice = notice,
                    ninebotInstalled = widgetManager.isNinebotInstalled(),
                    bridgeInstalled = widgetManager.isBridgeInstalled(),
                    providers = providers,
                    hostViewProvider = { widgetManager.getCurrentHostView() },
                    onBindProvider = { option -> startBindFlow(option) },
                    onUnbind = {
                        widgetManager.unbind()
                        statusNotice.value = "已解除小组件绑定。"
                    },
                    onRefresh = {
                        scope.launch {
                            statusNotice.value = "正在触发九号小组件刷新…"
                            withContext(Dispatchers.IO) {
                                widgetManager.triggerRefreshAndWait(5000L)
                            }
                            statusNotice.value = "已触发刷新。"
                        }
                    },
                    onNotifyBridge = {
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                widgetManager.notifyBridgeNow()
                            }
                            statusNotice.value = if (res.accepted) {
                                "已通知背屏卡片桥拉取最新快照（ACCEPTED）。"
                            } else {
                                "推送背屏桥失败（${res.detail}）。"
                            }
                        }
                    },
                )
            }
        }
    }

    private fun startBindFlow(option: NinebotProviderOption) {
        val widgetId = widgetManager.allocateWidgetId()
        val provider = option.info.provider
        if (widgetManager.tryBindSilently(widgetId, provider)) {
            widgetManager.completeBind(widgetId, provider)
            statusNotice.value = "已直接绑定 ${option.shortName}。"
        } else {
            pendingWidgetId = widgetId
            pendingProvider = provider
            bindWidgetLauncher.launch(widgetManager.createBindIntent(widgetId, provider))
        }
    }
}

@Composable
private fun MainScreen(
    snapshot: VehicleSnapshot,
    notice: String?,
    ninebotInstalled: Boolean,
    bridgeInstalled: Boolean,
    providers: List<NinebotProviderOption>,
    hostViewProvider: () -> ViewGroup?,
    onBindProvider: (NinebotProviderOption) -> Unit,
    onUnbind: () -> Unit,
    onRefresh: () -> Unit,
    onNotifyBridge: () -> Unit,
) {
    var showDebug by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = "九号背屏桥") },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "连接状态（免 Root）",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "九号出行：${if (ninebotInstalled) "已安装" else "未安装"}  ·  背屏卡片桥：${if (bridgeInstalled) "已安装" else "未安装"}",
                            fontSize = 13.sp,
                        )
                        Text(
                            text = if (snapshot.bound) {
                                "已托管小组件：${snapshot.widgetComponent?.substringAfterLast('.') ?: "未知"}"
                            } else {
                                "尚未绑定九号桌面小组件，请在下方选择一个小组件完成系统授权。"
                            },
                            fontSize = 13.sp,
                        )
                        if (!notice.isNullOrBlank()) {
                            Text(
                                text = notice,
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            if (snapshot.bound) {
                item {
                    ParsedVehicleCard(
                        snapshot = snapshot,
                        onRefresh = onRefresh,
                        onNotifyBridge = onNotifyBridge,
                        onUnbind = onUnbind,
                    )
                }

                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "托管的九号原生小组件",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            AndroidView(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp),
                                factory = { ctx ->
                                    FrameLayout(ctx).apply {
                                        attachHostView(this, hostViewProvider())
                                    }
                                },
                                update = { container ->
                                    attachHostView(container, hostViewProvider())
                                },
                                onRelease = { container ->
                                    container.removeAllViews()
                                },
                            )
                        }
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (snapshot.bound) "切换九号小组件" else "第一步：绑定九号小组件",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (providers.isEmpty()) {
                            Text(
                                text = "未发现九号出行提供的小组件，请确认已安装九号出行并允许系统读取应用列表。",
                                fontSize = 13.sp,
                            )
                        } else {
                            providers.forEach { option ->
                                TextButton(
                                    text = option.label,
                                    onClick = { onBindProvider(option) },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = if (option.shortName == "MiddleDeviceAppWidget") {
                                        ButtonDefaults.textButtonColorsPrimary()
                                    } else {
                                        ButtonDefaults.textButtonColors()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            text = if (showDebug) "收起 View 树诊断（${snapshot.debugNodes.size} 节点）" else "展开 View 树诊断（${snapshot.debugNodes.size} 节点）",
                            onClick = { showDebug = !showDebug },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (showDebug) {
                            Text(
                                text = "提取文本：${snapshot.rawTexts.joinToString(" | ").ifEmpty { "无" }}",
                                fontSize = 12.sp,
                            )
                            snapshot.debugNodes.forEachIndexed { idx, node ->
                                val parts = buildList {
                                    add("#$idx ${node.className}")
                                    if (!node.idName.isNullOrBlank()) add("id=${node.idName}")
                                    if (!node.text.isNullOrBlank()) add("text=\"${node.text}\"")
                                    if (!node.contentDescription.isNullOrBlank()) add("desc=\"${node.contentDescription}\"")
                                    if (node.progress != null) add("progress=${node.progress}/${node.max}")
                                    if (node.hasBitmap) add("bitmap(${node.width}x${node.height})")
                                    if (node.clickable) add("clickable")
                                }
                                Text(text = parts.joinToString(" "), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParsedVehicleCard(
    snapshot: VehicleSnapshot,
    onRefresh: () -> Unit,
    onNotifyBridge: () -> Unit,
    onUnbind: () -> Unit,
) {
    val previewBitmap = remember(snapshot.vehicleImageDataUrl) {
        val dataUrl = snapshot.vehicleImageDataUrl ?: return@remember null
        val comma = dataUrl.indexOf(',')
        if (comma < 0) return@remember null
        runCatching {
            val bytes = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = snapshot.vehicleName ?: "九号车辆",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = buildString {
                            append("电量：")
                            append(snapshot.batteryPercent?.let { "$it%" } ?: "--")
                            append("   续航：")
                            append(snapshot.mileageText ?: "--")
                        },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    val badges = buildList {
                        if (snapshot.isCharging) add("充电中")
                        if (snapshot.lockState == "locked") add("已锁车")
                        if (snapshot.lockState == "unlocked") add("已解锁")
                        if (snapshot.isOffline) add("离线")
                        if (!snapshot.statusText.isNullOrBlank() && isEmpty()) add(snapshot.statusText)
                    }
                    Text(
                        text = "状态：${badges.joinToString(" · ").ifEmpty { "等待同步" }}",
                        fontSize = 13.sp,
                    )
                    if (!snapshot.locationText.isNullOrBlank()) {
                        Text(
                            text = "位置：${snapshot.locationText}",
                            fontSize = 12.sp,
                        )
                    }
                    val timeLabel = if (snapshot.capturedAtMs > 0L) {
                        DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(snapshot.capturedAtMs))
                    } else {
                        "尚未捕获"
                    }
                    Text(
                        text = "捕获时间：$timeLabel" +
                            (snapshot.widgetTimeText?.let { "（小组件：$it）" } ?: ""),
                        fontSize = 12.sp,
                    )
                }
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap,
                        contentDescription = "车辆图片",
                        modifier = Modifier.size(96.dp),
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    text = "立即刷新",
                    onClick = onRefresh,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
                TextButton(
                    text = "推送背屏桥",
                    onClick = onNotifyBridge,
                    modifier = Modifier.weight(1f),
                )
            }
            TextButton(
                text = "解除绑定",
                onClick = onUnbind,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun attachHostView(container: FrameLayout, hostView: ViewGroup?) {
    if (hostView == null) return
    if (hostView.parent === container) return
    (hostView.parent as? ViewGroup)?.removeView(hostView)
    container.removeAllViews()
    container.addView(
        hostView,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
}
