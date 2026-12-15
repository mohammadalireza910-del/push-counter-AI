package com.pushcounter.pushupcounter.pose

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.pushcounter.pushupcounter.ml.LandmarkPoint
import kotlin.math.max

/**
 * رسم اسکلت بدن روی Preview با Jetpack Compose Canvas.
 *
 * تبدیل مختصات:
 * - landmarkها نسبت به bitmap تحویل‌شده به MediaPipe نرمال‌اند؛ این bitmap با
 *   چرخش [appliedRotationDegrees] (بر اساس جهت فیزیکی گوشی) از فریم سنسور ساخته
 *   شده و ممکن است با جهت Preview فرق داشته باشد (مثلاً وقتی قفل چرخش خودکار
 *   نمایشگر روشن است و گوشی فیزیکی افقی شده ولی Preview عمودی مانده).
 * - برای هم‌تراز ماندن اسکلت با Preview: نقطه اول با چرخش معکوس به مختصات
 *   سنسور برمی‌گردد، بعد با [previewRotationDegrees] (چرخشی که سیستم برای
 *   نمایش اعمال می‌کند) به فضای Preview می‌رود؛ در حالت عادی هر دو زاویه یکی‌اند
 *   و این دو تبدیل همدیگر را خنثی می‌کنند.
 * - PreviewView با FILL_CENTER کار می‌کند: تصویر نمایش‌داده‌شده با بزرگ‌ترین
 *   مقیاس ممکن وسط‌چین می‌شود و بخش اضافی برش می‌خورد؛ همین برش محاسبه می‌شود.
 * - دوربین جلو: تصویر Preview آینه‌ای است، پس x در فضای Preview معکوس می‌شود.
 */
@Composable
fun PoseOverlay(
    landmarks: List<LandmarkPoint>,
    imageWidth: Int,
    imageHeight: Int,
    mirrorX: Boolean,
    modifier: Modifier = Modifier,
    appliedRotationDegrees: Int = 270,
    previewRotationDegrees: Int = 270
) {
    Canvas(modifier = modifier) {
        if (landmarks.size < 33 || imageWidth <= 0 || imageHeight <= 0) return@Canvas

        val applied = ((appliedRotationDegrees % 360) + 360) % 360
        val previewRotation = ((previewRotationDegrees % 360) + 360) % 360

        // ابعاد فریم خام سنسور از روی ابعاد bitmap مدل و زاویه اعمال‌شده برعکس می‌شود
        val srcWidth = if (applied % 180 == 0) imageWidth else imageHeight
        val srcHeight = if (applied % 180 == 0) imageHeight else imageWidth
        // ابعاد تصویرِ نمایش‌داده‌شده در Preview
        val dispWidth = if (previewRotation % 180 == 0) srcWidth else srcHeight
        val dispHeight = if (previewRotation % 180 == 0) srcHeight else srcWidth

        val scale = max(size.width / dispWidth, size.height / dispHeight)
        val offsetX = (size.width - dispWidth * scale) / 2f
        val offsetY = (size.height - dispHeight * scale) / 2f

        // چرخش ساعت‌گرد نقطه نرمال‌شده با زاویه‌های ربع (0/90/180/270)
        fun rotateNormalized(x: Float, y: Float, degreesCw: Int): Pair<Float, Float> {
            return when (degreesCw) {
                90 -> (1f - y) to x
                180 -> (1f - x) to (1f - y)
                270 -> y to (1f - x)
                else -> x to y
            }
        }

        fun map(point: LandmarkPoint): Offset {
            // مدل (bitmap چرخانده‌شده) -> سنسور: چرخش معکوس
            val (srcX, srcY) = rotateNormalized(
                point.x.toFloat(),
                point.y.toFloat(),
                (360 - applied) % 360
            )
            // سنسور -> فضای Preview: همان چرخشی که سیستم برای نمایش اعمال می‌کند
            var (previewX, previewY) = rotateNormalized(srcX, srcY, previewRotation)
            if (mirrorX) previewX = 1f - previewX
            return Offset(
                x = offsetX + previewX * dispWidth * scale,
                y = offsetY + previewY * dispHeight * scale
            )
        }

        val lineColor = Color(0xFF00E5FF)
        val dotColor = Color(0xFFFFFF00)

        for ((a, b) in POSE_CONNECTIONS) {
            drawLine(
                color = lineColor,
                start = map(landmarks[a]),
                end = map(landmarks[b]),
                strokeWidth = 5f,
                cap = StrokeCap.Round
            )
        }
        for (point in landmarks) {
            val mapped = map(point)
            drawCircle(color = dotColor, radius = 7f, center = mapped)
            drawCircle(
                color = Color(0xFF111827),
                radius = 7f,
                center = mapped,
                style = Stroke(width = 2f)
            )
        }
    }
}

/** اتصالات استاندارد ۳۳ نقطه‌ای MediaPipe Pose. */
private val POSE_CONNECTIONS: List<Pair<Int, Int>> = listOf(
    0 to 1, 1 to 2, 2 to 3, 3 to 7,
    0 to 4, 4 to 5, 5 to 6, 6 to 8,
    9 to 10,
    11 to 12, 11 to 13, 13 to 15, 15 to 17, 15 to 19, 15 to 21, 17 to 19,
    12 to 14, 14 to 16, 16 to 18, 16 to 20, 16 to 22, 18 to 20,
    11 to 23, 12 to 24, 23 to 24,
    23 to 25, 24 to 26, 25 to 27, 26 to 28, 27 to 29, 28 to 30, 29 to 31, 30 to 32,
    27 to 31, 28 to 32
)
