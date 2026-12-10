package com.armsx2.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.armsx2.GameInfo
import com.armsx2.runtime.MainActivityRuntime
import com.armsx2.ui.common.GameCoverArt

/**
 * The library as an XrossMediaBar. It REPLACES the old grid library: there is no search field, no
 * sort control, no Recently Played row and no Menu category, because those are the old UI, not the
 * XMB. What is left is the console's own shape:
 *
 *   - one white line-art category icon with its label and a rule under it,
 *   - the column of items hanging from that icon (the cross),
 *   - the selected title's art and facts in a glass panel to the right.
 *
 * The single ☰ in the corner is the only way out of the screen to settings, BIOS and the rest; it
 * is not a category.
 *
 * Touch: first tap selects, a second tap on the selected game opens it, ⋯ or a long press gives its
 * options. Pad: [XmbCursor] carries the cursor, routed here by HomeInputController while this screen
 * is on show — Left/Right change category, Up/Down walk the column, A opens, X gives the options.
 */
private data class XmbCategory(
    val key: String,
    val label: String,
    /** Which line-art icon [XmbGlyph] draws for it. */
    val glyph: Int,
)

private const val GLYPH_GAMES = 0
private const val GLYPH_RECENT = 1
private const val GLYPH_MENU = 2

/**
 * Only the games. PirateStation's bar has more categories because it ships a store and an
 * achievements browser; this app's XMB is the library, so a single category is the honest shape and
 * the bar still shows where the column hangs from.
 */
private val Categories = listOf(
    XmbCategory("games", "Jogos", GLYPH_GAMES),
)

/**
 * Fixed width of one category cell and the gap after it. Fixed, not measured, because the item
 * column's indent is derived from them: in the XMB the column of items hangs under the SELECTED
 * category, so its left edge is a function of which category is selected. With one category this is
 * simply the left margin, and the arithmetic stays correct if a category is added back.
 */
private val CategoryCell = 112.dp
private val CategoryGap = 14.dp

/**
 * The pad's cursor on the XMB screen.
 *
 * Held in an object rather than in composition state because the key events arrive in Main's
 * dispatchKeyEvent, which knows nothing about composables; the screen reads this state and draws
 * it. Registered on entry and cleared on exit, so the older grid's controller does not also react.
 */
object XmbCursor {
    val category = mutableIntStateOf(0)
    val game = mutableIntStateOf(0)

    var gameCount = 0
        private set

    private var launchGame: ((Int) -> Unit)? = null
    private var gameOptions: ((Int) -> Unit)? = null
    private var openMenu: (() -> Unit)? = null

    /** True while the XMB screen is the one on show. */
    fun active(): Boolean = launchGame != null

    fun bind(
        onLaunch: (Int) -> Unit,
        onOptions: (Int) -> Unit,
        onMenu: () -> Unit,
    ) {
        launchGame = onLaunch
        gameOptions = onOptions
        openMenu = onMenu
    }

    fun unbind() {
        launchGame = null
        gameOptions = null
        openMenu = null
    }

    fun setGameCount(games: Int) {
        gameCount = games
        if (game.intValue >= games) game.intValue = (games - 1).coerceAtLeast(0)
    }

    fun selectCategory(index: Int) { category.intValue = index.coerceIn(0, Categories.lastIndex) }

    fun setGame(index: Int) { game.intValue = index.coerceIn(0, (gameCount - 1).coerceAtLeast(0)) }

    fun move(dx: Int, dy: Int): Boolean {
        val beforeCategory = category.intValue
        val beforeGame = game.intValue
        if (dx != 0) selectCategory(category.intValue + dx)
        if (dy != 0 && gameCount > 0) setGame(game.intValue + dy)
        if (beforeCategory != category.intValue || beforeGame != game.intValue) {
            com.armsx2.MenuSfx.play(com.armsx2.MenuSfx.Event.NAV)
        }
        return true
    }

    fun confirm(): Boolean {
        com.armsx2.MenuSfx.play(com.armsx2.MenuSfx.Event.SELECT)
        return launchGame?.let { it(game.intValue); true } ?: false
    }

    /** X (Square): the selected game's options, the pad equivalent of the ⋯ chip. */
    fun menu(): Boolean = gameOptions?.let { it(game.intValue); true } ?: false

