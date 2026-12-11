package com.armsx2.xmb

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.Surface
import com.armsx2.config.ConfigStore
import com.armsx2.config.Settings
import com.armsx2.runtime.MainActivityRuntime
import kr.co.iefriends.pcsx2.NativeApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import kotlin.math.abs

/**
 * Bridge between the XMB frontend (ported from DuckStation) and ARMSX2's PS2 core (NativeApp / libemucore).
 */
object NativeLib {
    private var initialized = false
    private var appContext: Context? = null
    private var dataRootDir: File? = null
    private var surfaceCreatedOnce = false
    private var currentBootPath: String = ""
    private var fastForwardEnabled = false
    private var turboEnabled = false
    private var cheatsEnabled = false
    @Volatile private var achievementsLoginInProgress = false
    @Volatile private var achievementsLoginError = ""
    private val scannedSerials = mutableSetOf<String>()
    private val scannedGamePaths = LinkedHashSet<String>()
    @Volatile private var cheatsIndexCache: Map<String, List<String>>? = null

    // Button indices (matching XMB frontend / ControllerLayout / InputMapping)
    const val BTN_SELECT = 0
    const val BTN_L3 = 1
    const val BTN_R3 = 2
    const val BTN_START = 3
    const val BTN_UP = 4
    const val BTN_RIGHT = 5
    const val BTN_DOWN = 6
    const val BTN_LEFT = 7
    const val BTN_L2 = 8
    const val BTN_R2 = 9
    const val BTN_L1 = 10
    const val BTN_R1 = 11
    const val BTN_TRIANGLE = 12
    const val BTN_CIRCLE = 13
    const val BTN_CROSS = 14
    const val BTN_SQUARE = 15
    const val BTN_ANALOG = 16

    // Axis indices
    const val AXIS_LEFT_X = 0
    const val AXIS_LEFT_Y = 1
    const val AXIS_RIGHT_X = 2
    const val AXIS_RIGHT_Y = 3

    // Renderer indices (PS2: Auto, Vulkan, OpenGL ES, Software)
    const val RENDERER_AUTO = 0
    const val RENDERER_VULKAN = 1
    const val RENDERER_OPENGL_ES = 2
    const val RENDERER_SOFTWARE = 3

    // Audio backend indices
    const val AUDIO_AAUDIO = 0
    const val AUDIO_SDL = 1
    const val AUDIO_NULL = 2

    private val PS2_GAME_EXTENSIONS = setOf("iso", "chd", "cso", "bin", "gz", "m3u", "elf")
    private const val OPENPS2BIOS_FILENAME = "OpenPS2BIOS-0.7.bin"
    private const val CHEATS_BASE_URL =
        "https://raw.githubusercontent.com/xs1l3n7x/pcsx2_cheats_collection/main/cheats/"

    fun attachContext(context: Context) {
        val app = context.applicationContext
        appContext = app
        try {
            MainActivityRuntime.prefs = app.getSharedPreferences("ARMSX2", Context.MODE_PRIVATE)
        } catch (_: Throwable) {
        }
    }

    fun applyConfigSettings(settings: Settings) {
        if (NativeApp.hasNoNativeBinary) return
        when (settings.output.renderer.lowercase(Locale.ROOT)) {
            "vulkan" -> NativeApp.renderVulkan()
            "opengl" -> NativeApp.renderOpenGL()
            "software" -> NativeApp.renderSoftware()
            else -> NativeApp.renderAuto()
        }
        NativeApp.renderUpscalemultiplier(settings.output.upscaleFloat)
        val biosFile = resolveActiveBiosFilename()
        if (biosFile.isNotEmpty()) {
            NativeApp.setSetting("Filenames", "BIOS", "String", biosFile)
        }
        settings.applyTo()
    }

    fun nativeInitialize(dataDir: String): Boolean {
        if (NativeApp.hasNoNativeBinary) return false
        val root = File(dataDir)
        if (!root.exists()) root.mkdirs()
        dataRootDir = root

        val biosDir = File(root, "bios")
        if (!biosDir.exists()) biosDir.mkdirs()
        val coversDir = File(root, "covers")
        if (!coversDir.exists()) coversDir.mkdirs()
        val texturesDir = File(root, "textures")
        if (!texturesDir.exists()) texturesDir.mkdirs()

        if (!initialized) {
            appContext?.let {
                extractAssetsResourcesIfNeeded(it, root)
                extractOpenPs2BiosIfNeeded(it, biosDir)
            }
            NativeApp.initialize(root.absolutePath, biosDir.absolutePath, Build.VERSION.SDK_INT)
            initialized = true
        }
        return true
    }

    private fun extractAssetsResourcesIfNeeded(context: Context, root: File) {
        val marker = File(root, "resources/.xmb_res_extracted")
        if (marker.exists()) return
        try {
            copyAssetDir(context, "resources", File(root, "resources"))
            marker.parentFile?.mkdirs()
            marker.writeText("1")
        } catch (_: Throwable) {
        }
    }

    private fun extractOpenPs2BiosIfNeeded(context: Context, biosDir: File) {
        val dest = File(biosDir, OPENPS2BIOS_FILENAME)
        if (dest.exists() && dest.length() > 0L) return
        try {
            context.assets.open("bios/$OPENPS2BIOS_FILENAME").use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun resolveActiveBiosFilename(): String {
        val ctx = appContext ?: return OPENPS2BIOS_FILENAME
        val p = PrefsHelper.prefs(ctx)
        val biosMode = p.getInt(PrefsHelper.KEY_BIOS_MODE, 2)
        val selected = p.getString(PrefsHelper.KEY_BIOS_NAME, null).orEmpty()
        val biosDir = File(dataRootDir ?: ctx.filesDir, "bios")

        return when (biosMode) {
            2 -> OPENPS2BIOS_FILENAME
            1 -> if (selected.isNotEmpty() && File(biosDir, selected).exists()) selected else ""
            else -> {
                if (selected.isNotEmpty() && File(biosDir, selected).exists()) {
                    selected
                } else {
                    val external = biosDir.listFiles()?.firstOrNull {
                        it.isFile && it.name != OPENPS2BIOS_FILENAME &&
                            (it.extension.equals("bin", true) || it.extension.equals("rom", true))
                    }
                    external?.name ?: OPENPS2BIOS_FILENAME
                }
            }
        }
    }

    private fun copyAssetDir(context: Context, assetPath: String, destDir: File) {
        val list = context.assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            destDir.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { out ->
                    input.copyTo(out)
                }
            }
        } else {
            if (!destDir.exists()) destDir.mkdirs()
            for (child in list) {
                copyAssetDir(context, "$assetPath/$child", File(destDir, child))
            }
        }
    }

