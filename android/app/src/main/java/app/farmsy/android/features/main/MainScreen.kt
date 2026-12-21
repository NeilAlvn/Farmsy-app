package app.farmsy.android.features.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import app.farmsy.android.core.SegmentMath
import app.farmsy.android.ui.theme.glassSurface
import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.annotation.DrawableRes
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.farmsy.android.features.recipes.RecipesScreen
import app.farmsy.android.features.discover.DiscoverScreen
import app.farmsy.android.features.discover.ProductBottomSheet
import app.farmsy.android.features.home.HomeScreen
import app.farmsy.android.features.map.ProUpsellSheet
import app.farmsy.android.features.community.CommunityScreen
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.blur
import app.farmsy.android.features.season.SeasonScreen
import app.farmsy.android.ui.theme.Radius
import app.farmsy.android.ui.theme.Space
import app.farmsy.android.ui.theme.TabBarInset
import app.farmsy.android.ui.theme.rememberTapHaptic
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import android.graphics.BlurMaskFilter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.farmsy.android.LocalRequestAuth
import app.farmsy.android.LocalFarms
import app.farmsy.android.LocalFavorites
import app.farmsy.android.LocalSession
import app.farmsy.android.LocalTrip
import app.farmsy.android.R
import app.farmsy.android.core.FarmLinks
import app.farmsy.android.core.PushRegistrar
import app.farmsy.android.core.AnalyticsEvent
import app.farmsy.android.core.AnalyticsProp
import app.farmsy.android.core.AnalyticsValue
import app.farmsy.android.core.Observability
import app.farmsy.android.core.FarmPin
import app.farmsy.android.features.detail.FarmDetailScreen
import app.farmsy.android.features.map.MapScreen
import app.farmsy.android.features.trips.TripsScreen
import app.farmsy.android.ui.theme.FarmsyColors
import kotlinx.coroutines.launch

/// Five tabs, one floating pill: Home · Shopping · Map · Discover · Recipes
/// (iOS AppShell). The menu drawer opens from the Home header avatar; Community is a root sheet it opens. Sheets that any tab can
/// raise — the farm card, sign-in, the trip planner, the membership sheet — live
/// here once, and screens reach them through `LocalShell`.
///
/// PORT NOTE (detents): the farm card and the trip planner stay detented sheets
/// over the live content (`BottomSheetScaffold`, peek = the partial detent, the
/// expanded state capped at 0.92 so a strip of the tab stays visible), exactly as
/// before the redesign; Community and Plus are modal sheets.
private enum class SheetRoute { FARM, TRIPS }

/// Farmsy's own glyphs (res/drawable/ic_tab_*): a farmhouse, a basket, a
/// folded map, a seedling, a pot. Outline at rest, solid when selected.
enum class AppTab(@StringRes val titleRes: Int, @DrawableRes val iconRes: Int, @DrawableRes val fillRes: Int) {
    HOME(R.string.home, R.drawable.ic_tab_home, R.drawable.ic_tab_home_fill),
    SEASON(R.string.season, R.drawable.ic_tab_season, R.drawable.ic_tab_season_fill),
    MAP(R.string.map, R.drawable.ic_tab_map, R.drawable.ic_tab_map_fill),
    DISCOVER(R.string.discover, R.drawable.ic_tab_discover, R.drawable.ic_tab_discover_fill),
    RECIPES(R.string.recipes, R.drawable.ic_tab_recipes, R.drawable.ic_tab_recipes_fill),
}

/// What a screen can ask the shell to do.
class ShellActions(
    val openFarm: (FarmPin) -> Unit = {},
    val showTab: (AppTab) -> Unit = {},
    val openTrips: () -> Unit = {},
    val openProfile: () -> Unit = {},
    /// The Community feed, in a sheet of its own over everything (also from the menu).
    val openCommunity: () -> Unit = {},
    /// Opens the one Plus sheet, saying what asked for it. The sheet reports
    /// `paywall_viewed` with that trigger when it appears, so a call site can
    /// neither forget to report nor report a paywall that never showed.
    val openPlus: (AnalyticsValue.Trigger) -> Unit = {},
    /// A product page, by shopping id or seasonal slug.
    val openProduct: (String) -> Unit = {},
    /// The shopping list, which lives in the trip planner.
    val openShoppingList: () -> Unit = {},
)

