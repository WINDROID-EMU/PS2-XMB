package com.armsx2.xmb

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

/**
 * XMB settings frontend. The horizontal axis carries every emulator configuration group and the
 * vertical axis carries the options themselves (tap to change, badge shows the current value).
 */
class SettingsActivity : Activity() {

    companion object {
        const val EXTRA_CATEGORY = "extra_category"
        const val EXTRA_GAME_SERIAL = "extra_game_serial"
        const val EXTRA_GAME_TITLE = "extra_game_title"
        private const val REQUEST_PICK_BIOS = 3001
        private const val REQUEST_ADD_GAME_DIR = 3002
        private const val REQUEST_PICK_DRIVER_ZIP = 3003
        private const val REQUEST_PICK_LSFG_DLL = 3004
    }

    private lateinit var categoryBar: XmbCategoryBar
    private lateinit var itemList: XmbItemList
    private lateinit var statusLine: TextView
    private lateinit var gamepadNav: XmbGamepadNavigator

    private var currentCategory = 0
    private var singleCategoryMode = false
    private var gameSerial = ""
    private var gameTitle = ""
    private val perGameMode: Boolean get() = gameSerial.isNotEmpty()
    private lateinit var titleView: TextView
    private val categorySelection = IntArray(10)
    private val categoryItems = mutableListOf<MutableList<XmbItem>>()

