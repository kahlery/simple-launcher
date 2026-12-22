package com.example.simplelauncher

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import android.os.SystemClock
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

// Home screen grid: change it here if you like.
private const val COLUMNS = 5
// Number of rows visible on screen at once; the rest are seen by scrolling down.
private const val ROWS = 7

private val ICON_SIZE = 52.dp
private val ICON_SHAPE = RoundedCornerShape(percent = (ICON_CORNER_FRACTION * 100).toInt())

// The icon center sits this far above the cell center (because of the label below it).
private val ICON_CENTER_SHIFT = 9.dp

// When the finger rests on a cell this long, the others make room; this makes it possible
// to reach the center of an icon and create a folder.
private const val REORDER_DELAY_MS = 180L

private const val FOLDER_COLUMNS = 4
private const val MENU_ANIM_MS = 150
private const val FOLDER_ANIM_MS = 220
// How long an app dragged inside a folder must stay outside the panel before the folder closes and the drag moves
// to the home grid.
private const val DRAG_OUT_DELAY_MS = 300L
private val FOLDER_CELL_HEIGHT = 92.dp

// Minimum heights of the weather, prayer time and bank rows above the grid, which scroll with the list.
// The weather wraps to two lines if it doesn't fit; the actual height is measured.
private val BANNER_HEIGHT = 32.dp
private val PRAYER_ROW_HEIGHT = 28.dp

// The top strip is at most 4 rows: weather (with its vertical padding) + 3 rows. Anything more scrolls inside the strip.
private val BANNER_PAGE_HEIGHT = BANNER_HEIGHT + 8.dp + PRAYER_ROW_HEIGHT * 3

// Height taken by the page dots (top gap + dot + bottom gap).
private val PAGE_DOTS_HEIGHT = 6.dp + 5.dp + 4.dp

/** Menu of the long-pressed app: [anchor] is the icon cell's position in root coordinates. */
private data class AppMenuState(val pkg: String, val anchor: Rect, val folderKey: String?)

/** The cell under the finger while dragging; [mergeKey] is set when it's right on top of an icon. */
private data class DropTarget(val index: Int, val mergeKey: String?)

