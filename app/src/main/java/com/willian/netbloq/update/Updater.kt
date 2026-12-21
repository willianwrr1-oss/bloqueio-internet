package com.willian.netbloq.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.willian.netbloq.BuildConfig
import com.willian.netbloq.data.Prefs
import com.willian.netbloq.data.UpdateFreq
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLException

class UpdateException(message: String) : Exception(message)

/** Dados da Release mais recente do GitHub. */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Long,
    val publishedAt: String,
    val notes: String,
    val apkUrl: String,
    val size: Long
)

/**
 * Atualização pelo GitHub Releases.
 *
 * A tag da Release tem o formato v<versionName>-<versionCode> (ex.: v1.2.0-29512345).
 * O app compara o número depois do hífen com o versionCode instalado.
 * Nada é baixado nem instalado sem o toque em "Atualizar agora".
 */
object Updater {
    /** Repositório fixo no código (precisa ser público). */
    const val REPO = "willianwrr1-oss/bloqueio-internet"
    private const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    const val APK_NAME = "NetBloqPro.apk"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val info = MutableStateFlow<UpdateInfo?>(null)
    val checking = MutableStateFlow(false)
    val checkError = MutableStateFlow<String?>(null)

    val downloading = MutableStateFlow(false)
    /** Bytes baixados e total (total 0 = desconhecido). */
    val progress = MutableStateFlow<Pair<Long, Long>?>(null)
    val downloadError = MutableStateFlow<String?>(null)
    val notice = MutableStateFlow<String?>(null)
    val readyToInstall = MutableStateFlow(false)

    /** Selo: há versão nova e o usuário não mandou ignorar essa versão. */
    val showBadge: Flow<Boolean> = combine(info, Prefs.updateIgnored) { i, ignored ->
        i != null && i.versionCode > installedCode() && i.versionCode != ignored
    }

    private var lastAttempt = 0L
    private var downloaded: File? = null

    private fun installedCode(): Long = BuildConfig.VERSION_CODE.toLong()

    fun hasNew(i: UpdateInfo?): Boolean = i != null && i.versionCode > installedCode()

    /** Recupera o último resultado guardado. */
    fun restore() {
        val j = Prefs.updateInfoJson.value
        if (j != null) info.value = decode(j)
    }

    /**
     * Apaga o APK baixado (cache/update). Chamado toda vez que o app abre: o Android não deixa
     * apagar durante a instalação, então a limpeza acontece na abertura seguinte, valendo tanto
     * para instalação concluída quanto para desistência. Não apaga com download em andamento
     * nem enquanto o botão "Instalar" ainda está à espera do toque.
     */
    fun cleanup(ctx: Context) {
        if (downloading.value || readyToInstall.value) return
        try {
            File(ctx.cacheDir, "update").deleteRecursively()
        } catch (e: Exception) {
        }
    }

    // ------------------------------------------------------------ verificação

    fun check() {
        if (!checking.compareAndSet(false, true)) return
        checkError.value = null
        lastAttempt = System.currentTimeMillis()
        scope.launch {
            try {
                val found = fetchLatest()
                info.value = found
                Prefs.setUpdateInfoJson(encode(found))
                Prefs.setUpdateLastCheck(System.currentTimeMillis())
            } catch (e: Exception) {
                checkError.value = humanize(e)
            } finally {
                checking.value = false
            }
        }
    }

    /** Chamado quando o app abre ou volta ao primeiro plano. */
    fun autoCheck() {
        val now = System.currentTimeMillis()
        if (checking.value || downloading.value) return
        if (now - lastAttempt < 5 * 60_000L) return
        val last = Prefs.updateLastCheck.value
        val due = when (Prefs.updateFreq.value) {
            UpdateFreq.MANUAL -> false
            UpdateFreq.OPEN -> true
            UpdateFreq.DAILY -> last < lastScheduledMoment(now)
            UpdateFreq.WEEKLY ->
                last == 0L || (now - last >= 7 * DAY - 5 * 60_000L && now >= todayAtChosenTime(now))
        }
        if (due) check()
    }

    private const val DAY = 24L * 60L * 60_000L

    private fun todayAtChosenTime(now: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, Prefs.updateHour.value)
        c.set(Calendar.MINUTE, Prefs.updateMinute.value)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** Último horário programado que já passou (hoje no horário escolhido, ou ontem). */
    private fun lastScheduledMoment(now: Long): Long {
        val t = todayAtChosenTime(now)
        return if (t <= now) t else t - DAY
    }