    /** The ☰ is not a game: it takes the same A press the pad already sends. */
    fun openDrawer(): Boolean {
        openMenu?.invoke() ?: return false
        return true
    }
}

@Composable
fun XmbHomeScreen(
    onOpenMenu: () -> Unit,
    onOpenGameSettings: (GameInfo) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val state = viewModel.state.value
    val directories = MainActivityRuntime.romsDirs.value
    val nativeReady = MainActivityRuntime.nativeReady.value

    // Same wiring the old home did: scan once the core is up, and rescan when another screen
    // (an arcade import, the settings) says the folders changed.
    LaunchedEffect(directories, nativeReady) { viewModel.load(directories, nativeReady) }
    val refreshRequest = com.armsx2.data.library.LibraryRefresh.requests.intValue
    LaunchedEffect(refreshRequest, nativeReady, directories) {
        if (nativeReady) viewModel.onRefreshRequested(refreshRequest, directories)
    }

    val games = state.visibleGames
    val selectedCategory = Categories[XmbCursor.category.intValue]

    // The pad's target: this screen while it is on show. The list is captured by index and
    // resolved here, so a rescan between presses cannot launch a different game than the one drawn.
    DisposableEffect(viewModel, games) {
        XmbCursor.setGameCount(games.size)
        XmbCursor.bind(
            onLaunch = { index -> games.getOrNull(index)?.let(viewModel::launch) },
            onOptions = { index -> games.getOrNull(index)?.let(onOpenGameSettings) },
            onMenu = onOpenMenu,
        )
        onDispose { XmbCursor.unbind() }
    }
    LaunchedEffect(games.size) { XmbCursor.setGameCount(games.size) }

    Box(modifier.fillMaxSize()) {
        // --- backdrop -------------------------------------------------------------------
        var glUp by remember { mutableStateOf<Boolean?>(null) }
        if (glUp == false) {
            LibraryWaveBackground(Modifier.fillMaxSize())
        } else {
            AndroidView(
                factory = { XmbGlView(it).apply { onGlStatus = { ok -> glUp = ok } } },
                modifier = Modifier.fillMaxSize(),
            )
            if (glUp == null) LibraryWaveBackground(Modifier.fillMaxSize())
        }
        // XMB darkens the top so the white category row reads against the wave.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent),
                    ),
                ),
        )

        // --- chrome ---------------------------------------------------------------------
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 28.dp, end = 20.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "ARMSX2",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "☰",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 24.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onOpenMenu() }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }

            CategoryRow(
                selected = XmbCursor.category.intValue,
                onSelect = { XmbCursor.selectCategory(it) },
            )

            Spacer(Modifier.height(6.dp))

            // --- cross: item column + detail panel -----------------------------------
            // The column slides right as the category does, which is what makes the layout read
            // as a cross rather than as a sidebar: the vertical list hangs from the selected icon.
            val columnIndent = 26.dp + (CategoryCell + CategoryGap) * XmbCursor.category.intValue
            Row(Modifier.weight(1f).fillMaxWidth().padding(start = columnIndent, end = 26.dp)) {
                GameColumn(
                    games = games,
                    selected = XmbCursor.game.intValue,
                    onSelect = { XmbCursor.setGame(it) },
                    onOpen = { viewModel.launch(it) },
                    onOptions = onOpenGameSettings,
                    modifier = Modifier.width(300.dp).fillMaxSize(),
                    empty = "Nenhum jogo. Abra ☰ e adicione sua pasta de jogos.",
                )

                Spacer(Modifier.width(28.dp))

                DetailPanel(
                    game = games.getOrNull(XmbCursor.game.intValue),
                    modifier = Modifier.weight(1f).fillMaxSize(),
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun CategoryRow(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 26.dp, top = 14.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(CategoryGap),
        verticalAlignment = Alignment.Bottom,
    ) {
        Categories.forEachIndexed { index, cat ->
            val active = index == selected
            // The selected category grows and gains a rule under it, as the PS3's bar does.
            val scale by animateFloatAsState(if (active) 1f else 0f, tween(180), label = "cat")
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(CategoryCell)
                    .clip(RoundedCornerShape(10.dp))
                    // No ripple anywhere on this screen: the XMB lights the selected layer flat,
                    // and a Material ripple reads as a stray box over the wave.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(index) }
                    .padding(vertical = 4.dp),
            ) {
                XmbGlyph(kind = cat.glyph, active = active, size = (30 + 10 * scale).dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    cat.label.uppercase(),
                    color = Color.White.copy(alpha = if (active) 1f else 0.5f),
                    fontSize = 11.sp,
                    letterSpacing = 1.2.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .width((30 + 40 * scale).dp)
                        .height(2.dp)
                        .background(Color.White.copy(alpha = if (active) 0.9f else 0f)),
                )
            }
        }
    }
}

