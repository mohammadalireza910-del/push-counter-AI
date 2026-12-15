# MediaPipe و ONNX Runtime باید reflection/native مربوط به خودشان را حفظ کنند.
-keep class ai.onnxruntime.** { *; }
-keep class com.google.mediapipe.** { *; }
-dontwarn ai.onnxruntime.**
-dontwarn com.google.mediapipe.**