val LocalShell = staticCompositionLocalOf { ShellActions() }

/// Detached 64dp pill above the gesture bar, icons only (labels are for
/// accessibility). Active = ink + filled symbol, inactive = muted + outline.
@Composable
fun FloatingTabBar(selected: AppTab, onSelect: (AppTab) -> Unit, modifier: Modifier = Modifier) {
    val tap = rememberTapHaptic()
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    // The tab under the finger while it is down; the lens follows it, then the
    // release selects it.
    var hover by remember { mutableStateOf<AppTab?>(null) }
    val lensIndex by animateFloatAsState(
        (hover ?: selected).ordinal.toFloat(), spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "lens",
    )
    // No growth under the system "Remove animations" setting.
    val reduceMotion = rememberReduceMotion()
    val lensScale by animateFloatAsState(if (hover != null && !reduceMotion) 1.08f else 1f, label = "lensScale")
    val tabWidth = 56.dp
    Box(
        modifier
            .capsuleShadow(FarmsyColors.ink.copy(alpha = 0.10f), blurRadius = 12.dp, offsetY = 8.dp)
            .height(TabBarInset.height)
            .glassSurface(CircleShape)
            .padding(horizontal = Space.s3),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.offset(x = tabWidth * lensIndex).size(tabWidth, 44.dp)
                .graphicsLayer { scaleX = lensScale; scaleY = lensScale }
                .background(FarmsyColors.creamFill.copy(alpha = 0.9f), CircleShape),
        )
        Row(
            Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val count = AppTab.entries.size
                    fun at(x: Float) = AppTab.entries[SegmentMath.index(x, tabWidth.toPx() * count, count)]
                    try {
                        hover = at(down.position.x)
                        var released = false
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (c.isConsumed) break
                            if (!c.pressed) { released = true; break }
                            val t = at(c.position.x)
                            if (t != hover) { tap(); hover = t }
                            c.consume()
                        }
                        // A cancelled gesture selects nothing.
                        if (released) hover?.let { if (it != currentSelected) tap(); currentOnSelect(it) }
                    } finally {
                        hover = null
                    }
                }
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTab.entries.forEach { tab ->
                val on = tab == selected
                val pressed = tab == hover
                val label = stringResource(tab.titleRes)
                val scale by animateFloatAsState(if (pressed && !reduceMotion) 1.2f else 1f, label = "tabIcon")
                Box(
                    Modifier.size(tabWidth, 44.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = label; role = Role.Tab; this.selected = on
                            onClick { currentOnSelect(tab); true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(if (on || pressed) tab.fillRes else tab.iconRes), null,
                        tint = if (on || pressed) FarmsyColors.ink else FarmsyColors.inkMuted,
                        modifier = Modifier.size(26.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                    )
                }
            }
        }
    }
}

