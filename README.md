# FluxDL — Android 5.0+ Project (API 21 → API 35)

يحتوي هذا المجلد على مشروع Android جاهز بالكامل لبناء ملف `APK` لتطبيق **FluxDL** متوافق مع **Android 5.0 Lollipop** والأحدث، ويضم أحدث نسخة من واجهتك (`app/src/main/assets/index.html`).

## الطريقة 1: بناء APK تلقائياً عبر GitHub (بدون Android Studio)
1. أنشئ مستودعاً (Repository) جديداً على GitHub.
2. ارفع محتويات هذا المجلد (بما فيها مجلد `.github/workflows/build-apk.yml`).
3. افتح تبويب **Actions** ثم شغّل **Build Android 5.0+ APK**.
4. بعد دقائق قليلة اضغط على **FluxDL-Android5-APK** لتحميل ملف `app-debug.apk` مباشرة وتثبيته على هاتفك.

## الطريقة 2: عبر Android Studio
1. افتح هذا المجلد داخل **Android Studio** (`File > Open`).
2. انتظر انتهاء مزامنة Gradle.
3. من القائمة اختر: `Build > Build Bundle(s) / APK(s) > Build APK(s)`.
4. ستجد الملف الجاهز في المسار: `app/build/outputs/apk/debug/app-debug.apk`.

> ملاحظة: لتفعيل التنزيل الفعلي من YouTube / Instagram / TikTok داخل التطبيق الأصلي، أضف مكتبة `youtubedl-android` و`ffmpeg` الموضّحة داخل تبويب **أندرويد 5+** في التطبيق.
