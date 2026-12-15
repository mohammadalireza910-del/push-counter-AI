package com.pushcounter.pushupcounter.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * مدیریت CameraX: اتصال Preview و ImageAnalysis و تحویل فریم RGB چرخانده‌شده.
 *
 * - دوربین جلو به‌صورت پیش‌فرض (گوشی روبه‌روی کاربر قرار می‌گیرد تا Preview دیده شود).
 * - وضوح هدف 1280x720 با STRATEGY_KEEP_ONLY_LATEST: هیچ فریمی انباشته نمی‌شود.
 * - پردازش روی یک نخ پس‌زمینه منفرد انجام می‌شود (ترتیب فریم‌ها برای VIDEO mode حیاتی است).
 * - فریم برای هر فریم جداگانه بر اساس جهت فیزیکی واقعی گوشی چرخانده می‌شود:
 *   عمودی (0°)، لنداسکیپ چپ و لنداسکیپ راست (180°) هر سه تصویر upright می‌دهند،
 *   یعنی در حالت افقی، فریم افقی (landscape) با بالای تصویر در جهت جاذبه به
 *   MediaPipe می‌رسد و در حالت عمودی، فریم عمودی upright تحویل داده می‌شود.
 *   جهت گوشی از سنسور شتاب‌سنج (OrientationEventListener) خوانده می‌شود، نه فقط
 *   از display.rotation؛ چون وقتی قفل چرخش خودکار گوشی روشن است، نمایشگر در
 *   حالت عمودی می‌ماند ولی جهت فیزیکی گوشی عوض شده و فریم باید همچنان درست شود.
 *   زاویه از ترکیب sensorRotationDegrees دوربین و جهت فیزیکی گوشی در لحظه
 *   دریافت هر فریم محاسبه می‌شود، نه فقط مقدار زمان bind.
 * - مالکیت Bitmap تحویل‌شده به callback است؛ callback هم‌گام (synchronous) فراخوانی
 *   می‌شود و Bitmap بلافاصله بعد از بازگشت آزاد می‌شود.
 */
class CameraManager(private val context: Context) {

    val previewView: PreviewView = PreviewView(context).apply {
        // FILL_CENTER: کل سطح را پر می‌کند (ممکن است کمی برش بخورد)؛ PoseOverlay
        // همین برش را در تبدیل مختصات در نظر می‌گیرد.
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    }

    /** برای آینه‌ای کردن مختصات اسکلت روی Preview دوربین جلو. */
    val isFrontCamera: Boolean = true

