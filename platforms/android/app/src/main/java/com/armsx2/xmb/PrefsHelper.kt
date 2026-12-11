package com.armsx2.xmb

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.armsx2.config.ConfigStore
import com.armsx2.config.Settings
import java.io.File

object PrefsHelper {
    const val PREFS_NAME = "armsx2_xmb_prefs"

    const val KEY_GAME_DIRS = "game_dirs"
    const val KEY_STORE_SOURCE_URL = "store_source_url"
    const val KEY_COVER_URLS = "cover_urls"
    const val KEY_COVER_URLS_SERIAL = "cover_urls_serial"
    const val KEY_BIOS_NAME = "bios_name"
    const val KEY_BIOS_MODE = "bios_mode"
    const val KEY_RENDERER = "renderer"
    const val KEY_AUDIO_BACKEND = "audio_backend"
    const val KEY_AUDIO_VOLUME = "audio_volume"
    const val KEY_AUDIO_MUTED = "audio_muted"
    const val KEY_RES_SCALE = "res_scale"
    const val KEY_TEX_FILTER = "tex_filter"
    const val KEY_ASPECT_RATIO = "aspect_ratio"
    const val KEY_PGXP = "pgxp"
    const val KEY_WIDESCREEN = "widescreen"
    const val KEY_TRUE_COLOR = "true_color"
    const val KEY_MSAA_MODE = "msaa_mode"
    const val KEY_DOWNSAMPLE_MODE = "downsample_mode"
    const val KEY_CUSTOM_DRIVER_ID = "customDriverId"
    const val KEY_LSFG_ENABLED = "lsfg_enabled"
    const val KEY_LSFG_MULTIPLIER = "lsfg_multiplier"
    const val KEY_LSFG_DLL_PATH = "lsfg_dll_path"
    const val KEY_LSFG_PERFORMANCE = "lsfg_performance"
    const val KEY_LSFG_FP16 = "lsfg_fp16"
    const val KEY_LSFG_FLOW_SCALE = "lsfg_flow_scale"
    const val KEY_LSFG_TARGET_RATE = "lsfg_target_rate"
    const val KEY_FAST_BOOT = "fast_boot"
    const val KEY_SHOW_FPS = "show_fps"
    const val KEY_SHOW_OSD_MESSAGES = "show_osd_messages"
    const val KEY_ANALOG_CONTROLLER = "analog_controller"
    const val KEY_CONSOLE_REGION = "console_region"
    const val KEY_CPU_MODE = "cpu_mode"
    const val KEY_MEMCARD1 = "memcard1"
    const val KEY_MEMCARD2 = "memcard2"
    const val KEY_SHOW_TOUCH_CONTROLS = "show_touch_controls"
    const val KEY_TEX_CACHE = "tex_cache"
    const val KEY_TEX_REPLACE_ENABLE = "tex_replace_enable"
    const val KEY_TEX_REPLACE_VRAM = "tex_replace_vram"
    const val KEY_TEX_PRELOAD = "tex_preload"
    const val KEY_TEX_DUMP = "tex_dump"
    const val KEY_TEX_DUMP_VRAM = "tex_dump_vram"
    const val KEY_DEBUG_LOG = "debug_log_enabled"
    const val KEY_ACHIEVEMENTS_ENABLED = "achievements_enabled"
    const val KEY_ACHIEVEMENTS_HARDCORE = "achievements_hardcore"
    const val KEY_ACHIEVEMENTS_NOTIFICATIONS = "achievements_notifications"
    const val KEY_EE_CYCLE_RATE = "ps2_ee_cycle_rate"
    const val KEY_EE_CYCLE_SKIP = "ps2_ee_cycle_skip"
    const val KEY_INSTANT_VU1 = "ps2_instant_vu1"
    const val KEY_MIPMAP = "ps2_mipmap"
    const val KEY_TV_SHADER = "ps2_tv_shader"

