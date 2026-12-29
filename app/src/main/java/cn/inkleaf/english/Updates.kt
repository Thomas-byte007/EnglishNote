package cn.inkleaf.english

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.ProgressBar
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

private const val REPO = "Thomas-byte007/EnglishNote"
private const val MIRROR = "https://gitee.com/a-love-letter-in-response/english-note-updates/raw/main/"
internal data class Release(val name: String, val code: Int, val url: String, val sha: String, val size: Long, val notes: String)

internal fun findUpdate(json: String, installed: Int): Release? {
    val root = JsonParser.parseString(json).asJsonObject
    val tag = root["tag_name"].asString
    val name = tag.removePrefix("v")
    require(tag.matches(Regex("v[0-9]+\\.[0-9]+\\.[0-9]+")))
    val asset = root["assets"].asJsonArray.map { it.asJsonObject }.single {
        it["name"].asString.matches(Regex("EnglishNote-$name-[0-9]+\\.apk"))
    }
    val file = asset["name"].asString
    val code = file.substringAfterLast('-').substringBefore('.').toInt()
    if (code <= installed) return null
    val url = "https://github.com/$REPO/releases/download/$tag/$file"
    require(asset["browser_download_url"].asString == url)
    val hash = asset["digest"].asString
    require(hash.matches(Regex("sha256:[a-f0-9]{64}")))
    val size = asset["size"].asLong
    require(size in 1..104857600L)
    return Release(name, code, url, hash.substringAfter(':'), size,
        root["body"]?.takeUnless { it.isJsonNull }?.asString.orEmpty().take(1200))
}

@Suppress("DEPRECATION")
class Updates(private val activity: MainActivity) {
    private val pm = activity.packageManager
    private val installed = pm.getPackageInfo(activity.packageName, PackageManager.GET_SIGNATURES)
    val version get() = installed.versionName
    private val prefs = activity.getSharedPreferences("updates", 0)
    private var checking = false
    private var downloading = false
    private var pending: File? = null
    private var offer: Release? = null

    fun resume() {
        pending?.let {
            pending = null
            if (pm.canRequestPackageInstalls()) install(it)
            else activity.message("请允许安装来自英语笔记的应用后重试")
            return
        }
        offer?.let { show(it); return }
        if (System.currentTimeMillis() - prefs.getLong("checked", 0) >= 6 * 3600_000L) check(false)
    }

    private fun <T> fetch(address: String, read: (java.io.InputStream) -> T): T {
        val connection = URL(address).openConnection() as HttpsURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 20000
        connection.setRequestProperty("User-Agent", "EnglishNote/$version")
        try {
            check(connection.responseCode == 200)
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    fun check(manual: Boolean) {
        if (checking || downloading) {
            if (manual) activity.message("正在处理更新")
            return
        }
        checking = true
        if (manual) activity.message("正在检查更新")
        activity.lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    latest()
                }
            }
            checking = false
            result.onFailure {
                if (manual) activity.message("检查失败，请检查网络后重试")
            }.onSuccess { release ->
                prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
                if (release == null) {
                    if (manual) activity.message("已是最新版本")
                } else if (manual || prefs.getInt("skip", 0) != release.code) {
                    offer = release
                    if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) show(release)
                }
            }
        }
    }

    private fun latest(): Release? {
        fun read(address: String) = fetch(address) {
            findUpdate(it.bufferedReader().readText(), installed.versionCode)
        }
        return try {
            read("https://api.github.com/repos/$REPO/releases/latest")
        } catch (_: Exception) {
            read(MIRROR + "latest.json")
        }
    }

    private fun show(release: Release) {
        offer = null
        MaterialAlertDialogBuilder(activity)
            .setTitle("发现新版本 ${release.name}")
            .setMessage("当前版本 $version  ·  %.1f MB\n\n%s".format(
                release.size / 1048576.0, release.notes.ifBlank { "下载后请在系统安装界面确认更新。" }))
            .setNegativeButton("稍后", null)
            .setNeutralButton("跳过此版") { _, _ -> prefs.edit().putInt("skip", release.code).apply() }
            .setPositiveButton("下载更新") { _, _ -> download(release) }.show()
    }

    private fun download(release: Release) {
        downloading = true
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
        val dialog = MaterialAlertDialogBuilder(activity).setTitle("正在下载更新")
            .setView(progress).setCancelable(false).setNegativeButton("取消", null).show()
        val job = activity.lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val folder = File(activity.cacheDir, "updates").apply { mkdirs() }
                    val apk = File(folder, "update.apk")
                    fun receive(address: String) {
                        val digest = MessageDigest.getInstance("SHA-256")
                        fetch(address) { input ->
                            apk.outputStream().use { out ->
                                val buffer = ByteArray(65536)
                                var total = 0L
                                while (true) {
                                    ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    check(total <= release.size)
                                    out.write(buffer, 0, count)
                                    digest.update(buffer, 0, count)
                                    val percent = (total * 100 / release.size).toInt()
                                    progress.post { progress.progress = percent }
                                }
                                check(total == release.size)
                            }
                        }
                        check(digest.digest().joinToString("") { "%02x".format(it) } == release.sha)
                    }
                    try {
                        receive(release.url)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        progress.post { progress.progress = 0 }
                        receive(MIRROR + release.url.substringAfterLast('/'))
                    }
                    val info = checkNotNull(pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES))
                    check(info.packageName == activity.packageName && info.versionCode == release.code &&
                        info.versionName == release.name && info.signatures.contentEquals(installed.signatures))
                    apk
                }
                install(file)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                activity.message("下载或校验失败，请在更多中重新检查更新")
            } finally {
                downloading = false
                dialog.dismiss()
            }
        }
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).setOnClickListener { job.cancel() }
    }

    private fun install(file: File) {
        if (!pm.canRequestPackageInstalls()) {
            MaterialAlertDialogBuilder(activity).setTitle("允许安装更新")
                .setMessage("请在系统设置中允许英语笔记安装应用，返回后确认安装。")
                .setNegativeButton("取消", null)
                .setPositiveButton("前往设置") { _, _ ->
                    pending = file
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${activity.packageName}")))
                }.show()
            return
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
        activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
