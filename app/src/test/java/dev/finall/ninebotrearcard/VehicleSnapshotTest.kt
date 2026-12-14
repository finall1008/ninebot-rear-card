package dev.finall.ninebotrearcard

import dev.finall.ninebotrearcard.model.VehicleSnapshot
import dev.finall.ninebotrearcard.model.WidgetNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleSnapshotTest {

    @Test
    fun roundTripsJsonWithAndWithoutDebugNodes() {
        val original = VehicleSnapshot(
            bound = true,
            widgetComponent = "cn.ninebot.ninebot/.MiddleDeviceAppWidget",
            vehicleName = "牛马车",
            batteryPercent = 55,
            mileageText = "29.8 km",
            mileageKm = 29.8,
            isCharging = true,
            isOffline = false,
            lockState = "locked",
            statusText = "充电中",
            widgetTimeText = "10:48",
            vehicleImageDataUrl = "data:image/png;base64,AAAA",
            capturedAtMs = 1797216510103L,
            rawTexts = listOf("牛马车", "55%", "29.8km"),
            debugNodes = listOf(
                WidgetNode(idName = "tv_battery", className = "TextView", text = "55%", contentDescription = null)
            ),
        )

        val compact = VehicleSnapshot.fromJson(original.toJson(includeDebug = false).toString())
        assertEquals("牛马车", compact.vehicleName)
        assertEquals(55, compact.batteryPercent)
        assertEquals(29.8, compact.mileageKm!!, 0.001)
        assertTrue(compact.isCharging)
        assertFalse(compact.isOffline)
        assertEquals("locked", compact.lockState)
        assertTrue(compact.debugNodes.isEmpty())

        val full = VehicleSnapshot.fromJson(original.toJson(includeDebug = true).toString())
        assertEquals(1, full.debugNodes.size)
        assertEquals("tv_battery", full.debugNodes.first().idName)
    }
}