@Composable
fun HomeScreen(
    vm: LauncherViewModel,
    onRemoveApp: (String) -> Unit,
    onRequestLocation: () -> Unit,
    onSwipeDown: () -> Unit,
    onConnectBank: (BankSlot) -> Unit,
) {
    val order = vm.order
    val apps = vm.apps
    val folders = vm.folders
    val density = LocalDensity.current
    val dots = NotificationDots.packages
    // A pinned shortcut is only taken off the home screen (and unpinned); an app goes to the uninstall dialog.
    val removeItem: (String) -> Unit = { key -> if (isShortcutKey(key)) vm.removeShortcut(key) else onRemoveApp(key) }

    val scroll = rememberScrollState()

    var editMode by remember { mutableStateOf(false) }
    var draggedKey by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var gridSize by remember { mutableStateOf(IntSize.Zero) }
    var gridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var openFolderKey by remember { mutableStateOf<String?>(null) }
    val openFolder = openFolderKey?.let { folders[it] }
    // Edit mode inside the open folder (jiggling icons, remove buttons).
    var folderEditMode by remember { mutableStateOf(false) }
    LaunchedEffect(openFolderKey) { folderEditMode = false }
    var menu by remember { mutableStateOf<AppMenuState?>(null) }
    // The bank whose threshold settings are open.
    var thresholdSlot by remember { mutableStateOf<BankSlot?>(null) }
    // The menu opened by tapping a bank row (bank and the row's on-screen position) and the "add bank" list.
    var bankMenu by remember { mutableStateOf<Pair<BankSlot, Rect>?>(null) }
    var addingBank by remember { mutableStateOf(false) }
    // The hourly forecast opened by tapping the weather row.
    var showHourly by remember { mutableStateOf(false) }
    // Menu for the tapped row of the market table, and the "add symbol" list.
    var marketMenu by remember { mutableStateOf<Pair<String, Rect>?>(null) }
    var addingMarket by remember { mutableStateOf(false) }
    // Home screen settings (which top rows are shown, prayer method, units): long-press a top row or an empty spot.
    var showSettings by remember { mutableStateOf(false) }
    val bannerPager = rememberPagerState { 2 }
    // The strip pages' own vertical scroll states.
    val infoScroll = rememberScrollState()
    val tableScroll = rememberScrollState()

    BackHandler(
        enabled = editMode || openFolder != null || menu != null || thresholdSlot != null ||
            bankMenu != null || addingBank || marketMenu != null || addingMarket || showHourly || showSettings,
    ) {
        when {
            showSettings -> showSettings = false
            showHourly -> showHourly = false
            addingMarket -> addingMarket = false
            marketMenu != null -> marketMenu = null
            addingBank -> addingBank = false
            bankMenu != null -> bankMenu = null
            thresholdSlot != null -> thresholdSlot = null
            menu != null -> menu = null
            openFolder != null && folderEditMode -> folderEditMode = false
            openFolder != null -> openFolderKey = null
            else -> editMode = false
        }
    }

    // Home button: close the folder and edit mode, go back to the top.
    LaunchedEffect(vm.homeSignal) {
        if (vm.homeSignal > 0) {
            openFolderKey = null
            editMode = false
            menu = null
            thresholdSlot = null
            bankMenu = null
            addingBank = false
            marketMenu = null
            addingMarket = false
            showHourly = false
            showSettings = false
            if (bannerPager.currentPage != 0) bannerPager.animateScrollToPage(0)
            if (scroll.value != 0) scroll.animateScrollTo(0)
        }
    }

    // Refresh the weather periodically while the screen is on (the VM itself throttles to avoid frequent requests).
    LaunchedEffect(Unit) {
        while (true) {
            delay(10 * 60 * 1000L)
            vm.refreshWeather()
            vm.refreshBank()
            vm.refreshMarkets()
        }
    }

    val mergeRadiusPx = with(density) { (ICON_SIZE * 0.4f).toPx() }
    var bannerPx by remember { mutableIntStateOf(with(density) { (BANNER_HEIGHT + PRAYER_ROW_HEIGHT * 2).roundToPx() }) }
    val iconShiftPx = with(density) { ICON_CENTER_SHIFT.toPx() }
    // Cell height doesn't depend on the top strip's actual size: only a fixed share is subtracted from the screen.
    // That way icons aren't squashed as rows (banks, market table) are added to the strip; the grid shifts down.
    val reservedPx = with(density) { (BANNER_PAGE_HEIGHT + PAGE_DOTS_HEIGHT).roundToPx() }
    fun cellHeight(): Int = (gridSize.height - reservedPx) / ROWS

    // The cell under the finger and (if at an icon's center) the merge target.
    // [pointer] is in viewport coordinates; offset from the grid by the scroll amount and the strip height.
    val dropTarget by remember {
        derivedStateOf {
            val dragKey = draggedKey ?: return@derivedStateOf null
            if (gridSize.width == 0 || gridSize.height <= reservedPx) return@derivedStateOf null
            val cellW = gridSize.width / COLUMNS.toFloat()
            val cellH = cellHeight()
            val contentY = pointer.y + scroll.value - bannerPx
            val col = (pointer.x / cellW).toInt().coerceIn(0, COLUMNS - 1)
            val row = (contentY / cellH).toInt().coerceAtLeast(0)
            val index = (row * COLUMNS + col).coerceAtMost(order.lastIndex)
            val occupant = order.getOrNull(index)
            val nearCenter = abs(pointer.x - (col + 0.5f) * cellW) < mergeRadiusPx &&
                abs(contentY - ((row + 0.5f) * cellH - iconShiftPx)) < mergeRadiusPx
            val canMerge = occupant != null && occupant != dragKey && !isFolderKey(dragKey) && nearCenter
            DropTarget(index, if (canMerge) occupant else null)
        }
    }

    // Reorder the list when the finger rests briefly at the edge of a cell.
    LaunchedEffect(dropTarget) {
        val target = dropTarget ?: return@LaunchedEffect
        if (target.mergeKey != null) return@LaunchedEffect
        delay(REORDER_DELAY_MS)
        draggedKey?.let { vm.move(it, target.index) }
    }

    // While dragging, the list scrolls by itself when the finger reaches the grid's top/bottom edge. It only kicks in
    // after the finger has moved a bit, so holding an icon in an edge row doesn't scroll the list.
    val edgePx = with(density) { 56.dp.toPx() }
    val minTravelPx = with(density) { 24.dp.toPx() }
    val autoScrollStepPx = with(density) { 10.dp.toPx() }
    val edgeDir by remember {
        derivedStateOf {
            when {
                draggedKey == null || gridSize.height == 0 -> 0
                (pointer - dragStart).getDistance() < minTravelPx -> 0
                pointer.y < edgePx -> -1
                pointer.y > gridSize.height - edgePx -> 1
                else -> 0
            }
        }
    }
    LaunchedEffect(edgeDir) {
        while (edgeDir != 0) {
            scroll.scrollBy(edgeDir * autoScrollStepPx)
            delay(16)
        }
    }

    // Index in the list of the item under the given point (viewport coordinates), or -1 if none.
    fun hitIndex(p: Offset): Int {
        if (gridSize.width == 0 || gridSize.height <= reservedPx) return -1
        val contentY = p.y + scroll.value - bannerPx
        if (contentY < 0) return -1
        val col = (p.x / (gridSize.width / COLUMNS.toFloat())).toInt()
        val row = (contentY / (cellHeight())).toInt()
        if (col !in 0 until COLUMNS) return -1
        val index = row * COLUMNS + col
        return if (index < order.size) index else -1
    }

    // Position of a grid cell in root coordinates (to place the menu next to the icon).
    fun cellRect(index: Int): Rect {
        val coords = gridCoords ?: return Rect.Zero
        val cellW = gridSize.width / COLUMNS
        val cellH = cellHeight()
        val topLeft = coords.localToRoot(
            Offset((index % COLUMNS * cellW).toFloat(), (index / COLUMNS * cellH + bannerPx - scroll.value).toFloat()),
        )
        return Rect(topLeft, Size(cellW.toFloat(), cellH.toFloat()))
    }

    // An app dragged out of the open folder: the folder closes and the same finger keeps dragging it on the home
    // grid. The root Box's pointer handler follows the finger from then on (it sees the whole gesture).
    var handoffKey by remember { mutableStateOf<String?>(null) }
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    // Root coordinates → the grid's local coordinates (what [pointer] uses).
    fun rootToGrid(p: Offset): Offset {
        val coords = gridCoords?.takeIf { it.isAttached } ?: return p
        return p - coords.positionInRoot()
    }

    // End of a home grid drag: drop onto an app/folder (merge) or into the cell under the finger, then save.
    fun finishDrag(itemKey: String, released: Boolean) {
        val target = dropTarget
        draggedKey = null
        val mergeKey = target?.mergeKey
        if (released && mergeKey != null) {
            // If a new folder was created, open it right away so it can be named.
            vm.merge(itemKey, mergeKey)?.let { openFolderKey = it }
        } else if (target != null) {
            vm.move(itemKey, target.index)
        }
        vm.commitOrder()
    }

    val swipePx = with(density) { 48.dp.toPx() }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var lastDown by remember { mutableStateOf(Offset.Zero) }

    // The last opened folder is remembered so its content can still be drawn while closing.
    var shownFolderKey by remember { mutableStateOf<String?>(null) }
    var folderOrigin by remember { mutableStateOf(TransformOrigin.Center) }
    LaunchedEffect(openFolderKey) {
        val key = openFolderKey ?: return@LaunchedEffect
        shownFolderKey = key
        if (rootSize.width > 0 && rootSize.height > 0) {
            folderOrigin = TransformOrigin(lastDown.x / rootSize.width, lastDown.y / rootSize.height)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { rootSize = it }
            .onGloballyPositioned { rootCoords = it }
            // Continues a drag that started inside a folder once the folder has closed (see [handoffKey]).
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var released = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (handoffKey == null) {
                                if (!change.pressed) break
                                continue
                            }
                            change.consume()
                            if (!change.pressed) {
                                released = true
                                break
                            }
                            rootCoords?.takeIf { it.isAttached }?.let { pointer = rootToGrid(it.localToRoot(change.position)) }
                        }
                    } finally {
                        handoffKey?.let { key ->
                            handoffKey = null
                            finishDrag(key, released)
                        }
                    }
                }
            }
            // When the list is at the top, swiping down anywhere opens the notification shade.
            // If the list is scrolled down, the same gesture scrolls the list up.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    lastDown = down.position
                    if (scroll.value != 0) return@awaitEachGesture
                    // If the strip's content is scrolled, a swipe down first scrolls it back instead of opening the notification shade.
                    val infoShown = vm.showWeather || vm.showPrayer || vm.showBanks
                    val bannerScroll = when {
                        infoShown && vm.showMarkets -> if (bannerPager.currentPage == 0) infoScroll else tableScroll
                        infoShown -> infoScroll
                        else -> tableScroll
                    }
                    if (bannerScroll.value != 0) return@awaitEachGesture
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed || draggedKey != null) break
                        val d = change.position - down.position
                        if (d.y > swipePx && d.y > abs(d.x) * 2) {
                            if (openFolderKey == null && menu == null) onSwipeDown()
                            break
                        }
                        if (abs(d.x) > swipePx || d.y < -swipePx) break
                    }
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { gridSize = it }
                    .onGloballyPositioned { gridCoords = it }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (scroll.isScrollInProgress) return@awaitEachGesture
                            val hit = hitIndex(down.position)
                            if (hit < 0) {
                                // Long press on an empty spot of the grid (not the top strip) → home screen settings.
                                if (down.position.y + scroll.value - bannerPx < 0) return@awaitEachGesture
                                var moved = false
                                val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    while (!moved) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                        if (change == null || !change.pressed || change.isConsumed ||
                                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                                        ) {
                                            moved = true
                                        }
                                    }
                                } == null
                                if (held && draggedKey == null) {
                                    editMode = false
                                    showSettings = true
                                }
                                return@awaitEachGesture
                            }
                            val itemKey = order[hit]

                            // Long press: if the timeout passes without movement and without anyone else consuming the event.
                            var cancelled = false
                            val longPressed = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                while (!cancelled) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null || !change.pressed || change.isConsumed ||
                                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                                    ) {
                                        cancelled = true
                                    }
                                }
                            } == null
                            if (!longPressed) return@awaitEachGesture

                            // For an app the options menu opens first; when the finger moves, the menu closes and dragging starts.
                            // Folders have no menu; they go straight into edit mode.
                            if (isFolderKey(itemKey)) {
                                editMode = true
                            } else {
                                menu = AppMenuState(itemKey, cellRect(hit), folderKey = null)
                            }
                            draggedKey = itemKey
                            pointer = down.position
                            dragStart = down.position
                            var released = false
                            try {
                                while (true) {
                                    // Consume in the Initial pass so the list scroller doesn't see the movement.
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    change.consume()
                                    if (!change.pressed) {
                                        released = true
                                        break
                                    }
                                    pointer = change.position
                                    if (menu != null &&
                                        (pointer - down.position).getDistance() > viewConfiguration.touchSlop
                                    ) {
                                        menu = null
                                        editMode = true
                                    }
                                }
                            } finally {
                                finishDrag(itemKey, released)
                            }
                        }
                    },
            ) {
                if (gridSize.width > 0 && gridSize.height > reservedPx) {
                    val cellW = gridSize.width / COLUMNS
                    val cellH = cellHeight()
                    val totalRows = maxOf((order.size + COLUMNS - 1) / COLUMNS, ROWS)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll, enabled = draggedKey == null),
                    ) {
                        // The weather strip and prayer time scroll with the list like the grid's first row.
                        // The top strip has horizontal pages: 1) weather, prayer, banks 2) market performance.
                        // Its height is fixed at 4 rows; a long page scrolls vertically within itself.
                        Column(modifier = Modifier.onSizeChanged { bannerPx = it.height }) {
                            val infoShown = vm.showWeather || vm.showPrayer || vm.showBanks
                            val marketsShown = vm.showMarkets
                            val openSettings = { showSettings = true }
                            val info: @Composable (Modifier) -> Unit = { mod ->
                                InfoPage(
                                    vm = vm,
                                    scroll = infoScroll,
                                    onRequestLocation = onRequestLocation,
                                    onBankMenu = { slot, anchor -> bankMenu = slot to anchor },
                                    onAddBank = { addingBank = true },
                                    onShowHourly = { showHourly = true },
                                    onSettings = openSettings,
                                    modifier = mod,
                                )
                            }
                            val table: @Composable () -> Unit = {
                                PerformanceTable(
                                    data = vm.markets,
                                    scroll = tableScroll,
                                    rowHeight = PRAYER_ROW_HEIGHT,
                                    onRowTap = { label, bounds -> marketMenu = label to bounds },
                                    onAdd = { addingMarket = true },
                                    onLongPress = openSettings,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(BANNER_PAGE_HEIGHT)
                                        .padding(horizontal = 16.dp),
                                )
                            }
                            when {
                                infoShown && marketsShown -> HorizontalPager(
                                    state = bannerPager,
                                    modifier = Modifier.height(BANNER_PAGE_HEIGHT),
                                    verticalAlignment = Alignment.Top,
                                ) { page ->
                                    if (page == 0) info(Modifier.fillMaxSize()) else table()
                                }
                                // A single page: no pager; the info page is only as tall as its rows.
                                infoShown -> info(Modifier.fillMaxWidth().heightIn(max = BANNER_PAGE_HEIGHT))
                                marketsShown -> table()
                            }
                            // Long-pressing the dots also opens the settings. With every row hidden, a single dim
                            // dot stays as the visible way back.
                            PageDots(
                                count = if (infoShown && marketsShown) bannerPager.pageCount else if (!infoShown && !marketsShown) 1 else 0,
                                current = if (infoShown || marketsShown) bannerPager.currentPage else -1,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(Unit) { detectTapGestures(onLongPress = { openSettings() }) }
                                    .padding(top = 6.dp, bottom = 4.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(with(density) { (totalRows * cellH).toDp() })
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { editMode = false },
                        ) {
                            for (i in order.indices) {
                                val itemKey = order[i]
                                val folder = if (isFolderKey(itemKey)) folders[itemKey] ?: continue else null
                                val entry = if (folder == null) apps[itemKey] ?: continue else null
                                key(itemKey) {
                                    GridCell(
                                        label = folder?.displayName ?: entry!!.label,
                                        seed = itemKey.hashCode(),
                                        x = (i % COLUMNS) * cellW,
                                        y = (i / COLUMNS) * cellH,
                                        cellW = cellW,
                                        cellH = cellH,
                                        editMode = editMode,
                                        hidden = itemKey == draggedKey,
                                        highlighted = itemKey == dropTarget?.mergeKey,
                                        badge = if (folder != null) folder.apps.any { it in dots } else itemKey in dots,
                                        onClick = {
                                            when {
                                                folder != null -> openFolderKey = itemKey
                                                !editMode -> vm.launch(itemKey)
                                            }
                                        },
                                        onRemove = {
                                            if (folder != null) vm.dissolveFolder(itemKey) else removeItem(itemKey)
                                        },
                                    ) {
                                        ItemIcon(itemKey, apps, folders, Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                }

                // The dragged icon following the finger.
                val dragged = draggedKey
                if (dragged != null) {
                    val halfPx = with(density) { (ICON_SIZE / 2).toPx() }
                    val lift = remember(dragged) { Animatable(1f) }
                    LaunchedEffect(dragged) { lift.animateTo(1.2f, spring(dampingRatio = 0.6f)) }
                    ItemIcon(
                        itemKey = dragged,
                        apps = apps,
                        folders = folders,
                        modifier = Modifier
                            .size(ICON_SIZE)
                            .offset {
                                IntOffset(
                                    (pointer.x - halfPx).roundToInt(),
                                    (pointer.y - halfPx).roundToInt(),
                                )
                            }
                            .graphicsLayer {
                                scaleX = lift.value
                                scaleY = lift.value
                            }
                            .alpha(0.92f),
                    )
                }
            }
        }

        // The folder opens by growing out of the tapped icon and closes by shrinking back into it.
        val folderKey = shownFolderKey
        val shownFolder = folderKey?.let { folders[it] }
        AnimatedVisibility(
            visible = openFolder != null,
            enter = fadeIn(tween(FOLDER_ANIM_MS)),
            exit = fadeOut(tween(FOLDER_ANIM_MS)),
        ) {
            if (shownFolder != null && folderKey != null) {
                FolderOverlay(
                    folderKey = folderKey,
                    folder = shownFolder,
                    apps = apps,
                    panelModifier = Modifier.animateEnterExit(
                        enter = scaleIn(
                            animationSpec = tween(FOLDER_ANIM_MS, easing = FastOutSlowInEasing),
                            initialScale = 0.2f,
                            transformOrigin = folderOrigin,
                        ),
                        exit = scaleOut(
                            animationSpec = tween(FOLDER_ANIM_MS, easing = FastOutSlowInEasing),
                            targetScale = 0.2f,
                            transformOrigin = folderOrigin,
                        ),
                    ),
                    editMode = folderEditMode,
                    onEditModeChange = { folderEditMode = it },
                    onRename = { vm.renameFolder(folderKey, it) },
                    onRemove = removeItem,
                    onShowMenu = { pkg, anchor -> menu = AppMenuState(pkg, anchor, folderKey) },
                    onHideMenu = { menu = null },
                    onLaunch = {
                        openFolderKey = null
                        vm.launch(it)
                    },
                    onMove = { pkg, to -> vm.moveInFolder(folderKey, pkg, to) },
                    onCommit = { vm.commitOrder() },
                    onTakeOut = { vm.removeFromFolder(folderKey, it) },
                    onDragOut = { pkg, rootPos ->
                        // The app leaves the folder (placed right after it, or in its place if it was the last one),
                        // the folder closes, and the drag carries on on the home grid.
                        menu = null
                        vm.removeFromFolder(folderKey, pkg)
                        openFolderKey = null
                        editMode = true
                        pointer = rootToGrid(rootPos)
                        dragStart = pointer
                        draggedKey = pkg
                        handoffKey = pkg
                    },
                    onDismiss = { openFolderKey = null },
                )
            }
        }

        // The menu opened by tapping a bank row.
        var shownBankMenu by remember { mutableStateOf<Pair<BankSlot, Rect>?>(null) }
        LaunchedEffect(bankMenu) { bankMenu?.let { shownBankMenu = it } }
        AnimatedVisibility(
            visible = bankMenu != null,
            enter = fadeIn(tween(MENU_ANIM_MS)),
            exit = fadeOut(tween(MENU_ANIM_MS)),
        ) {
            val (slot, anchor) = shownBankMenu ?: return@AnimatedVisibility
            BankMenu(
                slot = slot,
                anchor = anchor,
                onDismiss = { bankMenu = null },
                onConnect = {
                    bankMenu = null
                    onConnectBank(slot)
                },
                onThresholds = {
                    bankMenu = null
                    thresholdSlot = slot
                },
                onRefresh = {
                    bankMenu = null
                    vm.refreshBank(slot, force = true)
                },
                onAdd = {
                    bankMenu = null
                    addingBank = true
                },
                onRemove = {
                    bankMenu = null
                    vm.removeBank(slot)
                },
            )
        }

        // "Add": pick one of the banks Enable Banking supports; its consent starts right away.
        AnimatedVisibility(
            visible = addingBank,
            enter = fadeIn(tween(MENU_ANIM_MS)),
            exit = fadeOut(tween(MENU_ANIM_MS)),
        ) {
            AddBankDialog(
                load = vm::availableBanks,
                onPick = { name ->
                    addingBank = false
                    onConnectBank(vm.addBank(name))
                },
                onDismiss = { addingBank = false },
            )
        }

        AnimatedVisibility(
            visible = showHourly,
            enter = fadeIn(tween(MENU_ANIM_MS)),
            exit = fadeOut(tween(MENU_ANIM_MS)),
        ) {
            HourlyDialog(
                weather = vm.weather,
                units = vm.weatherUnits,
                loading = vm.weatherStatus == WeatherStatus.Loading,
                onRefresh = { vm.refreshWeather(force = true) },
                onDismiss = { showHourly = false },
            )
        }

        // Menu for a market table row.
        var shownMarketMenu by remember { mutableStateOf<Pair<String, Rect>?>(null) }
        LaunchedEffect(marketMenu) { marketMenu?.let { shownMarketMenu = it } }
        AnimatedVisibility(
            visible = marketMenu != null,
            enter = fadeIn(tween(MENU_ANIM_MS)),
            exit = fadeOut(tween(MENU_ANIM_MS)),
        ) {
            val (label, anchor) = shownMarketMenu ?: return@AnimatedVisibility
            val rows = vm.markets?.rows.orEmpty()
            val index = rows.indexOfFirst { it.label == label }
            MarketMenu(
                label = label,
                anchor = anchor,
                canMoveUp = index > 0,
                canMoveDown = index in 0 until rows.lastIndex,
                onDismiss = { marketMenu = null },
                onRefresh = {
                    marketMenu = null
                    vm.refreshMarkets(force = true)
                },
                onAdd = {
                    marketMenu = null
                    addingMarket = true
                },
                onMove = { delta -> vm.moveMarket(label, delta) },
                onRemove = {
                    marketMenu = null
                    vm.removeMarket(label)
                },
            )
        }

        // "Add symbol": Yahoo search + built-in rows that were removed from the list.
        AnimatedVisibility(
            visible = addingMarket,
            enter = fadeIn(tween(MENU_ANIM_MS)),
            exit = fadeOut(tween(MENU_ANIM_MS)),
        ) {
            AddMarketDialog(
                builtins = remember { vm.removedMarketDefaults() },
                search = vm::searchSymbols,
                onPickBuiltin = {
                    addingMarket = false
                    vm.addMarket(it)
                },
                onPickSymbol = {
                    addingMarket = false
                    vm.addMarketSymbol(it)
                },
                onDismiss = { addingMarket = false },
            )
        }

        AnimatedVisibility(
            visible = showSettings,
            enter = fadeIn(tween(MENU_ANIM_MS)),
            exit = fadeOut(tween(MENU_ANIM_MS)),
        ) {
            HomeSettingsDialog(vm = vm, onDismiss = { showSettings = false })
        }

        // Threshold settings opened from a bank row.
        var shownThresholdSlot by remember { mutableStateOf<BankSlot?>(null) }
        LaunchedEffect(thresholdSlot) { thresholdSlot?.let { shownThresholdSlot = it } }
        AnimatedVisibility(
            visible = thresholdSlot != null,
            enter = fadeIn(tween(MENU_ANIM_MS)),
            exit = fadeOut(tween(MENU_ANIM_MS)),
        ) {
            val slot = shownThresholdSlot ?: return@AnimatedVisibility
            ThresholdDialog(
                bank = slot.name,
                amounts = slot.balance?.amounts.orEmpty(),
                thresholdsFor = { vm.thresholdsFor(slot.name, it) },
                onChange = { currency, value -> vm.setThresholds(slot.name, currency, value) },
                hidden = vm.bankHidden,
                onToggleHidden = vm::toggleBankHidden,
                onDismiss = { thresholdSlot = null },
            )
        }

        // App menu opened by long press: shortcuts, app info, uninstall.
        var shownMenu by remember { mutableStateOf<AppMenuState?>(null) }
        LaunchedEffect(menu) { menu?.let { shownMenu = it } }
        AnimatedVisibility(
            visible = menu != null,
            enter = fadeIn(tween(MENU_ANIM_MS)),
            exit = fadeOut(tween(MENU_ANIM_MS)),
        ) {
            val m = shownMenu ?: return@AnimatedVisibility
            val shortcuts by produceState(emptyList<AppShortcut>(), m.pkg) { value = vm.shortcuts(m.pkg) }
            AppMenu(
                anchor = m.anchor,
                shortcuts = shortcuts,
                inFolder = m.folderKey != null,
                isShortcut = isShortcutKey(m.pkg),
                onDismiss = { menu = null },
                onShortcut = {
                    menu = null
                    openFolderKey = null
                    vm.startShortcut(it)
                },
                onAppInfo = {
                    menu = null
                    vm.openAppInfo(m.pkg)
                },
                onTakeOut = {
                    menu = null
                    m.folderKey?.let { vm.removeFromFolder(it, m.pkg) }
                },
                onUninstall = {
                    menu = null
                    removeItem(m.pkg)
                },
            )
        }
    }
}

private val Folder.displayName: String
    get() = name.ifBlank { "Folder" }

private val labelStyle = TextStyle(
    fontFamily = LauncherFont,
    color = Color.White,
    fontSize = 12.sp,
    textAlign = TextAlign.Center,
    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(0f, 1f), 4f),
)

/** An app's icon or a folder's preview. */
@Composable
private fun ItemIcon(
    itemKey: String,
    apps: Map<String, AppEntry>,
    folders: Map<String, Folder>,
    modifier: Modifier = Modifier,
) {
    if (isFolderKey(itemKey)) {
        folders[itemKey]?.let { FolderPreview(it, apps, modifier) }
    } else {
        apps[itemKey]?.let { Image(bitmap = it.icon, contentDescription = it.label, modifier = modifier) }
    }
}

/** Folder icon: small icons of the first nine apps inside a translucent square. */
@Composable
private fun FolderPreview(folder: Folder, apps: Map<String, AppEntry>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(ICON_SHAPE)
            .background(Color.White.copy(alpha = 0.25f))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (r in 0 until 3) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (c in 0 until 3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        folder.apps.getOrNull(r * 3 + c)?.let { apps[it] }?.let {
                            Image(bitmap = it.icon, contentDescription = null, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GridCell(
    label: String,
    seed: Int,
    x: Int,
    y: Int,
    cellW: Int,
    cellH: Int,
    editMode: Boolean,
    hidden: Boolean,
    highlighted: Boolean,
    badge: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    icon: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    // When the order changes, icons slide into place (like on iPhone).
    val animated by animateIntOffsetAsState(
        targetValue = IntOffset(x, y),
        animationSpec = spring<IntOffset>(stiffness = Spring.StiffnessMediumLow),
        label = "iconPosition",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Grows when an app is about to be dropped onto it (dropping makes a folder); shrinks slightly while pressed.
    val scale by animateFloatAsState(
        targetValue = when {
            highlighted -> 1.15f
            pressed && !editMode -> 0.88f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "iconScale",
    )
    // A dragged-and-dropped icon fades in smoothly in its place.
    val alpha by animateFloatAsState(if (hidden) 0f else 1f, tween(if (hidden) 0 else 180), label = "iconAlpha")
    val angle = jiggleAngle(enabled = editMode && !hidden && !highlighted, seed = seed)

    Box(
        modifier = Modifier
            .offset { animated }
            .size(with(density) { cellW.toDp() }, with(density) { cellH.toDp() })
            .graphicsLayer {
                this.alpha = alpha
                rotationZ = angle
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = !hidden,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(ICON_SIZE)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            ) {
                if (highlighted) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = 0.3f), ICON_SHAPE),
                    )
                }
                icon()
                NotificationDot(visible = badge && !editMode)
                RemoveBadge(visible = editMode, onClick = onRemove)
            }
            BasicText(
                text = label,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .padding(horizontal = 2.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = labelStyle,
            )
        }
    }
}

/**
 * Open folder: editable name at the top, the apps inside below it.
 * Tap → open, long press + drag → reorder, drop outside the panel → remove from folder,
 * tap outside → close.
 */
@Composable
private fun FolderOverlay(
    folderKey: String,
    folder: Folder,
    apps: Map<String, AppEntry>,
    panelModifier: Modifier,
    editMode: Boolean,
    onEditModeChange: (Boolean) -> Unit,
    onRename: (String) -> Unit,
    onRemove: (String) -> Unit,
    onShowMenu: (String, Rect) -> Unit,
    onHideMenu: () -> Unit,
    onLaunch: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    onCommit: () -> Unit,
    onTakeOut: (String) -> Unit,
    onDragOut: (pkg: String, rootPosition: Offset) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    var name by remember(folderKey) { mutableStateOf(folder.name) }

    val folderApps by rememberUpdatedState(folder.apps)
    var gridWidth by remember { mutableIntStateOf(0) }
    var draggedPkg by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var panelBounds by remember { mutableStateOf(Rect.Zero) }
    var gridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val cellHPx = with(density) { FOLDER_CELL_HEIGHT.toPx() }
    val rows = ((folder.apps.size + FOLDER_COLUMNS - 1) / FOLDER_COLUMNS).coerceAtLeast(1)

    // If the dragged app is outside the panel, dropping it removes it from the folder.
    val outside by remember {
        derivedStateOf {
            val coords = gridCoords
            draggedPkg != null && coords != null && coords.isAttached &&
                !panelBounds.contains(coords.localToRoot(pointer))
        }
    }
    fun pointerOutside(): Boolean {
        val coords = gridCoords ?: return false
        return coords.isAttached && !panelBounds.contains(coords.localToRoot(pointer))
    }

    fun indexAt(p: Offset): Int {
        if (gridWidth == 0) return -1
        val col = (p.x / (gridWidth / FOLDER_COLUMNS.toFloat())).toInt().coerceIn(0, FOLDER_COLUMNS - 1)
        val row = (p.y / cellHPx).toInt().coerceIn(0, rows - 1)
        return minOf(row * FOLDER_COLUMNS + col, folderApps.lastIndex)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                focusManager.clearFocus()
                onDismiss()
            },
        contentAlignment = Alignment.Center,
    ) {
        // When the dragged app leaves the panel, the panel fades: dropping it removes it from the folder.
        val panelAlpha by animateFloatAsState(if (outside) 0.45f else 1f, label = "panelAlpha")
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(panelModifier),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned { panelBounds = it.boundsInRoot() }
                    .graphicsLayer { alpha = panelAlpha }
                    .background(Color(0xFF202022), RoundedCornerShape(28.dp))
                    // Tapping inside the panel shouldn't close the folder.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        focusManager.clearFocus()
                        onEditModeChange(false)
                    }
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(32)
                        onRename(name)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = TextStyle(
                        fontFamily = LauncherFont,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        fontSize = 20.sp,
                        textAlign = TextAlign.Center,
                    ),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.Center) {
                            if (name.isEmpty()) {
                                BasicText(
                                    text = "Folder name",
                                    style = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.4f), fontSize = 20.sp),
                                )
                            }
                            inner()
                        }
                    },
                )
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp, bottom = 16.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.3f)),
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(FOLDER_CELL_HEIGHT * rows)
                        .onSizeChanged { gridWidth = it.width }
                        .onGloballyPositioned { gridCoords = it }
                        .pointerInput(folderKey) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val hit = indexAt(down.position)
                                if (hit < 0) return@awaitEachGesture
                                val pkg = folderApps[hit]

                                // Long press: if the timeout passes without movement and without anyone else consuming the event.
                                var cancelled = false
                                val longPressed = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    while (!cancelled) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                        if (change == null || !change.pressed || change.isConsumed ||
                                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                                        ) {
                                            cancelled = true
                                        }
                                    }
                                } == null
                                if (!longPressed) return@awaitEachGesture

                                focusManager.clearFocus()
                                gridCoords?.takeIf { it.isAttached }?.let { coords ->
                                    val cellW = gridWidth / FOLDER_COLUMNS
                                    val topLeft = coords.localToRoot(
                                        Offset((hit % FOLDER_COLUMNS * cellW).toFloat(), hit / FOLDER_COLUMNS * cellHPx),
                                    )
                                    onShowMenu(pkg, Rect(topLeft, Size(cellW.toFloat(), cellHPx)))
                                }
                                var menuOpen = true
                                draggedPkg = pkg
                                pointer = down.position
                                var released = false
                                var handedOff = false
                                // When the finger has been outside the panel since this time (-1: it's inside).
                                var outsideSince = -1L
                                try {
                                    while (true) {
                                        // While outside, wake up when the delay runs out even if the finger is still.
                                        val event = if (outsideSince >= 0) {
                                            val left = DRAG_OUT_DELAY_MS - (SystemClock.uptimeMillis() - outsideSince)
                                            if (left <= 0) null
                                            else withTimeoutOrNull(left) { awaitPointerEvent(PointerEventPass.Initial) }
                                        } else {
                                            awaitPointerEvent(PointerEventPass.Initial)
                                        }
                                        if (event == null) {
                                            // Outside long enough: close the folder and keep dragging on the home grid.
                                            val coords = gridCoords
                                            if (coords != null && coords.isAttached && pointerOutside()) {
                                                handedOff = true
                                                onDragOut(pkg, coords.localToRoot(pointer))
                                                break
                                            }
                                            outsideSince = -1L
                                            continue
                                        }
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        change.consume()
                                        if (!change.pressed) {
                                            released = true
                                            break
                                        }
                                        pointer = change.position
                                        if (menuOpen &&
                                            (pointer - down.position).getDistance() > viewConfiguration.touchSlop
                                        ) {
                                            menuOpen = false
                                            onHideMenu()
                                            onEditModeChange(true)
                                        }
                                        if (pointerOutside()) {
                                            if (outsideSince < 0) outsideSince = SystemClock.uptimeMillis()
                                        } else {
                                            outsideSince = -1L
                                            onMove(pkg, indexAt(pointer))
                                        }
                                    }
                                } finally {
                                    val takeOut = released && pointerOutside()
                                    draggedPkg = null
                                    when {
                                        handedOff -> Unit
                                        takeOut -> onTakeOut(pkg)
                                        else -> onCommit()
                                    }
                                }
                            }
                        },
                ) {
                    if (gridWidth > 0) {
                        val cellW = gridWidth / FOLDER_COLUMNS
                        val cellH = cellHPx.roundToInt()
                        folder.apps.forEachIndexed { i, pkg ->
                            val entry = apps[pkg] ?: return@forEachIndexed
                            key(pkg) {
                                FolderCell(
                                    entry = entry,
                                    x = (i % FOLDER_COLUMNS) * cellW,
                                    y = (i / FOLDER_COLUMNS) * cellH,
                                    cellW = cellW,
                                    cellH = cellH,
                                    hidden = pkg == draggedPkg,
                                    editMode = editMode,
                                    seed = pkg.hashCode(),
                                    badge = pkg in NotificationDots.packages,
                                    onClick = { if (editMode) onEditModeChange(false) else onLaunch(pkg) },
                                    onRemove = { onRemove(pkg) },
                                )
                            }
                        }
                    }

                    // The dragged icon following the finger.
                    draggedPkg?.let { apps[it] }?.let { dragged ->
                        val halfPx = with(density) { (ICON_SIZE / 2).toPx() }
                        val lift = remember(dragged) { Animatable(1f) }
                        LaunchedEffect(dragged) { lift.animateTo(1.2f, spring(dampingRatio = 0.6f)) }
                        Image(
                            bitmap = dragged.icon,
                            contentDescription = null,
                            modifier = Modifier
                                .size(ICON_SIZE)
                                .offset {
                                    IntOffset(
                                        (pointer.x - halfPx).roundToInt(),
                                        (pointer.y - halfPx).roundToInt(),
                                    )
                                }
                                .graphicsLayer {
                                    scaleX = lift.value
                                    scaleY = lift.value
                                }
                                .alpha(0.92f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderCell(
    entry: AppEntry,
    x: Int,
    y: Int,
    cellW: Int,
    cellH: Int,
    hidden: Boolean,
    editMode: Boolean,
    seed: Int,
    badge: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val density = LocalDensity.current
    val angle = jiggleAngle(enabled = editMode && !hidden, seed = seed)
    val animated by animateIntOffsetAsState(
        targetValue = IntOffset(x, y),
        animationSpec = spring<IntOffset>(stiffness = Spring.StiffnessMediumLow),
        label = "folderIconPosition",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !editMode) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "folderIconScale",
    )
    val alpha by animateFloatAsState(if (hidden) 0f else 1f, tween(if (hidden) 0 else 180), label = "folderIconAlpha")
    Column(
        modifier = Modifier
            .offset { animated }
            .size(with(density) { cellW.toDp() }, with(density) { cellH.toDp() })
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                rotationZ = angle
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = !hidden,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(ICON_SIZE)) {
            Image(
                bitmap = entry.icon,
                contentDescription = entry.label,
                modifier = Modifier.fillMaxSize(),
            )
            NotificationDot(visible = badge && !editMode)
            RemoveBadge(visible = editMode, onClick = onRemove)
        }
        BasicText(
            text = entry.label,
            modifier = Modifier
                .padding(top = 4.dp)
                .padding(horizontal = 2.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = labelStyle,
        )
    }
}

/** The slight jiggle of icons in edit mode. */
@Composable
private fun jiggleAngle(enabled: Boolean, seed: Int): Float {
    if (!enabled) return 0f
    val transition = rememberInfiniteTransition(label = "jiggle")
    val angle by transition.animateFloat(
        initialValue = -2f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 110 + (seed and 7) * 8, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "jiggleAngle",
    )
    return angle
}

/** The red notification dot at the top right corner of an icon. */
@Composable
private fun BoxScope.NotificationDot(visible: Boolean) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .align(Alignment.TopEnd)
            .offset(3.dp, (-3).dp),
        enter = scaleIn(spring(dampingRatio = 0.5f)) + fadeIn(),
        exit = scaleOut() + fadeOut(),
    ) {
        Box(
            Modifier
                .size(14.dp)
                .background(Color.Black, CircleShape)
                .padding(2.dp)
                .background(Color(0xFFE5483B), CircleShape),
        )
    }
}

/** The "−" button at the top left corner of an icon in edit mode (uninstalls the app / dissolves the folder). */
@Composable
private fun BoxScope.RemoveBadge(visible: Boolean, onClick: () -> Unit) {
    // Not the enclosing Column's ColumnScope version, but the general one that can be positioned inside a Box.
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset((-4).dp, (-4).dp),
        enter = scaleIn(spring(dampingRatio = 0.5f)) + fadeIn(),
        exit = scaleOut() + fadeOut(),
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(Color(0xFF5A5A5A), CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = "−",
                style = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 16.sp),
            )
        }
    }
}

