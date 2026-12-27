@file:OptIn(ExperimentalFoundationApi::class)

package com.biskyt.mytvlauncher.ui.home

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.biskyt.mytvlauncher.R
import com.biskyt.mytvlauncher.container
import com.biskyt.mytvlauncher.core.rows.RowOrder
import com.biskyt.mytvlauncher.core.watchnext.WatchNextItem
import com.biskyt.mytvlauncher.core.watchnext.WideCards
import com.biskyt.mytvlauncher.data.AppEntry
import com.biskyt.mytvlauncher.data.SearchApp
import com.biskyt.mytvlauncher.data.TvListings
import com.biskyt.mytvlauncher.openAndroidSettings
import com.biskyt.mytvlauncher.openAppItemOptions
import com.biskyt.mytvlauncher.openGuide
import com.biskyt.mytvlauncher.openOrSay
import com.biskyt.mytvlauncher.ui.Navigator
import com.biskyt.mytvlauncher.ui.Screen
import com.biskyt.mytvlauncher.ui.common.LauncherIcons
import com.biskyt.mytvlauncher.ui.common.LocalReturnFocus
import com.biskyt.mytvlauncher.ui.common.LocalScreenFocus
import com.biskyt.mytvlauncher.ui.common.Muted
import com.biskyt.mytvlauncher.ui.common.SectionTitle
import com.biskyt.mytvlauncher.ui.common.cardColor
import com.biskyt.mytvlauncher.ui.theme.LocalAccent
import com.biskyt.mytvlauncher.ui.theme.Palette
import kotlinx.coroutines.launch

/**
 * Home: layout B of the approved mockup (the owner, 2026-11-14). The top bar, then the rows: Continue watching, then
 * the apps as square icons with their names. Both rows come from saved lists, so the first frame waits for no read
 * of the installed apps or the TV provider. The top row's first card has focus first.
 */
