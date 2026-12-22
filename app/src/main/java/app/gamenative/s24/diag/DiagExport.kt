package app.gamenative.s24.diag

import android.content.Context
import android.os.Build
import android.os.Environment
import android.webkit.WebView
import app.gamenative.BuildConfig
import app.gamenative.CrashHandler
import app.gamenative.data.GameSource
import app.gamenative.s24.optimize.LocalOptimize
import app.gamenative.s24.optimize.SessionRecorder
import app.gamenative.s24.session.S24State
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.CustomGameScanner
import app.gamenative.utils.DebugReportUtils
import app.gamenative.utils.PeVersionReader
import com.winlator.container.Container
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import timber.log.Timber

/** 문제를 알릴 때 보낼 파일 하나를 만든다. 게임 파일과 세이브는 넣지 않는다. */
object DiagExport {
    private const val LOGCAT_LINES = 5000
    private const val MAX_WINE_LOG_BYTES = 8L * 1024 * 1024

    suspend fun exportAndNotify(context: Context, appId: String? = S24State.lastApp(context)) {
        val file = runCatching { export(context, appId) }
            .onFailure { Timber.tag("S24Diag").e(it, "diag export failed") }
            .getOrNull()
        SnackbarManager.show(
            if (file == null) {
                "진단 파일을 저장하지 못했습니다. 저장 공간과 저장소 권한을 확인해 주세요."
            } else {
                "저장했습니다: ${file.path.substringAfter("/0/")}\n폴더 이름이 들어 있을 수 있으니 보내기 전에 확인해 주세요."
            },
        )
    }

    private suspend fun export(context: Context, appId: String?): File = withContext(Dispatchers.IO) {
        val name = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = outputDir(context)
        val target = File(dir, "$name.zip")
        val temp = File(dir, "$name.zip.tmp")
        try {
            ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                zip.text("device.json", device().toString(2))
                zip.text("game.json", game(context, appId).toString(2))
                zip.text("logcat.txt", CrashHandler.getAppLogs(LOGCAT_LINES))
                wineLog(context, appId)?.let { log -> zip.file("wine.log") { copyTail(log, it) } }
                SessionRecorder.metricsFile(context).takeIf { it.isFile }?.let { csv -> zip.file("metrics.csv") { copyTail(csv, it) } }
                appId?.let { LocalOptimize.raw(context, it) }?.let { zip.text("optimize.json", it) }
                // 앱이 통째로 꺼진 이유(안드로이드가 남긴 기록)
                File(context.filesDir, "exit_info").listFiles().orEmpty().filter { it.isFile }
                    .forEach { log -> zip.file("exit_info/${log.name}") { copyTail(log, it) } }
            }
            check(temp.renameTo(target)) { "rename failed" }
        } finally {
            temp.delete()
        }
        target
    }

    private fun outputDir(context: Context): File {
        val documents = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val shared = File(documents, "Y91/Diag")
        if (shared.isDirectory || shared.mkdirs()) return shared
        return File(context.getExternalFilesDir(null), "Diag").apply { mkdirs() }
    }

    private fun device() = JSONObject()
        .put("model", Build.MODEL)
        .put("android", Build.VERSION.RELEASE)
        .put("sdk", Build.VERSION.SDK_INT)
        .put("build", Build.DISPLAY)
        .put("oneUi", systemProperty("ro.build.version.oneui"))
        .put("webView", WebView.getCurrentWebViewPackage()?.versionName)
        .put("app", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")

    private fun game(context: Context, appId: String?): JSONObject {
        val json = JSONObject().put("appId", appId ?: "없음")
        if (appId == null || !ContainerUtils.hasContainer(context, appId)) return json
        val container = ContainerUtils.getContainer(context, appId)

        json.put("executable", container.executablePath)
        json.put("exeBits", exeBits(appId, container))
        json.put("screenSize", container.screenSize)
        json.put("dxwrapper", container.dxWrapper)
        json.put("dxwrapperConfig", container.dxWrapperConfig)
        json.put("graphicsDriver", container.graphicsDriver)
        json.put("envVars", container.envVars)
        json.put("locale", container.lC_ALL)
        json.put("variant", container.containerVariant)
        json.put("wine", container.wineVersion)
        json.put("emulator", container.emulator)
        container.extraData?.let { extra ->
            extra.keys().forEach { key ->
                if (key.startsWith("s24.") || key.startsWith("fpsLimiter")) json.put(key, extra.opt(key))
            }
        }
        return json
    }

    private fun exeBits(appId: String, container: Container): Any {
        if (!GameSource.CUSTOM_GAME.matches(appId) || container.executablePath.isEmpty()) return JSONObject.NULL
        val folder = CustomGameScanner.getFolderPathFromAppId(appId) ?: return JSONObject.NULL
        return when (PeVersionReader.read(File(folder, container.executablePath.replace('\\', '/')))?.machine) {
            PeVersionReader.MACHINE_I386 -> 32
            PeVersionReader.MACHINE_AMD64 -> 64
            else -> JSONObject.NULL
        }
    }

    private fun wineLog(context: Context, appId: String?): File? {
        val run = appId?.let { DebugReportUtils.wineLogFile(context, it) }
        val shared = File(context.getExternalFilesDir(null), "wine_logs/wine_debug.log")
        return listOfNotNull(run, shared).filter { it.isFile }.maxByOrNull { it.lastModified() }
    }

    private fun systemProperty(name: String): String = runCatching {
        ProcessBuilder("getprop", name).start().inputStream.bufferedReader().use { it.readText().trim() }
    }.getOrDefault("")

    private fun copyTail(file: File, out: OutputStream) = RandomAccessFile(file, "r").use { input ->
        input.seek(maxOf(0L, input.length() - MAX_WINE_LOG_BYTES))
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
    }

    private fun ZipOutputStream.text(name: String, content: String) = file(name) { it.write(content.toByteArray()) }

    private fun ZipOutputStream.file(name: String, write: (OutputStream) -> Unit) {
        putNextEntry(ZipEntry(name))
        write(this)
        closeEntry()
    }
}