/**
 * The app's long-press menu (like in the Pixel launcher): shortcuts on top, app info below,
 * remove from folder if in one, and uninstall. Opens above the icon if it fits, otherwise below.
 */
@Composable
private fun AppMenu(
    anchor: Rect,
    shortcuts: List<AppShortcut>,
    inFolder: Boolean,
    isShortcut: Boolean,
    onDismiss: () -> Unit,
    onShortcut: (AppShortcut) -> Unit,
    onAppInfo: () -> Unit,
    onTakeOut: () -> Unit,
    onUninstall: () -> Unit,
) {
    AnchoredMenu(anchor = anchor, onDismiss = onDismiss) {
        for (shortcut in shortcuts) {
            MenuRow(label = shortcut.label, onClick = { onShortcut(shortcut) }) {
                shortcut.icon?.let {
                    Image(bitmap = it, contentDescription = null, modifier = Modifier.fillMaxSize())
                }
            }
        }
        if (shortcuts.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .padding(vertical = 6.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.12f)),
            )
        }
        MenuRow(label = "App info", onClick = onAppInfo) { MenuGlyph("i") }
        if (inFolder) MenuRow(label = "Remove from folder", onClick = onTakeOut) { MenuGlyph("↗") }
        MenuRow(label = if (isShortcut) "Remove from home" else "Uninstall", onClick = onUninstall, color = DANGER_RED) { MenuGlyph("×", DANGER_RED) }
    }
}