    fun nativeSetSurface(surface: Surface?, width: Int, height: Int) {
        if (NativeApp.hasNoNativeBinary) return
        if (surface == null) {
            if (surfaceCreatedOnce) {
                NativeApp.onNativeSurfaceDestroyed()
                surfaceCreatedOnce = false
            }
        } else {
            if (!surfaceCreatedOnce) {
                NativeApp.onNativeSurfaceCreated()
                surfaceCreatedOnce = true
            }
            NativeApp.onNativeSurfaceChanged(surface, width, height)
        }
    }

    fun nativeBootFile(path: String): Boolean {
        if (NativeApp.hasNoNativeBinary) return false
        currentBootPath = path
        val serial = try {
            val f = File(path)
            if (f.exists()) {
                val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
                NativeApp.getGameSerialFromFd(pfd.detachFd())
            } else null
        } catch (_: Throwable) { null }
        try {
            applyConfigSettings(ConfigStore.resolveForGame(serial))
        } catch (_: Throwable) {
        }
        Thread({
            NativeApp.runVMThread(path)
        }, "ARMSX2-VM").start()
        startAutoCheatSyncForBoot()
        return true
    }

    fun nativeBootBIOS(): Boolean {
        if (NativeApp.hasNoNativeBinary) return false
        currentBootPath = ""
        try {
            applyConfigSettings(ConfigStore.loadGlobal())
        } catch (_: Throwable) {
        }
        Thread({
            NativeApp.runVMThread("")
        }, "ARMSX2-VM").start()
        return true
    }

    fun nativeStopEmulation() {
        if (NativeApp.hasNoNativeBinary) return
        if (NativeApp.hasActiveVM()) {
            NativeApp.shutdown()
        }
    }

    fun nativePause(paused: Boolean) {
        if (NativeApp.hasNoNativeBinary) return
        if (paused) NativeApp.pause() else NativeApp.resume()
    }

    fun nativeShutdown() {
        nativeStopEmulation()
    }

    fun nativeReset() {
        if (NativeApp.hasNoNativeBinary) return
        val path = currentBootPath
        NativeApp.shutdown()
        Thread({
            Thread.sleep(200)
            NativeApp.runVMThread(path)
        }, "ARMSX2-VM-Reset").start()
    }

    // Netplay / RemotePlay stubs (ARMSX2 uses RemotePlay, not DuckStation netplay)
    fun nativeNetplayStartHost(port: Int, inputDelay: Int): Boolean = false
    fun nativeNetplayStartHostWithId(port: Int, inputDelay: Int, sessionId: Int): Boolean = false
    fun nativeNetplayJoinHost(endpoint: String, bindPort: Int, inputDelay: Int): Boolean = false
    fun nativeNetplayJoinHostWithId(endpoint: String, bindPort: Int, inputDelay: Int, sessionId: Int): Boolean = false
    fun nativeNetplayGetSessionId(): Int = 0
    fun nativeNetplayAnnounceLan(endpoint: String) {}
    fun nativeNetplayDiscoverLanHost(): String = ""
    fun nativeNetplayPump() {}
    fun nativeNetplayTryAdmit(): Boolean = false
    fun nativeNetplayAdvance() {}
    fun nativeNetplayGetStatus(): String = ""
    fun nativeNetplayLeave() {}

    fun nativeSetControllerButton(index: Int, button: Int, pressed: Boolean) {
        if (NativeApp.hasNoNativeBinary) return
        val ps2Key = when (button) {
            BTN_UP -> 19
            BTN_RIGHT -> 22
            BTN_DOWN -> 20
            BTN_LEFT -> 21
            BTN_TRIANGLE -> 100
            BTN_CIRCLE -> 97
            BTN_CROSS -> 96
            BTN_SQUARE -> 99
            BTN_SELECT -> 109
            BTN_START -> 108
            BTN_L1 -> 102
            BTN_L2 -> 104
            BTN_R1 -> 103
            BTN_R2 -> 105
            BTN_L3 -> 106
            BTN_R3 -> 107
            BTN_ANALOG -> 200
            else -> return
        }
        NativeApp.setPadButtonForPort(index, ps2Key, if (pressed) 32767 else 0, pressed)
    }

