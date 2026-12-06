package com.obddoctor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.obddoctor.ui.App
import com.obddoctor.ui.AppTheme
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val vm: ObdViewModel by viewModels()

    /**
     * تطبيق لغة الواجهة المختارة قبل إنشاء أي واجهة.
     * نعمل بتغيير الـ Configuration مباشرة بدلاً من الاعتماد على AppCompat،
     * فيتوفّر مبدّل اللغة على كل إصدارات أندرويد من 26 فما فوق.
     */
    override fun attachBaseContext(newBase: Context) {
        val tag = LocalePrefs.saved(newBase)
        val locale = if (tag.isNullOrBlank()) Locale.getDefault() else Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private fun crashFile() = File(filesDir, "last_crash.txt")

    private companion object {
        @Volatile var crashLoggerInstalled = false
    }

    /** يحفظ سبب أي انهيار في ملف، ليُعرض في التشغيل التالي بدل أن يختفي التطبيق بصمت. */
    private fun installCrashLogger() {
        // recreate() بعد «إعادة المحاولة» يستدعي onCreate ثانية داخل نفس العملية: نركّب المعالج مرة واحدة فقط
        if (crashLoggerInstalled) return
        crashLoggerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val file = crashFile()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                file.writeText(
                    "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) " +
                        "${Build.MANUFACTURER} ${Build.MODEL}\n\n" + Log.getStackTraceString(e),
                )
            }
            previous?.uncaughtException(t, e)
        }
    }

    private fun showCrashScreen(report: String) {
        val text = TextView(this).apply {
            this.text = report
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
            setPadding(24, 24, 24, 24)
        }
        val copy = Button(this).apply {
            setText(R.string.crash_copy)
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("crash", report))
            }
        }
        val retry = Button(this).apply {
            setText(R.string.crash_retry)
            setOnClickListener {
                crashFile().delete()
                recreate()
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0C1417.toInt())
            setPadding(16, 48, 16, 16)
            addView(TextView(this@MainActivity).apply {
                setText(R.string.crash_title)
                textSize = 16f
                setTextColor(Color.WHITE)
            })
            addView(copy)
            addView(retry)
            addView(
                ScrollView(this@MainActivity).apply { addView(text) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        }
        setContentView(root)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashLogger()
        super.onCreate(savedInstanceState)
        // لغة قاعدة الأكواد تتبع لغة الواجهة المختارة (يتحدّث هذا السطر عند تغيير اللغة)
        com.obddoctor.obd.DtcDb.englishMode = LocalePrefs.isEnglish()
        val report = runCatching { crashFile().takeIf { it.exists() }?.readText() }.getOrNull()
        if (report != null) {
            showCrashScreen(report)
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // تحميل قاعدة الأعطال وجدول الشركات يتم في الخلفية من ObdViewModel (لا نحجب الخيط الرئيسي)
        setContent { AppTheme { App(vm) } }
        // حماية من التراكب (Tapjacking): تُتجاهل اللمسات إذا كانت نافذة أخرى تغطي التطبيق
        window.decorView.filterTouchesWhenObscured = true
    }
}
