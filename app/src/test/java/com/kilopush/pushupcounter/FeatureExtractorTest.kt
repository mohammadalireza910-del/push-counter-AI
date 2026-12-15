package com.pushcounter.pushupcounter

import com.pushcounter.pushupcounter.ml.FeatureExtractor
import com.pushcounter.pushupcounter.ml.LandmarkPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * مقادیر مورد انتظار دقیقاً با اجرای تابع Python اصلی
 * (extractFeatuters.txt) روی همین نقاط ساخته شده‌اند تا انتقال به Kotlin
 * ثابت شود با Python هیچ تفاوتی ندارد.
 */
class FeatureExtractorTest {

    private fun syntheticLandmarks(): MutableList<LandmarkPoint> {
        val lm = MutableList(33) { LandmarkPoint(0.0, 0.0, 0.0, 0.9) }
        fun set(index: Int, x: Double, y: Double, z: Double, visibility: Double) {
            lm[index] = LandmarkPoint(x, y, z, visibility)
        }
        set(11, -0.20, 0.55, -0.02, 1.0)
        set(12, 0.20, 0.55, -0.02, 0.8)
        set(13, -0.24, 0.30, -0.05, 0.9)
        set(14, 0.24, 0.30, -0.05, 0.7)
        set(15, -0.22, 0.05, -0.03, 0.6)
        set(16, 0.22, 0.05, -0.03, 0.4)
        set(23, -0.11, 0.0, 0.0, 0.95)
        set(24, 0.11, 0.0, 0.0, 0.85)
        set(25, -0.13, -0.45, 0.02, 0.9)
        set(26, 0.13, -0.45, 0.02, 0.9)
        set(27, -0.14, -0.90, 0.03, 0.8)
        set(28, 0.14, -0.90, 0.03, 0.8)
        return lm
    }

    @Test
    fun `feature order and count match Python dict`() {
        assertEquals(22, FeatureExtractor.FEATURE_NAMES.size)
        assertEquals("left_elbow_angle", FeatureExtractor.FEATURE_NAMES[0])
        assertEquals("body_angle", FeatureExtractor.FEATURE_NAMES[5])
        assertEquals("shoulder_wrist_distance", FeatureExtractor.FEATURE_NAMES[6])
        assertEquals("shoulder_width", FeatureExtractor.FEATURE_NAMES[9])
        assertEquals("shoulder_x", FeatureExtractor.FEATURE_NAMES[10])
        assertEquals("hip_y", FeatureExtractor.FEATURE_NAMES[17])
        assertEquals("shoulder_visibility", FeatureExtractor.FEATURE_NAMES[18])
        assertEquals("hip_visibility", FeatureExtractor.FEATURE_NAMES[21])
    }

    @Test
    fun `values match Python reference for same frame`() {
        val expected = doubleArrayOf(
            162.2768958293376,
            162.2768958293376,
            20.35631374271694,
            20.35631374271694,
            179.53776089991786,
            179.82658715326366,
            0.9093984893397051,
            1.6361910530557557,
            0.0018785189146808764,
            0.7267923621428597,
            0.0,
            0.9993394979464322,
            0.0,
            0.5450942716071447,
            0.0,
            0.09084904526785746,
            0.0,
            0.0,
            0.9,
            0.8,
            0.5,
            0.9
        )

        val actual = FeatureExtractor.extract(syntheticLandmarks())
        assertTrue(actual != null)
        actual!!
        assertEquals(22, actual.size)
        for (i in expected.indices) {
            assertEquals(
                "feature[$i]=${FeatureExtractor.FEATURE_NAMES[i]}",
                expected[i].toFloat(),
                actual[i],
                1e-4f
            )
        }
    }

    @Test
    fun `returns null when torso length is zero`() {
        val lm = MutableList(33) { LandmarkPoint(1.0, 1.0, 1.0, 0.9) }
        assertNull(FeatureExtractor.extract(lm))
    }

    @Test
    fun `returns null when landmarks are missing`() {
        assertNull(FeatureExtractor.extract(emptyList()))
        assertNull(FeatureExtractor.extract(List(10) { LandmarkPoint(0.0, 0.0, 0.0) }))
    }

    @Test
    fun `degenerate angle stays NaN like Python`() {
        val lm = syntheticLandmarks()
        // left elbow == left wrist -> bc صفر -> زاویه آرنج چپ NaN (مثل Python)
        lm[15] = lm[13]
        val actual = FeatureExtractor.extract(lm)
        assertTrue(actual != null)
        assertTrue(actual!![0].isNaN())
    }
}