/// [landingFarm]: set right after onboarding — open the map on this farm, card up,
/// so the first session ends one tap from Directions.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(landingFarm: FarmPin? = null) {
    val session = LocalSession.current
    val requestAuth = LocalRequestAuth.current

    var tab by rememberSaveable { mutableStateOf(AppTab.HOME) }
    // One event per tab selection, and one for the tab the shell opens on.
    LaunchedEffect(tab) {
        Observability.capture(AnalyticsEvent.TAB_VIEWED, mapOf(AnalyticsProp.TAB to tab.name.lowercase()))
    }
    var route by remember { mutableStateOf<SheetRoute?>(null) }
    var selectedPin by remember { mutableStateOf<FarmPin?>(null) }
    var focusPin by remember { mutableStateOf<FarmPin?>(null) }
    var showProfile by remember { mutableStateOf(false) }
    var showCommunity by remember { mutableStateOf(false) }
    var showPlus by remember { mutableStateOf(false) }
    // What asked for the Plus sheet — read once by the sheet itself, in a
    // LaunchedEffect, so `paywall_viewed` fires exactly once per presentation.
    // Set whenever Plus is asked for; signed-out people see the sheet too and are
    // asked to sign in at the plan tap (Task 3, conversion fixes).
    var plusTrigger by remember { mutableStateOf<AnalyticsValue.Trigger?>(null) }
    var productSlug by remember { mutableStateOf<String?>(null) }
    // Readable `$screen` for whatever is frontmost (iOS AppShell.screenName).
    val screenName = when {
        showPlus -> "plus"
        productSlug != null -> "product"
        showCommunity -> "community"
        route == SheetRoute.FARM -> "farm_detail"
        route == SheetRoute.TRIPS -> "trips"
        showProfile -> "menu"
        else -> tab.name.lowercase()
    }
    LaunchedEffect(screenName) { Observability.screen(screenName) }

    LaunchedEffect(session.isAuthenticated) {
        PushRegistrar.sync(session.session.value?.user?.id, session.accessToken())
    }

    val screenHeight = LocalConfiguration.current.screenHeightDp.dp

    val sheetState = rememberStandardBottomSheetState(
        initialValue = SheetValue.Hidden,
        skipHiddenState = false,
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)

    /// Farm cards open for everyone, signed out included. Opening a farm from
    /// another tab switches to the map and flies to it, so "where is it" is
    /// always one tap from "what is it".
    fun openFarm(pin: FarmPin, source: AnalyticsValue.Source) {
        showProfile = false
        showCommunity = false
        tab = AppTab.MAP
        selectedPin = pin
        focusPin = pin
        route = SheetRoute.FARM
        // Fired here, where the pin is set, not in a composable that recomposes.
        // `source` is what tells whether the map or the feed sells.
        Observability.capture(
            AnalyticsEvent.FARM_OPENED,
            mapOf(AnalyticsProp.OSM_ID to pin.osmId, AnalyticsProp.SOURCE to source.key),
        )
    }

    LaunchedEffect(Unit) { landingFarm?.let { openFarm(it, AnalyticsValue.Source.ONBOARDING) } }

    /// Runs `then` signed in; otherwise opens the sign-in sheet and says why.
    fun requireAuth(trigger: AnalyticsValue.Trigger, then: () -> Unit) {
        if (session.isAuthenticated) then()
        else {
            Observability.capture(AnalyticsEvent.AUTH_PROMPTED, mapOf(AnalyticsProp.TRIGGER to trigger.key))
            requestAuth()
        }
    }

    // ponytail: no edge swipe on Android, the system back gesture owns the left edge.
    fun openMenu(source: AnalyticsValue.MenuSource) {
        showProfile = true
        Observability.capture(AnalyticsEvent.MENU_OPENED, mapOf(AnalyticsProp.SOURCE to source.key))
    }

    val trip = LocalTrip.current
    val shell = remember {
        ShellActions(
            openFarm = { openFarm(it, AnalyticsValue.Source.WHATS_NEW) },
            // Switching tab closes whatever is covering it: the farm/trip sheet
            // (`route`), a product sheet, the menu drawer and Community. Without
            // this the tab changed underneath and the sheet stayed on top, which
            // reads as nothing having happened.
            showTab = { tab = it; route = null; productSlug = null; showProfile = false; showCommunity = false },
            openTrips = { requireAuth(AnalyticsValue.Trigger.TRIPS) { route = SheetRoute.TRIPS } },
            openProfile = { openMenu(AnalyticsValue.MenuSource.AVATAR) },
            openCommunity = { showProfile = false; showCommunity = true },
            openPlus = { trigger -> plusTrigger = trigger; showPlus = true },
            openProduct = { productSlug = it },
            openShoppingList = { trip.openListOnAppear = true; requireAuth(AnalyticsValue.Trigger.TRIPS) { route = SheetRoute.TRIPS } },
        )
    }

    // A notification tap lands here: open the farm it was about.
    val farmsForPush = LocalFarms.current
    val pinCount by farmsForPush.pins.collectAsState()
    val pendingPush by PushRegistrar.pendingOsmId.collectAsState()
    LaunchedEffect(pendingPush, pinCount.size) {
        val id = pendingPush ?: return@LaunchedEffect
        val pin = farmsForPush.pinForOsmId(id) ?: return@LaunchedEffect
        PushRegistrar.consumePending()
        openFarm(pin, AnalyticsValue.Source.WHATS_NEW)
    }

    // The weekly season notification: straight to the Season tab.
    val pendingSeason by PushRegistrar.pendingSeason.collectAsState()
    LaunchedEffect(pendingSeason) {
        val slug = pendingSeason ?: return@LaunchedEffect
        PushRegistrar.consumeSeason()
        shell.showTab(AppTab.SEASON)
        Observability.capture(AnalyticsEvent.SEASON_NOTIFICATION_OPENED, mapOf(AnalyticsProp.PRODUCT to slug))
    }

    // A farm page link or the install referrer lands here (F3), like a push tap:
    // waits for the pins, opens the farm, then clears the request.
    val favoritesForLink = LocalFavorites.current
    val linkScope = rememberCoroutineScope()
    val pendingLink by FarmLinks.pending.collectAsState()
    var askFollow by remember { mutableStateOf<FarmPin?>(null) }
    LaunchedEffect(pendingLink, pinCount.size) {
        val p = pendingLink ?: return@LaunchedEffect
        val pin = farmsForPush.pinForOsmId(p.osmId) ?: return@LaunchedEffect
        FarmLinks.consume()
        openFarm(pin, AnalyticsValue.Source.DEEP_LINK)
        if (p.askFollow && !favoritesForLink.isSaved(pin.osmId)) askFollow = pin
    }

    // "Follow" = save to favorites, what Home lists as the farms you follow.
    // Signed out, Follow opens sign-in; the farm card's heart is there afterwards.
    askFollow?.let { pin ->
        AlertDialog(
            onDismissRequest = { askFollow = null },
            title = { Text(stringResource(R.string.follow_farm_title)) },
            text = { Text(stringResource(R.string.follow_farm_text, pin.name)) },
            confirmButton = {
                TextButton(onClick = {
                    askFollow = null
                    val uid = session.session.value?.user?.id
                    if (uid == null) requestAuth() else if (!favoritesForLink.isSaved(pin.osmId)) linkScope.launch { favoritesForLink.toggle(pin.osmId, uid) }
                }) { Text(stringResource(R.string.follow_farm_yes)) }
            },
            dismissButton = {
                TextButton(onClick = { askFollow = null }) { Text(stringResource(R.string.follow_farm_no)) }
            },
        )
    }

    // Partial-detent height per route (fraction of the screen), matching iOS.
    val partialFraction = when (route) {
        SheetRoute.TRIPS -> 0.5f
        SheetRoute.FARM -> 0.55f
        null -> 0f
    }
    val peek = screenHeight * partialFraction

    // Live "is the sheet dragged above the partial detent?" — read the sheet's current
    // drag OFFSET (px from the top of the container to the sheet's top edge), not its
    // settled anchor. Visible sheet height = container − offset; block once it exceeds
    // the partial-detent height, so blocking engages mid-drag the instant the sheet
    // passes the partial detent (iOS `.enabled(upThrough: partial)`), not only once it
    // settles at Expanded. `requireOffset()` is a snapshot state, so `derivedStateOf`
    // recomputes as the sheet is dragged and flips the boolean at the threshold.
    val density = LocalDensity.current
    val screenHeightPx = with(density) { screenHeight.toPx() }
    val peekPx = with(density) { peek.toPx() }

    // Expanded-detent height per route. iOS uses `.large` for the FARM card ONLY
    // (MainView.swift:49) and `.fraction(0.92)` for Discover/Saved/Settings/Trips.
    // `.large` = the sheet top rests just below the status bar, so the expressed
    // height is (screen − statusBar): inset-driven, not a magic number. Clamped to
    // [0.92, 0.96] so FARM is never shorter than the 0.92 group nor full-screen
    // (a strip of map + the rounded corners stay visible). Device-gated for the exact
    // top-gap. The other routes keep 0.92.
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    val expandedFraction = if (route == SheetRoute.FARM)
        ((screenHeightPx - statusBarPx) / screenHeightPx).coerceIn(0.92f, 0.96f)
    else 0.92f
    val blockBackground by remember(peekPx, screenHeightPx) {
        derivedStateOf {
            val offset = runCatching { sheetState.requireOffset() }.getOrNull() ?: return@derivedStateOf false
            (screenHeightPx - offset) > peekPx + 1f
        }
    }

    // Drive the sheet from the active route: none → hide; a route → partial-expand.
    LaunchedEffect(route) {
        if (route == null) sheetState.hide() else sheetState.partialExpand()
    }
    // If the user drags the sheet fully closed, clear the route + focus (returns the
    // map to all-farms and reveals the pill).
    LaunchedEffect(sheetState.currentValue) {
        if (sheetState.currentValue == SheetValue.Hidden && route != null) {
            route = null; selectedPin = null; focusPin = null
        }
    }
    val collapsed = sheetState.currentValue == SheetValue.PartiallyExpanded

    // System back closes an open sheet (same clear as dragging it to Hidden) instead
    // of leaving the app. Only enabled while a sheet is up, so on the bare map back
    // still exits. At API 36 predictive back is on by default, so this also drives the
    // predictive dismiss animation for the sheet rather than the app-exit animation.
    BackHandler(enabled = route != null || tab != AppTab.HOME) {
        if (route != null) { route = null; selectedPin = null; focusPin = null } else tab = AppTab.HOME
    }

    // Task 4 fix round 3: `sheetContent` and the trailing `content` lambda below
    // are sibling slots in BottomSheetScaffold's own composition — a provider
    // placed only inside `content` (as this used to be, further down) never
    // reaches `sheetContent`, so `TripsScreen`'s `LocalShell.current` (and
    // `FarmDetailScreen`'s, same bug, pre-dating this task) silently resolved
    // to the default no-op `ShellActions()`. Every `shell.*` call made from
    // the Trips or Farm sheet — including Task 4's "Unlock the route" —  did
    // nothing. Wrapping the whole `BottomSheetScaffold` call fixes both.
    // The content behind the menu shrinks a little (not under reduced motion) and is
    // hidden from TalkBack while the menu is open.
    val reduceMotion = rememberReduceMotion()
    val behindScale by animateFloatAsState(if (showProfile && !reduceMotion) 0.94f else 1f, label = "menuScale")
    // The glass panel can't blur what is behind it in Compose, so the content behind
    // is blurred instead (API 31+; Modifier.blur is a no-op below, the panel is solid there).
    val behindBlur by animateFloatAsState(if (showProfile) 24f else 0f, label = "menuBlur")
    CompositionLocalProvider(LocalShell provides shell) {
    Box(Modifier.fillMaxSize()) {
    BottomSheetScaffold(
        modifier = Modifier
            .graphicsLayer { scaleX = behindScale; scaleY = behindScale }
            .blur(behindBlur.dp)
            .then(if (showProfile) Modifier.clearAndSetSemantics {} else Modifier),
        scaffoldState = scaffoldState,
        sheetPeekHeight = peek,
        sheetContainerColor = FarmsyColors.cream,
        sheetContent = {
            // Declared expanded detent: the sheet content height is `expandedFraction`
            // of the screen (0.92 for the pill routes; ~.large for FARM — see above),
            // so BottomSheetScaffold's Expanded state settles at a declared fraction
            // (not an emergent content height) — a strip of the live map stays visible.
            // The peek height gives the partial detent.
            // navigationBarsPadding: edge-to-edge (mandatory at API 36) draws the
            // sheet behind the gesture bar; without this the last row of a scrollable
            // route (feed / detail) sits under it. BottomSheetScaffold does not inset
            // sheet content for the nav bar, so we do it here for every route.
            Box(Modifier.fillMaxWidth().fillMaxHeight(expandedFraction).navigationBarsPadding()) {
                when (route) {
                    SheetRoute.FARM -> selectedPin?.let { pin ->
                        FarmDetailScreen(pin = pin, onBack = { route = null })
                    }
                    SheetRoute.TRIPS -> TripsScreen(collapsed = collapsed, onOpenFarm = { openFarm(it, AnalyticsValue.Source.TRIPS) })
                    null -> Box(Modifier.size(1.dp))
                }
            }
        },
    ) {
        // The five tabs + the floating pill. A pager with scrolling off keeps every
        // tab composed (iOS TabView): each keeps its scroll position, camera and
        // loaded state across switches, which a `when` would drop.
        val pager = rememberPagerState(initialPage = tab.ordinal) { AppTab.entries.size }
        LaunchedEffect(tab) { pager.scrollToPage(tab.ordinal) }
        Box(Modifier.fillMaxSize().background(FarmsyColors.cream)) {
            HorizontalPager(
                state = pager, userScrollEnabled = false, beyondViewportPageCount = AppTab.entries.size - 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                when (AppTab.entries[page]) {
                    AppTab.HOME -> HomeScreen()
                    AppTab.SEASON -> SeasonScreen()
                    AppTab.MAP -> MapScreen(onOpenFarm = { openFarm(it, AnalyticsValue.Source.MAP_PIN) }, focusPin = focusPin, bottomInset = TabBarInset.content)
                    AppTab.DISCOVER -> DiscoverScreen()
                    AppTab.RECIPES -> RecipesScreen()
                }
            }

            // Background-interaction scope: iOS enables it `upThrough` the partial
            // detent (0.55 / 0.5) for every pill route, and blocks continuously above
            // that. Compose's BottomSheetScaffold has no scrim at all, so we add a
            // touch-consuming blocker over the whole body (map + pill) whenever the
            // sheet is dragged above the partial detent — driven by the live drag
            // offset (`blockBackground`), so it engages mid-drag, not only once the
            // sheet settles at Expanded. (Auth, the one modal surface, is a
            // ModalBottomSheet in RootNav — its own scrim disables background
            // interaction there.)
            if (blockBackground) {
                Box(
                    Modifier.matchParentSize().pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) { awaitPointerEvent().changes.forEach { it.consume() } }
                        }
                    }
                )
            }

            FloatingTabBar(
                selected = tab, onSelect = { tab = it },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = Space.s3),
            )
        }
    }

    GlassMenu(
        open = showProfile,
        onClose = { showProfile = false },
        onOpenPlus = {
            plusTrigger = AnalyticsValue.Trigger.PROFILE
            showProfile = false
            showPlus = true
        },
    )
    }
    }

    // Community is a root sheet, not a child of the menu: its actions (open a farm,
    // switch tab, sign in, Plus) close it first so nothing stays on top of the result.
    if (showCommunity) {
        val close = { showCommunity = false }
        val communityShell = remember(shell) {
            ShellActions(
                openFarm = { close(); shell.openFarm(it) },
                showTab = { close(); shell.showTab(it) },
                openTrips = { close(); shell.openTrips() },
                openProfile = { close(); shell.openProfile() },
                openCommunity = shell.openCommunity,
                openPlus = { close(); shell.openPlus(it) },
                openProduct = { close(); shell.openProduct(it) },
                openShoppingList = { close(); shell.openShoppingList() },
            )
        }
        ModalBottomSheet(
            onDismissRequest = close,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = FarmsyColors.cream,
            shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        ) {
            CompositionLocalProvider(
                LocalShell provides communityShell,
                LocalRequestAuth provides { close(); requestAuth() },
            ) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(0.96f).navigationBarsPadding()) { CommunityScreen() }
            }
        }
    }
    if (showPlus) ProUpsellSheet(trigger = plusTrigger, onDismiss = { showPlus = false })
    productSlug?.let { s -> ProductBottomSheet(s, onDismiss = { productSlug = null }) }
}

