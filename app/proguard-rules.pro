# ViewModel يُنشأ بالانعكاس عبر مصنع أندرويد
-keep class com.obddoctor.ObdViewModel { <init>(android.app.Application); }

# أرقام الأسطر لتتبع الأعطال دون كشف أسماء الملفات الأصلية
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