    val RESOLUTION_SCALES = intArrayOf(1, 2, 3, 4, 5, 6, 8)
    val RESOLUTION_LABELS = arrayOf(
        "1x Native",
        "2x (480p)",
        "3x (720p)",
        "4x (960p)",
        "5x (1080p)",
        "6x",
        "8x"
    )
    val TEXTURE_FILTER_LABELS = arrayOf("Nearest", "Bilinear", "Sharp Bilinear", "xBR")
    // Ordered to match Pcsx2Config::GSOptions::AspectRatioNames (AspectRatioType enum 0..7)
    val ASPECT_RATIO_LABELS = arrayOf(
        "Fullscreen (Stretch To Fill)",
        "Auto (Game Native)",
        "4:3",
        "16:9",
        "10:7",
        "21:9",
        "20:9",
        "19.5:9"
    )
    val MSAA_MODE_LABELS = arrayOf(
        "Desativado",
        "2x MSAA",
        "4x MSAA",
        "8x MSAA",
        "2x SSAA",
        "4x SSAA",
        "8x SSAA"
    )
    val DOWNSAMPLE_MODE_LABELS = arrayOf("Desativado", "Box (SSAA)", "Adaptativo")
    val LSFG_MULTIPLIER_VALUES = intArrayOf(2, 3, 4)
    val LSFG_MULTIPLIER_LABELS = arrayOf("2x", "3x", "4x")
    val LSFG_FLOW_SCALE_VALUES = intArrayOf(25, 50, 75, 100)
    val LSFG_FLOW_SCALE_LABELS = arrayOf("25%", "50%", "75%", "100%")
    val LSFG_TARGET_RATE_VALUES = intArrayOf(0, 60, 90, 120, 144)
    val LSFG_TARGET_RATE_LABELS = arrayOf("Fixo (Multiplicador)", "60 Hz", "90 Hz", "120 Hz", "144 Hz")
    val RENDERER_LABELS = arrayOf("Auto (Recomendado)", "Vulkan", "OpenGL ES 3", "Software")
    val AUDIO_BACKEND_LABELS = arrayOf("Oboe (AAudio)", "Cubeb", "Null (Mute)")
    val BIOS_MODE_LABELS = arrayOf("Automático (Externa / OpenPS2BIOS)", "BIOS Externa (.bin)", "OpenPS2BIOS v0.7 (HLE PS2)")
    val CONSOLE_REGION_LABELS = arrayOf("Auto-Detect", "NTSC-J (Japan)", "NTSC-U/C (North America)", "PAL (Europe)")
    val CPU_MODE_LABELS = arrayOf("Interpreter", "Cached Interpreter", "Recompiler")
    val MEMCARD_TYPE_LABELS = arrayOf(
        "None",
        "Shared (Per-Card)",
        "Per-Game (Title)",
        "Per-Game (Serial)",
        "Non-Persistent"
    )

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getGameDirs(context: Context): MutableSet<String> =
        prefs(context).getStringSet(KEY_GAME_DIRS, emptySet())?.toMutableSet() ?: mutableSetOf()

    fun setGameDirs(context: Context, dirs: Set<String>) {
        prefs(context).edit().putStringSet(KEY_GAME_DIRS, dirs.toSet()).apply()
    }

    fun resolveTreeUriToPath(context: Context, treeUri: Uri): String? {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Throwable) {
        }