    fun nativeSetControllerAxis(index: Int, axis: Int, value: Float) {
        if (NativeApp.hasNoNativeBinary) return
        val mag = (abs(value).coerceIn(0f, 1f) * 32767f).toInt()
        when (axis) {
            AXIS_LEFT_X -> {
                if (value < -0.05f) {
                    NativeApp.setPadButtonForPort(index, 111, 0, false)
                    NativeApp.setPadButtonForPort(index, 113, mag, true)
                } else if (value > 0.05f) {
                    NativeApp.setPadButtonForPort(index, 113, 0, false)
                    NativeApp.setPadButtonForPort(index, 111, mag, true)
                } else {
                    NativeApp.setPadButtonForPort(index, 113, 0, false)
                    NativeApp.setPadButtonForPort(index, 111, 0, false)
                }
            }
            AXIS_LEFT_Y -> {
                if (value < -0.05f) {
                    NativeApp.setPadButtonForPort(index, 112, 0, false)
                    NativeApp.setPadButtonForPort(index, 110, mag, true)
                } else if (value > 0.05f) {
                    NativeApp.setPadButtonForPort(index, 110, 0, false)
                    NativeApp.setPadButtonForPort(index, 112, mag, true)
                } else {
                    NativeApp.setPadButtonForPort(index, 110, 0, false)
                    NativeApp.setPadButtonForPort(index, 112, 0, false)
                }
            }
            AXIS_RIGHT_X -> {
                if (value < -0.05f) {
                    NativeApp.setPadButtonForPort(index, 121, 0, false)
                    NativeApp.setPadButtonForPort(index, 123, mag, true)
                } else if (value > 0.05f) {
                    NativeApp.setPadButtonForPort(index, 123, 0, false)
                    NativeApp.setPadButtonForPort(index, 121, mag, true)
                } else {
                    NativeApp.setPadButtonForPort(index, 123, 0, false)
                    NativeApp.setPadButtonForPort(index, 121, 0, false)
                }
            }
            AXIS_RIGHT_Y -> {
                if (value < -0.05f) {
                    NativeApp.setPadButtonForPort(index, 122, 0, false)
                    NativeApp.setPadButtonForPort(index, 120, mag, true)
                } else if (value > 0.05f) {
                    NativeApp.setPadButtonForPort(index, 120, 0, false)
                    NativeApp.setPadButtonForPort(index, 122, mag, true)
                } else {
                    NativeApp.setPadButtonForPort(index, 120, 0, false)
                    NativeApp.setPadButtonForPort(index, 122, 0, false)
                }
            }
        }
    }

    fun nativeSetAudioBackend(backend: Int) {
        if (NativeApp.hasNoNativeBinary) return
        val mod = when (backend) {
            AUDIO_AAUDIO -> "Oboe"
            AUDIO_SDL -> "Cubeb"
            AUDIO_NULL -> "Null"
            else -> "Oboe"
        }
        NativeApp.setSetting("SPU2/Output", "OutputModule", "String", mod)
        NativeApp.commitSettings()
    }

    fun nativeSetRenderer(renderer: Int) {
        if (NativeApp.hasNoNativeBinary) return
        when (renderer) {
            RENDERER_AUTO -> NativeApp.renderAuto()
            RENDERER_VULKAN -> NativeApp.renderVulkan()
            RENDERER_OPENGL_ES -> NativeApp.renderOpenGL()
            RENDERER_SOFTWARE -> NativeApp.renderSoftware()
            else -> NativeApp.renderAuto()
        }
    }

    fun nativeSaveState(slot: Int) {
        if (NativeApp.hasNoNativeBinary) return
        NativeApp.saveStateToSlot(slot)
    }

    fun nativeLoadState(slot: Int) {
        if (NativeApp.hasNoNativeBinary) return
        NativeApp.loadStateFromSlot(slot)
    }

    fun nativeGetSaveStateTimestamp(slot: Int): Long? {
        if (NativeApp.hasNoNativeBinary) return null
        val path = runCatching { NativeApp.getGamePathSlot(slot) }.getOrNull() ?: return null
        if (path.isBlank()) return null
        val file = File(path)
        return if (file.isFile && file.lastModified() > 0L) file.lastModified() else null
    }

    fun nativeUndoLoadState() {
        // Not directly exposed on PS2 NativeApp
    }

    fun nativeSetFastForward(enabled: Boolean) {
        fastForwardEnabled = enabled
        if (NativeApp.hasNoNativeBinary) return
        NativeApp.setSetting("EmuCore/GS", "FrameLimitEnable", "Bool", (!enabled).toString())
        NativeApp.commitSettings()
    }

    fun nativeIsFastForwardEnabled(): Boolean = fastForwardEnabled

    fun nativeSaveScreenshot() {
        if (NativeApp.hasNoNativeBinary) return
        val snapsDir = File(dataRootDir ?: return, "snaps").apply { mkdirs() }
        val file = File(snapsDir, "snap_${System.currentTimeMillis()}.png")
        NativeApp.saveScreenshot(file.absolutePath)
    }

    fun nativeSwitchDisc(next: Boolean) {
        // Multi-disc switching via file picker is supported via NativeApp.changeDisc(path)
    }

    fun nativeToggleFullscreenPauseMenu() {}

    fun nativeApplyGraphicsSettings(
        resolutionScale: Int,
        textureFilterIndex: Int,
        pgxp: Boolean,
        widescreenHack: Boolean,
        aspectRatioIndex: Int,
        trueColor: Boolean,
        showFps: Boolean,
        showSpeed: Boolean,
        msaaMode: Int,
        downsampleMode: Int
    ) {
        if (NativeApp.hasNoNativeBinary) return
        NativeApp.renderUpscalemultiplier(resolutionScale.toFloat())
        NativeApp.setAspectRatio(aspectRatioIndex)
        NativeApp.setSetting("EmuCore", "EnableWideScreenPatches", "bool", widescreenHack.toString())
        NativeApp.setSetting("EmuCore/GS", "filter", "int", textureFilterIndex.toString())
        NativeApp.setSetting("EmuCore/GS", "OsdShowFPS", "bool", "false")
        NativeApp.setSetting("EmuCore/GS", "OsdShowSpeed", "bool", "false")
        NativeApp.setSetting("EmuCore/GS", "UserHacks_HalfPixelOffset", "int", downsampleMode.toString())
        NativeApp.commitSettings()
    }

    fun applyPs2AdvancedSettings(
        eeCycleRate: Int,
        eeCycleSkip: Int,
        instantVu1: Boolean,
        mipmap: Int,
        tvShader: Int
    ) {
        if (NativeApp.hasNoNativeBinary) return
        NativeApp.speedhackEecyclerate(eeCycleRate)
        NativeApp.speedhackEecycleskip(eeCycleSkip)
        NativeApp.setInstantVU1(instantVu1)
        NativeApp.renderMipmap(mipmap)
        NativeApp.renderTvShader(tvShader)
    }

    fun nativeApplyAudioSettings(volume: Int, muted: Boolean) {
        if (NativeApp.hasNoNativeBinary) return
        val effVol = if (muted) 0 else volume.coerceIn(0, 100)
        NativeApp.setSetting("SPU2/Output", "FinalVolume", "Int", effVol.toString())
        NativeApp.commitSettings()
    }