    private val categoryLabels = listOf(
        "Geral", "BIOS", "Console", "Biblioteca", "Gráficos",
        "Texturas", "Conquistas", "Áudio", "Mem. Cards", "Controles"
    )
    // XMB menu icons from the reference theme (free floating white line art).
    private val categoryIcons = listOf(
        Xmb.ICON_ADVANCED, Xmb.ICON_SYSTEM, Xmb.ICON_CONSOLE, Xmb.ICON_SCRAPER, Xmb.ICON_UI,
        Xmb.ICON_UI, Xmb.ICON_ACHIEVEMENTS, Xmb.ICON_SOUND, Xmb.ICON_FOLDER, Xmb.ICON_CONTROLLERS
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        NativeLib.attachContext(this)
        ensureNativeInitialized()

        repeat(categoryLabels.size) { categoryItems.add(mutableListOf()) }

        gameSerial = intent.getStringExtra(EXTRA_GAME_SERIAL).orEmpty()
        gameTitle = intent.getStringExtra(EXTRA_GAME_TITLE).orEmpty()
        val hasCategoryExtra = intent.hasExtra(EXTRA_CATEGORY) || perGameMode
        val initialCategory = intent.getIntExtra(EXTRA_CATEGORY, 0).coerceIn(0, categoryLabels.lastIndex)
        singleCategoryMode = hasCategoryExtra
        currentCategory = initialCategory

        val root = FrameLayout(this)
        root.addView(XmbWaveBackground(this), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        content.addView(buildTopBar(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        content.addView(View(this), LinearLayout.LayoutParams(MATCH_PARENT, 0, if (singleCategoryMode) 0.03f else 0.055f))

        categoryBar = XmbCategoryBar(this).apply {
            setCategories(categoryLabels, categoryIcons)
            visibility = if (singleCategoryMode) View.GONE else View.VISIBLE
            onCategorySelected = { index ->
                XmbSound.systemBrowse(this@SettingsActivity)
                selectCategory(index)
            }
        }
        content.addView(categoryBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        content.addView(View(this), LinearLayout.LayoutParams(MATCH_PARENT, 0, if (singleCategoryMode) 0f else 0.02f))

        itemList = XmbItemList(this).apply {
            setPadding(Xmb.dp(this@SettingsActivity, 18f), 0, Xmb.dp(this@SettingsActivity, 10f), 0)
            onItemActivated = { index ->
                XmbSound.select(this@SettingsActivity)
                categoryItems.getOrNull(currentCategory)?.getOrNull(index)?.action?.invoke()
            }
            onSelectionChanged = { index ->
                XmbSound.scroll(this@SettingsActivity)
                categorySelection[currentCategory] = index
            }
        }
        content.addView(itemList, LinearLayout.LayoutParams(MATCH_PARENT, 0, if (singleCategoryMode) 0.85f else 0.78f))

        content.addView(buildLegend(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        root.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        gamepadNav = XmbGamepadNavigator(this, categoryBar, itemList) { finish() }
        setContentView(root)

        categoryBar.select(initialCategory, notify = false)
        rebuildItems()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::gamepadNav.isInitialized) {
            if (event.action == KeyEvent.ACTION_DOWN && gamepadNav.onKeyDown(event.keyCode, event))
                return true
            if (event.action == KeyEvent.ACTION_UP && gamepadNav.isNavKey(event.keyCode))
                return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (::gamepadNav.isInitialized && gamepadNav.onGenericMotionEvent(event))
            return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onResume() {
        super.onResume()
        // The window is ready here, so the system bars can be hidden safely.
        hideXmbSystemUi()
        ensureNativeInitialized()
        refreshStatusLine()
        rebuildItems()
    }

    /** PS3-style full screen: lays the XMB out behind the bars and hides them (no black strip). */
    @Suppress("DEPRECATION")
    private fun hideXmbSystemUi() {
        window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        // Draw into the camera cutout too, otherwise MIUI keeps a black strip there.
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

        window.insetsController?.let { controller ->
            controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus)
            hideXmbSystemUi()
    }

    // ---------------------------------------------------------------------------------------------
    // XMB shell
    // ---------------------------------------------------------------------------------------------

    private fun buildTopBar(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Xmb.dp(this@SettingsActivity, 12f), Xmb.dp(this@SettingsActivity, 14f), Xmb.dp(this@SettingsActivity, 16f), 0)
        }

        val back = Xmb.squareIcon(this, "←", 36, false, Color.WHITE, 16f).apply {
            setOnClickListener { finish() }
        }
        row.addView(back, LinearLayout.LayoutParams(Xmb.dp(this, 36f), Xmb.dp(this, 36f)))

        titleView = TextView(this).apply {
            text = when {
                perGameMode -> "Jogo: ${gameTitle.ifEmpty { gameSerial }}"
                singleCategoryMode -> categoryLabels[currentCategory]
                else -> ""
            }
            textSize = 18f
            typeface = Xmb.bold(this@SettingsActivity)
            setTextColor(Color.WHITE)
            Xmb.shadow(this)
            visibility = if (singleCategoryMode) View.VISIBLE else View.GONE
        }
        row.addView(titleView, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            leftMargin = Xmb.dp(this@SettingsActivity, 14f)
        })

        row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        // Clock, date and status line removed: the XMB is cleaner and the screen stays full.
        statusLine = TextView(this)
        return row
    }

    private fun buildLegend(): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Xmb.dp(this@SettingsActivity, 20f), Xmb.dp(this@SettingsActivity, 8f), Xmb.dp(this@SettingsActivity, 20f), Xmb.dp(this@SettingsActivity, 14f))
        }
        row.addView(Xmb.legendItem(this, Xmb.BUTTON_B, null, "Alterar"))
        if (!singleCategoryMode)
            row.addView(Xmb.legendItem(this, null, "◀▶", "Categoria"))
        row.addView(Xmb.legendItem(this, null, "▲▼", "Rolar"))
        return row
    }

    private fun refreshStatusLine() {
        statusLine.text = "${categoryLabels.size} grupos • RA: ${achievementsShortStatus()}"
    }

    private fun achievementsShortStatus(): String {
        return try {
            val state = NativeLib.nativeGetAchievementsState()
            when {
                state.size < 15 -> "OFF"
                state[2] == "1" -> "ON (${state[3]})"
                state[12] == "1" -> "LOGIN..."
                else -> "OFF"
            }
        } catch (e: Throwable) {
            "OFF"
        }
    }

    private fun selectCategory(index: Int) {
        currentCategory = index.coerceIn(0, categoryLabels.size - 1)
        rebuildItems()
    }

    private fun rebuildItems() {
        categoryItems[currentCategory] = buildCategoryItems(currentCategory)
        itemList.setItems(categoryItems[currentCategory], categorySelection[currentCategory])
        categorySelection[currentCategory] = itemList.selectedIndex
        refreshStatusLine()
    }

    private fun applyAndRefresh() {
        PrefsHelper.applyAllSettingsToNative(this)
        rebuildItems()
    }

    private fun dp(value: Int): Int = Xmb.dp(this, value.toFloat())

    // ---------------------------------------------------------------------------------------------
    // Item builders
    // ---------------------------------------------------------------------------------------------

    private fun buildCategoryItems(category: Int): MutableList<XmbItem> {
        val items = mutableListOf<XmbItem>()
        if (perGameMode) {
            buildPerGameItems(items)
            return items
        }
        when (category) {
            0 -> buildGeneralItems(items)
            1 -> buildBiosItems(items)
            2 -> buildConsoleItems(items)
            3 -> buildLibraryItems(items)
            4 -> buildGraphicsItems(items)
            5 -> buildTextureItems(items)
            6 -> buildAchievementItems(items)
            7 -> buildAudioItems(items)
            8 -> buildMemoryCardItems(items)
            else -> buildControllerItems(items)
        }
        return items
    }

    private fun buildPerGameItems(items: MutableList<XmbItem>) {
        val raw = NativeLib.nativeGetGameSettings(gameSerial)
        val map = mutableMapOf<String, String>()
        for (line in raw) {
            val parts = line.split('\t', limit = 3)
            if (parts.size == 3)
                map["${parts[0]}/${parts[1]}"] = parts[2]
        }

        fun perGameList(
            title: String,
            section: String,
            key: String,
            labels: Array<String>,
            values: Array<String>
        ): XmbItem {
            val currentVal = map["$section/$key"] ?: ""
            val idx = values.indexOf(currentVal).let { if (it >= 0) it else 0 }
            val isOverridden = idx > 0
            return XmbItem(
                title = title,
                subtitle = if (isOverridden) "Sobrescrito: ${labels[idx]}" else "Usar configuração global",
                badge = if (isOverridden) labels[idx] else "GLOBAL",
                badgeColor = if (isOverridden) Xmb.ACCENT else 0x99FFFFFF.toInt()
            ) {
                XmbDialog.showItems(
                    activity = this,
                    title = title,
                    items = labels,
                    selectedIndex = idx
                ) { which ->
                    NativeLib.nativeSetGameSetting(gameSerial, section, key, values[which])
                    rebuildItems()
                }
            }
        }

        fun perGameBool(title: String, section: String, key: String): XmbItem =
            perGameList(
                title, section, key,
                arrayOf("Usar Global", "Ativado", "Desativado"),
                arrayOf("", "true", "false")
            )

        items.add(perGameList(
            "Renderer", "GPU", "Renderer",
            arrayOf("Usar Global", "OpenGL ES 3", "Vulkan", "Software"),
            arrayOf("", "OpenGL", "Vulkan", "Software")
        ))
        items.add(perGameList(
            "Escala de Resolução Interna", "GPU", "ResolutionScale",
            arrayOf("Usar Global", "1x Native", "2x (480p)", "3x (720p)", "4x (960p)", "5x (1080p)", "6x", "8x"),
            arrayOf("", "1", "2", "3", "4", "5", "6", "8")
        ))
        items.add(perGameList(
            "Filtro de Texturas", "GPU", "TextureFilter",
            arrayOf("Usar Global", "Nearest", "Bilinear", "Sharp Bilinear", "xBR"),
            arrayOf("", "Nearest", "Bilinear", "SharpBilinear", "xBR")
        ))
        items.add(perGameList(
            "Proporção de Tela", "EmuCore/GS", "AspectRatio",
            arrayOf("Usar Global", "Fullscreen (Stretch To Fill)", "Auto (Game Native)", "4:3", "16:9", "10:7", "21:9", "20:9", "19.5:9"),
            arrayOf("", "Stretch", "Auto 4:3/3:2", "4:3", "16:9", "10:7", "21:9", "20:9", "19.5:9")
        ))
        items.add(perGameBool("Correção de Geometria (PGXP)", "GPU", "PGXPEnable"))
        items.add(perGameBool("Widescreen Hack", "EmuCore", "EnableWideScreenPatches"))
        items.add(perGameBool("True Color (24-bit)", "GPU", "TrueColor"))

        // MSAA / SSAA combines GPU/Multisamples and GPU/PerSampleShading
        run {
            val ms = map["GPU/Multisamples"]?.toIntOrNull()
            val pss = map["GPU/PerSampleShading"] == "true"
            val msaaIdx = when {
                ms == null && !map.containsKey("GPU/PerSampleShading") -> 0
                ms == 2 && !pss -> 2
                ms == 4 && !pss -> 3
                ms == 8 && !pss -> 4
                ms == 2 && pss -> 5
                ms == 4 && pss -> 6
                ms == 8 && pss -> 7
                else -> 1
            }
            val msaaLabels = arrayOf("Usar Global", "Desativado", "2x MSAA", "4x MSAA", "8x MSAA", "2x SSAA", "4x SSAA", "8x SSAA")
            val samples = arrayOf("", "1", "2", "4", "8", "2", "4", "8")
            val ssaaFlags = arrayOf("", "false", "false", "false", "false", "true", "true", "true")
            items.add(XmbItem(
                title = "Antialiasing (MSAA / SSAA)",
                subtitle = if (msaaIdx > 0) "Sobrescrito: ${msaaLabels[msaaIdx]}" else "Usar configuração global",
                badge = if (msaaIdx > 0) msaaLabels[msaaIdx] else "GLOBAL",
                badgeColor = if (msaaIdx > 0) Xmb.ACCENT else 0x99FFFFFF.toInt()
            ) {
                XmbDialog.showItems(
                    activity = this,
                    title = "Antialiasing (MSAA / SSAA)",
                    items = msaaLabels,
                    selectedIndex = msaaIdx
                ) { which ->
                    NativeLib.nativeSetGameSetting(gameSerial, "GPU", "Multisamples", samples[which])
                    NativeLib.nativeSetGameSetting(gameSerial, "GPU", "PerSampleShading", ssaaFlags[which])
                    rebuildItems()
                }
            })
        }

        items.add(perGameList(
            "Downsampling (SSAA / Adaptativo)", "GPU", "DownsampleMode",
            arrayOf("Usar Global", "Desativado", "Box (SSAA)", "Adaptativo"),
            arrayOf("", "Disabled", "Box", "Adaptive")
        ))
        items.add(perGameList(
            "Região do Console", "Console", "Region",
            arrayOf("Usar Global", "Auto-Detect", "NTSC-J", "NTSC-U/C", "PAL"),
            arrayOf("", "Auto", "NTSC-J", "NTSC-U", "PAL")
        ))
        items.add(perGameList(
            "Modo de Execução da CPU", "CPU", "ExecutionMode",
            arrayOf("Usar Global", "Interpreter", "Cached Interpreter", "Recompiler"),
            arrayOf("", "Interpreter", "CachedInterpreter", "Recompiler")
        ))
        items.add(perGameBool("Fast Boot (pular abertura)", "BIOS", "PatchFastBoot"))
        items.add(perGameList(
            "Tipo de Controle (Porta 1)", "Controller1", "Type",
            arrayOf("Usar Global", "Digital", "DualShock (Analógico)"),
            arrayOf("", "DigitalController", "AnalogController")
        ))
        items.add(perGameList(
            "Memory Card Slot 1", "MemoryCards", "Card1Type",
            arrayOf("Usar Global", "None", "Shared", "Per-Game (Title)", "Per-Game (Serial)", "Non-Persistent"),
            arrayOf("", "None", "Shared", "PerGameTitle", "PerGame", "NonPersistent")
        ))
        items.add(perGameList(
            "Memory Card Slot 2", "MemoryCards", "Card2Type",
            arrayOf("Usar Global", "None", "Shared", "Per-Game (Title)", "Per-Game (Serial)", "Non-Persistent"),
            arrayOf("", "None", "Shared", "PerGameTitle", "PerGame", "NonPersistent")
        ))

        items.add(actionItem(
            "Restaurar Padrão Global",
            "Remove todas as configurações personalizadas deste jogo ($gameSerial)",
            "RESET", Xmb.PS1_CIRCLE
        ) {
            XmbDialog.show(
                activity = this,
                title = "Restaurar Padrão Global",
                iconAsset = Xmb.ICON_UI,
                message = "Remover todas as sobrescritas de $gameTitle ($gameSerial)?",
                primaryLabel = "Restaurar",
                onPrimary = {
                    NativeLib.nativeClearGameSettings(gameSerial)
                    rebuildItems()
                    XmbToast.show(this, "Configurações do jogo restauradas", Xmb.ICON_SYSTEM)
                },
                secondaryLabel = "Cancelar"
            )
        })
    }

    private fun switchItem(
        title: String,
        subtitle: String,
        key: String,
        defaultValue: Boolean,
        onChanged: ((Boolean) -> Unit)? = null
    ): XmbItem {
        val prefs = PrefsHelper.prefs(this)
        val value = prefs.getBoolean(key, defaultValue)
        return XmbItem(
            title, subtitle, if (value) "ON" else "OFF",
            if (value) Xmb.PS1_TRIANGLE else 0x99FFFFFF.toInt()
        ) {
            val next = !PrefsHelper.prefs(this).getBoolean(key, defaultValue)
            PrefsHelper.prefs(this).edit().putBoolean(key, next).apply()
            onChanged?.invoke(next)
            applyAndRefresh()
        }
    }

    private fun listItem(
        title: String,
        options: Array<String>,
        currentIndex: Int,
        onSelected: (Int) -> Unit
    ): XmbItem {
        val index = currentIndex.coerceIn(0, options.lastIndex)
        return XmbItem(
            title, "Atual: ${options[index]}", "${index + 1}/${options.size}", Xmb.ACCENT
        ) {
            XmbDialog.showItems(
                activity = this,
                title = title,
                items = options,
                selectedIndex = index
            ) { which ->
                onSelected(which)
                applyAndRefresh()
            }
        }
    }

    private fun actionItem(
        title: String,
        subtitle: String,
        badge: String,
        badgeColor: Int = Color.WHITE,
        action: () -> Unit
    ): XmbItem {
        return XmbItem(title, subtitle, badge, badgeColor) { action() }
    }

    private fun buildGeneralItems(items: MutableList<XmbItem>) {
        val prefs = PrefsHelper.prefs(this)
        items.add(switchItem(
            "Mostrar FPS e Velocidade",
            "Exibe a taxa de quadros e a porcentagem de velocidade no canto",
            PrefsHelper.KEY_SHOW_FPS, false
        ))

        items.add(switchItem(
            "Mensagens na Tela (OSD)",
            "Exibe avisos do emulador na tela ao iniciar ou jogar",
            PrefsHelper.KEY_SHOW_OSD_MESSAGES, false
        ))

        items.add(actionItem(
            "Gerenciar Acesso a Arquivos",
            if (Environment.isExternalStorageManager()) "Concedido — pastas externas podem ser lidas" else
                "Necessário — conceder acesso a todos os arquivos",
            "PERM", Xmb.PS1_CIRCLE
        ) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        })

        val debugOn = PrefsHelper.isDebugLogEnabled(this)
        items.add(switchItem(
            "Debug Total (Log em Arquivo)",
            if (debugOn) "Gravando em ${PrefsHelper.getDebugLogFile(this).absolutePath}"
            else "Registra tudo do emulador em ARMSX2/armsx2_debug.log (deixa mais lento)",
            PrefsHelper.KEY_DEBUG_LOG, false
        ) { enabled ->
            ensureNativeInitialized()
            DebugLogger.onToggled(this, enabled)
            val msg = if (enabled) {
                if (Environment.isExternalStorageManager())
                    "Debug ativado: ARMSX2/armsx2_debug.log"
                else
                    "Debug ativado (sem acesso a todos os arquivos): Android/data/$packageName/files/ARMSX2"
            } else {
                "Debug desativado"
            }
            XmbToast.show(this, msg, Xmb.ICON_SYSTEM, longDuration = true)
        })

        items.add(actionItem(
            "Atualizar Estado",
            "Reaplicar todas as configurações no núcleo de emulação",
            "↻", Xmb.PS1_YELLOW
        ) {
            PrefsHelper.applyAllSettingsToNative(this)
            XmbToast.show(this, "Configurações aplicadas", Xmb.ICON_SYSTEM)
        })

        items.add(XmbItem(
            "Versão",
            "ARMSX2 Android • arm64-v8a • XMB",
            "INFO", 0x99FFFFFF.toInt()
        ) {
            XmbToast.show(this, "ARMSX2 XMB para Android (arm64-v8a)", Xmb.ICON_SYSTEM)
        })
    }

