package com.obddoctor.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.Conn
import com.obddoctor.ObdViewModel
import com.obddoctor.R

/** رابط التواصل مع المطوّر على تيليجرام. */
private const val CONTACT_URL = "https://t.me/AbdAleziz_1"

@Composable
fun ExtrasScreen(vm: ObdViewModel, onOpenConnect: () -> Unit) {
    val conn by vm.conn.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ecu by vm.ecu.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SectionTitle(stringResource(R.string.extra_connection))
        Card {
            InfoRow(stringResource(R.string.conn_address), ecu.address, mono = true)
            InfoRow(
                stringResource(R.string.conn_sheet_title),
                when (val c = conn) {
                    is Conn.Connected -> stringResource(R.string.conn_connected, c.name)
                    is Conn.Connecting -> stringResource(R.string.conn_connecting)
                    is Conn.Failed -> c.message
                    Conn.Idle -> stringResource(R.string.conn_idle)
                },
                valueColor = when (conn) {
                    is Conn.Connected -> Ink.ok
                    is Conn.Failed -> Ink.bad
                    else -> Ink.muted
                },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenConnect,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                ) { Text(stringResource(R.string.conn_connect), fontSize = 14.sp) }
                if (conn is Conn.Connected) {
                    Button(
                        onClick = { vm.disconnect() },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Ink.surfaceHigh, contentColor = Ink.text),
                    ) { Text(stringResource(R.string.conn_disconnect), fontSize = 14.sp) }
                }
            }
        }

        SectionTitle(stringResource(R.string.extra_units))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.extra_units_kmh),
                    fontSize = 15.sp,
                    color = if (!settings.mph) Ink.accent else Ink.textDim,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = settings.mph,
                    onCheckedChange = { vm.setMph(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
                Text(
                    stringResource(R.string.extra_units_mph),
                    fontSize = 15.sp,
                    color = if (settings.mph) Ink.accent else Ink.textDim,
                )
            }
        }

        SectionTitle(stringResource(R.string.extra_demo))
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.extra_demo), fontSize = 15.sp, color = Ink.text)
                    Text(
                        stringResource(R.string.extra_demo_desc),
                        fontSize = 12.sp,
                        color = Ink.muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Switch(
                    checked = settings.demo,
                    onCheckedChange = { vm.setDemo(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ink.bg,
                        checkedTrackColor = Ink.accent,
                        uncheckedThumbColor = Ink.muted,
                        uncheckedTrackColor = Ink.surfaceHigh,
                    ),
                )
            }
        }

        SectionTitle(stringResource(R.string.extra_about))
        Card {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = "OBD Doctor",
                modifier = Modifier.size(78.dp),
            )
            Text(
                "OBD Doctor",
                fontSize = 18.sp,
                color = Ink.accent,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                stringResource(R.string.extra_about_body),
                fontSize = 13.sp,
                color = Ink.textDim,
                modifier = Modifier.padding(top = 6.dp),
            )
            HorizontalDivider(color = Ink.line, modifier = Modifier.padding(vertical = 10.dp))
            Text(stringResource(R.string.extra_tips), fontSize = 14.sp, color = Ink.text)
            Text(
                stringResource(R.string.extra_tips_body),
                fontSize = 12.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
            HorizontalDivider(color = Ink.line, modifier = Modifier.padding(vertical = 10.dp))
            Text(stringResource(R.string.extra_developer), fontSize = 14.sp, color = Ink.text)
            Text(
                stringResource(R.string.extra_developer_name),
                fontSize = 13.sp,
                color = Ink.textDim,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                stringResource(R.string.extra_contact_user),
                fontFamily = Mono,
                fontSize = 14.sp,
                color = Ink.accent,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { runCatching { uriHandler.openUri(CONTACT_URL) } }
                    .padding(vertical = 4.dp),
            )
            Text(
                stringResource(R.string.extra_copyright),
                fontSize = 11.sp,
                color = Ink.muted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}
