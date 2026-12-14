package dev.finall.ninebotrearcard.widget

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import dev.finall.ninebotrearcard.model.VehicleSnapshot
import dev.finall.ninebotrearcard.model.WidgetNode
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object NinebotWidgetParser {

    private val PERCENT_REGEX = Regex("""(\d{1,3})\s*%""")
    private val PURE_INT_REGEX = Regex("""^\d{1,3}$""")
    private val MILEAGE_WITH_UNIT_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(km|公里|mi|英里)""", RegexOption.IGNORE_CASE)
    private val PURE_DECIMAL_REGEX = Regex("""^\d+(?:\.\d+)?$""")
    private val UNIT_ONLY_REGEX = Regex("""^(km|公里|mi|英里|%|剩余续航|预估续航|精准续航|续航)$""", RegexOption.IGNORE_CASE)
    private val TIME_TEXT_REGEX = Regex("""(\d{1,2}:\d{2}|刚刚|\d+\s*分钟前|\d+\s*小时前|更新于|已更新)""")

    private val ACTION_LABELS = setOf(
        "刷新", "点击刷新", "寻车", "响铃", "锁车", "解锁", "开锁", "关锁",
        "开座桶", "座桶", "坐桶", "已锁车", "已解锁", "已设防", "已撤防",
        "充电中", "已充满", "离线", "未连接", "未绑定", "请登录", "点击登录",
        "电量", "剩余电量", "剩余续航", "预估续航", "精准续航", "续航",
    )

    data class ExtractionResult(
        val snapshot: VehicleSnapshot,
        val refreshButtonView: View?,
    )

    fun extractFromView(
        root: View,
        ninebotResources: Resources?,
        widgetComponent: String?,
        capturedAtMs: Long = System.currentTimeMillis(),
    ): ExtractionResult {
        val nodes = mutableListOf<WidgetNode>()
        val imageCandidates = mutableListOf<ImageCandidate>()
        var refreshCandidate: RefreshCandidate? = null

        val rootW = root.width.takeIf { it > 0 } ?: root.measuredWidth
        val rootH = root.height.takeIf { it > 0 } ?: root.measuredHeight

        fun resolveIdName(id: Int): String? {
            if (id == View.NO_ID || id == 0) return null
            return runCatching { ninebotResources?.getResourceEntryName(id) }.getOrNull()
                ?: runCatching { root.resources.getResourceEntryName(id) }.getOrNull()
        }

        fun walk(view: View, depth: Int) {
            if (view.visibility != View.VISIBLE) return

            val idName = resolveIdName(view.id)
            val text = (view as? TextView)?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val desc = view.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val progressBar = view as? ProgressBar
            val imageView = view as? ImageView
            val drawable = imageView?.drawable
            val bitmap = (drawable as? BitmapDrawable)?.bitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }

            val vw = view.width.takeIf { it > 0 } ?: view.measuredWidth
            val vh = view.height.takeIf { it > 0 } ?: view.measuredHeight

            val node = WidgetNode(
                idName = idName,
                className = view.javaClass.simpleName,
                text = text,
                contentDescription = desc,
                progress = progressBar?.progress,
                max = progressBar?.max,
                clickable = view.isClickable,
                width = vw,
                height = vh,
                hasBitmap = bitmap != null,
            )
            nodes.add(node)

            if (bitmap != null) {
                val score = scoreVehicleBitmap(idName, bitmap.width, bitmap.height, vw, vh, rootW, rootH)
                if (score > 0) {
                    imageCandidates.add(ImageCandidate(bitmap, score))
                }
            }

            if (depth > 0 && (view.isClickable || view.hasOnClickListeners())) {
                val rScore = scoreRefreshButton(idName, text, desc, vw, vh)
                if (rScore > (refreshCandidate?.score ?: 0)) {
                    refreshCandidate = RefreshCandidate(view, rScore)
                }
            }

            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    walk(view.getChildAt(i), depth + 1)
                }
            }
        }

        walk(root, 0)

        val bestImage = imageCandidates.maxByOrNull { it.score }?.bitmap
        val imageDataUrl = bestImage?.let { encodeVehicleBitmapToDataUrl(it) }
        val snapshot = parseNodes(
            nodes = nodes,
            widgetComponent = widgetComponent,
            capturedAtMs = capturedAtMs,
            vehicleImageDataUrl = imageDataUrl,
        )
        return ExtractionResult(snapshot = snapshot, refreshButtonView = refreshCandidate?.view)
    }

    /**
     * Pure-Kotlin parser from collected visible widget nodes to structured [VehicleSnapshot].
     */
    fun parseNodes(
        nodes: List<WidgetNode>,
        widgetComponent: String?,
        capturedAtMs: Long = System.currentTimeMillis(),
        vehicleImageDataUrl: String? = null,
    ): VehicleSnapshot {
        val rawTexts = nodes.mapNotNull { it.text?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        val combinedMeta = nodes.flatMap { n ->
            listOfNotNull(n.text, n.contentDescription, n.idName)
        }

        // 1. Battery percent
        val batteryPercent = parseBatteryPercent(nodes)

        // 2. Mileage (supports combined "29.8km" or split number + unit TextViews)
        val (mileageKm, mileageText) = parseMileage(nodes)

        // 3. Charging state
        val isCharging = nodes.any { node ->
            val t = "${node.text.orEmpty()} ${node.contentDescription.orEmpty()}".lowercase()
            val id = node.idName.orEmpty().lowercase()
            t.contains("充电") || t.contains("charging") ||
                id.contains("charging") || id.contains("charge_progress") || id.contains("battery_charging")
        }

        // 4. Offline / unbound / login required state
        val offlineReason = nodes.firstNotNullOfOrNull { node ->
            val t = node.text?.trim().orEmpty()
            val id = node.idName.orEmpty().lowercase()
            when {
                t.contains("请登录") || t.contains("未登录") -> "九号出行未登录"
                t.contains("未绑定") || t.contains("添加车辆") || t.contains("暂无车辆") -> "九号出行未绑定车辆"
                t.contains("离线") || t.contains("offline", ignoreCase = true) || id.contains("offline") -> "车辆离线"
                t.contains("未插电") || t.contains("电池未安装") || id.contains("unplugged") -> "电池未安装"
                else -> null
            }
        }
        val isOffline = offlineReason != null

        // 5. Lock state & location text (Ninebot MiddleDeviceAppWidget puts address in tvLockState when available)
        val lockState = parseLockState(combinedMeta)
        val locationText = parseLocationText(nodes, lockState)

        // 6. Widget update time text
        val widgetTimeText = rawTexts.firstOrNull { TIME_TEXT_REGEX.containsMatchIn(it) }

        // 7. Vehicle name
        val vehicleName = parseVehicleName(nodes, batteryPercent, mileageKm, mileageText, widgetTimeText, locationText)

        // 8. Summary status text
        val statusText = when {
            offlineReason != null -> offlineReason
            isCharging -> "充电中"
            lockState == "locked" -> "已锁车"
            lockState == "unlocked" -> "已解锁"
            batteryPercent != null -> "已连接云端"
            rawTexts.isEmpty() -> "等待九号小组件更新"
            else -> null
        }

        return VehicleSnapshot(
            bound = true,
            widgetComponent = widgetComponent,
            vehicleName = vehicleName,
            batteryPercent = batteryPercent,
            mileageText = mileageText,
            mileageKm = mileageKm,
            isCharging = isCharging,
            isOffline = isOffline,
            lockState = lockState,
            locationText = locationText,
            statusText = statusText,
            widgetTimeText = widgetTimeText,
            vehicleImageDataUrl = vehicleImageDataUrl,
            capturedAtMs = capturedAtMs,
            rawTexts = rawTexts,
            debugNodes = nodes,
        )
    }

    private fun parseBatteryPercent(nodes: List<WidgetNode>): Int? {
        // Priority 1: TextView with explicit "%"
        for (node in nodes) {
            val text = node.text ?: continue
            val m = PERCENT_REGEX.find(text) ?: continue
            val value = m.groupValues[1].toIntOrNull()
            if (value != null && value in 0..100) return value
        }

        // Priority 2: TextView whose id hints battery/energy/percent and holds 0..100
        for (node in nodes) {
            val id = node.idName.orEmpty().lowercase()
            val text = node.text?.trim() ?: continue
            if ((id.contains("battery") || id.contains("energy") || id.contains("power") || id.contains("percent")) &&
                !id.contains("mileage") && PURE_INT_REGEX.matches(text)
            ) {
                val value = text.toIntOrNull()
                if (value != null && value in 0..100) return value
            }
        }

        // Priority 3: ProgressBar with id hint or standard 0..100 range
        val progressBars = nodes.filter { it.progress != null && (it.max ?: 0) > 0 }
        val preferredBar = progressBars.firstOrNull {
            val id = it.idName.orEmpty().lowercase()
            id.contains("battery") || id.contains("energy") || id.contains("power")
        } ?: progressBars.firstOrNull { it.max == 100 }
        if (preferredBar != null) {
            val maxVal = preferredBar.max ?: 100
            val p = preferredBar.progress ?: return null
            val pct = ((p.toDouble() / maxVal.toDouble()) * 100.0).roundToInt()
            if (pct in 0..100) return pct
        }

        return null
    }

    private fun parseMileage(nodes: List<WidgetNode>): Pair<Double?, String?> {
        // Priority 1: Single TextView containing number + km/公里/mi
        for (node in nodes) {
            val text = node.text ?: continue
            val m = MILEAGE_WITH_UNIT_REGEX.find(text) ?: continue
            val num = m.groupValues[1].toDoubleOrNull() ?: continue
            val unit = normalizeUnit(m.groupValues[2])
            return num to "${formatNumber(num)} $unit"
        }

        // Priority 2: Explicit mileage id (e.g. tvMileageCharging / tvRemainMileage)
        for (i in nodes.indices) {
            val node = nodes[i]
            val id = node.idName.orEmpty().lowercase()
            val text = node.text?.trim() ?: continue
            if ((id.contains("mileage") || id.contains("range")) &&
                !id.contains("uni") && !id.contains("title") && PURE_DECIMAL_REGEX.matches(text)
            ) {
                val num = text.toDoubleOrNull() ?: continue
                val nextUnit = (i + 1 until minOf(nodes.size, i + 3))
                    .mapNotNull { nodes[it].text?.trim() }
                    .firstOrNull { it.equals("km", true) || it == "公里" || it.equals("mi", true) || it == "英里" }
                val unit = normalizeUnit(nextUnit ?: "km")
                return num to "${formatNumber(num)} $unit"
            }
        }

        // Priority 3: Split number TextView immediately followed by unit TextView (excluding battery percent nodes)
        for (i in nodes.indices) {
            val node = nodes[i]
            val text = node.text?.trim() ?: continue
            val id = node.idName.orEmpty().lowercase()
            if (!PURE_DECIMAL_REGEX.matches(text)) continue
            if (id.contains("battery") || id.contains("energy") || id.contains("percent")) continue

            val nextText = nodes.getOrNull(i + 1)?.text?.trim()
            if (nextText == "%") continue

            val num = text.toDoubleOrNull() ?: continue
            val unitText = nextText?.takeIf {
                it.equals("km", true) || it == "公里" || it.equals("mi", true) || it == "英里"
            }
            if (unitText != null) {
                val unit = normalizeUnit(unitText)
                return num to "${formatNumber(num)} $unit"
            }
        }

        return null to null
    }

    private fun parseLocationText(nodes: List<WidgetNode>, lockState: String?): String? {
        for (node in nodes) {
            val id = node.idName.orEmpty().lowercase()
            val text = node.text?.trim() ?: continue
            if (id.contains("address") || id.contains("location") || id == "tvlockstate") {
                if (text !in ACTION_LABELS && !TIME_TEXT_REGEX.containsMatchIn(text) && lockState == null) {
                    return text
                }
            }
        }
        return null
    }

    private fun parseLockState(metaList: List<String>): String? {
        for (raw in metaList) {
            val s = raw.lowercase()
            if (s.contains("已锁") || s.contains("已上锁") || s.contains("已设防")) return "locked"
            if (s.contains("已解锁") || s.contains("未锁") || s.contains("已开锁") || s.contains("已撤防")) return "unlocked"
        }
        return null
    }

    private fun parseVehicleName(
        nodes: List<WidgetNode>,
        batteryPercent: Int?,
        mileageKm: Double?,
        mileageText: String?,
        widgetTimeText: String?,
        locationText: String?,
    ): String? {
        // Priority 1: TextView whose id explicitly indicates name/title/device
        for (node in nodes) {
            val id = node.idName.orEmpty().lowercase()
            val text = node.text?.trim() ?: continue
            if ((id.contains("name") || id.contains("title") || id.contains("vehicle") || id.contains("device")) &&
                !id.contains("mileage") && !id.contains("battery") && !id.contains("time") &&
                isPlausibleVehicleName(text, batteryPercent, mileageKm, mileageText, widgetTimeText, locationText)
            ) {
                return text
            }
        }

        // Priority 2: First text node that is not telemetry, unit, action button, or timestamp
        for (node in nodes) {
            val text = node.text?.trim() ?: continue
            if (isPlausibleVehicleName(text, batteryPercent, mileageKm, mileageText, widgetTimeText, locationText)) {
                return text
            }
        }
        return null
    }

    private fun isPlausibleVehicleName(
        text: String,
        batteryPercent: Int?,
        mileageKm: Double?,
        mileageText: String?,
        widgetTimeText: String?,
        locationText: String?,
    ): Boolean {
        if (text.length !in 1..24) return false
        if (text in ACTION_LABELS) return false
        if (locationText != null && text == locationText) return false
        if (UNIT_ONLY_REGEX.matches(text)) return false
        if (PERCENT_REGEX.containsMatchIn(text)) return false
        if (MILEAGE_WITH_UNIT_REGEX.containsMatchIn(text)) return false
        if (PURE_DECIMAL_REGEX.matches(text)) return false
        if (widgetTimeText != null && text == widgetTimeText) return false
        if (TIME_TEXT_REGEX.containsMatchIn(text)) return false
        if (mileageText != null && text.equals(mileageText, ignoreCase = true)) return false
        if (batteryPercent != null && text == batteryPercent.toString()) return false
        if (mileageKm != null && text == formatNumber(mileageKm)) return false
        if (text.contains("离线") || text.contains("充电") || text.contains("登录") || text.contains("未绑定")) return false
        return true
    }

    private fun normalizeUnit(unit: String): String = when (unit.lowercase()) {
        "公里", "km" -> "km"
        "英里", "mi" -> "mi"
        else -> unit
    }

    private fun formatNumber(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else String.format("%.1f", value)

    private fun scoreVehicleBitmap(
        idName: String?,
        bmpW: Int,
        bmpH: Int,
        viewW: Int,
        viewH: Int,
        rootW: Int,
        rootH: Int,
    ): Int {
        if (bmpW < 48 || bmpH < 48) return 0
        // Ignore full-bleed background images
        val id = idName.orEmpty().lowercase()
        if (id.contains("bg") || id.contains("background") || id.contains("refresh") || id.contains("lock") || id.contains("bell") || id.contains("seat")) {
            return 0
        }
        if (rootW > 0 && rootH > 0 && viewW >= (rootW * 0.92).toInt() && viewH >= (rootH * 0.92).toInt()) {
            return 0
        }
        var score = minOf(bmpW * bmpH, 500_000) / 1000
        if (id.contains("car") || id.contains("vehicle") || id.contains("device") || id.contains("bike") || id.contains("motor") || id.contains("img")) {
            score += 500
        }
        return score
    }

    private fun scoreRefreshButton(
        idName: String?,
        text: String?,
        desc: String?,
        viewW: Int,
        viewH: Int,
    ): Int {
        val id = idName.orEmpty().lowercase()
        val combined = "${text.orEmpty()} ${desc.orEmpty()}".lowercase()
        if (id.contains("lock") || id.contains("bell") || id.contains("seat") || id.contains("root") || id.contains("container")) {
            return 0
        }
        if (id.contains("refresh") || combined.contains("刷新") || combined.contains("refresh")) {
            return 100
        }
        if (id.contains("sync") || id.contains("update")) {
            return 70
        }
        // Small clickable icon without text can be a fallback only if no explicit refresh found
        if (text == null && viewW in 24..140 && viewH in 24..140) {
            return 10
        }
        return 0
    }

    internal fun encodeVehicleBitmapToDataUrl(bitmap: Bitmap): String? = runCatching {
        val maxSide = 260
        val scale = minOf(1.0f, maxSide.toFloat() / max(bitmap.width, bitmap.height).toFloat())
        val targetW = max(1, (bitmap.width * scale).roundToInt())
        val targetH = max(1, (bitmap.height * scale).roundToInt())
        val scaled = if (scale < 1.0f) {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else {
            bitmap
        }
        try {
            val pngOut = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
            val pngBytes = pngOut.toByteArray()
            if (pngBytes.size <= 110_000) {
                "data:image/png;base64," + Base64.encodeToString(pngBytes, Base64.NO_WRAP)
            } else {
                val webpOut = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, webpOut)
                "data:image/webp;base64," + Base64.encodeToString(webpOut.toByteArray(), Base64.NO_WRAP)
            }
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }.getOrNull()

    fun drawableToBitmap(drawable: Drawable): Bitmap? {
        if (drawable is BitmapDrawable && drawable.bitmap != null) return drawable.bitmap
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: return null
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        return bmp
    }

    private data class ImageCandidate(val bitmap: Bitmap, val score: Int)
    private data class RefreshCandidate(val view: View, val score: Int)
}