    private fun fetchLatest(): UpdateInfo {
        val conn = URL(API_LATEST).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            conn.setRequestProperty("User-Agent", "NetBloqPro-Update")
            val code = conn.responseCode
            when (code) {
                200 -> {}
                404 -> throw UpdateException(
                    "Nenhuma Release encontrada (erro 404). Confira se o repositório é público e se já existe uma Release publicada."
                )
                403, 429 -> throw UpdateException(
                    "O GitHub limitou as consultas por enquanto (erro $code). Tente de novo mais tarde."
                )
                else -> throw UpdateException("O GitHub respondeu com erro $code.")
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            return parseRelease(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRelease(text: String): UpdateInfo {
        val o = JSONObject(text)
        val tag = o.optString("tag_name")
        val m = Regex("^v?(.+)-(\\d+)$").find(tag)
            ?: throw UpdateException("A tag \"$tag\" não está no formato v<versão>-<código>.")
        val name = m.groupValues[1]
        val code = m.groupValues[2].toLongOrNull()
            ?: throw UpdateException("Código de versão inválido na tag \"$tag\".")

        val assets = o.optJSONArray("assets")
        var url: String? = null
        var size = 0L
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val n = a.optString("name")
                if (n == APK_NAME || (url == null && n.endsWith(".apk", ignoreCase = true))) {
                    url = a.optString("browser_download_url")
                    size = a.optLong("size", 0L)
                    if (n == APK_NAME) break
                }
            }
        }
        if (url.isNullOrBlank()) throw UpdateException("A Release $tag não tem um arquivo .apk anexado.")
        return UpdateInfo(
            versionName = name,
            versionCode = code,
            publishedAt = o.optString("published_at"),
            notes = o.optString("body"),
            apkUrl = url,
            size = size
        )
    }

    // ------------------------------------------------------- download e instalação

    /** "Atualizar agora": baixa dentro do app, confere e abre o instalador do Android. */
    fun startUpdate(ctx: Context) {
        val found = info.value ?: return
        if (downloading.value) return
        val app = ctx.applicationContext

        if (!app.packageManager.canRequestPackageInstalls()) {
            notice.value = "Para atualizar dentro do app, ative \"Permitir desta fonte\" para o NetBloq Pro, " +
                "volte e toque em Atualizar agora de novo."
            try {
                val i = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + app.packageName)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(i)
            } catch (e: Exception) {
                notice.value = "Abra Ajustes do Android > Apps > NetBloq Pro > Instalar apps desconhecidos " +
                    "e permita. Depois toque em Atualizar agora de novo."
            }
            return
        }

        // Impede dois downloads ao mesmo tempo.
        if (!downloading.compareAndSet(false, true)) return
        notice.value = null
        downloadError.value = null
        readyToInstall.value = false
        progress.value = 0L to found.size
        scope.launch {
            try {
                val f = download(app, found)
                verify(app, f)
                downloaded = f
                readyToInstall.value = true
                withContext(Dispatchers.Main) { openInstaller(app) }
            } catch (e: Exception) {
                // Arquivo recusado ou incompleto: não deixa lixo no cache.
                try {
                    File(app.cacheDir, "update").deleteRecursively()
                } catch (x: Exception) {
                }
                downloaded = null
                readyToInstall.value = false
                downloadError.value = humanize(e)
            } finally {
                downloading.value = false
                progress.value = null
            }
        }
    }

