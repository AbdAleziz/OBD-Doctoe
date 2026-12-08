محتويات هذه الحزمة
===================

ObdDoctor/                                  المشروع كاملاً بالمصادر: كل ملفات المشروع الأصلي + كل ما أُضيف في ميزات الورشة
ObdDoctor/WORKSHOP_FEATURES_REPORT_AR.md   التقرير النهائي بالعربية
ObdDoctor/ZIP_README_AR.txt                هذا الملف

ما هو خارج الحزمة، ولماذا:
- مجلد APK/ (ملفا app-release.apk وapp-debug.apk): غير موجود في هذه الحزمة، ولا تحوي أي APK سابقة الإضافات الأخيرة
  (إطار التجميد، ربط تعديل الوقود بالأكواد، البحث برقم اللوحة). ابنِ APK جديداً بالأوامر أدناه أو عبر GitHub Actions.
- مجلدات build/ (195 ميغابايت): مخرجات بناء قابلة لإعادة التوليد بأمر gradle واحد.
- مجلد .gradle/: ذاكرة Gradle المؤقتة.
- ملف local.properties: ملف خاص بالجهاز (مسار Android SDK) ولا يدخل المستودع.
  أنشئه بنفسك: sdk.dir=<مسار Android SDK لديك> أو دع Android Studio يولّده تلقائياً.

خطوات البناء والاختبار داخل الحزمة:
  ./gradlew testDebugUnitTest
  ./gradlew assembleDebug
  ./gradlew assembleRelease
  bash scripts/check-attribution.sh
