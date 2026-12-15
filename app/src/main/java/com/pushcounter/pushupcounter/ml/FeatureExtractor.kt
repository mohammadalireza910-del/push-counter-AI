package com.pushcounter.pushupcounter.ml

import kotlin.math.acos
import kotlin.math.sqrt

/**
 * یک نقطه بدن در مختصات سه‌بعدی.
 *
 * برای pose_world_landmarks واحد متر است و visibility همان مقداری است که
 * MediaPipe برای landmark برگردانده (در صورت نبودن، 0.0 مثل Python).
 */
data class LandmarkPoint(
    val x: Double,
    val y: Double,
    val z: Double,
    val visibility: Double = 0.0
)

/**
 * انتقال خط‌به‌خط تابع Python به نام `extract_features` (فایل extractFeatuters.txt).
 *
 * ترتیب خروجی دقیقاً ترتیب درج کلیدها در دیکشنری Python است:
 * ۶ زاویه، ۴ فاصله نسبی، ۸ مختصات نسبی، ۴ visibility = مجموعاً ۲۲ فیچر.
 *
 * رفتار Python در حالت‌های خاص حفظ شده است:
 * - اگر pose_world_landmarks خالی باشد یا torso_length < 1e-8 باشد، خروجی null است.
 * - اگر مخرج زاویه/فاصله از خط صفر باشد، مقدار آن فیچر NaN می‌ماند (به صفر تبدیل نمی‌شود)،
 *   چون مدل آموزش‌دیده دقیقاً با همین رفتار Python آموزش دیده است.
 */
object FeatureExtractor {

    const val FEATURE_COUNT = 22

    /** ترتیب دقیق کلیدهای دیکشنری Python. برای لاگ/دیباگ و تست. */
    val FEATURE_NAMES: List<String> = listOf(
        "left_elbow_angle",
        "right_elbow_angle",
        "left_shoulder_angle",
        "right_shoulder_angle",
        "hip_angle",
        "body_angle",
        "shoulder_wrist_distance",
        "hip_ankle_distance",
        "hip_line_deviation",
        "shoulder_width",
        "shoulder_x",
        "shoulder_y",
        "elbow_x",
        "elbow_y",
        "wrist_x",
        "wrist_y",
        "hip_x",
        "hip_y",
        "shoulder_visibility",
        "elbow_visibility",
        "wrist_visibility",
        "hip_visibility"
    )

    private data class Vec3(val x: Double, val y: Double, val z: Double) {
        operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)
        operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)
        operator fun div(scalar: Double): Vec3 = Vec3(x / scalar, y / scalar, z / scalar)
        operator fun times(scalar: Double): Vec3 = Vec3(x * scalar, y * scalar, z * scalar)
    }

    private fun dot(a: Vec3, b: Vec3): Double = a.x * b.x + a.y * b.y + a.z * b.z

    private fun norm(a: Vec3): Double = sqrt(dot(a, a))

    private fun distance(a: Vec3, b: Vec3): Double = norm(a - b)

    /** angle(a, b, c) در Python: زاویه بین BA و BC برحسب درجه. */
    private fun angle(a: Vec3, b: Vec3, c: Vec3): Double {
        val ba = a - b
        val bc = c - b
        val denominator = norm(ba) * norm(bc)
        if (denominator < 1e-8) return Double.NaN
        val cosine = (dot(ba, bc) / denominator).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cosine))
    }

    /** point_line_distance(p, a, b) در Python: فاصله نقطه از خط سه‌بعدی ab. */
    private fun pointLineDistance(p: Vec3, a: Vec3, b: Vec3): Double {
        val ab = b - a
        val abDotAb = dot(ab, ab)
        if (abDotAb < 1e-8) return Double.NaN
        val projection = a + ab * (dot(p - a, ab) / abDotAb)
        return distance(p, projection)
    }

    /**
     * معادل extract_features(result) در Python.
     *
     * @return آرایه ۲۲تایی FloatArray با ترتیب FEATURE_NAMES، یا null اگر
     *         landmark کافی وجود نداشته باشد یا torso_length کمتر از 1e-8 باشد.
     */
    fun extract(lm: List<LandmarkPoint>): FloatArray? {
        // آخرین اندیس استفاده‌شده در Python برابر 28 است؛ MediaPipe همیشه 33 نقطه می‌دهد.
        if (lm.size <= 28) return null

        fun point(index: Int): Vec3 {
            val p = lm[index]
            return Vec3(p.x, p.y, p.z)
        }

        fun midpoint(a: Vec3, b: Vec3): Vec3 = (a + b) / 2.0

        // -------------------------
        // استخراج نقاط بدن
        // -------------------------
        val ls = point(11) // Left shoulder
        val rs = point(12) // Right shoulder
        val le = point(13) // Left elbow
        val re = point(14) // Right elbow
        val lw = point(15) // Left wrist
        val rw = point(16) // Right wrist
        val lh = point(23) // Left hip
        val rh = point(24) // Right hip
        val lk = point(25) // Left knee
        val rk = point(26) // Right knee
        val la = point(27) // Left ankle
        val ra = point(28) // Right ankle

        // نقاط مرکزی
        val shoulder = midpoint(ls, rs)
        val elbow = midpoint(le, re)
        val wrist = midpoint(lw, rw)
        val hip = midpoint(lh, rh)
        val knee = midpoint(lk, rk)
        val ankle = midpoint(la, ra)

        // -------------------------
        // مقیاس مرجع برای نرمال سازی
        // -------------------------
        val torsoLength = distance(shoulder, hip)
        if (torsoLength < 1e-8) return null

        // -------------------------
        // محاسبه زاویه ها (۶ مورد)
        // -------------------------
        val angles = listOf(
            angle(ls, le, lw), // left_elbow_angle
            angle(rs, re, rw), // right_elbow_angle
            angle(le, ls, lh), // left_shoulder_angle
            angle(re, rs, rh), // right_shoulder_angle
            angle(shoulder, hip, knee), // hip_angle
            angle(shoulder, hip, ankle) // body_angle
        )

        // -------------------------
        // فاصله های نسبی (۴ مورد)
        // -------------------------
        val distances = listOf(
            (distance(ls, lw) + distance(rs, rw)) / 2.0 / torsoLength, // shoulder_wrist_distance
            distance(hip, ankle) / torsoLength, // hip_ankle_distance
            pointLineDistance(hip, shoulder, ankle) / torsoLength, // hip_line_deviation
            distance(ls, rs) / torsoLength // shoulder_width
        )

        // -------------------------
        // مختصات نسبی نقاط مهم (۸ مورد: x و y هر نقطه، بدون z مثل Python)
        // -------------------------
        val coordinates = mutableListOf<Double>()
        for (p in listOf(shoulder, elbow, wrist, hip)) {
            coordinates.add(p.x / torsoLength)
            coordinates.add(p.y / torsoLength)
        }

        // -------------------------
        // Visibility (۴ مورد: میانگین چپ و راست)
        // -------------------------
        fun meanVisibility(first: Int, second: Int): Double =
            (lm[first].visibility + lm[second].visibility) / 2.0

        val visibility = listOf(
            meanVisibility(11, 12), // shoulder_visibility
            meanVisibility(13, 14), // elbow_visibility
            meanVisibility(15, 16), // wrist_visibility
            meanVisibility(23, 24) // hip_visibility
        )

        val all = angles + distances + coordinates + visibility
        require(all.size == FEATURE_COUNT)
        // تبدیل Double به Float فقط در آخرین مرحله؛ NaN دست‌نخورده عبور می‌کند.
        return FloatArray(all.size) { all[it].toFloat() }
    }
}