    /** Abre o instalador de novo (se o Android não deixou abrir sozinho). */
    fun openInstaller(ctx: Context) {
        val f = downloaded ?: File(ctx.cacheDir, "update/$APK_NAME")
        if (!f.exists()) {
            downloadError.value = "O arquivo baixado não existe mais. Toque em Atualizar agora para baixar de novo."
            readyToInstall.value = false
            return
        }
        try {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".updates", f)
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (e: Exception) {
            downloadError.value = "Não foi possível abrir o instalador: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun download(ctx: Context, found: UpdateInfo): File {
        val dir = File(ctx.cacheDir, "update")
        dir.deleteRecursively()
        dir.mkdirs()
        val out = File(dir, APK_NAME)

        // O GitHub redireciona o download para outro domínio: seguimos à mão, só por https.
        val conn = openFollowingRedirects(found.apkUrl)

        try {
            val total = if (conn.contentLengthLong > 0) conn.contentLengthLong else found.size
            var done = 0L
            var lastEmit = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 250L) {
                            lastEmit = now
                            progress.value = done to total
                        }
                    }
                }
            }
            progress.value = done to total
        } finally {
            conn.disconnect()
        }

        if (found.size > 0 && out.length() != found.size) {
            throw UpdateException("Download incompleto (${out.length()} de ${found.size} bytes). Tente de novo.")
        }
        if (out.length() < 500_000L) throw UpdateException("O arquivo baixado é pequeno demais para ser o app.")
        return out
    }

    private fun openFollowingRedirects(first: String): HttpURLConnection {
        var url = first
        var hops = 0
        while (true) {
            if (!url.startsWith("https://")) throw UpdateException("Endereço de download sem https: recusado.")
            val c = URL(url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "NetBloqPro-Update")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw UpdateException("Redirecionamento sem destino (erro $code).")
                hops++
                if (hops > 6) throw UpdateException("Redirecionamentos demais ao baixar.")
                url = URL(URL(url), loc).toString()
                continue
            }
            if (code != 200) {
                c.disconnect()
                throw UpdateException("O GitHub respondeu com erro $code ao baixar o APK.")
            }
            return c
        }
    }

    /** Confere pacote, versão e assinatura antes de chamar o instalador. */
    private fun verify(ctx: Context, f: File) {
        val pm = ctx.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val archive = pm.getPackageArchiveInfo(f.path, flags)
            ?: throw UpdateException("O arquivo baixado não é um APK válido.")
        if (archive.packageName != ctx.packageName) {
            throw UpdateException("O APK baixado é de outro aplicativo (${archive.packageName}).")
        }
        val newCode = archive.longVersionCode
        if (newCode <= installedCode()) {
            throw UpdateException("O APK baixado (código $newCode) não é mais novo que o instalado (código ${installedCode()}).")
        }
        val mine = signers(pm.getPackageInfo(ctx.packageName, flags))
        val theirs = signers(archive)
        if (mine != null && theirs != null && mine != theirs) {
            throw UpdateException(
                "A assinatura do APK novo é diferente da instalada. O Android recusaria a atualização por cima; " +
                    "só seria possível desinstalando e instalando de novo (isso apaga os ajustes)."
            )
        }
    }

    private fun signers(pi: PackageInfo): Set<String>? {
        val s = pi.signingInfo ?: return null
        val list = s.apkContentsSigners ?: return null
        if (list.isEmpty()) return null
        val md = MessageDigest.getInstance("SHA-256")
        return list.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    // ------------------------------------------------------------------- apoio

    private fun humanize(e: Exception): String = when (e) {
        is UpdateException -> e.message ?: "Erro desconhecido."
        is UnknownHostException, is ConnectException, is SocketTimeoutException, is SSLException ->
            "Sem conexão com o GitHub. Confira a internet. Se o bloqueio do NetBloq estiver ligado, sem túnel e " +
                "sem nenhum app marcado, o próprio NetBloq fica sem internet: desligue o bloqueio na tela Início " +
                "e tente de novo."
        is IOException -> "Falha de rede ou de gravação: ${e.message ?: e.javaClass.simpleName}"
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun encode(i: UpdateInfo): String {
        val o = JSONObject()
        o.put("n", i.versionName)
        o.put("c", i.versionCode)
        o.put("p", i.publishedAt)
        o.put("b", i.notes)
        o.put("u", i.apkUrl)
        o.put("s", i.size)
        return o.toString()
    }

    private fun decode(s: String): UpdateInfo? = try {
        val o = JSONObject(s)
        UpdateInfo(
            versionName = o.getString("n"),
            versionCode = o.getLong("c"),
            publishedAt = o.optString("p"),
            notes = o.optString("b"),
            apkUrl = o.getString("u"),
            size = o.optLong("s", 0L)
        )
    } catch (e: Exception) {
        null
    }

    // Formatação para a tela

    fun fmtDateTime(ms: Long): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(ms))

    fun fmtPublished(iso: String): String {
        return try {
            val p = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            p.timeZone = TimeZone.getTimeZone("UTC")
            val d = p.parse(iso) ?: return iso
            SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).format(d)
        } catch (e: Exception) {
            iso
        }
    }

    fun fmtSize(bytes: Long): String =
        if (bytes <= 0) "tamanho desconhecido"
        else String.format(Locale("pt", "BR"), "%.1f MB", bytes / 1_048_576.0)

    /** Novidades sem a linha técnica "versionCode: N". */
    fun cleanNotes(raw: String): String =
        raw.lines().filterNot { it.trim().startsWith("versionCode:", ignoreCase = true) }
            .joinToString("\n").trim()
}
