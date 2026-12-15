package com.pushcounter.pushupcounter.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.pushcounter.pushupcounter.camera.CameraManager
import com.pushcounter.pushupcounter.ml.FeatureExtractor
import com.pushcounter.pushupcounter.ml.LandmarkPoint
import com.pushcounter.pushupcounter.ml.OnnxModelManager
import com.pushcounter.pushupcounter.ml.PushupClass
import com.pushcounter.pushupcounter.ml.PushupCounter
import com.pushcounter.pushupcounter.pose.PoseDetectionManager
import com.pushcounter.pushupcounter.pose.PoseOverlay
import java.util.Locale

private const val TAG = "PushCounter"

/**
 * صفحه اصلی تمرین.
 *
 * خط لوله پردازش (معادل Python):
 * دوربین -> MediaPipe (VIDEO) -> pose_world_landmarks -> extract_features (۲۲ فیچر)
 * -> ONNX Random Forest -> PushupCounter -> نمایش شمارنده
 *
 * Preview و اسکلت همیشه (بعد از دادن مجوز) فعال‌اند؛ مدل و شمارنده فقط بعد از
 * START اجرا می‌شوند تا مصرف باتری در حالت آماده‌به‌کار کمتر باشد.
 * فیچرهای هر فریم (حتی خارج از تمرین) در پنل Debug و Logcat قابل مشاهده‌اند.
 */