    private val analysisExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pose-analysis").apply { isDaemon = true }
        }

    private val isProcessing = AtomicBoolean(false)

    @Volatile
    private var bound = false

    /** جهت سنسور دوربین جلو (معمولاً 270)؛ بعد از bind از CameraInfo پر می‌شود. */
    @Volatile
    private var sensorRotationDegrees: Int = -1

    /** فقط برای لاگ تغییر چرخش؛ فقط نخ analyzer به آن دسترسی دارد. */
    private var lastRotationLog: String = ""

    /**
     * جهت فیزیکی گوشی از سنسور شتاب‌سنج، به‌صورت باکت 0/90/180/270
     * (0 = عمودی با بالای گوشی رو به بالا). مقدار ‎-1 یعنی هنوز نامشخص است.
     */
    @Volatile
    private var physicalOrientationDegrees: Int = -1

    private var orientationListener: OrientationEventListener? = null

    /** اطلاعات چرخش یک فریم: زاویه اعمال‌شده روی Bitmap و زاویه Preview. */
    data class FrameRotation(
        val appliedDegrees: Int,
        val previewDegrees: Int,
        val physicalDegrees: Int,
        val displayDegrees: Int,
        val cameraXDegrees: Int
    )

    fun bind(
        lifecycleOwner: LifecycleOwner,
        onFrame: (bitmap: Bitmap, timestampMs: Long, rotation: FrameRotation) -> Unit
    ) {
        if (bound) return
        startOrientationListener()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener(
            {
                val cameraProvider = cameraProviderFuture.get()

                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val preview = Preview.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .build()
                    .apply {
                        setSurfaceProvider(previewView.surfaceProvider)
                    }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()

                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    if (!isProcessing.compareAndSet(false, true)) {
                        // یک فریم در حال پردازش است؛ این فریم را دور بینداز تا صف تشکیل نشود.
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    try {
                        val frameRotation = computeFrameRotation(imageProxy)
                        val rotated = imageProxy.toRotatedBitmap(frameRotation)
                        if (rotated != null) {
                            try {
                                onFrame(rotated, SystemClock.uptimeMillis(), frameRotation)
                            } finally {
                                rotated.recycle()
                            }
                        }
                    } catch (e: Exception) {
                        // خطای یک فریم نباید کل خط لوله پردازش را متوقف کند.
                        android.util.Log.w(TAG, "پردازش فریم ناموفق بود", e)
                    } finally {
                        imageProxy.close()
                        isProcessing.set(false)
                    }
                }

                val cameraSelector = CameraSelector.Builder()
                    .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                    .build()

                try {
                    cameraProvider.unbindAll()
                    val camera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview,
                        imageAnalysis
                    )
                    sensorRotationDegrees = camera.cameraInfo.sensorRotationDegrees
                    android.util.Log.i(
                        TAG,
                        "دوربین متصل شد. sensorRotationDegrees=$sensorRotationDegrees"
                    )
                    bound = true
                } catch (e: Exception) {
                    bound = false
                    android.util.Log.e(TAG, "اتصال دوربین ناموفق بود", e)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun unbind() {
        bound = false
        orientationListener?.disable()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener(
            { runCatching { cameraProviderFuture.get().unbindAll() } },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun shutdown() {
        unbind()
        analysisExecutor.shutdownNow()
    }

    /**
     * شنود جهت فیزیکی گوشی با شتاب‌سنج. برخلاف display.rotation، با قفل بودن
     * چرخش خودکار نمایشگر هم تغییر می‌کند؛ دقیقاً همان چیزی که برای جهت
     * درست فریم ورودی مدل لازم است.
     */
    private fun startOrientationListener() {
        if (orientationListener == null) {
            orientationListener = object : OrientationEventListener(
                context,
                SensorManager.SENSOR_DELAY_NORMAL
            ) {
                override fun onOrientationChanged(orientation: Int) {
                    if (orientation == ORIENTATION_UNKNOWN) return
                    // گرد کردن به نزدیک‌ترین ربع: 0 عمودی، 90/270 لنداسکیپ، 180 وارونه
                    physicalOrientationDegrees = ((orientation + 45) / 90 * 90) % 360
                }
            }
        }
        val listener = orientationListener ?: return
        if (listener.canDetectOrientation()) {
            listener.enable()
        } else {
            android.util.Log.w(TAG, "سنسور جهت گوشی در دسترس نیست؛ از چرخش نمایشگر استفاده می‌شود")
        }
    }

    private fun uprightDegreesFor(bucketDegrees: Int): Int {
        return if (isFrontCamera) {
            (sensorRotationDegrees + bucketDegrees) % 360
        } else {
            (sensorRotationDegrees - bucketDegrees + 360) % 360
        }
    }

    /**
     * چرخش لازم برای upright شدن فریم سنسور در جهت فعلی گوشی، برحسب درجه ساعت‌گرد.
     *
     * فرمول استاندارد Camera2 با جهت فیزیکی گوشی (شتاب‌سنج):
     * - دوربین جلو: (sensorOrientation + deviceOrientation) % 360
     * - دوربین عقب: (sensorOrientation - deviceOrientation + 360) % 360
     *
     * مقادیر deviceOrientation: برابر 0 در عمودی، 90 یا 270 در لنداسکیپ (چپ/راست).
     * در لنداسکیپ یکی از دو جهت زاویه 0 و دیگری 180 می‌دهد؛ هر دو یعنی فریم
     * افقی می‌ماند ولی وارونه نمی‌شود. اگر سنسور جهت در دسترس نباشد، چرخش فعلی
     * نمایشگر و در نهایت مقدار imageInfo.rotationDegrees خود CameraX استفاده می‌شود.
     *
     * previewDegrees جدا محاسبه می‌شود: چرخشی که سیستم روی همین فریم سنسور برای
     * نمایش در Preview اعمال می‌کند (بر اساس چرخش نمایشگر). PoseOverlay با
     * اختلاف این دو زاویه، اسکلت را همیشه روی تصویر Preview هم‌تراز نگه می‌دارد.
     */
    private fun computeFrameRotation(imageProxy: ImageProxy): FrameRotation {
        val displayDegrees = when (previewView.display?.rotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> null
        }
        val cameraXDegrees = ((imageProxy.imageInfo.rotationDegrees % 360) + 360) % 360
        val physicalDegrees = physicalOrientationDegrees.takeIf { it >= 0 }

        fun uprightFor(bucket: Int?): Int? {
            return if (bucket != null && sensorRotationDegrees >= 0) {
                uprightDegreesFor(bucket)
            } else {
                null
            }
        }

        val effectiveDegrees = physicalDegrees ?: displayDegrees
        val applied = uprightFor(effectiveDegrees) ?: cameraXDegrees
        val preview = uprightFor(displayDegrees) ?: cameraXDegrees

        return FrameRotation(
            appliedDegrees = applied,
            previewDegrees = preview,
            physicalDegrees = physicalDegrees ?: -1,
            displayDegrees = displayDegrees ?: -1,
            cameraXDegrees = cameraXDegrees
        )
    }

    private fun ImageProxy.toRotatedBitmap(rotation: FrameRotation): Bitmap? {
        val source = toBitmap()
        val applied = rotation.appliedDegrees

        val logLine = "physical=${rotation.physicalDegrees} display=${rotation.displayDegrees} " +
            "sensor=$sensorRotationDegrees cameraX=${rotation.cameraXDegrees} " +
            "applied=$applied preview=${rotation.previewDegrees} " +
            "src=${source.width}x${source.height}"
        if (logLine != lastRotationLog) {
            lastRotationLog = logLine
            android.util.Log.d(TAG, "rotation: $logLine")
        }

        if (applied % 360 == 0) return source
        val matrix = Matrix().apply { postRotate(applied.toFloat()) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (rotated !== source) source.recycle()
        return rotated
    }

    companion object {
        private const val TAG = "PushCounter-Camera"
    }
}