/** A dark menu that opens above an item ([anchor]), or below if it doesn't fit; closes on an outside tap. */
@Composable
private fun AnchoredMenu(anchor: Rect, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val topInset = WindowInsets.systemBars.getTop(density)
    val bottomInset = WindowInsets.systemBars.getBottom(density)
    Layout(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        content = {
            Column(
                modifier = Modifier
                    .width(MENU_WIDTH)
                    .background(Color(0xFF202022), RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .padding(vertical = 6.dp),
                content = content,
            )
        },
    ) { measurables, constraints ->
        val panel = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val margin = 12.dp.roundToPx()
            val gap = 4.dp.roundToPx()
            val x = (anchor.center.x - panel.width / 2f).roundToInt()
                .coerceIn(margin, (constraints.maxWidth - panel.width - margin).coerceAtLeast(margin))
            val above = anchor.top.roundToInt() - gap - panel.height
            val below = anchor.bottom.roundToInt() + gap
            val y = when {
                above >= topInset + margin -> above
                below + panel.height <= constraints.maxHeight - bottomInset - margin -> below
                else -> (constraints.maxHeight - bottomInset - margin - panel.height).coerceAtLeast(topInset)
            }
            panel.place(x, y)
        }
    }
}

private val MENU_WIDTH = 240.dp