@Composable
fun WorkoutScreen() {
    val context = LocalContext.current
    val lifecycleOwner = context as ComponentActivity

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    val poseManager = remember {
        runCatching { PoseDetectionManager.create(context) }
            .onFailure { Log.e(TAG, "بارگذاری MediaPipe ناموفق بود", it) }
            .getOrNull()
    }
    val onnxManager = remember {
        runCatching { OnnxModelManager.create(context) }
            .onFailure { Log.e(TAG, "بارگذاری مدل ONNX ناموفق بود", it) }
            .getOrNull()
    }
    val cameraManager = remember { CameraManager(context) }
    val counter = remember { PushupCounter() }

    var isRunning by remember { mutableStateOf(false) }
    var debugLogging by rememberSaveable { mutableStateOf(true) }
    var showDebug by rememberSaveable { mutableStateOf(false) }

    var count by remember { mutableIntStateOf(0) }
    var counterState by remember { mutableStateOf(counter.state.name) }
    var currentClass by remember { mutableStateOf<PushupClass?>(null) }
    var personDetected by remember { mutableStateOf(false) }
    var landmarks by remember { mutableStateOf<List<LandmarkPoint>>(emptyList()) }
    var imageSize by remember { mutableStateOf(0 to 0) }
    var appliedRotation by remember { mutableIntStateOf(270) }
    var previewRotation by remember { mutableIntStateOf(270) }
    var features by remember { mutableStateOf<FloatArray?>(null) }
    var probabilities by remember { mutableStateOf<FloatArray?>(null) }

    // مقادیر خوانده‌شده از نخ پس‌زمینه (analyzer) باید همیشه تازه‌ترین مقدار UI باشند.
    val runningState by rememberUpdatedState(isRunning)
    val debugState by rememberUpdatedState(debugLogging)

    fun processFrame(bitmap: Bitmap, timestampMs: Long, rotation: CameraManager.FrameRotation) {
        val pose = poseManager ?: return
        val result = pose.detect(
            bitmap,
            timestampMs,
            appliedRotationDegrees = rotation.appliedDegrees,
            previewRotationDegrees = rotation.previewDegrees
        ) ?: return

        personDetected = result.personDetected
        landmarks = result.imageLandmarks
        imageSize = result.imageWidth to result.imageHeight
        appliedRotation = result.appliedRotationDegrees
        previewRotation = result.previewRotationDegrees

        if (!result.personDetected) {
            currentClass = null
            features = null
            probabilities = null
            return
        }

        val extracted = FeatureExtractor.extract(result.worldLandmarks)
        features = extracted
        if (extracted == null) {
            if (debugState) {
                Log.d(TAG, "person=true ولی Feature Extraction ناموفق بود (torso_length<1e-8)")
            }
            return
        }

        if (!runningState) return
        val onnx = onnxManager ?: return

        try {
            val prediction = onnx.predict(extracted)
            currentClass = prediction.pushupClass
            probabilities = prediction.probabilities
            count = counter.update(prediction.label)
            counterState = counter.state.name

            if (debugState) {
                val featureText = extracted.joinToString(", ") { formatFeature(it) }
                val probText = prediction.probabilities.joinToString(", ") { formatFeature(it) }
                Log.d(
                    TAG,
                    "features=[$featureText] pred=${prediction.label} " +
                        "(${prediction.pushupClass?.label ?: "UNKNOWN"}) probs=[$probText] " +
                        "counterState=${counter.state} count=${counter.count}"
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "اجرای مدل ONNX ناموفق بود", e)
        }
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            cameraManager.bind(lifecycleOwner) { bitmap, timestampMs, rotation ->
                processFrame(bitmap, timestampMs, rotation)
            }
        }
    }

    // تا وقتی تمرین در حال اجراست صفحه نمایش خاموش نمی‌شود (تایمر خاموشی سیستم نادیده گرفته می‌شود)
    LaunchedEffect(isRunning) {
        if (isRunning) {
            lifecycleOwner.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            lifecycleOwner.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            isRunning = false
            lifecycleOwner.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            cameraManager.shutdown()
            poseManager?.close()
            onnxManager?.close()
        }
    }

    fun resetCounter() {
        counter.reset()
        count = 0
        counterState = counter.state.name
        currentClass = null
        probabilities = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050A14))
            .systemBarsPadding()
    ) {
        if (hasPermission) {
            AndroidView(
                factory = { cameraManager.previewView },
                modifier = Modifier.fillMaxSize()
            )
            if (personDetected) {
                PoseOverlay(
                    landmarks = landmarks,
                    imageWidth = imageSize.first,
                    imageHeight = imageSize.second,
                    mirrorX = cameraManager.isFrontCamera,
                    modifier = Modifier.fillMaxSize(),
                    appliedRotationDegrees = appliedRotation,
                    previewRotationDegrees = previewRotation
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "برای تشخیص بدن، اپلیکیشن به مجوز دوربین نیاز دارد.",
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    fontSize = 16.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("دادن مجوز دوربین")
                }
            }
        }

        // نوار بالا: عنوان و وضعیت تشخیص بدن
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PushCounter",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Surface(shape = RoundedCornerShape(50), color = Color(0xCC111827)) {
                Text(
                    text = if (personDetected) "Person Detected" else "No Person Detected",
                    color = if (personDetected) Color(0xFF4ADE80) else Color(0xFFF87171),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        when {
            poseManager == null -> ErrorBanner(
                Modifier.align(Alignment.TopCenter),
                "مدل MediaPipe بارگذاری نشد. Logcat را با تگ PushCounter بررسی کنید."
            )
            onnxManager == null -> ErrorBanner(
                Modifier.align(Alignment.TopCenter),
                "مدل ONNX بارگذاری نشد. Logcat را با تگ PushCounter بررسی کنید."
            )
        }

        // پنل پایین: شمارنده و دکمه‌ها
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = Color(0xF2111827)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "PUSH-UPS",
                    color = Color(0xFF94A3B8),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = count.toString(),
                    color = Color.White,
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Black
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(shape = RoundedCornerShape(50), color = classColor(currentClass)) {
                        Text(
                            text = currentClass?.label ?: "—",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                    Surface(shape = RoundedCornerShape(50), color = Color(0xFF1F2937)) {
                        Text(
                            text = "counter: $counterState",
                            color = Color(0xFFCBD5E1),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            resetCounter()
                            isRunning = true
                        },
                        enabled = hasPermission && !isRunning && poseManager != null && onnxManager != null,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                    ) { Text("START") }

                    Button(
                        onClick = { isRunning = false },
                        enabled = isRunning,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                    ) { Text("STOP") }

                    OutlinedButton(
                        onClick = { resetCounter() },
                        modifier = Modifier.weight(1f)
                    ) { Text("RESET") }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = debugLogging, onCheckedChange = { debugLogging = it })
                        Text(
                            text = "Debug Logcat",
                            color = Color(0xFFCBD5E1),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    TextButton(onClick = { showDebug = !showDebug }) {
                        Text(if (showDebug) "Hide Debug" else "Show Debug")
                    }
                }

                if (showDebug) {
                    FeaturesDebugPanel(features = features, probabilities = probabilities)
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(modifier: Modifier, message: String) {
    Surface(
        modifier = modifier.padding(top = 56.dp, start = 16.dp, end = 16.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF7F1D1D)
    ) {
        Text(
            text = message,
            color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun FeaturesDebugPanel(features: FloatArray?, probabilities: FloatArray?) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF0B1220),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 180.dp)
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            Text(
                text = "22 FEATURES (Python order)",
                color = Color(0xFF22D3EE),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (features == null) {
                Text(
                    text = "No features yet (person not detected or extraction failed)",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            } else {
                FeatureExtractor.FEATURE_NAMES.forEachIndexed { index, name ->
                    Text(
                        text = "%2d %-26s %s".format(index + 1, name, formatFeature(features[index])),
                        color = Color(0xFFE2E8F0),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            probabilities?.let {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "probabilities [UP, MIDDLE, DOWN] = " +
                        it.joinToString(", ") { p -> formatFeature(p) },
                    color = Color(0xFFA5B4FC),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

private fun classColor(pushupClass: PushupClass?): Color = when (pushupClass) {
    PushupClass.UP -> Color(0xFF16A34A)
    PushupClass.MIDDLE -> Color(0xFFD97706)
    PushupClass.DOWN -> Color(0xFFDC2626)
    null -> Color(0xFF374151)
}

private fun formatFeature(value: Float): String =
    if (value.isNaN()) "NaN" else String.format(Locale.US, "%.4f", value)
