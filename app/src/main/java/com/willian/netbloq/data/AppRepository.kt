package com.willian.netbloq.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Lista os apps instalados que podem usar internet. */
object AppRepository {
    @Volatile
    private var cache: List<AppEntry>? = null
    private val labels = ConcurrentHashMap<String, String>()

    fun invalidate() {
        cache = null
    }

    fun labelOf(pkg: String): String = labels[pkg] ?: pkg

    suspend fun load(ctx: Context, force: Boolean = false): List<AppEntry> =
        withContext(Dispatchers.IO) {
            if (force) invalidate()
            loadSync(ctx)
        }

    fun loadSync(ctx: Context): List<AppEntry> {
        cache?.let { return it }
        val pm = ctx.packageManager
        val self = ctx.packageName
        val infos: List<PackageInfo> = try {
            pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        } catch (e: Exception) {
            emptyList()
        }
        val list = ArrayList<AppEntry>()
        for (pi in infos) {
            val ai = pi.applicationInfo ?: continue
            if (pi.packageName == self) continue
            val wantsNet = pi.requestedPermissions?.contains("android.permission.INTERNET") == true
            if (!wantsNet) continue
            val label = try {
                pm.getApplicationLabel(ai).toString()
            } catch (e: Exception) {
                pi.packageName
            }
            labels[pi.packageName] = label
            list.add(AppEntry(pi.packageName, label, isSystem(ai)))
        }
        list.sortBy { it.label.lowercase() }
        cache = list
        return list
    }

    /** App de fábrica que nunca foi atualizado pela loja. */
    private fun isSystem(ai: ApplicationInfo): Boolean =
        (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
            (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
}

/** Cache de ícones para a lista de apps. */
object IconCache {
    private val cache = LruCache<String, ImageBitmap>(400)

    fun get(pkg: String): ImageBitmap? = cache.get(pkg)

    fun load(ctx: Context, pkg: String, sizePx: Int): ImageBitmap? {
        cache.get(pkg)?.let { return it }
        return try {
            val d: Drawable = ctx.packageManager.getApplicationIcon(pkg)
            val bmp = d.toBitmap(sizePx, sizePx).asImageBitmap()
            cache.put(pkg, bmp)
            bmp
        } catch (e: Exception) {
            null
        }
    }
}
