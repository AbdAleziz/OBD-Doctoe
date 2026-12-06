# ViewModel يُنشأ بالانعكاس عبر مصنع أندرويد
-keep class com.obddoctor.ObdViewModel { <init>(android.app.Application); }

# أرقام الأسطر لتتبع الأعطال دون كشف أسماء الملفات الأصلية
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# أسماء عناصر Pid تُحفظ نصاً في SharedPreferences (ترتيب الشاشة والحساسات المختارة) وتُقرأ بـ .name،
# فلا يجوز أن يغيّر R8 هذا التعداد (تحويل لأرقام أو إعادة تسمية) وإلا ضاعت إعدادات المستخدم.
-keep enum com.obddoctor.obd.Pid { *; }
