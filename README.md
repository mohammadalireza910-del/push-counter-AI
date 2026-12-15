# push-counter-AI

اپلیکیشن Native اندروید برای شمارش 위치 شنا با دوربین زنده، MediaPipe Pose Landmarker (Full) و مدل Random Forest به فرمت ONNX. تمامی پردازش‌ها **on-device** اجرا می‌شوند (بدون اینترنت/سرور).

## ⚖️ توضیحات پروژه (برای رزومه)

هدف این پروژه، **انتقال دقیق یک خط لوله تشخیص حرکت از پایتون به اندروید** است نه طراحی الگوریتم جدید:

1. فریم زنده از دوربین (CameraX)
2. شناسایی skeleton با MediaPipe Pose Landmarker Full (حالت VIDEO)
3. استخراج ۲۲ فیچر با فرمول **مطابق تابع Python مرجع**
4. پیش‌بینی کلاس با مدل Random Forest ONNX (۰=UP، ۱=MIDDLE، ۲=DOWN)
5. شمارش شنا با منطق کلاس PushupCounter (فقط Transition DOWN → UP شمارش می‌شود)

**مدل Random Forest (`random_forest.onnx`) توسط مالک پروژه آموزش داده شده است؛ بخش اندروید وintegrating Line با کمک هوش مصنوعی پیاده‌سازی شده است.**

## 🧠 داده‌های آموزش مدل

عکس زیر نمونه‌ای از فریم‌های ویدیویی است که برای آموزش مدل Random Forest استفاده شده است (فرآیند استخراج فریم به فریم و ترینিং مدل):

![داده‌های آموزش مدل Random Forest](train-movies.jpg)

> [متن توضیحی مربوط به فرآیند آموزش مدل، مجموعه داده و نتایج آموزش را اینجا قرار دهید.]

## 🛠️ Technology Stack

| لایه | تکنولوژی | نسخه |
|------|----------|------|
| زبان | Kotlin | 2.3.20 |
| رابط کاربری | Jetpack Compose + Material 3 | BOM 2026.09.00 |
| دوربین | CameraX | 1.7.0 |
| تشخیص Pose | MediaPipe Tasks Vision (Full task) | 0.10.35 |
| مدل ML | ONNX Runtime Android | 1.22.0 |
| سامانه ساخت | Gradle + AGP | 9.5.0 + 9.3.0 |
| compileSdk / targetSdk / minSdk | 37 / 37 / 28 | |
| تست | JUnit 4 | 4.13.2 |

## 🎯 ویژگی‌های کلیدی

- **پردازش Zende (real-time)**: دوربین جلو، وضوح 1280×720، استراتژی `KEEP_ONLY_LATEST` (هیچ صف فریم انباشته نشده)
- **پشتیبانی از لنداسکیپ**: چرخش فریم بر اساس سنسور شتاب‌سنج گوشی، بنابراین شمارش در هر دو جهت افقی (چپ/راست) و عمودی درست باقی می‌ماند
- **انتقال دقیق فرمول Python**: ۲۲ فیچر با همان ترتیب دیکشنری Python؛ مقادیر `NaN` در حالت‌های خاص حفظ می‌شوند
- **مدل ONNX**: ورودی `float_input[Float, None, 22]`؛ خروجی `label[Int64]` و `probabilities[Float, None, 3]`؛ اجرا روی CPU
- **شمارنده شنا**: منطق exact `waiting_down → down → count++ on UP`
- **Debug و اعتبارسنجی**: نمایش هر ۲۲ فیچر و احتمال کلاس‌ها در پنل Debug + لاگ تگ `PushCounter` در Logcat
- **تست‌های واحد**: `FeatureExtractorTest` مقادیر Kotlin را با اجرای تابع Python اصلی مقایسه می‌کند
- **صفحه روشن موندن**: FLAG_KEEP_SCREEN_ON در حال START فعال و در STOP غیرفعال می‌شود
- **APK قابل نصب**: تست شده روی Samsung Galaxy S23 FE (Android 15)

## 🚀 اجرا روی گوشی واقعی

1. پروژه را در Android Studio باز کنید (`push-counter` ریشه است).
2. گوشی را با USB وصل کنید، **USB Debugging** را فعال کنید و پیام تایید را بزنید.
3. دکمه **Run ▶** را بزنید.

یا APK را نصب کنید:

```powershell
adb install -r push-counter-debug.apk
```

## 🧪 تست

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

## 📂 ساختار پروژه

```
app/src/main/java/com/pushcounter/pushupcounter/
├── MainActivity.kt
├── ui/WorkoutScreen.kt
├── camera/CameraManager.kt
├── pose/PoseDetectionManager.kt
├── pose/PoseOverlay.kt
└── ml/
    ├── FeatureExtractor.kt
    ├── OnnxModelManager.kt
    └── PushupCounter.kt
app/src/main/assets/         # pose_landmarker_full.task + random_forest.onnx
train-movies.jpg             # نمونه فریم‌های آموزش مدل
```

## 👨‍💻rivain و disclosure

- مدل یادگیری ماشین Random Forest آموزش داده شده توسط مالک پروژه.
- کد اپلیکیشن اندروید وintegrating Line با کمک هوش مصنوعی نوشته شده و بر پایه کد پایتون مرجع کاربر تنظیم شده است.

لایسنس: MIT