        val docId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Throwable) {
            null
        } ?: return null

        if (docId.startsWith("raw:", ignoreCase = true)) {
            return docId.substring(4).ifEmpty { null }
        }

        val split = docId.split(':', limit = 2)
        val type = split.getOrNull(0) ?: return null
        val rel = split.getOrNull(1).orEmpty().trimStart('/')

        val base = when {
            type.equals("primary", ignoreCase = true) ->
                Environment.getExternalStorageDirectory().absolutePath
            type.equals("home", ignoreCase = true) ->
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).absolutePath
            type.equals("downloads", ignoreCase = true) ->
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
            else -> {
                val direct = "/storage/$type"
                if (File(direct).exists()) {
                    direct
                } else {
                    context.getExternalFilesDirs(null)
                        .filterNotNull()
                        .map { it.absolutePath.substringBefore("/Android/data") }
                        .firstOrNull { it.endsWith("/$type") || File(it, rel).exists() }
                        ?: direct
                }
            }
        }
        return if (rel.isEmpty()) base else "$base/$rel"
    }

    fun getStoreSourceUrl(context: Context): String {
        val url = prefs(context).getString(KEY_STORE_SOURCE_URL, "") ?: ""
        if (url.contains("chd_psx/CHD-PSX-USA", ignoreCase = true)) {
            prefs(context).edit().remove(KEY_STORE_SOURCE_URL).apply()
            return ""
        }
        return url
    }

    fun setStoreSourceUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_STORE_SOURCE_URL, url.trim()).apply()
    }

    /** Returns the ARMSX2/Roms directory for Store downloads and registers it in game_dirs. */
    fun getStoreDownloadDir(context: Context): File {
        val dir = if (Environment.isExternalStorageManager()) {
            File("/storage/emulated/0/ARMSX2/Roms")
        } else {
            File(context.filesDir, "ARMSX2/Roms")
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val dirs = getGameDirs(context)
        if (!dirs.contains(dir.absolutePath)) {
            dirs.add(dir.absolutePath)
            setGameDirs(context, dirs)
        }
        return dir
    }

    /** Ensures ARMSX2/Roms exists and is registered as a default game directory. */
    fun ensureDefaultGameDirs(context: Context) {
        getStoreDownloadDir(context)
    }

    fun isDebugLogEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_DEBUG_LOG, false)

    /**
     * Debug log file: /storage/emulated/0/ARMSX2/armsx2_debug.log when "all files" access is granted,
     * otherwise the app-specific external folder (Android/data/<pacote>/files/ARMSX2), which needs no permission.
     */
    fun getDebugLogFile(context: Context): File {
        val dir = if (Environment.isExternalStorageManager()) {
            File("/storage/emulated/0/ARMSX2")
        } else {
            File(context.getExternalFilesDir(null) ?: context.filesDir, "ARMSX2")
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return File(dir, "armsx2_debug.log")
    }

    fun applyDebugSettingsToNative(context: Context, writeHeader: Boolean = true) {
        val enabled = isDebugLogEnabled(context)
        NativeLib.nativeApplyDebugSettings(enabled, if (enabled) getDebugLogFile(context).absolutePath else "")
        if (writeHeader) DebugLogger.onApplied(context, enabled)
    }

    fun getTexturesDir(context: Context): String {
        val dir = if (Environment.isExternalStorageManager()) {
            File("/storage/emulated/0/ARMSX2/textures")
        } else {
            File(context.filesDir, "textures")
        }
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir.absolutePath
    }

    fun applyAllSettingsToNative(context: Context) {
        val p = prefs(context)
        val renderer = p.getInt(KEY_RENDERER, NativeLib.RENDERER_VULKAN)
        val audioBackend = p.getInt(KEY_AUDIO_BACKEND, NativeLib.AUDIO_AAUDIO)
        val audioVolume = p.getInt(KEY_AUDIO_VOLUME, 100)
        val audioMuted = p.getBoolean(KEY_AUDIO_MUTED, false)
        val resScale = p.getInt(KEY_RES_SCALE, 1)
        val texFilter = p.getInt(KEY_TEX_FILTER, 1)
        val aspectRatio = p.getInt(KEY_ASPECT_RATIO, 0)
        val pgxp = p.getBoolean(KEY_PGXP, false)
        val widescreen = p.getBoolean(KEY_WIDESCREEN, false)
        val trueColor = p.getBoolean(KEY_TRUE_COLOR, true)
        val msaaMode = p.getInt(KEY_MSAA_MODE, 0)
        val downsampleMode = p.getInt(KEY_DOWNSAMPLE_MODE, 0)
        val customDriverId = p.getString(KEY_CUSTOM_DRIVER_ID, "") ?: ""
        val lsfgEnabled = p.getBoolean(KEY_LSFG_ENABLED, false)
        val lsfgMultiplier = p.getInt(KEY_LSFG_MULTIPLIER, 2).coerceIn(2, 4)
        val lsfgDllPath = p.getString(KEY_LSFG_DLL_PATH, "") ?: ""
        val lsfgPerformance = p.getBoolean(KEY_LSFG_PERFORMANCE, true)
        val lsfgFp16 = p.getBoolean(KEY_LSFG_FP16, false)
        val lsfgFlowScale = p.getInt(KEY_LSFG_FLOW_SCALE, 100).coerceIn(25, 100)
        val lsfgTargetRate = p.getInt(KEY_LSFG_TARGET_RATE, 0).coerceIn(0, 1000)
        val fastBoot = p.getBoolean(KEY_FAST_BOOT, true)
        val biosMode = p.getInt(KEY_BIOS_MODE, 2)
        val showFps = p.getBoolean(KEY_SHOW_FPS, false)
        val showOsdMessages = p.getBoolean(KEY_SHOW_OSD_MESSAGES, false)
        val analogController = p.getBoolean(KEY_ANALOG_CONTROLLER, true)
        val consoleRegion = p.getInt(KEY_CONSOLE_REGION, 0)
        val cpuMode = p.getInt(KEY_CPU_MODE, 2)
        val memcard1 = p.getInt(KEY_MEMCARD1, 2)
        val memcard2 = p.getInt(KEY_MEMCARD2, 0)
        val texReplaceEnable = p.getBoolean(KEY_TEX_REPLACE_ENABLE, false)
        val texReplaceVram = p.getBoolean(KEY_TEX_REPLACE_VRAM, false)
        val texPreload = p.getBoolean(KEY_TEX_PRELOAD, false)
        val texDump = p.getBoolean(KEY_TEX_DUMP, false)
        val texDumpVram = p.getBoolean(KEY_TEX_DUMP_VRAM, false)
        // The texture cache is required for texture dumping/replacements. Default to enabled so the feature works out of
        // the box, and keep it enabled while any texture feature is active.
        val storedTextureCache = p.getBoolean(KEY_TEX_CACHE, true)
        val textureFeaturesEnabled = texReplaceEnable || texReplaceVram || texPreload || texDump || texDumpVram
        val enableTextureCache = storedTextureCache || textureFeaturesEnabled
        if (enableTextureCache && !storedTextureCache)
            p.edit().putBoolean(KEY_TEX_CACHE, true).apply()
        val achievementsEnabled = p.getBoolean(KEY_ACHIEVEMENTS_ENABLED, false)
        val achievementsHardcore = p.getBoolean(KEY_ACHIEVEMENTS_HARDCORE, false)
        val achievementsNotifications = p.getBoolean(KEY_ACHIEVEMENTS_NOTIFICATIONS, true)
        val texturesDir = getTexturesDir(context)

        val eeCycleRate = p.getInt(KEY_EE_CYCLE_RATE, 0)
        val eeCycleSkip = p.getInt(KEY_EE_CYCLE_SKIP, 0)
        val instantVu1 = p.getBoolean(KEY_INSTANT_VU1, true)
        val mipmap = p.getInt(KEY_MIPMAP, 1)
        val tvShader = p.getInt(KEY_TV_SHADER, 0)

        try {
            val base = ConfigStore.loadGlobal()
            val rendererStr = when (renderer) {
                NativeLib.RENDERER_VULKAN -> "vulkan"
                NativeLib.RENDERER_OPENGL_ES -> "opengl"
                NativeLib.RENDERER_SOFTWARE -> "software"
                else -> "auto"
            }
            val updated = base.copy(
                cpu = base.cpu.copy(
                    eeCycleRate = eeCycleRate.coerceIn(-3, 3),
                    eeCycleSkip = eeCycleSkip.coerceIn(0, 3),
                    vu1Instant = instantVu1
                ),
                audio = base.audio.copy(
                    audioVolume = audioVolume.coerceIn(0, 200),
                    audioMuted = audioMuted
                ),
                emuCore = base.emuCore.copy(
                    enableFastBoot = fastBoot,
                    enableWideScreenPatches = widescreen,
                    achievements = base.emuCore.achievements.copy(
                        enabled = achievementsEnabled,
                        hardcore = achievementsHardcore,
                        notifications = achievementsNotifications,
                        leaderboardNotifications = achievementsNotifications
                    )
                ),
                graphics = base.graphics.copy(
                    textureFiltering = texFilter.coerceIn(0, 3),
                    hwMipmap = mipmap != 0,
                    tvShader = tvShader.coerceIn(0, 7),
                    loadTextureReplacements = texReplaceEnable,
                    precacheTextureReplacements = texPreload,
                    dumpReplaceableTextures = texDump,
                    lsfgEnabled = lsfgEnabled,
                    lsfgMultiplier = lsfgMultiplier,
                    lsfgDllPath = lsfgDllPath,
                    lsfgPerformance = lsfgPerformance,
                    lsfgFp16 = lsfgFp16,
                    lsfgFlowScale = lsfgFlowScale,
                    lsfgTargetRate = lsfgTargetRate
                ),
                output = base.output.copy(
                    renderer = rendererStr,
                    upscaleFloat = resScale.toFloat().coerceAtLeast(1f),
                    aspectRatio = aspectRatio.coerceIn(0, 8),
                    customDriverId = customDriverId
                ),
                osd = base.osd.copy(
                    osdShowFps = false,
                    osdShowSpeed = false,
                    osdShowMessages = showOsdMessages
                )
            )
            ConfigStore.saveGlobal(updated)
            NativeLib.applyConfigSettings(updated)
            if (!kr.co.iefriends.pcsx2.NativeApp.hasNoNativeBinary) {
                kr.co.iefriends.pcsx2.NativeApp.setAchievementsOption("UnlockSound", false)
            }
            NativeLib.nativeApplySystemSettings(fastBoot, analogController, biosMode)
        } catch (_: Throwable) {
            NativeLib.nativeSetRenderer(renderer)
            NativeLib.nativeSetAudioBackend(audioBackend)
            NativeLib.nativeApplyAudioSettings(audioVolume, audioMuted)
            NativeLib.nativeApplyGraphicsSettings(
                resScale, texFilter, pgxp, widescreen, aspectRatio,
                trueColor, showFps, showFps, msaaMode, downsampleMode
            )
            NativeLib.nativeApplySystemSettings(fastBoot, analogController, biosMode)
            NativeLib.applyPs2AdvancedSettings(eeCycleRate, eeCycleSkip, instantVu1, mipmap, tvShader)
        }
        NativeLib.nativeApplyTextureSettings(
            texReplaceEnable,
            texReplaceVram,
            texPreload,
            texDump,
            texDumpVram,
            enableTextureCache,
            texturesDir
        )
        applyDebugSettingsToNative(context)
        try {
            val installedDriver = if (customDriverId.isNotEmpty()) {
                com.armsx2.CustomDriver.listInstalled(context).firstOrNull { it.id == customDriverId }
            } else null
            com.armsx2.CustomDriver.applyDriverEnv()
            com.armsx2.CustomDriver.applyToNative(context, installedDriver)
        } catch (_: Throwable) {
        }
    }

    /** Copies bundled chtdb databases (cheats.zip, patches.zip) from assets into filesDir/resources. */
    fun ensureResourcesExtracted(context: Context) {
        val resourcesDir = File(context.filesDir, "resources").apply { mkdirs() }
        val appUpdateTime = try {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        } catch (_: Exception) {
            0L
        }
        for (name in listOf("cheats.zip", "patches.zip")) {
            val dest = File(resourcesDir, name)
            val marker = File(resourcesDir, ".$name.stamp")
            val stamped = if (marker.exists()) marker.readText().trim().toLongOrNull() ?: -1L else -1L
            val assetLen = try {
                context.assets.openFd("resources/$name").use { it.length }
            } catch (_: Exception) {
                -1L
            }
            val upToDate = dest.exists() && dest.length() > 0L && (
                (assetLen > 0L && dest.length() == assetLen) ||
                (assetLen <= 0L && appUpdateTime > 0L && stamped == appUpdateTime)
            )
            if (upToDate)
                continue
            try {
                context.assets.open("resources/$name").use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                if (appUpdateTime > 0L)
                    marker.writeText(appUpdateTime.toString())
            } catch (_: Exception) {
            }
        }
    }
}