/**
 * One white line-art category icon, drawn rather than shipped as an asset: the XMB's icons are
 * thin single-weight strokes, which is what a Canvas gives and a font glyph does not.
 */
@Composable
private fun XmbGlyph(kind: Int, active: Boolean, size: androidx.compose.ui.unit.Dp) {
    val tint = Color.White.copy(alpha = if (active) 1f else 0.5f)
    val stroke = if (active) 2.2f else 1.7f
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.06f
        val s = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke, cap = StrokeCap.Round)
        when (kind) {
            GLYPH_GAMES -> {
                // A disc seen flat: circle + spindle hole, the "game" mark of the bar.
                drawCircle(tint, radius = (w / 2f) - pad, center = Offset(w / 2f, h / 2f), style = s)
                drawCircle(tint, radius = w * 0.10f, center = Offset(w / 2f, h / 2f), style = s)
            }
            GLYPH_RECENT -> {
                drawCircle(tint, radius = (w / 2f) - pad, center = Offset(w / 2f, h / 2f), style = s)
                drawLine(tint, Offset(w / 2f, h / 2f), Offset(w / 2f, h * 0.26f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w / 2f, h / 2f), Offset(w * 0.72f, h * 0.60f), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            else -> {
                val left = w * 0.16f
                val right = w * 0.84f
                listOf(0.30f, 0.50f, 0.70f).forEach { y ->
                    drawLine(tint, Offset(left, h * y), Offset(right, h * y), strokeWidth = stroke, cap = StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun GameColumn(
    games: List<GameInfo>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onOpen: (GameInfo) -> Unit,
    onOptions: (GameInfo) -> Unit,
    modifier: Modifier = Modifier,
    empty: String,
) {
    if (games.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.CenterStart) {
            Text(empty, color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
        }
        return
    }
    val listState = rememberLazyListState()
    // Keep the cursor on screen: the XMB column scrolls with the selection, not after it.
    LaunchedEffect(selected, games.size) {
        if (selected in games.indices) listState.animateScrollToItem(selected.coerceAtLeast(0))
    }
    LazyColumn(modifier, state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(games.indices.toList(), key = { games[it].uri.toString() }) { index ->
            val game = games[index]
            val active = index == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    // The XMB lights the selected item with a soft glow that fades to the right,
                    // not with a flat chip: the highlight is the light behind the text.
                    .background(
                        Brush.horizontalGradient(
                            if (active) listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.02f))
                            else listOf(Color.Transparent, Color.Transparent),
                        ),
                    )
                    .clickable(
                        // No ripple: the XMB layer lights up flat, as on the console.
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        if (active) onOpen(game) else onSelect(index)
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(if (active) 10.dp else 6.dp)
                        .background(
                            Color.White.copy(alpha = if (active) 1f else 0.35f),
                            RoundedCornerShape(50),
                        ),
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    game.title,
                    color = Color.White.copy(alpha = if (active) 1f else 0.72f),
                    fontSize = if (active) 20.sp else 15.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (active) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "⋯",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 18.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onOptions(game) }
                            .padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailPanel(game: GameInfo?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black.copy(alpha = 0.34f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(22.dp))
            .padding(18.dp),
    ) {
        if (game == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Toque num jogo para ver os detalhes.",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 13.sp,
                )
            }
            return@Box
        }
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            GameCoverArt(game, Modifier.height(220.dp).width(160.dp))
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    game.title,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                game.serial?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    game.extension.uppercase(),
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    letterSpacing = 1.4.sp,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "Toque para escolher · toque de novo para abrir · ⋯ para opções",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                )
            }
        }
    }
}
