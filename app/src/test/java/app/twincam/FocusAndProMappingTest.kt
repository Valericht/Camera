package app.twincam

import app.twincam.camera.video.FocusMapper
import app.twincam.ui.components.ProMapping
import org.junit.Assert.*
import org.junit.Test

class FocusAndProMappingTest {
    @Test fun center_tap_maps_to_sensor_center_for_all_orientations() {
        for (o in listOf(0, 90, 180, 270)) {
            val p = FocusMapper.toSensor(0.5f, 0.5f, 3f / 4f, 1920, 2560, o, false, 4000, 3000)
            assertEquals(2000.0, p.x.toDouble(), 2.0); assertEquals(1500.0, p.y.toDouble(), 2.0)
        }
    }

    @Test fun orientation90_topOfUpright_maps_to_leftOfSensor() {
        val p = FocusMapper.toSensor(0.5f, 0f, 3f / 4f, 1920, 2560, 90, false, 4000, 3000)
        assertEquals(0, p.x)         // uy=0 → sx=0
    }

    @Test fun front_mirrors_horizontally() {
        val a = FocusMapper.toSensor(0.1f, 0.5f, 3f / 4f, 1920, 2560, 270, false, 4000, 3000)
        val b = FocusMapper.toSensor(0.9f, 0.5f, 3f / 4f, 1920, 2560, 270, true, 4000, 3000)
        assertEquals(a.x, b.x); assertEquals(a.y, b.y)
    }

    @Test fun logMapping_roundTrip() {
        val v = ProMapping.logFromT(0.5f, 100.0, 6400.0)
        assertEquals(800.0, v, 1.0)
        assertEquals(0.5f, ProMapping.tFromLog(v, 100.0, 6400.0), 0.001f)
    }

    @Test fun shutterLabel() {
        assertEquals("1/250", ProMapping.shutterLabel(4_000_000))
        assertEquals("1.0s", ProMapping.shutterLabel(1_000_000_000))
    }

    @Test fun focus_endpoints() {
        assertEquals(0f, ProMapping.focusFromT(0f, 10f), 0f)
        assertEquals(10f, ProMapping.focusFromT(1f, 10f), 0f)
    }
}
