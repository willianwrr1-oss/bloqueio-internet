package com.willian.netbloq.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.willian.netbloq.data.AppRepository
import com.willian.netbloq.data.AppRule
import com.willian.netbloq.data.FirewallMode
import com.willian.netbloq.data.NetType
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.vpn.NetTracker
import com.willian.netbloq.vpn.Status
import com.willian.netbloq.wg.TunnelState
import com.willian.netbloq.wg.TunnelStatus

private fun isMarked(r: AppRule, net: NetType): Boolean = when (net) {
    NetType.WIFI -> r.wifi
    NetType.MOBILE -> r.mobile
    NetType.NONE -> r.any
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onToggle: () -> Unit, onOpenApps: () -> Unit) {
    val running by Status.running.collectAsState()
    val mode by Prefs.mode.collectAsState()
    val rules by Prefs.rules.collectAsState()
    val net by NetTracker.type.collectAsState()
    val total by Prefs.totalBlocked.collectAsState()
    val perApp by Prefs.perApp.collectAsState()
    val tunnelOn by Prefs.tunnelEnabled.collectAsState()
    val tunnelState by TunnelStatus.state.collectAsState()

    val markedNow = rules.values.count { isMarked(it, net) }
    val allowMode = mode == FirewallMode.ALLOW_SELECTED

    val ringColor by animateColorAsState(
        if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        label = "ring"
    )
    val buttonColor by animateColorAsState(
        if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        label = "button"
    )

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            "NetBloq Pro",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
        )

        // ---- Botão principal
        Panel {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .size(190.dp)
                        .clip(CircleShape)
                        .background(ringColor),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(140.dp)
                            .clip(CircleShape)
                            .background(buttonColor)
                            .clickable(onClick = onToggle),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.PowerSettingsNew,
                            contentDescription = if (running) "Desligar bloqueio" else "Ligar bloqueio",
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.surface
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    if (running) "Bloqueio ativo" else "Bloqueio desligado",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    summary(running, allowMode, markedNow, net),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (tunnelOn && running) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (tunnelState) {
                            TunnelState.UP -> "Internet cifrada pelo túnel"
                            TunnelState.CONNECTING -> "Conectando o túnel…"
                            TunnelState.OFF -> "Túnel desligado"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (tunnelState == TunnelState.UP) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.tertiary
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        // ---- Modo
        Panel {
            Text("Modo de bloqueio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !allowMode,
                    onClick = { Prefs.setMode(FirewallMode.BLOCK_SELECTED) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) { Text("Bloquear marcados") }
                SegmentedButton(
                    selected = allowMode,
                    onClick = { Prefs.setMode(FirewallMode.ALLOW_SELECTED) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) { Text("Liberar só marcados") }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (allowMode)
                    "Lista branca: somente os apps marcados têm internet. Todos os outros ficam bloqueados, inclusive os que você instalar depois."
                else
                    "Lista negra: os apps marcados ficam sem internet. Os demais funcionam normalmente.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (allowMode && rules.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Nenhum app liberado ainda: ao ligar, todos os apps ficarão sem internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            TextButton(onClick = onOpenApps) { Text("Escolher aplicativos") }
        }

        // ---- Números
        Panel {
            Text("Resumo", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("Rede atual", NetTracker.label(net))
                Stat(if (allowMode) "Liberados" else "Bloqueados", markedNow.toString())
                Stat("Tentativas barradas", formatCount(total))
            }
            val top = perApp.entries.sortedByDescending { it.value }.take(5)
            if (top.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "Apps que mais tentaram conexão",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(6.dp))
                for ((pkg, n) in top) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIcon(pkg, 28.dp)
                        Spacer(Modifier.size(10.dp))
                        Text(
                            AppRepository.labelOf(pkg),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1
                        )
                        Text(
                            formatCount(n),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Quando um app bloqueado tentar usar a internet, ele aparece aqui.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun summary(running: Boolean, allowMode: Boolean, n: Int, net: NetType): String {
    if (!running) return "Toque no botão para ligar. O Android vai pedir permissão de VPN na primeira vez."
    val rede = NetTracker.label(net)
    return if (allowMode) {
        if (n == 1) "Só 1 app liberado ($rede)" else "Só $n apps liberados ($rede)"
    } else {
        if (n == 0) "Nenhum app bloqueado em $rede" else if (n == 1) "1 app sem internet ($rede)" else "$n apps sem internet ($rede)"
    }
}
