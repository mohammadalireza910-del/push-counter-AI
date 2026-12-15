package com.pushcounter.pushupcounter.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.io.Closeable
import java.nio.FloatBuffer

/**
 * اجرای مدل random_forest.onnx با ONNX Runtime Android.
 *
 * مشخصات واقعی مدل (بررسی‌شده با onnx و onnxruntime در پایتون):
 * - ورودی:  نام «float_input»، نوع Float، ابعاد [None, 22]
 * - خروجی ۱: نام «label»، نوع Int64، ابعاد [None]        -> کلاس پیش‌بینی‌شده
 * - خروجی ۲: نام «probabilities»، نوع Float، ابعاد [None, 3] -> احتمال هر کلاس
 * - مدل فقط Random Forest است (TreeEnsembleClassifier از skl2onnx)؛
 *   هیچ Feature Extraction یا نرمال‌سازی داخل مدل انجام نمی‌شود.
 *
 * کلاس‌ها: 0 = UP، 1 = MIDDLE، 2 = DOWN
 */
class OnnxModelManager private constructor(
    private val environment: OrtEnvironment,
    private val sessionOptions: OrtSession.SessionOptions,
    private val session: OrtSession,
    private val inputName: String
) : Closeable {

    data class Prediction(
        val label: Int,
        val pushupClass: PushupClass?,
        val probabilities: FloatArray
    )

    private val lock = Any()

    @Volatile
    private var closed = false

    fun predict(features: FloatArray): Prediction {
        check(!closed) { "OnnxModelManager بسته شده است" }
        require(features.size == FeatureExtractor.FEATURE_COUNT) {
            "تعداد فیچر باید ${FeatureExtractor.FEATURE_COUNT} باشد، ولی ${features.size} دریافت شد"
        }

        // اجرای مدل روی یک نخ سریال انجام می‌شود؛ قفل از تداخل فراخوانی هم‌زمان جلوگیری می‌کند.
        synchronized(lock) {
            val tensor = OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(features),
                longArrayOf(1L, features.size.toLong())
            )
            tensor.use {
                session.run(mapOf(inputName to tensor)).use { results ->
                    val label = extractLabel(results[0].value)
                    val probabilities = extractProbabilities(results[1].value)
                    return Prediction(
                        label = label,
                        pushupClass = PushupClass.from(label),
                        probabilities = probabilities
                    )
                }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { session.close() }
        runCatching { sessionOptions.close() }
        // OrtEnvironment.getEnvironment() یک نمونه singleton سراسری است و نباید بسته شود.
    }

    private fun extractLabel(value: Any?): Int {
        return when (value) {
            is LongArray -> value.firstOrNull()?.toInt()
            is IntArray -> value.firstOrNull()
            is Array<*> -> {
                val first = value.firstOrNull()
                when (first) {
                    is Number -> first.toInt()
                    is LongArray -> first.firstOrNull()?.toInt()
                    is IntArray -> first.firstOrNull()
                    else -> null
                }
            }
            is Number -> value.toInt()
            else -> null
        } ?: throw IllegalStateException("خروجی label مدل قابل خواندن نیست: $value")
    }

    private fun extractProbabilities(value: Any?): FloatArray {
        return when (value) {
            is Array<*> -> {
                val first = value.firstOrNull()
                when (first) {
                    is FloatArray -> first
                    is Array<*> -> FloatArray(first.size) { (first[it] as Number).toFloat() }
                    else -> null
                }
            }
            is FloatArray -> value
            else -> null
        } ?: throw IllegalStateException("خروجی probabilities مدل قابل خواندن نیست: $value")
    }

    companion object {
        const val MODEL_ASSET = "random_forest.onnx"
        const val EXPECTED_INPUT_NAME = "float_input"
        private const val TAG = "PushCounter-Onnx"

        fun create(context: Context): OnnxModelManager {
            val environment = OrtEnvironment.getEnvironment()
            val sessionOptions = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setInterOpNumThreads(1)
                // فقط CPU: اپراتور TreeEnsembleClassifier روی NNAPI/GPU قابل اتکا نیست.
                setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            }

            val modelBytes = context.assets.open(MODEL_ASSET).use { it.readBytes() }
            val session = environment.createSession(modelBytes, sessionOptions)

            val inputName = session.inputNames.firstOrNull() ?: EXPECTED_INPUT_NAME
            Log.i(
                TAG,
                "مدل بارگذاری شد. ورودی‌ها=${session.inputNames} خروجی‌ها=${session.outputNames}"
            )
            if (inputName != EXPECTED_INPUT_NAME) {
                Log.w(TAG, "نام ورودی مدل $inputName است (انتظار: $EXPECTED_INPUT_NAME)")
            }

            return OnnxModelManager(environment, sessionOptions, session, inputName)
        }
    }
}
