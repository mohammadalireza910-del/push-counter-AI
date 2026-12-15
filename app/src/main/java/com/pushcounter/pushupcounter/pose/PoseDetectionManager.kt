package com.pushcounter.pushupcounter.pose

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.Landmark
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import com.pushcounter.pushupcounter.ml.LandmarkPoint
import java.io.Closeable

/**
 * تشخیص وضعیت بدن با MediaPipe Pose Landmarker (نسخه Full، از assets).
 *
 * دقیقاً معادل تنظیمات Python:
 * - RunningMode.VIDEO (معادل detect_for_video)
 * - num_poses = 1
 * - هر سه confidence برابر 0.5
 *
 * خروجی شامل هر دو نوع landmark است:
 * - image landmarks: برای رسم اسکلت روی Preview (مختصات نرمال‌شده تصویر)
 * - world landmarks: برای FeatureExtractor (مختصات سه‌بعدی متری، مثل Python)
 */
class PoseDetectionManager private constructor(
    private val landmarker: PoseLandmarker
) : Closeable {

    data class DetectionResult(
        val personDetected: Boolean,
        val imageLandmarks: List<LandmarkPoint>,
        val worldLandmarks: List<LandmarkPoint>,
        val imageWidth: Int,
        val imageHeight: Int,
        /** زاویه‌ای که روی فریم سنسور اعمال شد تا این bitmap ساخته شود. */
        val appliedRotationDegrees: Int,
        /** زاویه‌ای که سیستم روی همان فریم سنسور برای Preview اعمال می‌کند. */
        val previewRotationDegrees: Int
    )

    @Volatile
    private var closed = false

    private var lastTimestampMs = 0L

    /**
     * روی فریم چرخانده‌شده (upright) اجرا می‌شود. فراخوانی باید سریال باشد
     * (CameraManager فقط یک نخ پردازش دارد) چون VIDEO mode ذاتاً ترتیبی است.
     * timestamp باید اکیداً صعودی باشد؛ اگر ساعت عقب افتاد، دستی جلو برده می‌شود.
     */
    @Synchronized
    fun detect(
        bitmap: Bitmap,
        timestampMs: Long,
        appliedRotationDegrees: Int = 270,
        previewRotationDegrees: Int = 270
    ): DetectionResult? {
        if (closed) return null

        val safeTimestamp = synchronized(this) {
            val ts = if (timestampMs > lastTimestampMs) timestampMs else lastTimestampMs + 1
            lastTimestampMs = ts
            ts
        }

        val mpImage = BitmapImageBuilder(bitmap).build()
        val result: PoseLandmarkerResult = try {
            landmarker.detectForVideo(mpImage, safeTimestamp)
        } catch (e: Exception) {
            Log.w(TAG, "detectForVideo ناموفق بود", e)
            return null
        }

        val world = result.worldLandmarks().firstOrNull()
        if (world == null) {
            return DetectionResult(
                personDetected = false,
                imageLandmarks = emptyList(),
                worldLandmarks = emptyList(),
                imageWidth = bitmap.width,
                imageHeight = bitmap.height,
                appliedRotationDegrees = appliedRotationDegrees,
                previewRotationDegrees = previewRotationDegrees
            )
        }

        val imageLandmarks = result.landmarks().firstOrNull().orEmpty()

        return DetectionResult(
            personDetected = true,
            imageLandmarks = imageLandmarks.map { it.toPoint() },
            worldLandmarks = world.map { it.toPoint() },
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            appliedRotationDegrees = appliedRotationDegrees,
            previewRotationDegrees = previewRotationDegrees
        )
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { landmarker.close() }
    }

    private fun Landmark.toPoint(): LandmarkPoint = LandmarkPoint(
        x = x().toDouble(),
        y = y().toDouble(),
        z = z().toDouble(),
        // visibility در MediaPipe اختیاری است؛ نبودنش دقیقاً همان 0.0 پیش‌فرض Python است.
        visibility = visibility().orElse(0f).toDouble()
    )

    private fun NormalizedLandmark.toPoint(): LandmarkPoint = LandmarkPoint(
        x = x().toDouble(),
        y = y().toDouble(),
        z = z().toDouble(),
        visibility = visibility().orElse(0f).toDouble()
    )

    companion object {
        const val MODEL_ASSET = "pose_landmarker_full.task"
        private const val TAG = "PushCounter-Pose"

        fun create(context: Context): PoseDetectionManager {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET)
                .build()

            val options = PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.VIDEO)
                .setNumPoses(1)
                .setMinPoseDetectionConfidence(0.5f)
                .setMinPosePresenceConfidence(0.5f)
                .setMinTrackingConfidence(0.5f)
                .build()

            val landmarker = PoseLandmarker.createFromOptions(context, options)
            Log.i(TAG, "$MODEL_ASSET بارگذاری شد (VIDEO, numPoses=1, confidence=0.5)")
            return PoseDetectionManager(landmarker)
        }
    }
}
