# فاحص — تطبيق تشخيص OBD2 لأندرويد

Kotlin + Jetpack Compose. يتصل بجهاز ELM327 (بلوتوث أو WiFi).

## البناء
ارفع المشروع على GitHub، وبعد كل push روح إلى Actions > Build APK ونزّل `obd-doctor-debug`.

## التجربة بدون سيارة
شغّل محاكي ELM327 (python-ELM327-emulator) واتصل بالـ WiFi على 192.168.0.10:35000 أو عدّل العنوان في ObdViewModel.