/** Red for irreversible actions (remove). */
private val DANGER_RED = Color(0xFFFF5449)

@Composable
private fun MenuRow(
    label: String,
    onClick: () -> Unit,
    color: Color = Color.White,
    icon: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(14.dp))
        BasicText(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = LauncherFont, color = color, fontSize = 15.sp),
        )
    }
}

@Composable
private fun MenuGlyph(text: String, color: Color = Color.White) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .background(color.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontFamily = LauncherFont, color = color, fontSize = 13.sp, textAlign = TextAlign.Center),
        )
    }
}

/**
 * A bank's threshold settings: red (below), yellow (below) and green (above) limits for each currency.
 * A threshold left empty is disabled. At the bottom, a switch to hide balances.
 */
@Composable
private fun ThresholdDialog(
    bank: String,
    amounts: List<Money>,
    thresholdsFor: (String) -> Thresholds,
    onChange: (String, Thresholds) -> Unit,
    hidden: Boolean,
    onToggleHidden: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                focusManager.clearFocus()
                onDismiss()
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(Color(0xFF202022), RoundedCornerShape(28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { focusManager.clearFocus() }
                .padding(20.dp),
        ) {
            BasicText(
                text = "$bank thresholds",
                style = TextStyle(fontFamily = LauncherFont, fontWeight = FontWeight.Medium, color = Color.White, fontSize = 18.sp),
            )
            // There may be several accounts in the same currency; thresholds are per currency.
            for ((currency, items) in amounts.groupBy { it.currency }) {
                key(currency) {
                    BasicText(
                        text = "$currency · " + items.joinToString(" · ") { money(it) },
                        modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
                        style = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    )
                    val current = thresholdsFor(currency)
                    ThresholdField("Red below", BALANCE_RED, current.red) { onChange(currency, thresholdsFor(currency).copy(red = it)) }
                    ThresholdField("Yellow below", BALANCE_YELLOW, current.yellow) { onChange(currency, thresholdsFor(currency).copy(yellow = it)) }
                    ThresholdField("Green above", BALANCE_GREEN, current.green) { onChange(currency, thresholdsFor(currency).copy(green = it)) }
                }
            }
            Box(
                modifier = Modifier
                    .padding(top = 16.dp, bottom = 4.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.12f)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onToggleHidden,
                    )
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "Hide balances",
                    modifier = Modifier.weight(1f),
                    style = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp),
                )
                Switch(on = hidden)
            }
        }
    }
}