    private fun buildBiosItems(items: MutableList<XmbItem>) {
        val prefs = PrefsHelper.prefs(this)
        items.add(listItem(
            "Modo de BIOS",
            PrefsHelper.BIOS_MODE_LABELS,
            prefs.getInt(PrefsHelper.KEY_BIOS_MODE, 2)
        ) { prefs.edit().putInt(PrefsHelper.KEY_BIOS_MODE, it).apply() })

        val installed = prefs.getString(PrefsHelper.KEY_BIOS_NAME, null)
        items.add(actionItem(
            "Selecionar Arquivo BIOS",
            installed?.let { "Instalado: $it" } ?: "Nenhum BIOS selecionado (.bin)",
            "BIOS", Xmb.PS1_CROSS
        ) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, REQUEST_PICK_BIOS)
        })

        items.add(switchItem(
            "Fast Boot (pular abertura)",
            "Ignora o logo de inicialização do PlayStation e inicia o jogo direto",
            PrefsHelper.KEY_FAST_BOOT, true
        ))
    }

    private fun buildConsoleItems(items: MutableList<XmbItem>) {
        val prefs = PrefsHelper.prefs(this)
        items.add(listItem(
            "Região do Console",
            PrefsHelper.CONSOLE_REGION_LABELS,
            prefs.getInt(PrefsHelper.KEY_CONSOLE_REGION, 0)
        ) { prefs.edit().putInt(PrefsHelper.KEY_CONSOLE_REGION, it).apply() })

        items.add(listItem(
            "Modo de Execução da CPU",
            PrefsHelper.CPU_MODE_LABELS,
            prefs.getInt(PrefsHelper.KEY_CPU_MODE, 2)
        ) { prefs.edit().putInt(PrefsHelper.KEY_CPU_MODE, it).apply() })
    }

    private fun buildLibraryItems(items: MutableList<XmbItem>) {
        items.add(actionItem(
            "Adicionar Pasta de Jogos",
            "Escolher um diretório com imagens de PS1 (ISO, CUE, CHD, PBP)",
            "DIR", Xmb.PS1_CROSS
        ) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_ADD_GAME_DIR)
        })

        items.add(actionItem(
            "Reescanear Todos os Jogos",
            "Atualiza o catálogo a partir dos diretórios configurados",
            "SCAN", Xmb.PS1_SQUARE
        ) {
            val dirs = PrefsHelper.getGameDirs(this).toTypedArray()
            Thread {
                val entries = NativeLib.nativeScanGames(dirs, true)
                runOnUiThread {
                    XmbToast.show(this, "${entries.size} jogo(s) encontrados", Xmb.ICON_GAMES)
                }
            }.start()
        })

        val dirs = PrefsHelper.getGameDirs(this)
        if (dirs.isEmpty()) {
            items.add(actionItem(
                "Nenhuma Pasta Configurada",
                "Toque para adicionar o diretório das suas imagens de PS1",
                "—", 0x99FFFFFF.toInt()
            ) {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_ADD_GAME_DIR)
            })
        } else {
            for (dir in dirs) {
                items.add(actionItem(
                    "Pasta de Jogos",
                    dir,
                    "DIR", Color.WHITE
                ) {
                    XmbDialog.show(
                        activity = this,
                        title = "Remover Pasta",
                        iconAsset = Xmb.ICON_FOLDER,
                        message = dir,
                        primaryLabel = "Remover",
                        onPrimary = {
                            val updated = PrefsHelper.getGameDirs(this)
                            updated.remove(dir)
                            PrefsHelper.setGameDirs(this, updated)
                            applyAndRefresh()
                        },
                        secondaryLabel = "Cancelar"
                    )
                })
            }
        }
    }

    private fun buildGraphicsItems(items: MutableList<XmbItem>) {
        val prefs = PrefsHelper.prefs(this)
        items.add(listItem(
            "Renderer", PrefsHelper.RENDERER_LABELS,
            prefs.getInt(PrefsHelper.KEY_RENDERER, NativeLib.RENDERER_VULKAN)
        ) { prefs.edit().putInt(PrefsHelper.KEY_RENDERER, it).apply() })

        val resScale = prefs.getInt(PrefsHelper.KEY_RES_SCALE, 1)
        items.add(listItem(
            "Escala de Resolução Interna", PrefsHelper.RESOLUTION_LABELS,
            PrefsHelper.RESOLUTION_SCALES.indexOf(resScale).coerceAtLeast(0)
        ) { prefs.edit().putInt(PrefsHelper.KEY_RES_SCALE, PrefsHelper.RESOLUTION_SCALES[it]).apply() })

        items.add(listItem(
            "Filtro de Texturas", PrefsHelper.TEXTURE_FILTER_LABELS,
            prefs.getInt(PrefsHelper.KEY_TEX_FILTER, 0)
        ) { prefs.edit().putInt(PrefsHelper.KEY_TEX_FILTER, it).apply() })

        items.add(listItem(
            "Proporção de Tela", PrefsHelper.ASPECT_RATIO_LABELS,
            prefs.getInt(PrefsHelper.KEY_ASPECT_RATIO, 0).coerceIn(0, PrefsHelper.ASPECT_RATIO_LABELS.lastIndex)
        ) { prefs.edit().putInt(PrefsHelper.KEY_ASPECT_RATIO, it).apply() })

        val eeCycleRates = arrayOf("-3 (50%)", "-2 (60%)", "-1 (75%)", "0 (100% Normal)", "1 (130%)", "2 (180%)", "3 (300%)")
        val curCycleRateIdx = (prefs.getInt(PrefsHelper.KEY_EE_CYCLE_RATE, 0) + 3).coerceIn(0, eeCycleRates.lastIndex)
        items.add(listItem("EE Cycle Rate (PS2)", eeCycleRates, curCycleRateIdx) {
            prefs.edit().putInt(PrefsHelper.KEY_EE_CYCLE_RATE, it - 3).apply()
        })

        val eeCycleSkips = arrayOf("0 (Normal)", "1 (Mild)", "2 (Moderate)", "3 (Maximum)")
        items.add(listItem(
            "EE Cycle Skip (PS2)", eeCycleSkips,
            prefs.getInt(PrefsHelper.KEY_EE_CYCLE_SKIP, 0).coerceIn(0, eeCycleSkips.lastIndex)
        ) { prefs.edit().putInt(PrefsHelper.KEY_EE_CYCLE_SKIP, it).apply() })

        items.add(switchItem(
            "Instant VU1 (PS2)",
            "Acelera a emulação de VU1 na maioria dos jogos PS2",
            PrefsHelper.KEY_INSTANT_VU1, true
        ))

        items.add(switchItem(
            "Widescreen Patches (16:9)",
            "Ativa patches widescreen do PS2 quando disponíveis",
            PrefsHelper.KEY_WIDESCREEN, false
        ))

        items.add(listItem(
            "Antialiasing (MSAA / SSAA)",
            PrefsHelper.MSAA_MODE_LABELS,
            prefs.getInt(PrefsHelper.KEY_MSAA_MODE, 0)
        ) { prefs.edit().putInt(PrefsHelper.KEY_MSAA_MODE, it).apply() })

        items.add(listItem(
            "Downsampling (SSAA / Adaptativo)",
            PrefsHelper.DOWNSAMPLE_MODE_LABELS,
            prefs.getInt(PrefsHelper.KEY_DOWNSAMPLE_MODE, 0)
        ) { prefs.edit().putInt(PrefsHelper.KEY_DOWNSAMPLE_MODE, it).apply() })

        val installedDrivers = com.armsx2.CustomDriver.listInstalled(this)
        val activeDriverId = prefs.getString(PrefsHelper.KEY_CUSTOM_DRIVER_ID, "") ?: ""
        val activeDriver = installedDrivers.firstOrNull { it.id == activeDriverId }
        items.add(actionItem(
            "Driver GPU Customizado (Turnip)",
            activeDriver?.let { "Ativo: ${it.name} (${it.version})" } ?: "Usando driver padrão do sistema (Vulkan)",
            if (activeDriver != null) "TURNIP" else "SYS",
            if (activeDriver != null) Xmb.ACCENT else 0x99FFFFFF.toInt()
        ) { showCustomDriverDialog() })

        val ubwcHint = com.armsx2.CustomDriver.ubwcFlagHint()
        items.add(XmbItem(
            title = "Turnip: UBWC Flag Hint",
            subtitle = "Ativa FD_DEV_FEATURES enable_tp_ubwc_flag_hint=1 (corrige falhas visuais em alguns Turnips)",
            badge = if (ubwcHint) "ON" else "OFF",
            badgeColor = if (ubwcHint) Xmb.ACCENT else 0x99FFFFFF.toInt()
        ) {
            com.armsx2.CustomDriver.setUbwcFlagHint(!ubwcHint)
            rebuildItems()
        })

        buildLsfgGraphicsItems(items, prefs)
    }

    private fun lsfgStatusText(dllPath: String): String {
        if (kr.co.iefriends.pcsx2.NativeApp.hasNoNativeBinary) return "Núcleo indisponível"
        return when (kr.co.iefriends.pcsx2.NativeApp.lsfgAvailability(dllPath)) {
            0 -> "Pronto para uso (Vulkan)"
            1 -> "Indisponível nesta compilação"
            2 -> "Requer renderizador Vulkan"
            3 -> "GPU não suportada (requer Adreno 7xx+, 6xx Turnip ou Mali)"
            4 -> "Importe o arquivo Lossless.dll abaixo"
            5 -> "Arquivo Lossless.dll inválido ou ilegível"
            6 -> "Falha ao inicializar LSFG neste dispositivo"
            7 -> "Dispositivo perdido — reative para tentar novamente"
            else -> "Indisponível"
        }
    }

    private fun buildLsfgGraphicsItems(items: MutableList<XmbItem>, prefs: android.content.SharedPreferences) {
        val dllPath = prefs.getString(PrefsHelper.KEY_LSFG_DLL_PATH, "") ?: ""
        val hasDll = dllPath.isNotEmpty() && File(dllPath).exists()

        items.add(switchItem(
            "FrameGen (Lossless Scaling)",
            lsfgStatusText(dllPath),
            PrefsHelper.KEY_LSFG_ENABLED, false
        ) {
            if (prefs.getBoolean(PrefsHelper.KEY_LSFG_ENABLED, false) && !kr.co.iefriends.pcsx2.NativeApp.hasNoNativeBinary) {
                kr.co.iefriends.pcsx2.NativeApp.lsfgRetry()
            }
        })

        items.add(actionItem(
            "Arquivo Lossless.dll (FrameGen)",
            if (hasDll) "Importado: ${File(dllPath).name}" else "Nenhum arquivo selecionado — toque para importar Lossless.dll",
            if (hasDll) "DLL" else "PICK",
            if (hasDll) Xmb.ACCENT else 0x99FFFFFF.toInt()
        ) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(intent, REQUEST_PICK_LSFG_DLL)
        })

        val mult = prefs.getInt(PrefsHelper.KEY_LSFG_MULTIPLIER, 2)
        val multIdx = PrefsHelper.LSFG_MULTIPLIER_VALUES.indexOf(mult).coerceAtLeast(0)
        items.add(listItem(
            "FrameGen: Multiplicador",
            PrefsHelper.LSFG_MULTIPLIER_LABELS,
            multIdx
        ) { prefs.edit().putInt(PrefsHelper.KEY_LSFG_MULTIPLIER, PrefsHelper.LSFG_MULTIPLIER_VALUES[it]).apply() })

        items.add(switchItem(
            "FrameGen: Modo Performance (3.1p)",
            "Usa shaders mais leves recomendados para GPUs mobile",
            PrefsHelper.KEY_LSFG_PERFORMANCE, true
        ))

        items.add(switchItem(
            "FrameGen: Precisão FP16",
            "Usa shaders half-precision (mais rápido em GPUs compatíveis)",
            PrefsHelper.KEY_LSFG_FP16, false
        ))

        val flow = prefs.getInt(PrefsHelper.KEY_LSFG_FLOW_SCALE, 100)
        val flowIdx = PrefsHelper.LSFG_FLOW_SCALE_VALUES.indexOf(flow).coerceAtLeast(PrefsHelper.LSFG_FLOW_SCALE_VALUES.lastIndex)
        items.add(listItem(
            "FrameGen: Flow Scale",
            PrefsHelper.LSFG_FLOW_SCALE_LABELS,
            flowIdx
        ) { prefs.edit().putInt(PrefsHelper.KEY_LSFG_FLOW_SCALE, PrefsHelper.LSFG_FLOW_SCALE_VALUES[it]).apply() })

        val targetRate = prefs.getInt(PrefsHelper.KEY_LSFG_TARGET_RATE, 0)
        val targetIdx = PrefsHelper.LSFG_TARGET_RATE_VALUES.indexOf(targetRate).coerceAtLeast(0)
        items.add(listItem(
            "FrameGen: Taxa Alvo (Adaptativo)",
            PrefsHelper.LSFG_TARGET_RATE_LABELS,
            targetIdx
        ) { prefs.edit().putInt(PrefsHelper.KEY_LSFG_TARGET_RATE, PrefsHelper.LSFG_TARGET_RATE_VALUES[it]).apply() })
    }

    private fun showCustomDriverDialog() {
        val prefs = PrefsHelper.prefs(this)
        val installed = com.armsx2.CustomDriver.listInstalled(this)
        val activeId = prefs.getString(PrefsHelper.KEY_CUSTOM_DRIVER_ID, "") ?: ""

        val labels = mutableListOf<String>()
        labels.add(if (activeId.isEmpty()) "✓ Driver Padrão do Sistema" else "Driver Padrão do Sistema")
        labels.add("Baixar Driver Turnip (Online)")
        labels.add("Instalar Driver via Arquivo (.zip)")
        for (d in installed) {
            val prefix = if (d.id == activeId) "✓ " else ""
            labels.add("$prefix${d.name} (${d.version})")
        }

        XmbDialog.showItems(
            activity = this,
            title = "Driver GPU Customizado (Turnip)",
            iconAsset = Xmb.ICON_GRAPHICS_INGAME,
            items = labels.toTypedArray(),
            cancelLabel = "Voltar"
        ) { idx ->
            when (idx) {
                0 -> {
                    prefs.edit().putString(PrefsHelper.KEY_CUSTOM_DRIVER_ID, "").apply()
                    rebuildItems()
                }
                1 -> showDownloadTurnipDialog()
                2 -> {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    startActivityForResult(intent, REQUEST_PICK_DRIVER_ZIP)
                }
                else -> {
                    val chosen = installed.getOrNull(idx - 3) ?: return@showItems
                    XmbDialog.show(
                        activity = this,
                        title = chosen.name,
                        iconAsset = Xmb.ICON_GRAPHICS_INGAME,
                        message = "Versão: ${chosen.version}\nArquivo: ${chosen.libraryName}",
                        primaryLabel = "Ativar",
                        onPrimary = {
                            prefs.edit().putString(PrefsHelper.KEY_CUSTOM_DRIVER_ID, chosen.id).apply()
                            rebuildItems()
                        },
                        neutralLabel = "Remover",
                        onNeutral = {
                            com.armsx2.CustomDriver.delete(chosen)
                            if (activeId == chosen.id) {
                                prefs.edit().putString(PrefsHelper.KEY_CUSTOM_DRIVER_ID, "").apply()
                            }
                            rebuildItems()
                        },
                        secondaryLabel = "Cancelar"
                    )
                }
            }
        }
    }

    private fun showDownloadTurnipDialog() {
        val loading = XmbDialog.show(
            activity = this,
            title = "Drivers Turnip",
            iconAsset = Xmb.ICON_GRAPHICS_INGAME,
            message = "Buscando drivers disponíveis no GitHub...",
            cancelable = false
        )
        Thread {
            val gpuRenderer = com.armsx2.GpuInfo.rendererName()
            val remoteList = runCatching { com.armsx2.CustomDriver.fetchRemote(gpuRenderer) }.getOrDefault(emptyList())
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (loading.isShowing) loading.dismiss()
                if (remoteList.isEmpty()) {
                    XmbToast.show(this, "Nenhum driver encontrado ou sem conexão", Xmb.ICON_GRAPHICS_INGAME, longDuration = true)
                    return@runOnUiThread
                }
                val labels = remoteList.map { "${it.title} (${it.source})" }.toTypedArray()
                XmbDialog.showItems(
                    activity = this,
                    title = "Baixar Driver Turnip",
                    iconAsset = Xmb.ICON_GRAPHICS_INGAME,
                    items = labels,
                    cancelLabel = "Voltar"
                ) { idx ->
                    val chosen = remoteList.getOrNull(idx) ?: return@showItems
                    val dlDialog = XmbDialog.show(
                        activity = this,
                        title = "Baixando Driver",
                        iconAsset = Xmb.ICON_GRAPHICS_INGAME,
                        message = "Baixando e instalando ${chosen.title}...",
                        cancelable = false
                    )
                    Thread {
                        val installed = runCatching { com.armsx2.CustomDriver.download(this, chosen) }.getOrNull()
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (dlDialog.isShowing) dlDialog.dismiss()
                            if (installed != null) {
                                PrefsHelper.prefs(this).edit().putString(PrefsHelper.KEY_CUSTOM_DRIVER_ID, installed.id).apply()
                                XmbToast.show(this, "Driver instalado e ativado: ${installed.name}", Xmb.ICON_GRAPHICS_INGAME)
                                rebuildItems()
                            } else {
                                XmbToast.show(this, "Falha ao baixar/instalar driver", Xmb.ICON_GRAPHICS_INGAME, longDuration = true)
                            }
                        }
                    }.start()
                }
            }
        }.start()
    }

    private fun buildTextureItems(items: MutableList<XmbItem>) {
        val prefs = PrefsHelper.prefs(this)
        items.add(switchItem(
            "Ativar Cache de Texturas",
            "Necessário para dump e substituição de texturas",
            PrefsHelper.KEY_TEX_CACHE, true
        ))

        items.add(switchItem(
            "Ativar Substituição de Texturas",
            "Carrega texturas PNG personalizadas da pasta de texturas",
            PrefsHelper.KEY_TEX_REPLACE_ENABLE, false
        ))

        items.add(switchItem(
            "Substituição de Escritas VRAM",
            "Substitui texturas enviadas por transferências CPU→VRAM",
            PrefsHelper.KEY_TEX_REPLACE_VRAM, false
        ))

        items.add(switchItem(
            "Pré-carregar Texturas",
            "Carrega todas as texturas de substituição na inicialização do jogo",
            PrefsHelper.KEY_TEX_PRELOAD, false
        ))

        items.add(switchItem(
            "Dump de Texturas",
            "Salva as texturas do jogo como PNG para edição",
            PrefsHelper.KEY_TEX_DUMP, false
        ))

        items.add(switchItem(
            "Dump de Escritas VRAM",
            "Salva texturas de escrita direta na VRAM como PNG",
            PrefsHelper.KEY_TEX_DUMP_VRAM, false
        ))

        items.add(actionItem(
            "Diretório de Texturas",
            PrefsHelper.getTexturesDir(this),
            "DIR", 0x99FFFFFF.toInt()
        ) {
            XmbToast.show(this, PrefsHelper.getTexturesDir(this), Xmb.ICON_GRAPHICS_INGAME, longDuration = true)
        })
    }

    private fun buildAchievementItems(items: MutableList<XmbItem>) {
        val prefs = PrefsHelper.prefs(this)
        items.add(switchItem(
            "Ativar RetroAchievements",
            "Rastreia conquistas, leaderboards e rich presence durante o jogo",
            PrefsHelper.KEY_ACHIEVEMENTS_ENABLED, false
        ) { applyAchievementPrefs() })

        items.add(switchItem(
            "Modo Hardcore",
            "Desativa save states, rewind e cheats. Vale a partir do próximo jogo",
            PrefsHelper.KEY_ACHIEVEMENTS_HARDCORE, false
        ) { applyAchievementPrefs() })

        items.add(switchItem(
            "Notificações de Conquistas",
            "Mostra o popup com o ícone ao desbloquear conquistas",
            PrefsHelper.KEY_ACHIEVEMENTS_NOTIFICATIONS, true
        ) { applyAchievementPrefs() })

        items.add(actionItem(
            "Conta RetroAchievements",
            achievementsStatusText(),
            "RA", Xmb.PS1_YELLOW
        ) { showAchievementsAccountDialog() })

        items.add(actionItem(
            "Criar Conta",
            "Abre retroachievements.org no navegador",
            "WEB", Xmb.ACCENT
        ) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://retroachievements.org/register")))
        })
    }

    private fun buildAudioItems(items: MutableList<XmbItem>) {
        val prefs = PrefsHelper.prefs(this)
        items.add(listItem(
            "Backend de Áudio", PrefsHelper.AUDIO_BACKEND_LABELS,
            prefs.getInt(PrefsHelper.KEY_AUDIO_BACKEND, NativeLib.AUDIO_AAUDIO)
        ) { prefs.edit().putInt(PrefsHelper.KEY_AUDIO_BACKEND, it).apply() })

        val volume = prefs.getInt(PrefsHelper.KEY_AUDIO_VOLUME, 100)
        items.add(XmbItem(
            "Volume de Saída", "Ganho da saída de áudio", "$volume%", Xmb.ACCENT
        ) { showVolumeDialog() })

        items.add(switchItem(
            "Silenciar Áudio",
            "Silencia toda a saída de som emulada",
            PrefsHelper.KEY_AUDIO_MUTED, false
        ))
    }

    private fun buildMemoryCardItems(items: MutableList<XmbItem>) {
        val prefs = PrefsHelper.prefs(this)
        items.add(listItem(
            "Tipo do Slot 1", PrefsHelper.MEMCARD_TYPE_LABELS,
            prefs.getInt(PrefsHelper.KEY_MEMCARD1, 2)
        ) { prefs.edit().putInt(PrefsHelper.KEY_MEMCARD1, it).apply() })

        items.add(listItem(
            "Tipo do Slot 2", PrefsHelper.MEMCARD_TYPE_LABELS,
            prefs.getInt(PrefsHelper.KEY_MEMCARD2, 0)
        ) { prefs.edit().putInt(PrefsHelper.KEY_MEMCARD2, it).apply() })
    }

    private fun buildControllerItems(items: MutableList<XmbItem>) {
        items.add(switchItem(
            "DualShock (Controle Analógico)",
            "Usa o controle analógico (DualShock) no lugar do controle digital",
            PrefsHelper.KEY_ANALOG_CONTROLLER, true
        ))

        items.add(switchItem(
            "Mostrar Controles na Tela",
            "Exibe o overlay de controle virtual quadrado durante o jogo",
            PrefsHelper.KEY_SHOW_TOUCH_CONTROLS, true
        ))

        items.add(XmbItem(
            "Editor do Controle Virtual",
            "Grade para mover os botões, com opacidade e tamanho por botão",
            "EDIT", Xmb.ACCENT, iconAsset = Xmb.ICON_CONTROLLERS
        ) {
            startActivity(Intent(this, ControllerEditorActivity::class.java))
        })

        items.add(actionItem(
            "Mapear Controle Físico",
            "Personalize os botões e gatilhos de gamepads Bluetooth/USB",
            "PAD", Xmb.PS1_CROSS
        ) {
            showPhysicalMappingDialog()
        })

        items.add(actionItem(
            "Configurar Hotkeys (Atalhos)",
            "Defina botões ou combinações para Fast Forward, Save State, Menu, etc.",
            "KEY", Xmb.PS1_SQUARE
        ) {
            showHotkeysDialog()
        })

        val dzPct = InputMapping.getDeadzonePercent(this)
        val dzValues = intArrayOf(5, 10, 15, 20, 25, 30, 35)
        val dzLabels = dzValues.map { "$it%" }.toTypedArray()
        items.add(listItem(
            "Deadzone do Analógico Físico",
            dzLabels,
            dzValues.indexOf(dzPct).let { if (it >= 0) it else 2 }
        ) { idx ->
            InputMapping.setDeadzonePercent(this, dzValues[idx])
        })

        items.add(actionItem(
            "Restaurar Controles Físicos",
            "Voltar mapeamentos de gamepad e hotkeys para o padrão",
            "RESET", Xmb.PS1_CIRCLE
        ) {
            XmbDialog.show(
                activity = this,
                title = "Restaurar Controles Físicos",
                iconAsset = Xmb.ICON_CONTROLLERS,
                message = "Restaurar todos os botões de gamepad, hotkeys e deadzone para o padrão?",
                primaryLabel = "Restaurar",
                onPrimary = {
                    InputMapping.resetDefaults(this)
                    rebuildItems()
                    XmbToast.show(this, "Controles físicos restaurados", Xmb.ICON_SYSTEM)
                },
                secondaryLabel = "Cancelar"
            )
        })
    }

    private fun showPhysicalMappingDialog() {
        val labels = InputMapping.PS1_BUTTONS.map { info ->
            val code = InputMapping.getButtonCode(this, info.button)
            "${info.label}  [${InputMapping.formatCode(code)}]"
        }.toTypedArray()

        XmbDialog.showItems(
            activity = this,
            title = "Mapear Controle Físico",
            iconAsset = Xmb.ICON_CONTROLLERS,
            items = labels,
            cancelLabel = "Fechar"
        ) { which ->
            val info = InputMapping.PS1_BUTTONS[which]
            showButtonCaptureDialog(info)
        }
    }

    private fun showButtonCaptureDialog(info: InputMapping.Ps1ButtonInfo) {
        val current = InputMapping.getButtonCode(this, info.button)
        val captureView = TextView(this).apply {
            text = "Atual: ${InputMapping.formatCode(current)}\n\nPressione um botão ou gatilho no controle..."
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(16), dp(12), dp(16))
            isFocusable = true
            isFocusableInTouchMode = true
        }

        val dialog = XmbDialog.show(
            activity = this,
            title = "Mapear ${info.label}",
            iconAsset = Xmb.ICON_CONTROLLERS,
            customContent = captureView,
            primaryLabel = "Limpar",
            onPrimary = {
                InputMapping.setButtonCode(this, info.button, 0)
                showPhysicalMappingDialog()
            },
            secondaryLabel = "Cancelar",
            onSecondary = { showPhysicalMappingDialog() }
        )

        captureView.requestFocus()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && isGamepadKey(keyCode, event)) {
                InputMapping.setButtonCode(this, info.button, keyCode)
                dialog.dismiss()
                showPhysicalMappingDialog()
                return@setOnKeyListener true
            }
            false
        }
        captureView.setOnGenericMotionListener { _, event ->
            if ((event.source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK ||
                event.action != MotionEvent.ACTION_MOVE
            ) return@setOnGenericMotionListener false

            val axes = intArrayOf(
                MotionEvent.AXIS_LTRIGGER,
                MotionEvent.AXIS_RTRIGGER,
                MotionEvent.AXIS_BRAKE,
                MotionEvent.AXIS_GAS
            )
            for (axis in axes) {
                if (event.getAxisValue(axis) > 0.6f) {
                    InputMapping.setButtonCode(this, info.button, -axis)
                    dialog.dismiss()
                    showPhysicalMappingDialog()
                    return@setOnGenericMotionListener true
                }
            }
            false
        }
    }

    private fun showHotkeysDialog() {
        val actions = InputMapping.HotkeyAction.entries
        val labels = actions.map { action ->
            val binding = InputMapping.getHotkey(this, action)
            "${action.label}  [${InputMapping.formatHotkey(binding)}]"
        }.toTypedArray()

        XmbDialog.showItems(
            activity = this,
            title = "Hotkeys (Atalhos)",
            iconAsset = Xmb.ICON_CONTROLLERS,
            items = labels,
            cancelLabel = "Fechar"
        ) { which ->
            showHotkeyCaptureDialog(actions[which])
        }
    }

    private fun showHotkeyCaptureDialog(action: InputMapping.HotkeyAction) {
        val current = InputMapping.getHotkey(this, action)
        val captureView = TextView(this).apply {
            text = "${action.description}\n\nAtual: ${InputMapping.formatHotkey(current)}\n\n" +
                "Pressione 1 botão ou segure um botão + 2º botão para combinação."
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(16), dp(12), dp(16))
            isFocusable = true
            isFocusableInTouchMode = true
        }

        val dialog = XmbDialog.show(
            activity = this,
            title = action.label,
            iconAsset = Xmb.ICON_CONTROLLERS,
            customContent = captureView,
            primaryLabel = "Limpar",
            onPrimary = {
                InputMapping.setHotkey(this, action, InputMapping.HotkeyBinding())
                showHotkeysDialog()
            },
            secondaryLabel = "Cancelar",
            onSecondary = { showHotkeysDialog() }
        )

        var firstKey = 0
        captureView.requestFocus()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (!isGamepadKey(keyCode, event)) return@setOnKeyListener false

            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (firstKey == 0) {
                    firstKey = keyCode
                    captureView.text = "Segurando: ${InputMapping.formatCode(firstKey)}\n\nSolte para usar só ele, ou pressione outro botão para combo..."
                } else if (keyCode != firstKey) {
                    InputMapping.setHotkey(this, action, InputMapping.HotkeyBinding(firstKey, keyCode))
                    dialog.dismiss()
                    showHotkeysDialog()
                }
                return@setOnKeyListener true
            } else if (event.action == KeyEvent.ACTION_UP && keyCode == firstKey) {
                InputMapping.setHotkey(this, action, InputMapping.HotkeyBinding(0, firstKey))
                dialog.dismiss()
                showHotkeysDialog()
                return@setOnKeyListener true
            }
            false
        }
    }

    private fun isGamepadKey(keyCode: Int, event: KeyEvent): Boolean {
        val src = event.source
        return KeyEvent.isGamepadButton(keyCode) ||
            (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (src and InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
    }

    private fun showVolumeDialog() {
        val prefs = PrefsHelper.prefs(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Xmb.dp(this@SettingsActivity, 20f), Xmb.dp(this@SettingsActivity, 12f),
                Xmb.dp(this@SettingsActivity, 20f), 0)
        }
        val valueLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
        }
        val seekBar = SeekBar(this).apply {
            max = 100
            progress = PrefsHelper.prefs(this@SettingsActivity).getInt(PrefsHelper.KEY_AUDIO_VOLUME, 100)
            setPadding(0, Xmb.dp(this@SettingsActivity, 10f), 0, Xmb.dp(this@SettingsActivity, 6f))
        }
        valueLabel.text = "${seekBar.progress}%"
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                valueLabel.text = "$progress%"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        container.addView(valueLabel)
        container.addView(seekBar)

        XmbDialog.show(
            activity = this,
            title = "Volume de Saída",
            iconAsset = Xmb.ICON_SOUND,
            customContent = container,
            primaryLabel = "Salvar",
            onPrimary = {
                PrefsHelper.prefs(this).edit()
                    .putInt(PrefsHelper.KEY_AUDIO_VOLUME, seekBar.progress).apply()
                applyAndRefresh()
            },
            secondaryLabel = "Cancelar"
        )
    }

    // ---------------------------------------------------------------------------------------------
    // RetroAchievements account
    // ---------------------------------------------------------------------------------------------

    private fun ensureNativeInitialized() {
        PrefsHelper.ensureResourcesExtracted(this)
        DebugLogger.prepare(this)
        NativeLib.nativeInitialize(filesDir.absolutePath)
    }

    private fun applyAchievementPrefs() {
        ensureNativeInitialized()
        PrefsHelper.applyAllSettingsToNative(this)

        // Enabling creates the rc_client on the core thread and starts an async token login, so the account
        // status is only known a moment later. Refresh the list a few times so it doesn't stay on "Não conectado".
        val root = window.decorView
        for (delayMs in longArrayOf(800L, 2000L, 4500L)) {
            root.postDelayed({
                if (!isFinishing && !isDestroyed && currentCategory == 6 && !perGameMode)
                    rebuildItems()
            }, delayMs)
        }
    }

    private fun achievementsStatusText(): String {
        ensureNativeInitialized()
        return try {
            val state = NativeLib.nativeGetAchievementsState()
            when {
                state.size < 15 -> "Indisponível"
                state[2] == "1" -> "Conectado como ${state[3]} — ${state[4]} pontos"
                state[12] == "1" -> "Entrando no RetroAchievements..."
                state[14] == "1" -> "Credenciais salvas — toque para entrar"
                else -> "Não conectado"
            }
        } catch (e: Throwable) {
            "Indisponível"
        }
    }

    private fun showAchievementsAccountDialog() {
        ensureNativeInitialized()
        val state = try {
            NativeLib.nativeGetAchievementsState()
        } catch (e: Throwable) {
            XmbDialog.show(
                activity = this,
                title = "RetroAchievements",
                iconAsset = Xmb.ICON_ACHIEVEMENTS,
                message = "Conquistas indisponíveis.",
                primaryLabel = "OK"
            )
            return
        }

        if (state.size >= 15 && state[2] == "1") {
            val gameLine = if (state[6].isNotEmpty()) "\n\nJogo atual: ${state[6]}" else ""
            XmbDialog.show(
                activity = this,
                title = "RetroAchievements",
                iconAsset = Xmb.ICON_ACHIEVEMENTS,
                message = "Conectado como ${state[3]}\n" +
                    "${state[4]} pontos (${state[5]} casual)" + gameLine,
                primaryLabel = "Sair",
                onPrimary = {
                    NativeLib.nativeAchievementsLogout()
                    rebuildItems()
                    XmbDialog.show(
                        activity = this,
                        title = "RetroAchievements",
                        iconAsset = Xmb.ICON_ACHIEVEMENTS,
                        message = "Desconectado do RetroAchievements.",
                        primaryLabel = "OK"
                    )
                },
                secondaryLabel = "Fechar"
            )
        } else {
            showAchievementsLoginDialog()
        }
    }

    private fun showAchievementsLoginDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val usernameInput = XmbDialog.styleInput(this, EditText(this).apply {
            hint = "Usuário"
            isSingleLine = true
        })
        val passwordInput = XmbDialog.styleInput(this, EditText(this).apply {
            hint = "Senha"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        })
        layout.addView(usernameInput)
        layout.addView(passwordInput, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = Xmb.dp(this@SettingsActivity, 10f)
        })

        XmbDialog.show(
            activity = this,
            title = "Entrar no RetroAchievements",
            iconAsset = Xmb.ICON_ACHIEVEMENTS,
            message = "A senha é usada uma única vez para obter um token de acesso; ela não é armazenada.",
            customContent = layout,
            primaryLabel = "Entrar",
            dismissOnPrimary = false,
            onPrimary = { dialog ->
                val username = usernameInput.text.toString().trim()
                val password = passwordInput.text.toString()
                if (username.isEmpty() || password.isEmpty()) {
                    XmbDialog.show(
                        activity = this,
                        title = "Entrar no RetroAchievements",
                        iconAsset = Xmb.ICON_ACHIEVEMENTS,
                        message = "Informe usuário e senha.",
                        primaryLabel = "OK"
                    )
                } else {
                    dialog.dismiss()
                    startAchievementsLogin(username, password)
                }
            },
            secondaryLabel = "Cancelar"
        )
    }

    private fun startAchievementsLogin(username: String, password: String) {
        ensureNativeInitialized()
        NativeLib.nativeAchievementsLogin(username, password)
        val loadingDialog = XmbDialog.show(
            activity = this,
            title = "RetroAchievements",
            iconAsset = Xmb.ICON_ACHIEVEMENTS,
            message = "Entrando no RetroAchievements...",
            cancelable = false
        )

        val handler = Handler(Looper.getMainLooper())
        val startTime = System.currentTimeMillis()
        val poll = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed)
                    return

                val state = try {
                    NativeLib.nativeGetAchievementsState()
                } catch (e: Throwable) {
                    null
                }
                if (state == null) {
                    if (loadingDialog.isShowing)
                        loadingDialog.dismiss()
                    XmbDialog.show(
                        activity = this@SettingsActivity,
                        title = "RetroAchievements",
                        iconAsset = Xmb.ICON_ACHIEVEMENTS,
                        message = "Conquistas indisponíveis.",
                        primaryLabel = "OK"
                    )
                    return
                }

                val inProgress = state.size >= 13 && state[12] == "1"
                // Give the request (30 second HTTP timeout) room to report its own error instead of racing it.
                if (inProgress && System.currentTimeMillis() - startTime < 60000) {
                    handler.postDelayed(this, 500)
                    return
                }

                if (loadingDialog.isShowing)
                    loadingDialog.dismiss()
                refreshStatusLine()
                rebuildItems()
                if (state.size >= 3 && state[2] == "1") {
                    XmbDialog.show(
                        activity = this@SettingsActivity,
                        title = "RetroAchievements",
                        iconAsset = Xmb.ICON_ACHIEVEMENTS,
                        message = "Conectado como ${state[3]} (${state[4]} pontos).",
                        primaryLabel = "OK"
                    )
                } else {
                    val error = state.getOrNull(13).orEmpty().ifEmpty { "Falha no login ou tempo esgotado." }
                    XmbDialog.show(
                        activity = this@SettingsActivity,
                        title = "Falha no Login do RetroAchievements",
                        iconAsset = Xmb.ICON_ACHIEVEMENTS,
                        message = error,
                        primaryLabel = "OK"
                    )
                }
            }
        }
        handler.postDelayed(poll, 500)
    }

    // ---------------------------------------------------------------------------------------------
    // Activity results
    // ---------------------------------------------------------------------------------------------

    @Deprecated("Using Activity.onActivityResult to keep zero AndroidX dependencies")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK)
            return
        val uri = data?.data ?: return

        when (requestCode) {
            REQUEST_PICK_BIOS -> {
                val fileName = queryDisplayName(uri) ?: "scph1001.bin"
                val dest = File(File(filesDir, "bios").apply { mkdirs() }, fileName)
                if (copyUriToFile(uri, dest)) {
                    PrefsHelper.prefs(this).edit().putString(PrefsHelper.KEY_BIOS_NAME, fileName).apply()
                    XmbToast.show(this, "BIOS instalado: $fileName", Xmb.ICON_SYSTEM)
                    rebuildItems()
                } else {
                    XmbToast.show(this, "Falha ao copiar o BIOS", Xmb.ICON_SYSTEM, longDuration = true)
                }
            }

            REQUEST_ADD_GAME_DIR -> {
                val resolved = PrefsHelper.resolveTreeUriToPath(this, uri)
                if (resolved != null) {
                    val dirs = PrefsHelper.getGameDirs(this)
                    dirs.add(resolved)
                    PrefsHelper.setGameDirs(this, dirs)
                    val dir = File(resolved)
                    if (!Environment.isExternalStorageManager() || !dir.canRead() || dir.listFiles() == null) {
                        XmbToast.show(
                            this,
                            "Pasta adicionada, mas sem permissão de leitura. Conceda Acesso a Todos os Arquivos.",
                            Xmb.ICON_SYSTEM,
                            longDuration = true
                        )
                    } else {
                        XmbToast.show(this, "Pasta adicionada: $resolved", Xmb.ICON_GAMES)
                    }
                    rebuildItems()
                } else {
                    XmbToast.show(this, "Não foi possível resolver o caminho", Xmb.ICON_SYSTEM, longDuration = true)
                }
            }

            REQUEST_PICK_LSFG_DLL -> {
                val dest = File(File(filesDir, "lsfg").apply { mkdirs() }, "Lossless.dll")
                if (copyUriToFile(uri, dest)) {
                    if (!kr.co.iefriends.pcsx2.NativeApp.hasNoNativeBinary) {
                        kr.co.iefriends.pcsx2.NativeApp.lsfgDllChanged()
                    }
                    val reason = if (!kr.co.iefriends.pcsx2.NativeApp.hasNoNativeBinary) {
                        kr.co.iefriends.pcsx2.NativeApp.lsfgAvailability(dest.absolutePath)
                    } else 0
                    if (reason == 5) {
                        dest.delete()
                        XmbToast.show(this, "Arquivo inválido: não é um Lossless.dll legível", Xmb.ICON_GRAPHICS_INGAME, longDuration = true)
                    } else {
                        PrefsHelper.prefs(this).edit()
                            .putString(PrefsHelper.KEY_LSFG_DLL_PATH, dest.absolutePath)
                            .apply()
                        PrefsHelper.applyAllSettingsToNative(this)
                        XmbToast.show(this, "Lossless.dll importado com sucesso", Xmb.ICON_GRAPHICS_INGAME)
                    }
                    rebuildItems()
                } else {
                    XmbToast.show(this, "Falha ao copiar Lossless.dll", Xmb.ICON_GRAPHICS_INGAME, longDuration = true)
                }
            }

            REQUEST_PICK_DRIVER_ZIP -> {
                val dialog = XmbDialog.show(
                    activity = this,
                    title = "Instalando Driver",
                    iconAsset = Xmb.ICON_GRAPHICS_INGAME,
                    message = "Extraindo e validando pacote Turnip...",
                    cancelable = false
                )
                Thread {
                    val installed = runCatching { com.armsx2.CustomDriver.installFromUri(this, uri) }.getOrNull()
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (dialog.isShowing) dialog.dismiss()
                        if (installed != null) {
                            PrefsHelper.prefs(this).edit().putString(PrefsHelper.KEY_CUSTOM_DRIVER_ID, installed.id).apply()
                            XmbToast.show(this, "Driver instalado e ativado: ${installed.name}", Xmb.ICON_GRAPHICS_INGAME)
                            rebuildItems()
                        } else {
                            XmbToast.show(this, "Falha ao instalar driver (.zip inválido)", Xmb.ICON_GRAPHICS_INGAME, longDuration = true)
                        }
                    }
                }.start()
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0)
                    return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun copyUriToFile(uri: Uri, dest: File): Boolean {
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output, 64 * 1024) }
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
