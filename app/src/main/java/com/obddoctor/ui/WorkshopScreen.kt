package com.obddoctor.ui

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.Fields
import com.obddoctor.data.WorkshopStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** حقل نص بنمط التطبيق الداكن (يُستعمل في شاشة الورشة وحوار أمر العمل). */
@Composable
fun FormField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 14.sp) },
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        textStyle = TextStyle(fontSize = 17.sp, color = Ink.text),
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * بيانات الورشة: الاسم والهاتف والعنوان والشعار. تظهر كلها في ترويسة تقرير PDF.
 * تُحفظ بالزر، وتلقائياً عند الرجوع من الشاشة.
 */
@Composable
fun WorkshopScreen(vm: ObdViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val ws by vm.workshop.collectAsStateWithLifecycle()

    // الحقول تبدأ من القيم المحفوظة. لو فُتحت الشاشة قبل انتهاء التحميل من القرص (نادر) تُملأ عند وصولها،
    // بشرط أن لا يكون المستخدم بدأ الكتابة؛ وتغيّر الشعار وحده لا يلمس النصوص المكتوبة.
    val initial = remember { vm.workshop.value }
    var name by remember { mutableStateOf(initial.name) }
    var phone by remember { mutableStateOf(initial.phone) }
    var address by remember { mutableStateOf(initial.address) }
    var techName by remember { mutableStateOf(initial.techName) }
    var filled by remember { mutableStateOf(initial.hasText) }
    LaunchedEffect(ws) {
        if (!filled && ws.hasText && name.isBlank() && phone.isBlank() && address.isBlank()) {
            name = ws.name; phone = ws.phone; address = ws.address; techName = ws.techName
        }
        if (ws.hasText) filled = true
    }

    // الشعار: يُفكّ في الخلفية ويُعاد تحميله كلما تغيّر logoStamp
    val logo: ImageBitmap? by produceState<ImageBitmap?>(null, ws.logoStamp) {
        value = withContext(Dispatchers.IO) {
            vm.workshopLogoFile()?.let { f ->
                runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull()
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            vm.setWorkshopLogo(uri) { ok ->
                if (!ok) Toast.makeText(context, R.string.workshop_logo_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun save() = vm.saveWorkshop(name, phone, address, techName)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.workshop_title)) {
            save()
            onBack()
        }
        Text(
            stringResource(R.string.workshop_hint),
            fontSize = 14.sp,
            color = Ink.muted,
            modifier = Modifier.padding(bottom = 12.dp),
        )

        Card {
            FormField(name, { name = Fields.line(it, Fields.MAX_NAME) }, stringResource(R.string.workshop_name))
            Spacer(Modifier.height(10.dp))
            FormField(
                phone,
                { phone = it.filter { c -> c >= ' ' }.take(WorkshopStore.PHONE_MAX) },
                stringResource(R.string.workshop_phone),
                keyboard = KeyboardType.Phone,
            )
            Spacer(Modifier.height(10.dp))
            FormField(
                address,
                { address = it.filter { c -> c >= ' ' }.take(Fields.MAX_ADDRESS) },
                stringResource(R.string.workshop_address),
            )
            Spacer(Modifier.height(10.dp))
            FormField(
                techName,
                { techName = Fields.line(it, Fields.MAX_NAME) },
                stringResource(R.string.workshop_tech_name),
            )
        }

        SectionTitle(stringResource(R.string.workshop_logo))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val shape = RoundedCornerShape(8.dp)
                val img = logo
                if (img != null) {
                    // خلفية بيضاء: الشعار الشفاف الداكن يختفي على خلفية التطبيق السوداء، وهي نفس ما يظهر على ورق التقرير
                    Image(
                        bitmap = img,
                        contentDescription = stringResource(R.string.workshop_logo),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(84.dp).clip(shape).background(Color.White).padding(4.dp),
                    )
                }
                Column(Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.workshop_logo_pick), fontSize = 14.sp, color = Ink.text) }
                    if (img != null) {
                        TextButton(onClick = { vm.clearWorkshopLogo() }) {
                            Text(stringResource(R.string.workshop_logo_remove), fontSize = 14.sp, color = Ink.bad)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                save()
                Toast.makeText(context, R.string.workshop_saved, Toast.LENGTH_SHORT).show()
            },
            shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.vehicles_save), fontSize = 16.sp) }
        Spacer(Modifier.height(28.dp))
    }
}