/** Threshold input: colored dot, description and number field. An empty or invalid value disables the threshold. */
@Composable
private fun ThresholdField(label: String, color: Color, value: java.math.BigDecimal?, onValue: (java.math.BigDecimal?) -> Unit) {
    var text by remember { mutableStateOf(value?.toPlainString().orEmpty()) }
    val focusManager = LocalFocusManager.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(10.dp))
        BasicText(
            text = label,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp),
        )
        BasicTextField(
            value = text,
            onValueChange = { input ->
                // Drop everything except digits, minus and the decimal separator; turn a comma into a dot.
                val cleaned = input.replace(',', '.').filterIndexed { i, c -> c.isDigit() || c == '.' || (c == '-' && i == 0) }
                text = cleaned.take(12)
                onValue(text.toBigDecimalOrNull())
            },
            modifier = Modifier
                .width(110.dp)
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            singleLine = true,
            textStyle = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp, textAlign = TextAlign.End),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterEnd) {
                    if (text.isEmpty()) {
                        BasicText(
                            text = "off",
                            style = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.35f), fontSize = 15.sp),
                        )
                    }
                    inner()
                }
            },
        )
    }
}

/** Small on/off switch (visual only; the tap is handled by the parent row). */
@Composable
private fun Switch(on: Boolean) {
    val offset by animateFloatAsState(if (on) 1f else 0f, label = "switch")
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 24.dp)
            .background(if (on) Color.White else Color.White.copy(alpha = 0.2f), CircleShape)
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .offset { IntOffset((offset * 16.dp.toPx()).roundToInt(), 0) }
                .size(18.dp)
                .background(if (on) Color(0xFF202022) else Color.White, CircleShape),
        )
    }
}

/** Page dots for the top strip. */
@Composable
private fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.Center) {
        repeat(count) { i ->
            val alpha by animateFloatAsState(if (i == current) 0.9f else 0.3f, label = "dot")
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(5.dp)
                    .background(Color.White.copy(alpha = alpha), CircleShape),
            )
        }
    }
}

