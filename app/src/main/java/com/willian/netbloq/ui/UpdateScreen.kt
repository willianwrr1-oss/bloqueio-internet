package com.willian.netbloq.ui

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willian.netbloq.BuildConfig
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.data.UpdateFreq
import com.willian.netbloq.update.Updater

private val BadgeGreen = Color(0xFF1D9E75)
private val BadgeYellow = Color(0xFFFAC775)

private fun animationsOn(ctx: Context): Boolean = try {
    Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
} catch (e: Exception) {
    true
}

/**
 * Selo de versão nova: círculo verde com "!" amarelo e um halo que pulsa.
 * Sem animação quando o aparelho está com "reduzir animações".
 */
@Composable
fun UpdateBadge(modifier: Modifier = Modifier, size: Dp = 14.dp) {
    val ctx = LocalContext.current
    val animate = remember { animationsOn(ctx) }
    val transition = rememberInfiniteTransition(label = "pulso")
    val pulse = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "halo"
    ).value
    val p = if (animate) pulse else 0f

    Box(modifier.size(size * 2), contentAlignment = Alignment.Center) {
        if (animate) {
            Box(
                Modifier
                    .size(size * (1f + p))
                    .alpha(0.55f * (1f - p))
                    .background(BadgeGreen, CircleShape)
            )
        }
        Box(
            Modifier
                .size(size)
                .background(BadgeGreen, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "!",
                color = BadgeYellow,
                fontSize = (size.value * 0.72f).sp,
                lineHeight = (size.value * 0.9f).sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Linha "Update" que aparece em Ajustes. */
@Composable
fun UpdateEntryRow(onClick: () -> Unit) {
    val info by Updater.info.collectAsState()
    val show by Updater.showBadge.collectAsState(false)
    Panel {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(44.dp)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                if (show) {
                    UpdateBadge(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 12.dp, y = (-12).dp)
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text("Update", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                val i = info
                Text(
                    if (show && i != null) "Nova versão ${i.versionName} disponível"
                    else "Versão instalada ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (show) BadgeGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (show) FontWeight.SemiBold else FontWeight.Normal
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun UpdateScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val info by Updater.info.collectAsState()
    val checking by Updater.checking.collectAsState()
    val checkError by Updater.checkError.collectAsState()
    val downloading by Updater.downloading.collectAsState()
    val progress by Updater.progress.collectAsState()
    val downloadError by Updater.downloadError.collectAsState()
    val notice by Updater.notice.collectAsState()
    val ready by Updater.readyToInstall.collectAsState()
    val lastCheck by Prefs.updateLastCheck.collectAsState()
    val ignored by Prefs.updateIgnored.collectAsState()
    val freq by Prefs.updateFreq.collectAsState()
    val hour by Prefs.updateHour.collectAsState()
    val minute by Prefs.updateMinute.collectAsState()
    var notNow by rememberSaveable { mutableStateOf(false) }

    val found = info
    val hasNew = Updater.hasNew(found)

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
            }
            Text(
                "Update",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
        }

        // Versão instalada e verificação manual
        Panel {
            Text("Versão instalada", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Text(
                "NetBloq Pro ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Código ${BuildConfig.VERSION_CODE} · compilado em ${BuildConfig.BUILD_DATE}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Última verificação: " + if (lastCheck == 0L) "nunca" else Updater.fmtDateTime(lastCheck),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = { notNow = false; Updater.check() }, enabled = !checking && !downloading) {
                if (checking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                    Text("Verificando…")
                } else {
                    Text("Verificar agora")
                }
            }
            val err = checkError
            if (err != null) {
                Spacer(Modifier.height(8.dp))
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else if (found != null && !hasNew && lastCheck > 0L) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Você está com a versão mais recente.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BadgeGreen,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Versão nova
        if (found != null && hasNew && (!notNow || downloading || ready)) {
            val isIgnored = ignored == found.versionCode
            Panel {
                Text(
                    "Nova versão ${found.versionName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Publicada em ${Updater.fmtPublished(found.publishedAt)} · ${Updater.fmtSize(found.size)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val notes = Updater.cleanNotes(found.notes)
                if (notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Novidades", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(notes, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))

                if (isIgnored) {
                    Text(
                        "Você mandou ignorar esta versão, por isso o selo está desligado.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { Prefs.setUpdateIgnored(0L) }) { Text("Voltar a avisar") }
                }

                val prog = progress
                if (downloading) {
                    val done = prog?.first ?: 0L
                    val total = prog?.second ?: 0L
                    if (total > 0L) {
                        LinearProgressIndicator(
                            progress = { (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))
                    val pct = if (total > 0L) " (${(done * 100L / total).coerceIn(0L, 100L)}%)" else ""
                    Text(
                        "Baixando… ${Updater.fmtSize(done)}" + (if (total > 0L) " de ${Updater.fmtSize(total)}" else "") + pct,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { Updater.startUpdate(ctx) }) { Text("Atualizar agora") }
                        TextButton(onClick = { notNow = true }) { Text("Agora não") }
                    }
                    if (!isIgnored) {
                        TextButton(onClick = { Prefs.setUpdateIgnored(found.versionCode); notNow = true }) {
                            Text("Ignorar esta versão")
                        }
                    }
                }

                val n = notice
                if (n != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
                if (ready && !downloading) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Download concluído e conferido. Se o instalador do Android não abriu, toque em Instalar.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { Updater.openInstaller(ctx) }) { Text("Instalar") }
                }
                val de = downloadError
                if (de != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(de, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { openInBrowser(ctx, found.apkUrl) }) { Text("Baixar pelo navegador") }
                }
            }
        }

        // Busca automática
        Panel {
            Text("Busca automática", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            val options = listOf(
                UpdateFreq.MANUAL to "Só quando eu pedir",
                UpdateFreq.OPEN to "Sempre que abrir o app",
                UpdateFreq.DAILY to "Uma vez por dia",
                UpdateFreq.WEEKLY to "Uma vez por semana"
            )
            for ((f, label) in options) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { Prefs.setUpdateFreq(f) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = freq == f, onClick = { Prefs.setUpdateFreq(f) })
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (freq == UpdateFreq.DAILY || freq == UpdateFreq.WEEKLY) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Horário", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                    TextButton(onClick = {
                        TimePickerDialog(ctx, { _, h, m -> Prefs.setUpdateTime(h, m) }, hour, minute, true).show()
                    }) { Text("%02d:%02d".format(hour, minute)) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "A busca programada roda com o app aberto ou quando ele volta ao primeiro plano. " +
                    "Nada é baixado nem instalado sem você tocar em Atualizar agora.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Panel {
            Text("Bom saber", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(4.dp))
            Text(
                "A atualização entra por cima do app instalado e mantém seus dados, porque todas as versões usam a mesma chave de assinatura. " +
                    "O Android sempre pede a confirmação final da instalação, e o arquivo baixado é apagado na abertura seguinte do app. " +
                    "Versões instaladas antes da 1.2.0 não têm o download dentro do app: instale a 1.2.0 ou mais nova manualmente uma vez. " +
                    "Na Pasta Segura o NetBloq é uma cópia separada: atualize lá também.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

private fun openInBrowser(ctx: Context, url: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
    }
}
