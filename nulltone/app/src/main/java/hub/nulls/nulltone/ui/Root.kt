package hub.nulls.nulltone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.core.view.WindowCompat
import hub.nulls.nulltone.data.Track

private val tabs = listOf(Triple("home", "Home", Icons.Rounded.Home), Triple("search", "Search", Icons.Rounded.Search), Triple("library", "Library", Icons.Rounded.LibraryMusic))

@Composable
fun Root(ui: UiState) {
    val prefs by ui.app.settings.flow.collectAsStateWithLifecycle(); val dark = isDark(prefs.theme)
    NulltoneTheme(dark, prefs) { CompositionLocalProvider(LocalUi provides ui) {
        val nav = rememberNavController(); val open = remember { Animatable(0f) }
        val snacks = remember { SnackbarHostState() }; var lyricsFor by remember { mutableStateOf<Track?>(null) }; var syncing by remember { mutableStateOf<Track?>(null) }
        DisposableEffect(nav) { ui.navigate = { nav.navigate(it) { launchSingleTop = true } }; onDispose { ui.navigate = {} } }
        LaunchedEffect(Unit) { ui.player.messages.collect { snacks.currentSnackbarData?.dismiss(); snacks.showSnackbar(it) } }
        val back: () -> Unit = { nav.popBackStack() }
        fun sync() { syncing = ui.player.current ?: return; ui.closePlayer++; nav.navigate("sync") { launchSingleTop = true } }

        val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val dock by animateDpAsState(NavHeight + inset + (if (prefs.glass) GlassLift else 0.dp) + if (ui.player.current != null) MiniHeight + 12.dp else 0.dp, spring(stiffness = 400f), label = "dock")
        val entry by nav.currentBackStackEntryAsState()
        val view = LocalView.current
        LaunchedEffect(dark) { (view.context as? android.app.Activity)?.window?.let { w -> WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } } }
        val bg = MaterialTheme.colorScheme.background
        val behind = rememberBehind()

        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { CompositionLocalProvider(LocalDock provides dock, LocalGlass provides behind.takeIf { prefs.glass }) {
            Box {
                NavHost(nav, "home", Modifier.fillMaxSize().then(if (prefs.glass) Modifier.seenThrough(behind, bg) else Modifier),
                    enterTransition = { if (tab(targetState.destination.route)) fadeIn(tween(180)) else fadeIn(tween(200)) + slideInHorizontally(spring(1f, 500f)) { it / 6 } },
                    exitTransition = { fadeOut(tween(140)) }, popEnterTransition = { fadeIn(tween(180)) },
                    popExitTransition = { if (tab(initialState.destination.route)) fadeOut(tween(140)) else fadeOut(tween(160)) + slideOutHorizontally(spring(1f, 500f)) { it / 6 } }) {
                    composable("home") { HomeScreen() }; composable("search") { SearchScreen() }; composable("library") { LibraryScreen() }
                    composable("collection/{id}") { CollectionScreen(it.arguments!!.getString("id")!!, back) }
                    composable("artist/{id}") { ArtistScreen(it.arguments!!.getString("id")!!, back) }
                    composable("grid/{id}?params={params}&title={title}") { val a = it.arguments!!; GridScreen(a.getString("id")!!, a.getString("params"), a.getString("title").orEmpty(), back) }
                    composable("playlist/{id}", listOf(navArgument("id") { type = NavType.LongType })) { PlaylistScreen(it.arguments!!.getLong("id"), back) }
                    composable("list/{kind}") { SongListScreen(it.arguments!!.getString("kind")!!, back) }
                    composable("downloaded/{key}") { DownloadedAlbumScreen(it.arguments!!.getString("key")!!, back) }
                    composable("settings") { SettingsScreen(back) }; composable("sources") { SourcesScreen(back) }; composable("providers") { ProvidersScreen(back) }
                    composable("themes") { ThemesScreen(back) }; composable("signin") { SignInScreen(back) }
                    composable("sync") { syncing?.let { SyncScreen(it, back) } ?: LaunchedEffect(Unit) { back() } }
                }
                Dock(entry?.destination?.route, inset, Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = size.height * open.value.coerceIn(0f, 1f) }) { route ->
                    if (entry?.destination?.route == route) return@Dock
                    // Within a tab's own pages, its button goes back to the top of that tab.
                    if (nav.popBackStack(route, false)) return@Dock
                    nav.navigate(route) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
                }
                PlayerSheet(open, dark, prefs, { lyricsFor = ui.player.current }, ::sync)
                SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter).padding(bottom = dock))
            }
        } }
        ui.menu?.let { TrackMenu(it) { ui.menu = null } }
        ui.pickPlaylistFor?.let { PlaylistPicker(it) { ui.pickPlaylistFor = null } }
        lyricsFor?.let { LyricsOptions(it, { lyricsFor = null }, ::sync) }
    } }
}
private fun tab(route: String?) = tabs.any { it.first == route }

@Composable
private fun Dock(route: String?, inset: androidx.compose.ui.unit.Dp, modifier: Modifier, onPick: (String) -> Unit) {
    var last by remember { mutableStateOf("home") }
    LaunchedEffect(route) { if (tab(route)) last = route!! }
    val glass = LocalGlass.current; val bg = MaterialTheme.colorScheme.background
    val bar = if (glass == null) modifier.fillMaxWidth().background(bg).padding(bottom = inset)
        else modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = inset + GlassLift).glass(glass, CircleShape, bg.copy(alpha = .5f)).padding(horizontal = 8.dp)
    Row(bar.height(NavHeight).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        tabs.forEach { (r, label, icon) ->
            val on = last == r; val tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Column(Modifier.weight(1f).fillMaxHeight().selectable(on, role = Role.Tab) { onPick(r) }, Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(icon, null, tint = tint); Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
            }
        }
    }
}