/// A soft drop-shadow for a fully-rounded (capsule/circle) surface that reproduces
/// iOS's `shadow(color:radius:y:)` exactly: the BlurMaskFilter carries the shadow
/// **colour** and **blur radius**, and the shape is drawn at a **downward y-offset** —
/// the three parameters Material `shadowElevation` cannot set (its blur is a fixed
/// elevation curve and its direction comes from the system light source, not a value).
/// Drawn behind the surface, so the white pill on top leaves only the halo showing.
private fun Modifier.capsuleShadow(color: Color, blurRadius: Dp, offsetY: Dp): Modifier =
    drawBehind {
        val paint = Paint()
        paint.asFrameworkPaint().apply {
            this.color = color.toArgb()
            maskFilter = BlurMaskFilter(blurRadius.toPx(), BlurMaskFilter.Blur.NORMAL)
        }
        val dy = offsetY.toPx()
        val r = size.height / 2f   // fully-rounded (capsule) — radius = half the height
        drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, dy, size.width, size.height + dy, r, r, paint.asFrameworkPaint()) }
    }

/// The system "Remove animations" setting (either scale at 0), read once per composition.
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        listOf(android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE)
            .any { android.provider.Settings.Global.getFloat(context.contentResolver, it, 1f) == 0f }
    }
}