@Composable
fun HomeScreen(nav: Navigator) {
    val container = LocalContext.current.container
    val apps by container.shownApps.collectAsState()
    val items by container.watchNextItems.collectAsState()
    val rowOn by container.watchNextShown.collectAsState()
    val channelsOn by container.channelsShown.collectAsState()
    val channels by container.channelRows.collectAsState()
    val allowed by container.watchNext.allowed.collectAsState()
    val channelsAllowed by container.channels.allowed.collectAsState()
    val context = LocalContext.current
    val refused = stringResource(R.string.home_allow_refused)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        container.watchNext.refresh()
        container.channels.refresh()
        // Refused (or a TV with no question for it): the way that is left is adb (the command under the Allow card).
        if (!it) Toast.makeText(context, refused, Toast.LENGTH_LONG).show()
    }
    var options by remember { mutableStateOf<ItemChoice?>(null) }
    val savedOrder by container.rowOrder.collectAsState()
    val wideCards by container.wideCards.collectAsState()
    // Drawn once every saved list is read (from Room, and the settings that the accent colour waits for already).
    val appList = apps
    val watch = items
    val on = rowOn
    val ready = listOf(appList, watch, on, savedOrder, wideCards).all { it != null } && channelRowsRead(channelsOn, channels)
    // The permission is asked for while either row that needs it is on.
    val askFirst = (on == true || channelsOn == true) && !allowed
    val watchRow = on == true && allowed && !watch.isNullOrEmpty()
    val channelList = if (channelsOn == true && channelsAllowed) channels.orEmpty() else emptyList()
    // The rows in the user's order (Settings › Home rows › Row order): Continue watching (or the question for the
    // permission in its place), the apps, then the channels below the apps (layout B) until the user moves them.
    val order = remember(askFirst, watchRow, channelList, savedOrder) {
        val keys = listOfNotNull(RowOrder.WATCH_NEXT.takeIf { askFirst || watchRow }, RowOrder.APPS) +
            channelList.map { RowOrder.channel(it.id) }
        RowOrder.order(keys, savedOrder.orEmpty())
    }
    val channelByKey = remember(channelList) { channelList.associateBy { RowOrder.channel(it.id) } }
    // Focus starts on the top row's first card, once a visit: never again while the remote moves along the rows.
    val first = rememberOnceFocus(ready)
    val top = order.firstOrNull()
    val margin = rememberRowPadPx()
    var pressed by rememberSaveable { mutableStateOf(false) }
    FocusNewTop(top.takeIf { ready }, pressed, first)
    val reset = nav.homeReset
    val appsFocus = remember { FocusRequester() }
    val column = rememberLazyListState()
    ResetHome(reset, column, appsFocus, first) { options = null }
    // The background follows the card with focus (see AmbientBackground).
    val ambience = remember { Ambience() }
    AmbientBackground(ambience)
    CompositionLocalProvider(LocalAmbience provides ambience) {
        Column(
            Modifier.fillMaxSize().onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) pressed = true
                false
            }
        ) {
            TopBar(nav)
            if (!ready) return@Column
            // Twice the margin: a row's name above its cards stays in view as the remote moves up onto it.
            val spec = remember(margin) { KeepInViewSpec(2 * margin) }
            CompositionLocalProvider(LocalBringIntoViewSpec provides spec, LocalHomeReset provides reset) {
                LazyColumn(
                    state = column,
                    contentPadding = PaddingValues(top = 10.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(ROW_GAP)
                ) {
                    order.forEach { key ->
                        val focus = if (key == top) first else null
                        item(key = key) {
                            when (key) {
                                RowOrder.WATCH_NEXT -> if (askFirst) {
                                    AllowRow(focus) { ask.launch(TvListings.PERMISSION) }
                                } else {
                                    ContinueWatchingRow(watch.orEmpty(), wideCards ?: WideCards.DEFAULT, focus) {
                                        options = context.itemOptions(it)
                                    }
                                }
                                RowOrder.APPS -> AppsRow(appList.orEmpty(), focus, appsFocus) { nav.open(Screen.ALL_APPS) }
                                else -> channelByKey[key]?.let { channel ->
                                    ChannelRow(channel, focus) { options = context.itemOptions(it, channel.id) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    options?.let { ItemOptions(it) { options = null } }
}

/**
 * The apps row: every app on Home, as square icons with their names, then the All apps tile. Holding OK (or Menu) on
 * an app opens its options; Move lifts it, and Left and Right move it until OK or Back, when the order is saved.
 */
@Composable
private fun AppsRow(apps: List<AppEntry>, firstFocus: FocusRequester?, resetFocus: FocusRequester, onAllApps: () -> Unit) {
    val container = LocalContext.current.container
    var options by remember { mutableStateOf<AppEntry?>(null) }
    val byName = remember(apps) { apps.associateBy { it.packageName } }
    val listState = rememberHomeRowState()
    val margin = rememberRowPadPx()
    val move = rememberListMove(apps, container.apps::saveOrder) { name, index -> listState.keepInView(name, index, margin) }
    val moving = move.moving
    val back = rememberRowBack(listState, enabled = moving == null)
    // Home pressed on Home during a move: the move ends there, saved, as with OK.
    val reset = LocalHomeReset.current
    LaunchedEffect(reset) { if (move.moving != null) move.end() }
    // The row's first item (the All apps tile when the row has no apps): the first focus, and the focus after a reset.
    val firstApp = Modifier.focusOn(firstFocus).focusRequester(resetFocus)
    // An app removed from Home (the owner, 2026-11-22): the card that takes its place has the focus, not another row.
    val names = remember(apps) { apps.map { it.packageName } }
    val removed = rememberRemovedFocus(names)
    Column {
        SectionTitle(stringResource(R.string.home_apps), Modifier.padding(horizontal = ROW_PAD))
        moving?.let { name ->
            Muted(stringResource(R.string.app_move_hint, byName[name]?.label ?: name), Modifier.padding(start = ROW_PAD, bottom = 10.dp))
        }
        LazyRow(
            back.row,
            state = listState,
            contentPadding = ROW_ROOM,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val shown = move.shown(apps, byName)
            itemsIndexed(shown, key = { _, app -> app.packageName }) { i, app ->
                val isMoving = moving == app.packageName
                val focus = back.item(i, (if (i == 0) firstApp else Modifier).then(removed.at(i)))
                AppTile(
                    app.packageName,
                    app.label,
                    modifier = if (isMoving) {
                        focus.moveKeys { step ->
                            move.step(app.packageName, step) {
                                listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                            }
                        }
                    } else {
                        focus
                    },
                    moving = isMoving,
                    onClick = if (isMoving) move::end else null,
                    onOptions = if (moving == null) ({ options = app }) else null
                )
            }
            val allAppsFocus = (if (apps.isEmpty()) firstApp else Modifier).then(removed.at(shown.size))
            if (moving == null) item(key = "all-apps") { AllAppsTile(onAllApps, back.item(shown.size, allAppsFocus)) }
        }
    }
    options?.let { app ->
        AppOptions(
            app,
            onMove = { move.start(names, app.packageName) },
            onRemoved = { removed.removing(app.packageName, names.indexOf(app.packageName)) }
        ) { options = null }
    }
}

/**
 * The top bar: "Home", then the search (if Settings › Search chose one), the TV guide, All apps, Android settings and
 * the launcher's settings (the cog). The launcher's is named "Launcher settings": Android's own Settings app is on
 * Home too, and a second "Settings" there would be unclear.
 */
@Composable
private fun TopBar(nav: Navigator) {
    val context = LocalContext.current
    val screen = LocalScreenFocus.current
    val missing = stringResource(R.string.home_android_settings_missing)
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 53.dp - BAR_PAD)
            // So that a screen given focus with none (see KeepsFocus) moves it on into its content.
            .onFocusChanged { screen?.inTopBar = it.hasFocus },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HomeLabel(stringResource(R.string.home_title))
        Box(Modifier.weight(1f))
        NetworkStatus()
        Clock()
        NotificationBell()
        SearchItem()
        BarItem({ context.openGuide() }, LauncherIcons.Guide, stringResource(R.string.home_guide))
        BarItem({ nav.open(Screen.ALL_APPS) }, LauncherIcons.Grid, stringResource(R.string.home_all_apps))
        BarItem({
            context.openOrSay(missing) { openAndroidSettings() }
        }, LauncherIcons.Tune, stringResource(R.string.home_android_settings))
        // The cog at the end opens the launcher's own settings (the owner, 2026-12-10).
        BarItem({ nav.open(Screen.SETTINGS) }, LauncherIcons.Settings, stringResource(R.string.home_settings))
    }
}

/** The search icon in the top bar (1.4.0): only when Settings › Search chose one (the owner, 2026-12-12). */
@Composable
private fun SearchItem() {
    val context = LocalContext.current
    val search by context.container.searchApp.collectAsState()
    if (search != SearchApp.OFF) BarItem({ search.open(context) }, LauncherIcons.Search, stringResource(R.string.home_search))
}

/**
 * The bell in the top bar (0.8.0): the number of notifications, shown only while there are some (none while Settings ›
 * Show notifications is off or access is missing). OK opens their panel.
 */
@Composable
private fun NotificationBell() {
    val notices by LocalContext.current.container.notifications.collectAsState()
    var open by remember { mutableStateOf(false) }
    // The last one dismissed closes the panel: a later notification must not open it again by itself.
    LaunchedEffect(notices.isEmpty()) { if (notices.isEmpty()) open = false }
    // Empty while the setting is off or access is missing: the listener runs only with both (see Notifications.kt).
    if (notices.isEmpty()) return
    val label = pluralStringResource(R.plurals.notifications_count, notices.size, notices.size)
    BarItem({ open = true }, LauncherIcons.Bell, label, notices.size)
    if (open) NotificationsPanel { open = false }
}

/** "Home" in the accent colour with a line under it, as MyPlexPlayer's top bar shows the tab in use. */
@Composable
private fun HomeLabel(name: String) {
    val colour = LocalAccent.current.color
    Text(
        name,
        style = MaterialTheme.typography.labelLarge,
        color = colour,
        maxLines = 1,
        modifier = Modifier.padding(horizontal = BAR_PAD).drawBehind {
            drawRect(colour, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx()))
        }.padding(bottom = 6.dp)
    )
}

/** A top bar button: drawn on nothing; with focus, a pill filled with the accent colour (as MyPlexPlayer's). */
@Composable
private fun BarItem(onClick: () -> Unit, icon: ImageVector, label: String, count: Int? = null) {
    RoundIconButton(onClick, icon, label, Color.Transparent, Palette.textDim, BAR_PAD) {
        count?.let {
            Text(
                it.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = cardColor(LocalAccent.current.color),
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    }
}

/**
 * A row that comes in above the first one before the user presses a key (Continue watching, read after the apps) takes
 * the first focus: the focus is on the top row's first card, as when Home opens. Not once the user has pressed a key,
 * and not when Home first shows [top] (coming back to Home gives focus back to the item used last).
 */
@Composable
private fun FocusNewTop(top: String?, pressed: Boolean, first: FocusRequester) {
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(top) {
        val before = shown
        shown = top
        if (top == null || before == null || pressed) return@LaunchedEffect
        first.settleFocus()
    }
}

/** The rows' side padding, as MyPlexPlayer's Home rows. */
internal val ROW_PAD = 56.dp

/** The space between Home's rows (the owner, 2026-11-17: less than the 28 dp before, so more of the third row shows). */
private val ROW_GAP = 12.dp

/**
 * The room in a row of Home for the card with focus to grow and glow. It is less than [GLOW_ROOM]: a row draws up to
 * 15 dp past its top and bottom (Compose's clip for a scrolling list), and under each card is its name.
 */
internal val ROW_ROOM = PaddingValues(start = ROW_PAD, end = ROW_PAD, top = 8.dp, bottom = 4.dp)

/**
 * A reset of Home ([reset], see Navigator.resetHome) made while it shows: [onReset] runs, the list of rows goes back to
 * its top (each row goes back to its first item itself: see rememberHomeRowState), and the first app has focus. When
 * the apps row is not near the top (Settings › Home rows › Row order), the top row's first item ([top]) has it.
 */
@Composable
private fun ResetHome(reset: Long, column: LazyListState, apps: FocusRequester, top: FocusRequester, onReset: () -> Unit) {
    var done by remember { mutableLongStateOf(reset) }
    LaunchedEffect(reset) {
        if (reset <= done) return@LaunchedEffect
        done = reset
        onReset()
        column.scrollToItem(0)
        if (!apps.settleFocus()) top.settleFocus()
    }
}

/**
 * A requester that the screen gives focus to once a visit, when [ready]: not again when its item is composed again (a
 * row scrolled back into view) or replaced (a new first item). Coming back to the screen, the item used last has focus
 * again instead (see ReturnFocus).
 */
@Composable
fun rememberOnceFocus(ready: Boolean): FocusRequester {
    val requester = remember { FocusRequester() }
    var done by rememberSaveable { mutableStateOf(false) }
    val back = LocalReturnFocus.current
    LaunchedEffect(ready) {
        if (!ready || done) return@LaunchedEffect
        if (back?.cameBack == true) {
            done = true
            return@LaunchedEffect
        }
        // The item is laid out within a frame or two of its list.
        done = requester.settleFocus(FocusDirection.Enter)
    }
    return requester
}

/** Attaches [requester], when there is one. */
fun Modifier.focusOn(requester: FocusRequester?): Modifier = if (requester == null) this else focusRequester(requester)

/** An app's icon, read in the background card by card, and kept in memory after the first time; null until read. */
@Composable
fun rememberAppIcon(packageName: String): ImageBitmap? {
    val icons = LocalContext.current.container.icons
    val icon by produceState(icons.cached(packageName), packageName) { value = icons.load(packageName) }
    return icon
}

private val BAR_PAD = 10.dp

/** Whether the saved channel rows are read: the setting, and the rows while it is on. */
private fun channelRowsRead(on: Boolean?, rows: List<*>?) = on == false || (on == true && rows != null)

/** Opens the app's own menu for [item] where it has one (and gives null), else gives the launcher's menu to show. */
private fun Context.itemOptions(item: WatchNextItem, channelId: Long? = null): ItemChoice? =
    if (openAppItemOptions(item)) null else ItemChoice(item, channelId)
