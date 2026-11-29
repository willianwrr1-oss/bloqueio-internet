package com.willian.netbloq.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SignalCellularOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.willian.netbloq.data.AppEntry
import com.willian.netbloq.data.AppRepository
import com.willian.netbloq.data.AppRule
import com.willian.netbloq.data.FirewallMode
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.data.TunnelScope
import kotlinx.coroutines.launch

private enum class Filter { ALL, MARKED, FREE }

@Composable
fun AppsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rules by Prefs.rules.collectAsState()
    val mode by Prefs.mode.collectAsState()
    val showSystem by Prefs.showSystem.collectAsState()
    val tunnelOn by Prefs.tunnelEnabled.collectAsState()
    val tunnelScope by Prefs.tunnelScope.collectAsState()
    val tunnelApps by Prefs.tunnelApps.collectAsState()
    val showLock = tunnelOn && tunnelScope == TunnelScope.SELECTED

    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { apps = AppRepository.load(ctx) }

    val visible by remember(apps, query, filter, showSystem, rules) {
        derivedStateOf {
            val q = query.trim().lowercase()
            (apps ?: emptyList()).filter { a ->
                (showSystem || !a.isSystem || rules.containsKey(a.pkg)) &&
                    (q.isEmpty() || a.label.lowercase().contains(q) || a.pkg.lowercase().contains(q)) &&
                    when (filter) {
                        Filter.ALL -> true
                        Filter.MARKED -> rules.containsKey(a.pkg)
                        Filter.FREE -> !rules.containsKey(a.pkg)
                    }
            }
        }
    }

    val allowMode = mode == FirewallMode.ALLOW_SELECTED

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Aplicativos",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (allowMode) "Marque os que PODEM usar internet" else "Marque os que ficam SEM internet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Mais opções")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Marcar todos da lista") },
                        onClick = {
                            menu = false
                            Prefs.setMany(visible.map { it.pkg }, AppRule(true, true))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Desmarcar todos da lista") },
                        onClick = {
                            menu = false
                            Prefs.setMany(visible.map { it.pkg }, AppRule(false, false))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Atualizar lista de apps") },
                        onClick = {
                            menu = false
                            scope.launch {
                                apps = null
                                apps = AppRepository.load(ctx, force = true)
                            }
                        }
                    )
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("Buscar por nome ou pacote") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Limpar busca")
                    }
                }
            },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = filter == Filter.ALL,
                onClick = { filter = Filter.ALL },
                label = { Text("Todos") }
            )
            FilterChip(
                selected = filter == Filter.MARKED,
                onClick = { filter = Filter.MARKED },
                label = { Text("Marcados (${rules.size})") }
            )
            FilterChip(
                selected = filter == Filter.FREE,
                onClick = { filter = Filter.FREE },
                label = { Text("Não marcados") }
            )
            FilterChip(
                selected = showSystem,
                onClick = { Prefs.setShowSystem(!showSystem) },
                label = { Text("Apps do sistema") }
            )
        }

        Spacer(Modifier.size(8.dp))

        val list = apps
        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            visible.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Nenhum app encontrado",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, bottom = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(visible, key = { it.pkg }) { app ->
                    val rule = rules[app.pkg] ?: AppRule(false, false)
                    AppRow(
                        app = app,
                        rule = rule,
                        allowMode = allowMode,
                        showLock = showLock,
                        inTunnel = app.pkg in tunnelApps,
                        onLock = { Prefs.toggleTunnelApp(app.pkg) },
                        onBoth = { Prefs.setRule(app.pkg, if (rule.any) AppRule(false, false) else AppRule(true, true)) },
                        onWifi = { Prefs.setRule(app.pkg, rule.copy(wifi = !rule.wifi)) },
                        onMobile = { Prefs.setRule(app.pkg, rule.copy(mobile = !rule.mobile)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: AppEntry,
    rule: AppRule,
    allowMode: Boolean,
    showLock: Boolean,
    inTunnel: Boolean,
    onLock: () -> Unit,
    onBoth: () -> Unit,
    onWifi: () -> Unit,
    onMobile: () -> Unit
) {
    // "Sem internet" nessa rede?
    val offWifi = if (allowMode) !rule.wifi else rule.wifi
    val offMobile = if (allowMode) !rule.mobile else rule.mobile

    val status = when {
        offWifi && offMobile -> "Sem internet"
        offWifi -> "Sem internet no Wi-Fi"
        offMobile -> "Sem internet nos dados móveis"
        else -> "Com internet"
    }
    val statusColor =
        if (offWifi || offMobile) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant

    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onBoth)
    ) {
        Row(
            Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcon(app.pkg, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    app.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColor,
                    maxLines = 1
                )
            }
            if (showLock) {
                IconButton(onClick = onLock) {
                    Icon(
                        imageVector = if (inTunnel) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        contentDescription = if (inTunnel) "Passa pelo túnel" else "Fora do túnel",
                        tint = if (inTunnel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                }
            }
            NetToggle(offWifi, Icons.Filled.WifiOff, Icons.Filled.Wifi, "Wi-Fi", onWifi)
            NetToggle(offMobile, Icons.Filled.SignalCellularOff, Icons.Filled.SignalCellularAlt, "Dados móveis", onMobile)
        }
    }
}

@Composable
private fun NetToggle(
    off: Boolean,
    offIcon: ImageVector,
    onIcon: ImageVector,
    description: String,
    onClick: () -> Unit
) {
    val tint: Color = if (off) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    IconButton(onClick = onClick) {
        Icon(
            imageVector = if (off) offIcon else onIcon,
            contentDescription = description,
            tint = tint
        )
    }
}
