package com.kendi.iptvtv.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.kendi.iptvtv.ui.friendly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val notes: String,
    val apkUrl: String,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class ReadyToInstall(val info: UpdateInfo, val file: File) : UpdateState
    data class Error(val message: String) : UpdateState
}

/**
 * GitHub Releases üzerinden güncelleme denetler, APK'yı indirir ve Android yükleyicisini açar.
 * Android, kullanıcı onayı olmadan kurulum yapılmasına izin vermez; son adımda "Yükle" onayı istenir.
 */
object Updater {
    private const val BASE = "https://github.com/alibaranbey/iptv-tv/releases/latest/download/"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    private var lastAutoCheck = 0L

    /** Ana sayfa her göründüğünde çağrılır; son denetimden 30 dakika geçtiyse yeniden denetler. */
    fun checkIfDue(context: Context, http: OkHttpClient) {
        val now = System.currentTimeMillis()
        if (now - lastAutoCheck < 30 * 60 * 1000L) return
        lastAutoCheck = now
        check(context, http)
    }

    fun currentVersionCode(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    fun currentVersionName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"

    fun check(context: Context, http: OkHttpClient) {
        val app = context.applicationContext
        val s = _state.value
        if (s is UpdateState.Checking || s is UpdateState.Downloading || s is UpdateState.ReadyToInstall) return
        _state.value = UpdateState.Checking
        scope.launch {
            _state.value = try {
                val text = withContext(Dispatchers.IO) {
                    val req = Request.Builder()
                        .url(BASE + "version.json")
                        .header("Cache-Control", "no-cache")
                        .build()
                    http.newCall(req).execute().use { resp ->
                        if (resp.code == 404) return@withContext null
                        if (!resp.isSuccessful) throw IOException("Güncelleme sunucusu yanıt vermedi (HTTP ${resp.code}).")
                        resp.body?.string()
                    }
                }
                if (text.isNullOrBlank()) {
                    UpdateState.UpToDate
                } else {
                    val o = JSONObject(text)
                    val info = UpdateInfo(
                        versionCode = o.optLong("versionCode", 0),
                        versionName = o.optString("versionName", ""),
                        notes = o.optString("notes", ""),
                        apkUrl = BASE + o.optString("apk", "IptvTV.apk"),
                    )
                    if (info.versionCode > currentVersionCode(app)) UpdateState.Available(info) else UpdateState.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateState.Error(e.friendly())
            }
        }
    }

    fun download(context: Context, http: OkHttpClient, info: UpdateInfo) {
        val app = context.applicationContext
        if (_state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Downloading(info, 0f)
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                    val out = File(dir, "update.apk")
                    val req = Request.Builder().url(info.apkUrl).build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("İndirme başarısız (HTTP ${resp.code}).")
                        val body = resp.body ?: throw IOException("Sunucu boş yanıt döndü.")
                        val total = body.contentLength()
                        body.byteStream().use { input ->
                            out.outputStream().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var done = 0L
                                var lastEmit = 0L
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    done += read
                                    if (total > 0 && done - lastEmit >= 256 * 1024) {
                                        lastEmit = done
                                        _state.value = UpdateState.Downloading(info, done.toFloat() / total)
                                    }
                                }
                            }
                        }
                    }
                    out
                }
                _state.value = UpdateState.ReadyToInstall(info, file)
                install(app, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UpdateState.Error(e.friendly())
            }
        }
    }

    /** Android yükleyicisini açar. İzin yoksa önce izin ekranına yönlendirir. */
    fun install(context: Context, file: File) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !app.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                app,
                "IPTV TV'nin uygulama yüklemesine izin verin, sonra tekrar \"Yükle\"ye basın.",
                Toast.LENGTH_LONG,
            ).show()
            try {
                app.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(
                    app,
                    "Ayarlar > Güvenlik ve kısıtlamalar > Bilinmeyen kaynaklar bölümünden IPTV TV'yi açın.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            return
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            app.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            _state.value = UpdateState.Error("Bu cihazda uygulama yükleyicisi bulunamadı.")
        }
    }
}
