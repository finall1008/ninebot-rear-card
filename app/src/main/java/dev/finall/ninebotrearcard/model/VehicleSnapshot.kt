package dev.finall.ninebotrearcard.model

import org.json.JSONArray
import org.json.JSONObject

data class WidgetNode(
    val idName: String?,
    val className: String,
    val text: String?,
    val contentDescription: String?,
    val progress: Int? = null,
    val max: Int? = null,
    val clickable: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val hasBitmap: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("idName", idName ?: JSONObject.NULL)
        put("className", className)
        put("text", text ?: JSONObject.NULL)
        put("contentDescription", contentDescription ?: JSONObject.NULL)
        if (progress != null) put("progress", progress)
        if (max != null) put("max", max)
        put("clickable", clickable)
        put("width", width)
        put("height", height)
        put("hasBitmap", hasBitmap)
    }

    companion object {
        fun fromJson(obj: JSONObject): WidgetNode = WidgetNode(
            idName = obj.optString("idName").takeIf { it.isNotEmpty() && !obj.isNull("idName") },
            className = obj.optString("className", ""),
            text = obj.optString("text").takeIf { it.isNotEmpty() && !obj.isNull("text") },
            contentDescription = obj.optString("contentDescription")
                .takeIf { it.isNotEmpty() && !obj.isNull("contentDescription") },
            progress = if (obj.has("progress") && !obj.isNull("progress")) obj.optInt("progress") else null,
            max = if (obj.has("max") && !obj.isNull("max")) obj.optInt("max") else null,
            clickable = obj.optBoolean("clickable", false),
            width = obj.optInt("width", 0),
            height = obj.optInt("height", 0),
            hasBitmap = obj.optBoolean("hasBitmap", false),
        )
    }
}

data class VehicleSnapshot(
    val schemaVersion: Int = SCHEMA_VERSION,
    val providerId: String = PROVIDER_ID,
    val bound: Boolean = false,
    val widgetComponent: String? = null,
    val vehicleName: String? = null,
    val batteryPercent: Int? = null,
    val mileageText: String? = null,
    val mileageKm: Double? = null,
    val isCharging: Boolean = false,
    val isOffline: Boolean = false,
    val lockState: String? = null,
    val locationText: String? = null,
    val statusText: String? = null,
    val widgetTimeText: String? = null,
    val vehicleImageDataUrl: String? = null,
    val capturedAtMs: Long = 0L,
    val refreshTriggered: Boolean = false,
    val rawTexts: List<String> = emptyList(),
    val debugNodes: List<WidgetNode> = emptyList(),
) {
    fun hasCoreTelemetry(): Boolean =
        batteryPercent != null || mileageKm != null || !mileageText.isNullOrBlank() || !vehicleName.isNullOrBlank()

    fun fingerprint(): String = listOf(
        bound,
        widgetComponent,
        vehicleName,
        batteryPercent,
        mileageText,
        mileageKm,
        isCharging,
        isOffline,
        lockState,
        locationText,
        statusText,
        widgetTimeText,
        vehicleImageDataUrl?.length ?: 0,
    ).joinToString("|")

    fun toJson(includeDebug: Boolean = false): JSONObject = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("providerId", providerId)
        put("bound", bound)
        put("widgetComponent", widgetComponent ?: JSONObject.NULL)
        put("vehicleName", vehicleName ?: JSONObject.NULL)
        put("batteryPercent", batteryPercent ?: JSONObject.NULL)
        put("mileageText", mileageText ?: JSONObject.NULL)
        put("mileageKm", mileageKm ?: JSONObject.NULL)
        put("isCharging", isCharging)
        put("isOffline", isOffline)
        put("lockState", lockState ?: JSONObject.NULL)
        put("locationText", locationText ?: JSONObject.NULL)
        put("statusText", statusText ?: JSONObject.NULL)
        put("widgetTimeText", widgetTimeText ?: JSONObject.NULL)
        put("vehicleImageDataUrl", vehicleImageDataUrl ?: JSONObject.NULL)
        put("capturedAtMs", capturedAtMs)
        put("refreshTriggered", refreshTriggered)
        put("rawTexts", JSONArray(rawTexts))
        if (includeDebug) {
            put("debugNodes", JSONArray().apply { debugNodes.forEach { put(it.toJson()) } })
        }
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val PROVIDER_ID = "ninebot_widget"
        const val PROVIDER_AUTHORITY = "dev.finall.ninebotrearcard.provider"

        fun unbound(capturedAtMs: Long = System.currentTimeMillis()): VehicleSnapshot = VehicleSnapshot(
            bound = false,
            statusText = "尚未绑定九号小组件",
            capturedAtMs = capturedAtMs,
        )

        fun fromJson(raw: String): VehicleSnapshot {
            val obj = JSONObject(raw)
            val rawTexts = mutableListOf<String>()
            obj.optJSONArray("rawTexts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i)
                    if (item.isNotEmpty()) rawTexts.add(item)
                }
            }
            val nodes = mutableListOf<WidgetNode>()
            obj.optJSONArray("debugNodes")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { nodes.add(WidgetNode.fromJson(it)) }
                }
            }
            return VehicleSnapshot(
                schemaVersion = obj.optInt("schemaVersion", SCHEMA_VERSION),
                providerId = obj.optString("providerId", PROVIDER_ID),
                bound = obj.optBoolean("bound", false),
                widgetComponent = obj.optNullableString("widgetComponent"),
                vehicleName = obj.optNullableString("vehicleName"),
                batteryPercent = if (obj.has("batteryPercent") && !obj.isNull("batteryPercent")) {
                    obj.optInt("batteryPercent")
                } else null,
                mileageText = obj.optNullableString("mileageText"),
                mileageKm = if (obj.has("mileageKm") && !obj.isNull("mileageKm")) {
                    obj.optDouble("mileageKm")
                } else null,
                isCharging = obj.optBoolean("isCharging", false),
                isOffline = obj.optBoolean("isOffline", false),
                lockState = obj.optNullableString("lockState"),
                locationText = obj.optNullableString("locationText"),
                statusText = obj.optNullableString("statusText"),
                widgetTimeText = obj.optNullableString("widgetTimeText"),
                vehicleImageDataUrl = obj.optNullableString("vehicleImageDataUrl"),
                capturedAtMs = obj.optLong("capturedAtMs", 0L),
                refreshTriggered = obj.optBoolean("refreshTriggered", false),
                rawTexts = rawTexts,
                debugNodes = nodes,
            )
        }

        private fun JSONObject.optNullableString(key: String): String? {
            if (!has(key) || isNull(key)) return null
            return optString(key).takeIf { it.isNotEmpty() }
        }
    }
}