    fun nativeApplySystemSettings(fastBoot: Boolean, analogController: Boolean, biosMode: Int) {
        if (NativeApp.hasNoNativeBinary) return
        NativeApp.setSetting("EmuCore", "EnableFastBoot", "Bool", fastBoot.toString())
        val biosFile = resolveActiveBiosFilename()
        if (biosFile.isNotEmpty()) {
            NativeApp.setSetting("Filenames", "BIOS", "String", biosFile)
        }
        NativeApp.commitSettings()
    }

    fun nativeSetTurbo(enabled: Boolean) {
        turboEnabled = enabled
        nativeSetFastForward(enabled)
    }

    fun nativeToggleCheatsMenu() {}
    fun nativeIsCheatsEnabled(): Boolean {
        val ctx = appContext ?: return cheatsEnabled
        return PrefsHelper.prefs(ctx).getBoolean("cheats_master_enabled", cheatsEnabled)
    }

    fun nativeSetCheatsEnabled(enabled: Boolean) {
        cheatsEnabled = enabled
        appContext?.let {
            PrefsHelper.prefs(it).edit().putBoolean("cheats_master_enabled", enabled).apply()
        }
        if (!NativeApp.hasNoNativeBinary) {
            NativeApp.setSetting("EmuCore", "EnableCheats", "bool", enabled.toString())
            NativeApp.commitSettings()
            if (enabled) {
                val crc = getCurrentGameCrc()
                if (crc.isNotEmpty() && crc != "00000000") {
                    applyEnabledCheatsToCore(crc)
                    return
                }
            }
            NativeApp.reloadPatches()
        }
    }

    data class PnachCheat(
        val name: String,
        val description: String
    )

