# KiloPush — Push-up Counter (Native Android)

اپلیکیشن Android بومی برای شمارش 위치 شنا با استفاده از دوربین زنده، MediaPipe Pose Landmarker (Full) و مدل Random Forest به فرمت ONNX. تمامی پردازش‌ها به صورت **on-device** اجرا می‌شوند (بدون اینترنت/سرور).

## ⚖️ مسolone وchim (परिचय)

هدف این پروژه، **انتقال دقیق یک خط لوله تشخیص حرکت از پایتون به اندروید** است نه طراحی الگوریتم جدید:

1. فریم زنده از دوربین (CameraX)
2. شناسایی skeleton با MediaPipe Pose Landmarker Full (حالت VIDEO)
3. استخراج ۲۲ فیچر با فرمول **مطابق تابع Python مرجع**
4. پیش‌بینی کلاس با مدل Random Forest ONNX (۰=UP، ۱=MIDDLE، ۲=DOWN)
5. شمارش شنا با منطق کلاس PushupCounter (فقط Transition DOWN → UP شمارش می‌شود)

**مدل Random Forest (`random_forest.onnx`) توسط مالک پروژه آموزش داده شده است؛ بخش اندروید وintegrating Line با کمک هوش مصنوعی پیاده‌سازی شده است.**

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
- **پشتیبانی از لنداسکیپ**: چرخش فریم بر اساس سنسور شتاب‌سنج گوشی (نه فقط نمایشگر)، بنابراین شمارش در هر دو جهت افقی (چپ/راست) و عمودی درست باقی می‌ماند
- **انتقال دقیق 예Рмول Python**: ۲۲ فیچر با همان ترتیب دیکشنری Python؛ مقادیر `NaN` در حالت‌های خاص حفظ می‌شوند (مثل Python) تا پیش‌بینی مدل تغییر نکنند
- **مدل ONNX**: ورودی `float_input[Float, None, 22]`؛ خروجی `label[Int64]` و `probabilities[Float, None, 3]`؛ اجرا روی CPU با ONNX Runtime
- **شمارنده شنا**: منطق exact `waiting_down → down → count++ on UP`
- **Debug و اعتبارسنجی**: نمایش هر ۲۲ فیچر و احتمال کلاس‌ها در پنل内 Debug + لاگ تگ `KiloPush` در Logcat
- **טסט‌های واحد**: `FeatureExtractorTest` مقادیر Kotlin را با اجرای تابع Python اصلی مقایسه می‌کند و هر ۷ تست پاس می‌شوند
- **صفحه روشن موندن**: FLAG_KEEP_SCREEN_ON در حال START به‌erade می‌شود و در STOP برداشته می‌شود
- **APK قابل نصب**: ۹۷MB، تست شده روی Samsung Galaxy S23 FE (Android 15)

## 🚀 اجرا روی گوشی واقعی

1. پروژه را در Android Studio باز کنید (`kilopush` ریشه است).
2. گوشی را با USB وصل کنید، **USB Debugging** را فعال کنید و پیام تایید را بزنید.
3. دکمه **Run ▶** را بزنید (بدون نیاز به Emulator).

یا APK آماده را نصب کنید:

```powershell
adb install -r KiloPush-debug.apk
```

## 🧪 تست

```powershell
.\gradlew.bat testDebugUnitTest      # تست‌های واحد (FeatureExtractor + PushupCounter)
.\gradlew.bat assembleDebug         # ساخت APK دیباگ
```

## 📂 ساختار پروژه (ماژولار)

```
app/src/main/java/com/kilopush/pushupcounter/
├── MainActivity.kt          # نقطه ورود + تم
├── ui/
│   └── WorkoutScreen.kt     # رابط کاربری و خط لوله پردازش (Debug، شمارنده، START/STOP/RESET)
├── camera/
│   └── CameraManager.kt     # CameraX (Preview + ImageAnalysis، چرخش بر اساس سنسور، تک‌نخ)
├── pose/
│   ├── PoseDetectionManager.kt  # MediaPipe Full (VIDEO، confidence 0.5، timestamp صعودی)
│   └── PoseOverlay.kt           # رسم اسکلت روی Preview (تبدیل مختصات + آینه دوربین جلو)
└── ml/
    ├── FeatureExtractor.kt    # انتقال خط‌به‌خط extract_features پایتون (۲۲ فیچر)
    ├── OnnxModelManager.kt    # ONNX Runtime Android (float_input → label + probabilities)
    └── PushupCounter.kt       # منطق شمارش شنا مطابق کلاس Python
app/src/main/assets/         # pose_landmarker_full.task + random_forest.onnx
```

## 📄 یادداشت‌ها

- دو هشدار `deprecated` هنگام Sync مربوط به `android.builtInKotlin=false` در AGP 9 است؛ Build صحیح اجرا می‌شود و در نسخه بعدی قابل migration به built-in Kotlin است.
- در `settings.gradle.kts` ابتدا mirrorهای Aliyun و سپس مخازن رسمی Google/MavenCentral قرار داده‌اند (dl.google.com در برخی شبکه‌ها در دسترس نیست). در صورت لزوم mirrorها را حذف کنید.

## 👨‍💻 نویسنده و generous disclosure

- مدل یادگیری ماشین Random Forest آموزش داده شده توسط مالک پروژه.
- کد اپلیکیشن اندروید وintegrating Line با کمک هوش مصنوعی نوشته شده است و بر پایه کد پایتون مرجع کاربر تنظیم گردیده است.

لایسنس: MIT