/** First page of the top strip: weather, prayer time and bank balances. */
@Composable
private fun InfoPage(
    vm: LauncherViewModel,
    scroll: ScrollState,
    onRequestLocation: () -> Unit,
    onBankMenu: (BankSlot, Rect) -> Unit,
    onAddBank: () -> Unit,
    onShowHourly: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    // Each bank row's on-screen position, so the menu can open next to the row.
    val rowBounds = remember { HashMap<String, Rect>() }
    Column(modifier.verticalScroll(scroll)) {
        if (vm.showWeather) WeatherBanner(
            weather = vm.weather,
            status = vm.weatherStatus,
            units = vm.weatherUnits,
            // Tap: hourly forecast (asks for permission / retries if there's no data). Long press: settings.
            onClick = {
                when {
                    vm.weatherStatus == WeatherStatus.NeedsPermission -> onRequestLocation()
                    vm.weather != null -> onShowHourly()
                    else -> vm.refreshWeather(force = true)
                }
            },
            onLongPress = onSettings,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BANNER_HEIGHT)
                .padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (vm.showPrayer) PrayerCountdown(
            schedule = vm.prayers,
            needsPermission = vm.weatherStatus == WeatherStatus.NeedsPermission,
            allTimes = vm.prayerAllTimes,
            onStale = { vm.refreshWeather() },
            onLongPress = onSettings,
            modifier = Modifier
                .fillMaxWidth()
                .height(PRAYER_ROW_HEIGHT)
                .padding(horizontal = 16.dp),
        )
        // Each bank on its own row; names share the same width so the balances line up vertically.
        val labelWidth = vm.banks.maxOfOrNull { it.name.length } ?: 0
        if (vm.showBanks) for (slot in vm.banks) {
            key(slot.name) {
                BankRow(
                    label = slot.name.padEnd(labelWidth),
                    balance = slot.balance,
                    status = slot.status,
                    hidden = vm.bankHidden,
                    levelOf = { vm.thresholdsFor(slot.name, it.currency).level(it.amount) },
                    onTap = { onBankMenu(slot, rowBounds[slot.name] ?: Rect.Zero) },
                    onLongPress = onSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PRAYER_ROW_HEIGHT)
                        .onGloballyPositioned { rowBounds[slot.name] = it.boundsInRoot() }
                        .padding(horizontal = 16.dp),
                )
            }
        }
        // If no banks are left, this row is the only way to add a new account.
        if (vm.showBanks && vm.banks.isEmpty()) {
            BasicText(
                text = "+ Add bank account",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PRAYER_ROW_HEIGHT)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAddBank,
                    )
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                style = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
            )
        }
    }
}

/**
 * Bank row menu: connect if not connected, thresholds if there's a balance; refresh, add a new account and remove.
 * Remove can't be undone (the bank consent is revoked too), so the first tap asks for confirmation.
 */
@Composable
private fun BankMenu(
    slot: BankSlot,
    anchor: Rect,
    onDismiss: () -> Unit,
    onConnect: () -> Unit,
    onThresholds: () -> Unit,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
) {
    var confirmRemove by remember(slot) { mutableStateOf(false) }
    AnchoredMenu(anchor = anchor, onDismiss = onDismiss) {
        when (slot.status) {
            BankStatus.NotConnected -> MenuRow(label = "Connect", onClick = onConnect) { MenuGlyph("→") }
            BankStatus.Expired -> MenuRow(label = "Reconnect", onClick = onConnect) { MenuGlyph("→") }
            else -> Unit
        }
        if (slot.balance != null) MenuRow(label = "Thresholds", onClick = onThresholds) { MenuGlyph("≡") }
        if (slot.repo.hasSession()) MenuRow(label = "Refresh", onClick = onRefresh) { MenuGlyph("↻") }
        MenuRow(label = "Add account", onClick = onAdd) { MenuGlyph("+") }
        MenuRow(
            label = if (confirmRemove) "Tap again to remove" else "Remove ${slot.name}",
            onClick = { if (confirmRemove) onRemove() else confirmRemove = true },
            color = DANGER_RED,
        ) { MenuGlyph("×", DANGER_RED) }
    }
}

