package com.willian.netbloq.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.data.TunnelScope
import com.willian.netbloq.vpn.Status
import com.willian.netbloq.wg.TunnelHolder
import com.willian.netbloq.wg.TunnelState
import com.willian.netbloq.wg.TunnelStatus
import com.willian.netbloq.wg.WgConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TunnelScreen() {
    val ctx = LocalContext.current
    val enabled by Prefs.tunnelEnabled.collectAsState()
    val cfgText by Prefs.tunnelConfig.collectAsState()
    val scope by Prefs.tunnelScope.collectAsState()
    val chosen by Prefs.tunnelApps.collectAsState()
    val running by Status.running.collectAsState()
    val state by TunnelStatus.state.collectAsState()
    val message by TunnelStatus.message.collectAsState()
    val endpoint by TunnelStatus.endpoint.collectAsState()
    val lastHs by TunnelStatus.lastHandshake.collectAsState()
    val tx by TunnelStatus.tx.collectAsState()
    val rx by TunnelStatus.rx.collectAsState()

    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1000)
            value = System.currentTimeMillis()
        }
    }

    val cfg = remember(cfgText) { cfgText?.let { runCatching { WgConfig.parse(it) }.getOrNull() } }

    var showPaste by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Pair<Boolean, String>>>(emptyList()) }
    val uiScope = rememberCoroutineScope()

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val text = try {
                ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) }
            } catch (e: Exception) {
                null
            }
            if (text == null) toast(ctx, "Não foi possível ler o arquivo") else saveConfig(ctx, text)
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
            "Túnel criptografado",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
        )

        // ---- Liga/desliga + estado
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Criptografar a internet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (cfg == null) "Importe a configuração do servidor WireGuard para ativar"
                        else "Usa WireGuard (ChaCha20-Poly1305) até o servidor da configuração",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { Prefs.setTunnelEnabled(it) },
                    enabled = cfg != null
                )
            }
            if (enabled) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                if (!running) {
                    Text(
                        "Ligue o bloqueio na tela Início para o túnel começar a funcionar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val (label, color) = when (state) {
                        TunnelState.UP -> "Conectado" to MaterialTheme.colorScheme.primary
                        TunnelState.CONNECTING -> "Conectando…" to MaterialTheme.colorScheme.tertiary
                        TunnelState.OFF -> "Desligado" to MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = color)
                    if (message.isNotEmpty()) {
                        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (state == TunnelState.UP && lastHs > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Última troca de chaves há ${ago(now - lastHs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Enviado ${formatBytes(tx)} · Recebido ${formatBytes(rx)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state == TunnelState.UP) {
                        Spacer(Modifier.height(8.dp))
                        Button(
                            enabled = !testing,
                            onClick = {
                                testing = true
                                results = emptyList()
                                val dnsList = cfg?.dns ?: emptyList()
                                uiScope.launch {
                                    results = runTunnelTests(dnsList)
                                    testing = false
                                }
                            }
                        ) { Text(if (testing) "Testando…" else "Testar túnel") }
                        for ((ok, line) in results) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                (if (ok) "✓ " else "✗ ") + line,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        if (results.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Para conferir o IP de saída, abra um site do tipo \"qual é o meu IP\" com o túnel ligado e depois desligado: os dois precisam ser diferentes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (state != TunnelState.UP) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Enquanto o túnel não conecta, os apps dentro dele ficam sem internet (nada sai sem criptografia).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // ---- Configuração
        SectionTitle("Servidor")
        Panel {
            if (cfg == null) {
                Text(
                    if (cfgText == null) "Nenhuma configuração importada."
                    else "A configuração salva não pôde ser lida. Importe de novo.",
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text("Servidor: ${cfg.endpointText}", style = MaterialTheme.typography.bodyMedium)
                if (endpoint.isNotEmpty()) {
                    Text(
                        "Endereço: $endpoint",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "Seu IP no túnel: " + cfg.addresses.joinToString { "${it.address}/${it.prefix}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "DNS: " + (if (cfg.dns.isEmpty()) "1.1.1.1 (padrão)" else cfg.dns.joinToString()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Chave pública do servidor: ${cfg.peerFingerprint}…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            Row {
                TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text("Importar arquivo .conf") }
                TextButton(onClick = { pasteText = ""; showPaste = true }) { Text("Colar texto") }
            }
            if (cfgText != null) {
                TextButton(onClick = { confirmRemove = true }) { Text("Remover configuração") }
            }
            Text(
                "A chave privada fica guardada cifrada no Keystore do Android e nunca sai do aparelho.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ---- Escopo
        SectionTitle("Quais apps passam pelo túnel")
        Panel {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = scope == TunnelScope.ALL,
                    onClick = { Prefs.setTunnelScope(TunnelScope.ALL) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) { Text("Todos") }
                SegmentedButton(
                    selected = scope == TunnelScope.SELECTED,
                    onClick = { Prefs.setTunnelScope(TunnelScope.SELECTED) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) { Text("Só os escolhidos") }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (scope == TunnelScope.ALL)
                    "Toda a internet do celular vai cifrada para o servidor. Apps bloqueados continuam sem internet."
                else
                    "Só os apps marcados com o cadeado (na aba Aplicativos) vão pelo túnel — hoje ${chosen.size}. Os demais usam a internet normal, sem criptografia.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SectionTitle("Como funciona")
        Panel {
            Text(
                "Bloqueio e criptografia rodam juntos: dentro da mesma VPN, os pacotes dos apps bloqueados são descartados e os dos outros são cifrados com WireGuard. " +
                    "Você precisa de um servidor WireGuard (VPS seu ou provedor). O que ele enxerga é todo o seu tráfego, então escolha um de confiança.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showPaste) {
        AlertDialog(
            onDismissRequest = { showPaste = false },
            title = { Text("Colar configuração") },
            text = {
                OutlinedTextField(
                    value = pasteText,
                    onValueChange = { pasteText = it },
                    placeholder = { Text("[Interface]\nPrivateKey = …") },
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showPaste = false
                    saveConfig(ctx, pasteText)
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { showPaste = false }) { Text("Cancelar") } }
        )
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remover configuração?") },
            text = { Text("A chave e os dados do servidor serão apagados deste aparelho.") },
            confirmButton = {
                TextButton(onClick = { Prefs.setTunnelConfig(null); confirmRemove = false }) { Text("Remover") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancelar") } }
        )
    }
}

/** Duas consultas DNS feitas direto pelo túnel: ao DNS da configuração e ao OpenDNS (revela o IP de saída). */
private suspend fun runTunnelTests(dnsList: List<String>): List<Pair<Boolean, String>> =
    withContext(Dispatchers.IO) {
        val t = TunnelHolder.current
            ?: return@withContext listOf(false to "O túnel não está em execução. Ligue o bloqueio na tela Início.")
        val out = ArrayList<Pair<Boolean, String>>()
        val dns = dnsList.firstOrNull { !it.contains(':') } ?: "1.1.1.1"
        val r1 = t.dnsProbe(dns, "example.com")
        out.add(
            r1.ok to (if (r1.ok) "DNS do túnel ($dns): example.com → ${r1.detail} (${r1.ms} ms)"
            else "DNS do túnel ($dns): ${r1.detail}")
        )
        val r2 = t.dnsProbe("208.67.222.222", "myip.opendns.com")
        out.add(
            r2.ok to (if (r2.ok) "Saída para a internet: seu IP visto de fora é ${r2.detail} (${r2.ms} ms)"
            else "Saída para a internet: ${r2.detail}")
        )
        out
    }

private fun saveConfig(ctx: Context, text: String) {
    try {
        WgConfig.parse(text)
    } catch (e: IllegalArgumentException) {
        toast(ctx, e.message ?: "Configuração inválida")
        return
    }
    Prefs.setTunnelConfig(text)
    Prefs.setTunnelEnabled(true)
    toast(ctx, "Configuração salva")
}

private fun toast(ctx: Context, msg: String) {
    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
}

private fun ago(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s < 60) "$s s" else "${s / 60} min ${s % 60} s"
}

fun formatBytes(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format(java.util.Locale("pt", "BR"), "%.1f KB", n / 1024.0)
    n < 1024L * 1024 * 1024 -> String.format(java.util.Locale("pt", "BR"), "%.1f MB", n / 1048576.0)
    else -> String.format(java.util.Locale("pt", "BR"), "%.2f GB", n / 1073741824.0)
}