    private fun getCheatsDir(): File {
        val dir = File(dataRootDir ?: appContext?.filesDir ?: File("/data/local/tmp"), "cheats")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getCurrentGameCrc(): String {
        if (NativeApp.hasNoNativeBinary) return ""
        return try {
            NativeApp.getGameCRC().orEmpty().trim().uppercase(Locale.ROOT)
        } catch (_: Throwable) {
            ""
        }
    }

    fun getCurrentGameSerial(): String {
        if (NativeApp.hasNoNativeBinary) return ""
        return try {
            NativeApp.getPauseGameSerial().orEmpty()
                .ifEmpty { NativeApp.getGameSerial().orEmpty() }
                .trim()
                .uppercase(Locale.ROOT)
        } catch (_: Throwable) {
            ""
        }
    }

    private fun findCheatFileForCrc(crc: String, serial: String = getCurrentGameSerial()): File {
        val cheatsDir = getCheatsDir()
        val byCrc = File(cheatsDir, "$crc.pnach")
        if (byCrc.exists() && byCrc.length() > 0L) return byCrc
        if (serial.isNotEmpty()) {
            val bySerialCrc = File(cheatsDir, "${serial}_$crc.pnach")
            if (bySerialCrc.exists() && bySerialCrc.length() > 0L) return bySerialCrc
        }
        extractCheatFromBundledZip(crc, byCrc)
        return byCrc
    }

    private fun extractCheatFromBundledZip(crc: String, destFile: File): Boolean {
        val ctx = appContext ?: return false
        val zipFile = File(ctx.filesDir, "resources/cheats.zip")
        if (!zipFile.exists() || zipFile.length() <= 0L) return false
        return try {
            ZipFile(zipFile).use { zf ->
                val entry = zf.getEntry("$crc.pnach") ?: zf.getEntry("${crc.lowercase(Locale.ROOT)}.pnach")
                    ?: return false
                zf.getInputStream(entry).use { input ->
                    destFile.outputStream().use { output -> input.copyTo(output) }
                }
                destFile.exists() && destFile.length() > 0L
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun loadCheatsIndex(): Map<String, List<String>> {
        cheatsIndexCache?.let { return it }
        val ctx = appContext ?: return emptyMap()
        val map = HashMap<String, List<String>>(12000)
        try {
            ctx.assets.open("resources/cheats_index.tsv.gz").use { raw ->
                GZIPInputStream(raw).bufferedReader(Charsets.UTF_8).forEachLine { line ->
                    val tab = line.indexOf('\t')
                    if (tab <= 0) return@forEachLine
                    val key = line.substring(0, tab).trim().uppercase(Locale.ROOT)
                    val refs = line.substring(tab + 1).split(';').filter { it.isNotEmpty() }
                    if (key.isNotEmpty() && refs.isNotEmpty()) {
                        map[key] = refs
                    }
                }
            }
        } catch (_: Throwable) {
        }
        cheatsIndexCache = map
        return map
    }

    private fun buildCheatRawUrl(repoId: String, repoPath: String): String? {
        val base = when (repoId) {
            "1" -> "https://raw.githubusercontent.com/xs1l3n7x/pcsx2_cheats_collection/main/"
            "2" -> "https://raw.githubusercontent.com/shadowninja826/pcsx2_pnach_cheats/main/"
            "3" -> "https://raw.githubusercontent.com/XiGuanChi/PCSX2-CheatsDB/main/"
            else -> return null
        }
        val encodedPath = repoPath.split('/').joinToString("/") { seg ->
            URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
        }
        return base + encodedPath
    }

    /**
     * Converts legacy PCSX2 .pnach files (comment=... or // ... without [Section] headers)
     * into sectioned [Cheat Name] format so Patch.cpp and parsePnachCheats both see every cheat.
     */
    private fun normalizePnachContent(rawText: String): String {
        val lines = rawText.lines()
        val hasSection = lines.any {
            val t = it.trim()
            t.startsWith("[") && t.endsWith("]") && t.length > 2
        }
        if (hasSection) return rawText

        val out = StringBuilder()
        var currentTitle = ""
        var openedSection = false
        var fallbackIndex = 1
        for (rawLine in lines) {
            val t = rawLine.trim()
            if (t.isEmpty()) continue
            if (t.startsWith("gametitle=", ignoreCase = true)) {
                out.append(t).append('\n')
                continue
            }
            if (t.startsWith("comment=", ignoreCase = true)) {
                val c = t.substringAfter('=').trim()
                if (c.isNotEmpty()) {
                    currentTitle = c
                    openedSection = false
                }
                continue
            }
            if (t.startsWith("//")) {
                val c = t.removePrefix("//").trim()
                if (c.isNotEmpty() && !c.startsWith("patch=", ignoreCase = true)) {
                    currentTitle = c
                    openedSection = false
                }
                continue
            }
            if (t.startsWith("patch=", ignoreCase = true)) {
                if (!openedSection) {
                    val secName = currentTitle.ifEmpty { "Cheat $fallbackIndex".also { fallbackIndex++ } }
                        .replace("[", "(").replace("]", ")")
                    out.append('\n').append('[').append(secName).append(']').append('\n')
                    out.append("description=").append(secName).append('\n')
                    openedSection = true
                }
                out.append(t).append('\n')
            }
        }
        return out.toString()
    }

    fun downloadCheatsForCrc(crcRaw: String, serialRaw: String = getCurrentGameSerial()): Boolean {
        val crc = crcRaw.trim().uppercase(Locale.ROOT)
        val serial = serialRaw.trim().uppercase(Locale.ROOT)
        if (crc.isEmpty() || crc == "00000000") return false
        val existing = findCheatFileForCrc(crc, serial)
        if (existing.exists() && existing.length() > 0L) return true

        val destFile = File(getCheatsDir(), "$crc.pnach")
        val candidates = ArrayList<String>()
        val index = loadCheatsIndex()
        index[crc]?.forEach { ref ->
            val parts = ref.split('|', limit = 2)
            if (parts.size == 2) {
                buildCheatRawUrl(parts[0], parts[1])?.let { candidates.add(it) }
            }
        }
        if (serial.isNotEmpty()) {
            index[serial]?.forEach { ref ->
                val parts = ref.split('|', limit = 2)
                if (parts.size == 2) {
                    buildCheatRawUrl(parts[0], parts[1])?.let {
                        if (!candidates.contains(it)) candidates.add(it)
                    }
                }
            }
        }
        // Direct fallbacks in case a repo gained new entries after index build
        val directFallbacks = listOf(
            "$CHEATS_BASE_URL$crc.pnach",
            "https://raw.githubusercontent.com/shadowninja826/pcsx2_pnach_cheats/main/$crc.pnach"
        )
        for (fb in directFallbacks) {
            if (!candidates.contains(fb)) candidates.add(fb)
        }

        for (urlStr in candidates) {
            try {
                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.instanceFollowRedirects = true
                if (conn.responseCode in 200..299) {
                    val rawText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val normalized = normalizePnachContent(rawText)
                    if (normalized.contains("patch=", ignoreCase = true)) {
                        destFile.writeText(normalized, Charsets.UTF_8)
                        if (parsePnachCheats(destFile).isNotEmpty()) {
                            return true
                        }
                        destFile.delete()
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun parsePnachCheats(file: File): List<PnachCheat> {
        if (!file.exists()) return emptyList()
        val ordered = LinkedHashMap<String, String>()
        var currentSection: String? = null
        try {
            file.forEachLine { rawLine ->
                val line = rawLine.trim()
                if (line.startsWith("[") && line.endsWith("]") && line.length > 2) {
                    currentSection = line.substring(1, line.length - 1).trim()
                    if (!ordered.containsKey(currentSection)) {
                        ordered[currentSection!!] = ""
                    }
                } else if (currentSection != null && line.startsWith("description=", ignoreCase = true)) {
                    val desc = line.substringAfter('=').trim()
                    if (ordered[currentSection].isNullOrEmpty() && desc.isNotEmpty()) {
                        ordered[currentSection!!] = desc
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return ordered.entries.map { PnachCheat(it.key, it.value) }
    }

    private fun getEnabledCheatSet(crc: String): MutableSet<String> {
        val ctx = appContext ?: return mutableSetOf()
        return PrefsHelper.prefs(ctx)
            .getStringSet("cheats_enabled_$crc", emptySet())
            ?.toMutableSet() ?: mutableSetOf()
    }

    private fun saveEnabledCheatSet(crc: String, enabled: Set<String>) {
        val ctx = appContext ?: return
        PrefsHelper.prefs(ctx).edit().putStringSet("cheats_enabled_$crc", enabled.toSet()).apply()
    }

    private fun applyEnabledCheatsToCore(crc: String) {
        if (NativeApp.hasNoNativeBinary) return
        val file = findCheatFileForCrc(crc)
        val cheats = parsePnachCheats(file)
        if (cheats.isEmpty()) return
        val allNames = cheats.map { it.name }.toTypedArray()
        val enabledSet = getEnabledCheatSet(crc)
        val enabledNames = allNames.filter { enabledSet.contains(it) }.toTypedArray()
        val serial = getCurrentGameSerial()
        NativeApp.setEnabledPatches(true, allNames, enabledNames, serial)
        NativeApp.reloadPatches()
    }

    private fun startAutoCheatSyncForBoot() {
        Thread({
            var crc = ""
            for (i in 0 until 20) {
                Thread.sleep(400)
                crc = getCurrentGameCrc()
                if (crc.isNotEmpty() && crc != "00000000") break
            }
            if (crc.isEmpty() || crc == "00000000") return@Thread
            val downloaded = downloadCheatsForCrc(crc, getCurrentGameSerial())
            if (downloaded) {
                applyEnabledCheatsToCore(crc)
            }
        }, "ARMSX2-AutoCheats").start()
    }

    fun nativeGetCheatList(): Array<String> {
        val crc = getCurrentGameCrc()
        if (crc.isEmpty() || crc == "00000000") return emptyArray()
        val file = findCheatFileForCrc(crc)
        val cheats = parsePnachCheats(file)
        if (cheats.isEmpty()) return emptyArray()
        val enabledSet = getEnabledCheatSet(crc)
        return cheats.map { c ->
            val en = if (enabledSet.contains(c.name)) "1" else "0"
            "${c.name}\t${c.name}\tCheats ($crc)\t${c.description}\t$en\t0\t"
        }.toTypedArray()
    }

    fun nativeSetCheatEnabled(name: String, enabled: Boolean, optionValue: Int) {
        val crc = getCurrentGameCrc()
        if (crc.isEmpty() || crc == "00000000") return
        if (enabled && !nativeIsCheatsEnabled()) {
            cheatsEnabled = true
            appContext?.let {
                PrefsHelper.prefs(it).edit().putBoolean("cheats_master_enabled", true).apply()
            }
            if (!NativeApp.hasNoNativeBinary) {
                NativeApp.setSetting("EmuCore", "EnableCheats", "bool", "true")
                NativeApp.commitSettings()
            }
        }
        val enabledSet = getEnabledCheatSet(crc)
        if (enabled) enabledSet.add(name) else enabledSet.remove(name)
        saveEnabledCheatSet(crc, enabledSet)
        applyEnabledCheatsToCore(crc)
    }

    fun nativeApplyConsoleSettings(
        regionIndex: Int,
        cpuModeIndex: Int,
        memcard1Type: Int,
        memcard2Type: Int
    ) {
        // PS2 console settings are applied via setSetting / commitSettings
    }

    private fun gameCacheFile(): File? =
        (dataRootDir ?: appContext?.filesDir)?.let { File(it, "xmb_game_cache.json") }

    private fun loadGameCache(): org.json.JSONObject {
        val f = gameCacheFile() ?: return org.json.JSONObject()
        if (!f.isFile) return org.json.JSONObject()
        return try {
            org.json.JSONObject(f.readText())
        } catch (_: Throwable) {
            org.json.JSONObject()
        }
    }

    private fun saveGameCache(cache: org.json.JSONObject) {
        val f = gameCacheFile() ?: return
        try {
            f.writeText(cache.toString())
        } catch (_: Throwable) {
        }
    }

    fun nativeScanGames(dirs: Array<String>, invalidateCache: Boolean): Array<String> {
        val results = mutableListOf<String>()
        val coversDir = File(nativeGetCoversDir())
        val seenPaths = HashSet<String>()
        val cache = loadGameCache()
        var cacheDirty = false
        scannedGamePaths.clear()

        for (rawDirPath in dirs) {
            val dirPath = if (rawDirPath.startsWith("content://")) {
                val ctx = appContext
                if (ctx != null) PrefsHelper.resolveTreeUriToPath(ctx, android.net.Uri.parse(rawDirPath)) ?: rawDirPath else rawDirPath
            } else {
                rawDirPath
            }
            val dir = File(dirPath)
            if (!dir.exists() || !dir.isDirectory) continue
            dir.walkTopDown().maxDepth(4).forEach { file ->
                if (!file.isFile) return@forEach
                val ext = file.extension.lowercase(Locale.ROOT)
                if (!PS2_GAME_EXTENSIONS.contains(ext)) return@forEach
                val absPath = file.absolutePath
                if (!seenPaths.add(absPath)) return@forEach

                val fileLen = file.length()
                val fileMtime = file.lastModified()
                val cached = cache.optJSONObject(absPath)?.takeIf {
                    it.optLong("size", -1L) == fileLen &&
                        it.optLong("mtime", -1L) == fileMtime &&
                        it.optString("title").isNotEmpty()
                }

                var serial = if (!invalidateCache && cached != null) normalizeSerial(cached.optString("serial")) else ""
                var title = if (!invalidateCache && cached != null) cached.optString("title") else ""
                var region = if (!invalidateCache && cached != null) cached.optString("region") else ""

                if (title.isEmpty() || serial.isEmpty()) {
                    if (serial.isEmpty()) {
                        try {
                            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                            serial = normalizeSerial(NativeApp.getGameSerialFromFd(pfd.detachFd()) ?: "")
                        } catch (_: Throwable) {
                        }
                    }

                    val titleInfo = try {
                        NativeApp.getGameTitle(absPath).orEmpty()
                    } catch (_: Throwable) {
                        ""
                    }
                    val titleParts = titleInfo.split('|')
                    if (serial.isEmpty() && titleParts.size >= 2) {
                        serial = normalizeSerial(titleParts[1])
                    }
                    val probedTitle = titleParts.firstOrNull()?.trim().orEmpty()
                    if (probedTitle.isNotEmpty()) {
                        title = probedTitle
                    } else if (cached != null && cached.optString("title").isNotEmpty()) {
                        title = cached.optString("title")
                        if (serial.isEmpty()) serial = cached.optString("serial")
                    }
                }

                if (region.isEmpty()) {
                    region = if (serial.isNotEmpty()) {
                        try {
                            NativeApp.getRegionForSerial(serial).orEmpty().ifEmpty { "Other" }
                        } catch (_: Throwable) {
                            "Other"
                        }
                    } else {
                        "Other"
                    }
                }

                if (title.isNotEmpty()) {
                    val prevObj = cache.optJSONObject(absPath)
                    val prevTitle = prevObj?.optString("title").orEmpty()
                    val prevSerial = prevObj?.optString("serial").orEmpty()
                    if (cached == null || prevTitle != title || prevSerial != serial) {
                        val entryObj = prevObj ?: JSONObject()
                        entryObj.put("size", fileLen)
                        entryObj.put("mtime", fileMtime)
                        entryObj.put("title", title)
                        entryObj.put("serial", serial)
                        entryObj.put("region", region)
                        cache.put(absPath, entryObj)
                        cacheDirty = true
                    }
                } else {
                    title = file.nameWithoutExtension
                }

                val coverPath = if (serial.isNotEmpty()) {
                    val png = File(coversDir, "$serial.png")
                    val jpg = File(coversDir, "$serial.jpg")
                    when {
                        png.exists() -> png.absolutePath
                        jpg.exists() -> jpg.absolutePath
                        else -> ""
                    }
                } else ""

                if (serial.isNotEmpty()) {
                    scannedSerials.add(serial)
                }
                scannedGamePaths.add(absPath)

                val achObj = cache.optJSONObject(absPath)
                val achGameId = achObj?.optInt("achGameId", 0) ?: 0
                val achTotal = achObj?.optInt("achTotal", 0) ?: 0
                val achUnlocked = achObj?.optInt("achUnlocked", 0) ?: 0
                val achUnlockedHc = achObj?.optInt("achUnlockedHc", 0) ?: 0
                val achHash = achObj?.optString("achHash").orEmpty()

                // Format expected by MainActivity.parseGameEntries:
                // title \t serial \t region \t path \t fileSizeBytes \t coverPath \t gameId \t total \t unlocked \t unlockedHc \t hash
                results.add("$title\t$serial\t$region\t$absPath\t$fileLen\t$coverPath\t$achGameId\t$achTotal\t$achUnlocked\t$achUnlockedHc\t$achHash")
            }
        }
        if (cacheDirty) {
            saveGameCache(cache)
        }
        return results.toTypedArray()
    }

    fun nativeGetCoversDir(): String {
        val dir = File(dataRootDir ?: appContext?.filesDir ?: File("/data/local/tmp"), "covers")
        if (!dir.exists()) dir.mkdirs()
        return dir.absolutePath
    }

    fun nativeDownloadCovers(urls: Array<String>, useSerial: Boolean): String {
        if (urls.isEmpty() || scannedSerials.isEmpty()) return "ok\t0"
        var downloaded = 0
        for (serial in scannedSerials.toList()) {
            for (tpl in urls) {
                if (downloadCoverForSerial(serial, tpl) != null) {
                    downloaded++
                    break
                }
            }
        }
        return "ok\t$downloaded"
    }

    private fun normalizeSerial(raw: String): String {
        val trimmed = raw.trim()
        val colon = trimmed.indexOf(':')
        return if (colon in 1..4) trimmed.substring(colon + 1).trim() else trimmed
    }

    fun downloadCoverForSerial(serial: String, urlTemplate: String): String? {
        val cleanSerial = normalizeSerial(serial)
        if (cleanSerial.isEmpty() || cleanSerial == "UNKNOWN") return null
        val coversDir = File(nativeGetCoversDir())
        val existingJpg = File(coversDir, "$cleanSerial.jpg")
        if (existingJpg.exists() && existingJpg.length() > 0) return existingJpg.absolutePath
        val existingPng = File(coversDir, "$cleanSerial.png")
        if (existingPng.exists() && existingPng.length() > 0) return existingPng.absolutePath

        val urlStr = urlTemplate
            .replace("\${serial}", cleanSerial)
            .replace("%serial%", cleanSerial)
            .replace("{serial}", cleanSerial)
        val ext = if (urlStr.substringBefore('?').endsWith(".png", ignoreCase = true)) "png" else "jpg"
        val outFile = File(coversDir, "$cleanSerial.$ext")
        return try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.instanceFollowRedirects = true
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                if (outFile.length() > 0) outFile.absolutePath else {
                    outFile.delete()
                    null
                }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun nativeApplyTextureSettings(
        enableReplacements: Boolean,
        enableVramWriteReplacements: Boolean,
        preloadTextures: Boolean,
        dumpTextures: Boolean,
        dumpVramWrites: Boolean,
        enableTextureCache: Boolean,
        texturesDir: String
    ) {
        if (NativeApp.hasNoNativeBinary) return
        if (texturesDir.isNotBlank()) {
            NativeApp.setSetting("Folders", "Textures", "string", texturesDir)
        }
        NativeApp.setSetting("EmuCore/GS", "LoadTextureReplacements", "bool", enableReplacements.toString())
        NativeApp.setSetting("EmuCore/GS", "PrecacheTextureReplacements", "bool", preloadTextures.toString())
        NativeApp.setSetting("EmuCore/GS", "DumpReplaceableTextures", "bool", dumpTextures.toString())
        NativeApp.commitSettings()
    }

    fun nativeGetTexturesDir(): String {
        val dir = File(dataRootDir ?: appContext?.filesDir ?: File("/data/local/tmp"), "textures")
        if (!dir.exists()) dir.mkdirs()
        return dir.absolutePath
    }

    fun nativeApplyDebugSettings(enabled: Boolean, logPath: String) {}
    fun nativeDebugLog(tag: String, message: String) {
        if (!NativeApp.hasNoNativeBinary) {
            NativeApp.emulog("[$tag] $message")
        }
    }

    fun nativeApplyAchievementSettings(
        enabled: Boolean,
        hardcoreMode: Boolean,
        notifications: Boolean,
        leaderboardNotifications: Boolean,
        soundEffects: Boolean
    ) {
        if (NativeApp.hasNoNativeBinary) return
        NativeApp.setAchievementsOption("Enabled", enabled)
        NativeApp.setHardcoreMode(hardcoreMode)
        NativeApp.setAchievementsOption("Notifications", notifications)
        NativeApp.setAchievementsOption("LeaderboardNotifications", leaderboardNotifications)
        NativeApp.setAchievementsOption("SoundEffects", soundEffects)
    }

    fun nativeAchievementsLogin(username: String, password: String) {
        if (NativeApp.hasNoNativeBinary) return
        achievementsLoginInProgress = true
        achievementsLoginError = ""
        Thread {
            try {
                val err = NativeApp.loginAchievements(username, password)
                achievementsLoginError = err.orEmpty()
            } catch (t: Throwable) {
                achievementsLoginError = t.message ?: "Login failed."
            } finally {
                achievementsLoginInProgress = false
            }
        }.start()
    }

    fun nativeAchievementsLogout() {
        achievementsLoginInProgress = false
        achievementsLoginError = ""
        if (NativeApp.hasNoNativeBinary) return
        NativeApp.logoutAchievements()
    }

    fun nativeGetAchievementsState(): Array<String> {
        if (NativeApp.hasNoNativeBinary) return emptyArray()
        val jsonStr = try {
            NativeApp.getAchievementsJSON()
        } catch (_: Throwable) {
            ""
        }
        if (jsonStr.isNullOrEmpty()) return emptyArray()
        return try {
            val obj = JSONObject(jsonStr)
            val active = obj.optBoolean("active", false)
            val loggedIn = if (obj.optBoolean("loggedIn", false)) "1" else "0"
            val user = obj.optString("userName", "")
            val score = obj.optInt("score", -1)
            val points = if (score >= 0) score.toString() else "0"
            val scScore = obj.optInt("softcoreScore", -1)
            val softcorePoints = if (scScore >= 0) scScore.toString() else "0"
            val gameTitle = if (active) {
                nativeGetRunningGameInfo().getOrNull(1).orEmpty()
            } else {
                ""
            }
            arrayOf(
                if (active) "1" else "0",
                if (obj.optBoolean("hardcore", false)) "1" else "0",
                loggedIn,
                user,
                points,
                softcorePoints,
                gameTitle,
                "0", "0", "0", "0", "0",
                if (achievementsLoginInProgress) "1" else "0",
                achievementsLoginError,
                if (user.isNotEmpty()) "1" else "0"
            )
        } catch (_: Throwable) {
            emptyArray()
        }
    }

    fun nativeGetAchievementsList(): Array<String> {
        if (NativeApp.hasNoNativeBinary) return emptyArray()
        val jsonStr = try {
            NativeApp.getAchievementsJSON()
        } catch (_: Throwable) {
            ""
        }
        if (jsonStr.isNullOrEmpty()) return emptyArray()
        return try {
            val obj = JSONObject(jsonStr)
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                out.add(a.toString())
            }
            out.toTypedArray()
        } catch (_: Throwable) {
            emptyArray()
        }
    }

    fun nativeRefreshAchievementsProgress(): Boolean {
        if (NativeApp.hasNoNativeBinary) return false
        val paths = scannedGamePaths.toList()
        if (paths.isEmpty()) return false
        val cache = loadGameCache()
        var dirty = false
        var anyUpdated = false
        for (absPath in paths) {
            val entry = cache.optJSONObject(absPath) ?: JSONObject()
            var hash = entry.optString("achHash").orEmpty()
            if (hash.isEmpty()) {
                hash = try {
                    NativeApp.getAchievementsHashForPath(absPath).orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                if (hash.isNotEmpty()) {
                    entry.put("achHash", hash)
                    cache.put(absPath, entry)
                    dirty = true
                }
            }
            if (hash.isEmpty()) continue
            val jsonStr = try {
                NativeApp.getGameAchievementsForHash(hash)
            } catch (_: Throwable) {
                ""
            }
            if (jsonStr.isNullOrEmpty()) continue
            try {
                val obj = JSONObject(jsonStr)
                val gid = obj.optInt("gameId", 0)
                val items = obj.optJSONArray("items") ?: JSONArray()
                var unlocked = 0
                var unlockedHc = 0
                for (i in 0 until items.length()) {
                    val a = items.optJSONObject(i) ?: continue
                    if (a.optBoolean("unlocked", false)) unlocked++
                    if (a.optBoolean("hardcore", false)) unlockedHc++
                }
                entry.put("achGameId", gid)
                entry.put("achTotal", items.length())
                entry.put("achUnlocked", unlocked)
                entry.put("achUnlockedHc", unlockedHc)
                cache.put(absPath, entry)
                dirty = true
                anyUpdated = true
            } catch (_: Throwable) {
            }
        }
        if (dirty) {
            saveGameCache(cache)
        }
        return anyUpdated
    }

    fun nativeGetGameAchievements(gameId: Int, gameHash: String, gamePath: String = ""): Array<String> {
        if (NativeApp.hasNoNativeBinary) return emptyArray()
        val hash = gameHash.ifEmpty {
            if (gamePath.isNotEmpty()) {
                try {
                    NativeApp.getAchievementsHashForPath(gamePath).orEmpty()
                } catch (_: Throwable) {
                    ""
                }
            } else {
                ""
            }
        }
        if (hash.isEmpty()) return emptyArray()
        val jsonStr = try {
            NativeApp.getGameAchievementsForHash(hash)
        } catch (_: Throwable) {
            ""
        }
        if (jsonStr.isNullOrEmpty()) return emptyArray()
        return try {
            val obj = JSONObject(jsonStr)
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                out.add(a.toString())
            }
            out.toTypedArray()
        } catch (_: Throwable) {
            emptyArray()
        }
    }

    fun nativePollAchievementNotifications(): Array<String> {
        if (NativeApp.hasNoNativeBinary) return emptyArray()
        val jsonStr = try {
            NativeApp.pollAchievementNotifications()
        } catch (_: Throwable) {
            ""
        }
        if (jsonStr.isNullOrEmpty() || jsonStr == "[]") return emptyArray()
        return try {
            val arr = JSONArray(jsonStr)
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(obj.toString())
            }
            out.toTypedArray()
        } catch (_: Throwable) {
            emptyArray()
        }
    }

    fun nativeGetRunningGameInfo(): Array<String> {
        if (NativeApp.hasNoNativeBinary) return emptyArray()
        val serial = NativeApp.getPauseGameSerial().orEmpty().ifEmpty { NativeApp.getGameSerial().orEmpty() }
        val title = NativeApp.getPauseGameTitle().orEmpty().ifEmpty {
            NativeApp.getGameTitle(currentBootPath).orEmpty().substringBefore('|').trim()
        }
        return arrayOf(serial, title)
    }

    fun nativeGetGameSettings(serial: String): Array<String> = emptyArray()
    fun nativeSetGameSetting(serial: String, section: String, key: String, value: String): Boolean {
        if (NativeApp.hasNoNativeBinary) return false
        NativeApp.setSetting(section, key, "String", value)
        NativeApp.commitSettings()
        return true
    }

    fun nativeClearGameSettings(serial: String): Boolean = true
}