/** Searchable list of banks that can be added. */
@Composable
private fun AddBankDialog(
    load: suspend () -> List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    // null: loading; empty list + error: failed to load.
    var banks by remember { mutableStateOf<List<String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            banks = load()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            banks = emptyList()
        }
    }
    var query by remember { mutableStateOf("") }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                focusManager.clearFocus()
                onDismiss()
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(Color(0xFF202022), RoundedCornerShape(28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { focusManager.clearFocus() }
                .padding(20.dp),
        ) {
            BasicText(
                text = "Add bank account",
                style = TextStyle(fontFamily = LauncherFont, fontWeight = FontWeight.Medium, color = Color.White, fontSize = 18.sp),
            )
            BasicTextField(
                value = query,
                onValueChange = { query = it.take(40) },
                modifier = Modifier
                    .padding(top = 14.dp, bottom = 8.dp)
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                singleLine = true,
                textStyle = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) {
                            BasicText(
                                text = "Search banks",
                                style = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.35f), fontSize = 15.sp),
                            )
                        }
                        inner()
                    }
                },
            )
            val list = banks
            val dim = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp)
            when {
                list == null -> BasicText("Loading…", Modifier.padding(vertical = 12.dp), style = dim)
                failed -> BasicText("Couldn't load banks. Check the connection.", Modifier.padding(vertical = 12.dp), style = dim)
                else -> {
                    val shown = list.filter { it.contains(query.trim(), ignoreCase = true) }
                    if (shown.isEmpty()) {
                        BasicText("No matching bank", Modifier.padding(vertical = 12.dp), style = dim)
                    }
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(shown, key = { it }) { name ->
                            BasicText(
                                text = name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(name) }
                                    .padding(vertical = 11.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Market table row menu: refresh, add, move up/down, remove (with two taps). */
@Composable
private fun MarketMenu(
    label: String,
    anchor: Rect,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    var confirmRemove by remember(label) { mutableStateOf(false) }
    AnchoredMenu(anchor = anchor, onDismiss = onDismiss) {
        MenuRow(label = "Refresh", onClick = onRefresh) { MenuGlyph("↻") }
        MenuRow(label = "Add symbol", onClick = onAdd) { MenuGlyph("+") }
        // The menu stays open while moving so the row can be moved several times in a row.
        if (canMoveUp) MenuRow(label = "Move up", onClick = { onMove(-1) }) { MenuGlyph("↑") }
        if (canMoveDown) MenuRow(label = "Move down", onClick = { onMove(1) }) { MenuGlyph("↓") }
        MenuRow(
            label = if (confirmRemove) "Tap again to remove" else "Remove $label",
            onClick = { if (confirmRemove) onRemove() else confirmRemove = true },
            color = DANGER_RED,
        ) { MenuGlyph("×", DANGER_RED) }
    }
}

/**
 * Adding a symbol: typing in the search box searches Yahoo (stocks, ETFs, funds, currencies, commodities, crypto).
 * When the search is empty, built-in rows removed from the list (inflation, gold, FX rates) are shown.
 */
@Composable
private fun AddMarketDialog(
    builtins: List<MarketItem>,
    search: suspend (String) -> List<SymbolResult>,
    onPickBuiltin: (MarketItem) -> Unit,
    onPickSymbol: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SymbolResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        failed = false
        if (query.isBlank()) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(350) // avoid sending a request on every keystroke
        try {
            results = search(query)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            results = emptyList()
        }
        searching = false
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                focusManager.clearFocus()
                onDismiss()
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(Color(0xFF202022), RoundedCornerShape(28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { focusManager.clearFocus() }
                .padding(20.dp),
        ) {
            BasicText(
                text = "Add symbol",
                style = TextStyle(fontFamily = LauncherFont, fontWeight = FontWeight.Medium, color = Color.White, fontSize = 18.sp),
            )
            BasicTextField(
                value = query,
                onValueChange = { query = it.take(40) },
                modifier = Modifier
                    .padding(top = 14.dp, bottom = 8.dp)
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                singleLine = true,
                textStyle = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) {
                            BasicText(
                                text = "Symbol or name (EIMI, gold, BTC…)",
                                style = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.35f), fontSize = 15.sp),
                            )
                        }
                        inner()
                    }
                },
            )
            val dim = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            val main = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp)
            LazyColumn(Modifier.heightIn(max = 340.dp)) {
                if (query.isBlank()) {
                    if (builtins.isNotEmpty()) {
                        item { BasicText("Built-in", Modifier.padding(top = 6.dp, bottom = 2.dp), style = dim) }
                    }
                    items(builtins, key = { "b:" + it.label }) { item ->
                        BasicText(
                            text = item.label,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickBuiltin(item) }
                                .padding(vertical = 11.dp),
                            style = main,
                        )
                    }
                } else {
                    when {
                        failed -> item { BasicText("Couldn't search. Check the connection.", Modifier.padding(vertical = 12.dp), style = dim) }
                        searching && results.isEmpty() -> item { BasicText("Searching…", Modifier.padding(vertical = 12.dp), style = dim) }
                        !searching && results.isEmpty() -> item { BasicText("No results", Modifier.padding(vertical = 12.dp), style = dim) }
                    }
                    items(results, key = { "s:" + it.symbol }) { r ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickSymbol(r.symbol) }
                                .padding(vertical = 8.dp),
                        ) {
                            BasicText(r.symbol, style = main, maxLines = 1)
                            BasicText(
                                text = listOf(r.name, r.exchange, r.type).filter { it.isNotBlank() }.joinToString(" · "),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = dim,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Forecast for the next 24 hours: time, sky condition, temperature, precipitation probability, wind and UV.
 * Where the day changes, the day name is shown as a separator. Refreshes if the cache has no hourly data (old version).
 */
@Composable
private fun HourlyDialog(
    weather: Weather?,
    units: WeatherUnits,
    loading: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val hours = weather?.hourly.orEmpty()
    LaunchedEffect(hours.isEmpty()) { if (hours.isEmpty()) onRefresh() }
    val zone = java.time.ZoneId.systemDefault()
    val hourFormat = remember { java.time.format.DateTimeFormatter.ofPattern("HH:mm") }
    val dayFormat = remember { java.time.format.DateTimeFormatter.ofPattern("EEEE", Locale.US) }
    val main = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp)
    val dim = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(Color(0xFF202022), RoundedCornerShape(28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = listOfNotNull(weather?.place, "Hourly").joinToString(" · "),
                    modifier = Modifier.weight(1f),
                    style = TextStyle(fontFamily = LauncherFont, fontWeight = FontWeight.Medium, color = Color.White, fontSize = 18.sp),
                )
                // Refresh now (this used to be the weather row's long press, which now opens the settings).
                BasicText(
                    text = if (loading) "…" else "↻",
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onRefresh,
                        )
                        .padding(horizontal = 6.dp),
                    style = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 20.sp),
                )
            }
            // Column headers
            Row(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                BasicText("", Modifier.width(56.dp))
                BasicText("", Modifier.width(34.dp))
                BasicText("temp", Modifier.weight(1f), style = dim.copy(textAlign = TextAlign.End))
                BasicText("rain", Modifier.weight(1f), style = dim.copy(textAlign = TextAlign.End))
                BasicText(units.windUnit, Modifier.weight(1f), style = dim.copy(textAlign = TextAlign.End))
                BasicText("UV", Modifier.weight(0.7f), style = dim.copy(textAlign = TextAlign.End))
            }
            if (hours.isEmpty()) {
                BasicText(
                    text = if (loading) "Loading…" else "No hourly data. Tap ↻ to refresh.",
                    modifier = Modifier.padding(vertical = 12.dp),
                    style = dim,
                )
            }
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                hours.forEachIndexed { i, h ->
                    val date = java.time.Instant.ofEpochMilli(h.time).atZone(zone)
                    val newDay = i > 0 && date.toLocalDate() !=
                        java.time.Instant.ofEpochMilli(hours[i - 1].time).atZone(zone).toLocalDate()
                    if (newDay) {
                        item(key = "d" + h.time) {
                            BasicText(date.format(dayFormat), Modifier.padding(top = 10.dp, bottom = 4.dp), style = dim)
                        }
                    }
                    item(key = h.time) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(if (i == 0) "Now" else date.format(hourFormat), Modifier.width(56.dp), style = main)
                            Box(Modifier.width(34.dp)) {
                                WeatherGlyph(code = h.code, isDay = h.isDay, color = Color.White, modifier = Modifier.size(20.dp))
                            }
                            BasicText("${units.temp(h.temp)}°", Modifier.weight(1f), style = main.copy(textAlign = TextAlign.End))
                            BasicText(
                                text = "${h.rain}%",
                                modifier = Modifier.weight(1f),
                                // Make a high precipitation probability stand out.
                                style = main.copy(
                                    textAlign = TextAlign.End,
                                    color = if (h.rain >= 50) Color(0xFF6FB6FF) else if (h.rain == 0) Color.White.copy(alpha = 0.4f) else Color.White,
                                ),
                            )
                            BasicText("${units.wind(h.wind)}", Modifier.weight(1f), style = main.copy(textAlign = TextAlign.End))
                            BasicText(
                                text = "${h.uv}",
                                modifier = Modifier.weight(0.7f),
                                style = main.copy(textAlign = TextAlign.End, color = if (h.uv == 0) Color.White.copy(alpha = 0.4f) else Color.White),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Home screen settings: which top rows are shown, weather units, prayer calculation method and display, bank
 * balance masking. Opened by long-pressing a top row, the page dots, or an empty spot on the home screen.
 */
@Composable
private fun HomeSettingsDialog(vm: LauncherViewModel, onDismiss: () -> Unit) {
    var pickingMethod by remember { mutableStateOf(false) }
    val dim = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .background(Color(0xFF202022), RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {}
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            BasicText(
                text = "Home screen",
                style = TextStyle(fontFamily = LauncherFont, fontWeight = FontWeight.Medium, color = Color.White, fontSize = 18.sp),
            )
            SettingsSection("Show")
            SettingsToggle("Weather", vm.showWeather) { vm.setRowVisible(HomeRow.Weather, !vm.showWeather) }
            SettingsToggle("Prayer times", vm.showPrayer) { vm.setRowVisible(HomeRow.Prayer, !vm.showPrayer) }
            SettingsToggle("Bank balances", vm.showBanks) { vm.setRowVisible(HomeRow.Banks, !vm.showBanks) }
            SettingsToggle("Markets", vm.showMarkets) { vm.setRowVisible(HomeRow.Markets, !vm.showMarkets) }

            SettingsSection("Weather")
            val units = vm.weatherUnits
            SettingsChoice("Temperature", if (units.fahrenheit) "°F" else "°C") {
                vm.changeWeatherUnits(units.copy(fahrenheit = !units.fahrenheit))
            }
            SettingsChoice("Wind", units.windUnit) { vm.changeWeatherUnits(units.copy(mph = !units.mph)) }

            SettingsSection("Prayer times")
            SettingsChoice("Display", if (vm.prayerAllTimes) "all five" else "next only") {
                vm.changePrayerAllTimes(!vm.prayerAllTimes)
            }
            SettingsChoice("Method", prayerMethodName(vm.prayerMethod)) { pickingMethod = !pickingMethod }
            if (pickingMethod) {
                Column(
                    Modifier
                        .padding(top = 4.dp, bottom = 6.dp)
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(14.dp))
                        .padding(vertical = 4.dp),
                ) {
                    for ((id, name) in PRAYER_METHODS) {
                        val selected = id == vm.prayerMethod
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.changePrayerMethod(id)
                                    pickingMethod = false
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                text = if (selected) "✓" else "",
                                modifier = Modifier.width(22.dp),
                                style = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 14.sp),
                            )
                            BasicText(
                                text = name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(
                                    fontFamily = LauncherFont,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.75f),
                                    fontSize = 14.sp,
                                ),
                            )
                        }
                    }
                }
            }

            SettingsSection("Banks")
            SettingsToggle("Hide balances", vm.bankHidden, onClick = vm::toggleBankHidden)

            SettingsSection("Cloud backup")
            BasicText(
                text = "Layout, folders and these settings are backed up to the phone's Google account and restored on reinstall. Bank logins are not.",
                modifier = Modifier.padding(vertical = 6.dp),
                style = dim.copy(fontSize = 12.sp),
            )
            var backupRequested by remember { mutableStateOf(false) }
            SettingsChoice("Back up now", if (backupRequested) "scheduled" else "") {
                vm.backupNow()
                backupRequested = true
            }

            BasicText(
                text = "Long-press any top row, the page dots or an empty spot on the home screen to open this again.",
                modifier = Modifier.padding(top = 16.dp),
                style = dim.copy(fontSize = 12.sp),
            )
        }
    }
}

@Composable
private fun SettingsSection(title: String) {
    Box(
        modifier = Modifier
            .padding(top = 16.dp, bottom = 4.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(Color.White.copy(alpha = 0.12f)),
    )
    BasicText(
        text = title,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
        style = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp),
    )
}

@Composable
private fun SettingsToggle(label: String, on: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp),
        )
        Switch(on = on)
    }
}

/** A setting with a value on the right; tapping switches to the next value (or opens a list). */
@Composable
private fun SettingsChoice(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            style = TextStyle(fontFamily = LauncherFont, color = Color.White, fontSize = 15.sp),
        )
        BasicText(
            text = value,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                fontFamily = LauncherFont,
                color = Color.White,
                fontSize = 14.sp,
                textAlign = TextAlign.End,
            ),
        )
        BasicText(
            text = " ›",
            style = TextStyle(fontFamily = LauncherFont, color = Color.White.copy(alpha = 0.4f), fontSize = 15.sp),
        )
    }
}
