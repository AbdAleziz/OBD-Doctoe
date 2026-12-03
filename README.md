# فاحص — تطبيق تشخيص OBD2 لأندرويد

Kotlin + Jetpack Compose. يتصل بجهاز ELM327 (بلوتوث أو WiFi).

## البناء (كل push)
ارفع المشروع على GitHub، وبعد كل push روح إلى Actions > Build APK ونزّل `obd-doctor-debug`.
هذا بناء تجريبي فقط (Artifact)، يختفي بعد مدة ولا يظهر بصفحة Releases.

## نشر إصدار رسمي (Release) يظهر برقم إصدار
كل ما تسوي تحديث وتبي تثبته كإصدار جديد فوق القديم:

```bash
git add -A
git commit -m "وصف التحديث"
git tag v1.0.1      # غيّر الرقم حسب التحديث (v1.0.0, v1.0.1, v1.1.0 ...)
git push origin main --tags
```

بمجرد ما تدفع الـ tag، وركفلو `Release APK` يشتغل تلقائي ويطلع لك إصدار جديد
تحت تبويب **Releases** بالمستودع، فيه ملف APK باسم الإصدار (مثلاً `ObdDoctor-1.0.1.apk`)،
وكل إصدار يصير له رقم `versionCode` و `versionName` صحيح بدل ما يضل ثابت على 1 / 0.1.

تقدر أيضًا تشغّله يدويًا من Actions > Release APK > Run workflow وتكتب رقم الإصدار بدون ما تسوي tag.

## التجربة بدون سيارة
شغّل محاكي ELM327 (python-ELM327-emulator) واتصل بالـ WiFi على 192.168.0.10:35000 أو عدّل العنوان في ObdViewModel.
