package com.willian.netbloq.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.willian.netbloq.BuildConfig
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.data.ThemeMode

@Composable
fun SettingsScreen() {
    var showUpdate by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showUpdate) { showUpdate = false }
    if (showUpdate) {
        UpdateScreen(onBack = { showUpdate = false })
    } else {
        SettingsContent(onOpenUpdate = { showUpdate = true })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsContent(onOpenUpdate: () -> Unit) {
    val ctx = LocalContext.current
    val theme by Prefs.theme.collectAsState()
    val dynamic by Prefs.dynamicColor.collectAsState()
    val showSystem by Prefs.showSystem.collectAsState()
    val blockSystem by Prefs.blockSystemInAllow.collectAsState()
    val boot by Prefs.startOnBoot.collectAsState()
    val counters by Prefs.notifCounters.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            val ok = try {
                ctx.contentResolver.openOutputStream(uri)?.use {
                    it.write(Prefs.exportJson().toByteArray(Charsets.UTF_8))
                }
                true
            } catch (e: Exception) {
                false
            }
            toast(ctx, if (ok) "Configuração exportada" else "Não foi possível salvar o arquivo")
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val text = try {
                ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
            } catch (e: Exception) {
                null
            }
            val n = if (text == null) -1 else Prefs.importJson(text)
            toast(ctx, if (n >= 0) "Importado: $n apps na lista" else "Arquivo inválido")
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "Ajustes",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
        )

        UpdateEntryRow(onClick = onOpenUpdate)

        SectionTitle("Aparência")
        Panel {
            Text("Tema", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val items = listOf(ThemeMode.SYSTEM to "Sistema", ThemeMode.LIGHT to "Claro", ThemeMode.DARK to "Noturno")
                items.forEachIndexed { i, (mode, label) ->
                    SegmentedButton(
                        selected = theme == mode,
                        onClick = { Prefs.setTheme(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = items.size)
                    ) { Text(label) }
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                Spacer(Modifier.height(8.dp))
                SwitchRow(
                    "Cores do papel de parede",
                    "Usa as cores do seu Android (Material You)",
                    dynamic
                ) { Prefs.setDynamicColor(it) }
            }
        }

        SectionTitle("Bloqueio")
        Panel {
            SwitchRow(
                "Mostrar apps do sistema na lista",
                "Inclui apps de fábrica, como serviços do Google e do fabricante",
                showSystem
            ) { Prefs.setShowSystem(it) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                "Lista branca bloqueia o sistema também",
                "No modo \"Liberar só marcados\", apps de fábrica também ficam sem internet. Pode afetar notificações e atualizações.",
                blockSystem
            ) { Prefs.setBlockSystemInAllow(it) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                "Ligar junto com o celular",
                "Religa o bloqueio depois de reiniciar, se ele estava ligado",
                boot
            ) { Prefs.setStartOnBoot(it) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                "Contador na notificação",
                "Mostra quantas tentativas de conexão foram barradas",
                counters
            ) { Prefs.setNotifCounters(it) }
        }

        SectionTitle("Proteção extra")
        Panel {
            Text(
                "Para o bloqueio nunca falhar, ative no Android a \"VPN sempre ativa\" e \"Bloquear conexões sem VPN\" para o NetBloq. " +
                    "Assim, se o serviço for encerrado, os apps marcados continuam sem internet. " +
                    "Para ficar fora do alcance da otimização de bateria, libere o app abaixo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Row {
                TextButton(onClick = {
                    open(ctx, Intent(Settings.ACTION_VPN_SETTINGS))
                }) { Text("Ajustes de VPN") }
                TextButton(onClick = {
                    open(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }) { Text("Bateria") }
            }
        }

        SectionTitle("Dados")
        Panel {
            ActionRow("Exportar configuração", "Salva a lista de apps e o modo em um arquivo") {
                exportLauncher.launch("netbloq-config.json")
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ActionRow("Importar configuração", "Carrega um arquivo exportado antes") {
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ActionRow("Zerar estatísticas", "Apaga os contadores de tentativas barradas") {
                confirmReset = true
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ActionRow("Desmarcar todos os apps", "Limpa a lista inteira") {
                confirmClear = true
            }
        }

        SectionTitle("Sobre")
        Panel {
            Text("NetBloq Pro", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Versão ${BuildConfig.VERSION_NAME} · atualizado em ${BuildConfig.BUILD_DATE}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Desenvolvedor: Willian R Rocha",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "O bloqueio acontece só no aparelho, por uma VPN local: quando um app bloqueado tenta se conectar, o pacote é descartado. " +
                    "A permissão de internet é usada só para o túnel opcional e para consultar e baixar novas versões nas Releases do GitHub. " +
                    "Nenhuma lista, configuração ou dado de uso é enviado. Com o túnel ligado, o destino do tráfego é o servidor WireGuard que você configurou, e tudo vai cifrado.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Zerar estatísticas?") },
            text = { Text("Os contadores de tentativas barradas voltam a zero.") },
            confirmButton = {
                TextButton(onClick = { Prefs.resetStats(); confirmReset = false }) { Text("Zerar") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancelar") } }
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Desmarcar todos?") },
            text = { Text("A lista de apps marcados será apagada.") },
            confirmButton = {
                TextButton(onClick = { Prefs.clearRules(); confirmClear = false }) { Text("Desmarcar") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun toast(ctx: Context, msg: String) {
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
}

private fun open(ctx: Context, intent: Intent) {
    try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        toast(ctx, "Não foi possível abrir essa tela no seu Android")
    }
}
