package dev.finall.ninebotrearcard

import dev.finall.ninebotrearcard.model.WidgetNode
import dev.finall.ninebotrearcard.widget.NinebotWidgetParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NinebotWidgetParserTest {

    @Test
    fun parsesTypicalMiddleWidgetWithCombinedUnits() {
        val nodes = listOf(
            WidgetNode(idName = "tv_device_name", className = "TextView", text = "牛马车", contentDescription = null),
            WidgetNode(idName = "tv_battery", className = "TextView", text = "55%", contentDescription = null),
            WidgetNode(idName = "pb_battery", className = "ProgressBar", text = null, contentDescription = null, progress = 55, max = 100),
            WidgetNode(idName = "tv_mileage", className = "TextView", text = "29.8km", contentDescription = null),
            WidgetNode(idName = "iv_charging", className = "ImageView", text = null, contentDescription = "充电中"),
            WidgetNode(idName = "tv_lock", className = "TextView", text = "已锁车", contentDescription = null),
            WidgetNode(idName = "tv_time", className = "TextView", text = "10:48", contentDescription = null),
        )

        val snap = NinebotWidgetParser.parseNodes(
            nodes = nodes,
            widgetComponent = "cn.ninebot.ninebot/cn.ninebot.device.appWidget.widget.MiddleDeviceAppWidget",
            capturedAtMs = 1797216510103L,
        )

        assertTrue(snap.bound)
        assertEquals("牛马车", snap.vehicleName)
        assertEquals(55, snap.batteryPercent)
        assertEquals(29.8, snap.mileageKm!!, 0.001)
        assertEquals("29.8 km", snap.mileageText)
        assertTrue(snap.isCharging)
        assertFalse(snap.isOffline)
        assertEquals("locked", snap.lockState)
        assertEquals("10:48", snap.widgetTimeText)
        assertEquals("充电中", snap.statusText)
    }

    @Test
    fun parsesSplitMileageAndProgressBarBatteryWithoutIds() {
        val nodes = listOf(
            WidgetNode(idName = null, className = "TextView", text = "九号电自Fz1 60", contentDescription = null),
            WidgetNode(idName = null, className = "ProgressBar", text = null, contentDescription = null, progress = 82, max = 100),
            WidgetNode(idName = null, className = "TextView", text = "42.5", contentDescription = null),
            WidgetNode(idName = null, className = "TextView", text = "公里", contentDescription = null),
            WidgetNode(idName = null, className = "TextView", text = "已解锁", contentDescription = null),
        )

        val snap = NinebotWidgetParser.parseNodes(
            nodes = nodes,
            widgetComponent = "cn.ninebot.ninebot/cn.ninebot.device.appWidget.widget.MiniDeviceAppWidget",
            capturedAtMs = 1000L,
        )

        assertEquals("九号电自Fz1 60", snap.vehicleName)
        assertEquals(82, snap.batteryPercent)
        assertEquals(42.5, snap.mileageKm!!, 0.001)
        assertEquals("42.5 km", snap.mileageText)
        assertFalse(snap.isCharging)
        assertEquals("unlocked", snap.lockState)
    }

    @Test
    fun detectsOfflineAndUnloggedInStates() {
        val offlineNodes = listOf(
            WidgetNode(idName = "tv_name", className = "TextView", text = "牛马车", contentDescription = null),
            WidgetNode(idName = "widget_battery_offline", className = "ImageView", text = null, contentDescription = null),
            WidgetNode(idName = "tv_status", className = "TextView", text = "车辆离线", contentDescription = null),
        )

        val offlineSnap = NinebotWidgetParser.parseNodes(offlineNodes, "cmp", 2000L)
        assertTrue(offlineSnap.isOffline)
        assertEquals("车辆离线", offlineSnap.statusText)
        assertNull(offlineSnap.batteryPercent)
        assertEquals("牛马车", offlineSnap.vehicleName)
    }

    @Test
    fun parsesRealDeviceMiddleWidgetNodesWithoutConfusingBatteryAndMileage() {
        val realNodes = listOf(
            WidgetNode(idName = "tvBleName", className = "TextView", text = "牛马车", contentDescription = null),
            WidgetNode(idName = "tvBatteryCharging", className = "TextView", text = "62", contentDescription = null),
            WidgetNode(idName = null, className = "TextView", text = "%", contentDescription = null),
            WidgetNode(idName = "tvMileageCharging", className = "TextView", text = "40", contentDescription = null),
            WidgetNode(idName = "tvMileageUni", className = "TextView", text = "km", contentDescription = null),
            WidgetNode(idName = "pbBatteryCharging", className = "ProgressBar", text = null, contentDescription = null, progress = 62, max = 100),
            WidgetNode(idName = "tvChargeState", className = "TextView", text = "充电中", contentDescription = null),
            WidgetNode(idName = "tvRefresh", className = "TextView", text = "更新于 11:18", contentDescription = null),
            WidgetNode(idName = "tvLockState", className = "TextView", text = "马连洼街道西北旺东村", contentDescription = null),
        )

        val snap = NinebotWidgetParser.parseNodes(
            nodes = realNodes,
            widgetComponent = "cn.ninebot.ninebot/cn.ninebot.device.appWidget.widget.MiddleDeviceAppWidget",
            capturedAtMs = 1797218331808L,
        )

        assertEquals("牛马车", snap.vehicleName)
        assertEquals(62, snap.batteryPercent)
        assertEquals(40.0, snap.mileageKm!!, 0.001)
        assertEquals("40 km", snap.mileageText)
        assertTrue(snap.isCharging)
        assertEquals("充电中", snap.statusText)
        assertEquals("更新于 11:18", snap.widgetTimeText)
        assertEquals("马连洼街道西北旺东村", snap.locationText)
        assertNull(snap.lockState)
    }
}
