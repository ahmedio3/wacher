package com.aria.stream

import com.aria.stream.ui.components.AriaSheet

import com.aria.stream.utils.PrefsKeys

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.os.Build
import android.os.Bundle
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition

import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aria.stream.ui.navigation.isForwardNavigation
import com.aria.stream.ui.navigation.slideIn
import com.aria.stream.ui.navigation.slideOut
import androidx.activity.compose.BackHandler
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.ui.screens.*
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.downloads.DownloadItemRow
import com.aria.stream.ui.components.downloads.SeriesDetailPage
import com.aria.stream.ui.components.navigation.FloatingBottomNavBar
import com.aria.stream.ui.components.navigation.FloatingSearchOverlay
import com.aria.stream.ui.components.navigation.NavigationTabItem
import com.aria.stream.ui.theme.MyApplicationTheme
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.ViewModelFactory
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaFloatingActionButton

class MainActivity : ComponentActivity() {

    private val deepLinkState = androidx.compose.runtime.mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        deepLinkState.value = extractDeepLink(intent)
        
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            val context = applicationContext
            val prefs = com.aria.stream.utils.AriaPrefs.get(context)
            var isDarkMode by remember { mutableStateOf(prefs.getBoolean(PrefsKeys.DARK_MODE, false)) }
            var hapticsEnabled by remember {
                mutableStateOf(prefs.getBoolean(PrefsKeys.HAPTICS_ENABLED, true))
            }

            // Listen for preference changes reactively (no polling loop)
            DisposableEffect(Unit) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    when (key) {
                        PrefsKeys.DARK_MODE -> isDarkMode = prefs.getBoolean(PrefsKeys.DARK_MODE, false)
                        PrefsKeys.HAPTICS_ENABLED -> hapticsEnabled =
                            prefs.getBoolean(PrefsKeys.HAPTICS_ENABLED, true)
                    }
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }

            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView)
                    .isAppearanceLightStatusBars = !isDarkMode
            }

            MyApplicationTheme(darkTheme = isDarkMode) {
                CompositionLocalProvider(
                    com.aria.stream.ui.components.LocalHapticsEnabled provides hapticsEnabled
                ) {
                    com.aria.stream.ui.components.ShimmerAnimationHost {
                        MainAppContainer(deepLinkState = deepLinkState)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val dl = extractDeepLink(intent)
        if (dl != null) deepLinkState.value = dl
    }

    private fun extractDeepLink(intent: Intent): String? {
        val uri = intent.data ?: return null
        return com.aria.stream.utils.ShareLinks.parseDeepLink(
            scheme = uri.scheme,
            host = uri.host,
            pathSegments = uri.pathSegments,
            query = uri.queryParameterNames.associateWith {
                uri.getQueryParameter(it).orEmpty()
            }
        )
    }


}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppContainer(deepLinkState: androidx.compose.runtime.MutableState<String?> = androidx.compose.runtime.mutableStateOf(null)) {
    val navController = rememberNavController()
    // Remember which screen is open, so a crash report can name it.
    DisposableEffect(navController) {
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, destination, _ ->
            com.aria.stream.utils.AppRoute.current = destination.route
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    val context = LocalContext.current.applicationContext as android.app.Application
    
    val movieViewModel: MovieViewModel = viewModel(
        factory = ViewModelFactory(context)
    )

    LaunchedEffect(Unit) {
        movieViewModel.resumePendingDownloads()
    }

    // The one way every list opens a work: watchlist, home shelves,
    // history, statistics, recently viewed, series downloads and the
    // most-liked page all hand their parent id here, and the prefix
    // (or the saved work description) decides the detail page. An
    // extension work needs its saved provider + detail url, so that
    // one route reads Room first; the rest navigate at once.
    val openWorkScope = androidx.compose.runtime.rememberCoroutineScope()
    fun openWork(parentId: String, mediaType: String, title: String, poster: String) {
        val type = if (mediaType == "tv") "tv" else "movie"
        fun navigate(route: com.aria.stream.utils.WorkRouting.Route,
                     ref: com.aria.stream.data.local.WorkRefEntity?) {
            val workTitle = title.ifBlank { ref?.title.orEmpty() }
            val workPoster = poster.ifBlank { ref?.posterUrl.orEmpty() }
            when (route.kind) {
                com.aria.stream.utils.WorkRouting.Kind.MAL ->
                    navController.navigate(
                        "mal_details/${route.id}" +
                            "?title=${Uri.encode(workTitle)}" +
                            "&posterUrl=${Uri.encode(workPoster)}"
                    )
                com.aria.stream.utils.WorkRouting.Kind.MOVIEBOX ->
                    navController.navigate(
                        "mb_details/${route.id}/$type" +
                            "?title=${java.net.URLEncoder.encode(workTitle, "UTF-8")}" +
                            "&posterUrl=${java.net.URLEncoder.encode(workPoster, "UTF-8")}"
                    )
                com.aria.stream.utils.WorkRouting.Kind.TMDB ->
                    route.id.toIntOrNull()?.let { navController.navigate("detail/$it/$type") }
                com.aria.stream.utils.WorkRouting.Kind.EXTENSION -> {
                    val provider = ref?.providerName?.ifBlank { ref.lastProvider }.orEmpty()
                    val url = ref?.detailUrl.orEmpty()
                    if (provider.isNotBlank() && url.isNotBlank()) {
                        navController.navigate(
                            "ext_details?provider=${Uri.encode(provider)}" +
                                "&url=${Uri.encode(url)}" +
                                "&title=${Uri.encode(workTitle)}" +
                                "&posterUrl=${Uri.encode(workPoster)}"
                        )
                    } else {
                        android.widget.Toast.makeText(
                            context,
                            "تعذّر فتح هذا العمل، افتحه من البحث مرة واحدة",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                }
                com.aria.stream.utils.WorkRouting.Kind.UNKNOWN ->
                    android.widget.Toast.makeText(
                        context,
                        "تعذّر فتح هذا العمل",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
            }
        }
        val route = com.aria.stream.utils.WorkRouting.routeFor(parentId)
        if (route.kind == com.aria.stream.utils.WorkRouting.Kind.EXTENSION ||
            route.kind == com.aria.stream.utils.WorkRouting.Kind.UNKNOWN
        ) {
            openWorkScope.launch {
                val ref = com.aria.stream.data.local.WorkRefStore.get(context, parentId)
                val resolved = if (route.kind ==
                    com.aria.stream.utils.WorkRouting.Kind.UNKNOWN
                ) {
                    com.aria.stream.utils.WorkRouting.routeFor(parentId, ref?.kind)
                } else {
                    route
                }
                // A MAL work saved under an extension parent id still
                // opens its MAL page.
                if (ref != null && ref.kind == "mal" && ref.malId > 0) {
                    navigate(
                        com.aria.stream.utils.WorkRouting.Route(
                            com.aria.stream.utils.WorkRouting.Kind.MAL,
                            ref.malId.toString()
                        ),
                        ref
                    )
                } else {
                    navigate(resolved, ref)
                }
            }
        } else {
            navigate(route, null)
        }
    }

    // Enabled CloudStream extensions load once at start (each failure
    // stays its own); the search picker fills in as they arrive.
    val hostActivity = androidx.activity.compose.LocalActivity.current
    LaunchedEffect(Unit) {
        hostActivity?.let {
            com.aria.stream.extensions.ExtensionHost.loadAllEnabled(it)
        }
    }

    // The download service needs POST_NOTIFICATIONS to show its progress card;
    // ask when the first download starts, not on app launch.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* the download keeps running either way; the card appears once granted */ }

    LaunchedEffect(Unit) {
        movieViewModel.notificationPermissionRequests.collect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val isSearchActive by movieViewModel.isSearchActive.collectAsStateWithLifecycle()
    val searchQuery by movieViewModel.searchQuery.collectAsStateWithLifecycle()
    val isMovieBoxMode by movieViewModel.isMovieBoxSearchMode.collectAsStateWithLifecycle()

    val isDetailRoute = currentRoute?.startsWith("detail") == true ||
                        currentRoute?.startsWith("mb_details") == true ||
                        currentRoute?.startsWith("ext_details") == true ||
                        currentRoute?.startsWith("mal_details") == true ||
                        currentRoute?.startsWith("mal_watch_order") == true ||
                        currentRoute == "settings-playback-downloads" ||
                        currentRoute == "extensions" ||
                        currentRoute == "extensions-home" ||
                        currentRoute?.startsWith("ext_browse") == true ||
                        currentRoute?.startsWith("image_viewer") == true ||
                        currentRoute?.startsWith("player") == true ||
                        currentRoute?.startsWith("offline_player") == true

    BackHandler(enabled = isSearchActive && !isDetailRoute) {
        movieViewModel.closeSearch()
    }

    val tabItems = listOf(
        NavigationTabItem(
            route = "home",
            label = "الرئيسية",
            filledIcon = AriaIcons.HomeFilled,
            outlinedIcon = AriaIcons.HomeOutline
        ),
        NavigationTabItem(
            route = "downloads",
            label = "التنزيلات",
            filledIcon = AriaIcons.Library,
            outlinedIcon = AriaIcons.Library
        ),
        NavigationTabItem(
            route = "settings",
            label = "الإعدادات",
            filledIcon = AriaIcons.SettingsFilled,
            outlinedIcon = AriaIcons.SettingsOutline
        )
    )

    val shouldShowBottomBar = currentRoute in listOf(
        "home", "downloads", "settings"
    )

    LaunchedEffect(deepLinkState.value, currentRoute) {
        if (deepLinkState.value != null && currentRoute != null) {
            navController.navigate(deepLinkState.value!!) {
                launchSingleTop = true
            }
            deepLinkState.value = null
        }
    }

    var showActiveDownloadsSheet by remember { mutableStateOf(false) }

    // Position + visibility of the floating downloads button, kept across launches.
    val fabPrefs = remember { com.aria.stream.utils.AriaPrefs.get(context) }
    var showDownloadFab by remember { mutableStateOf(fabPrefs.getBoolean(PrefsKeys.SHOW_DOWNLOAD_FAB, true)) }
    DisposableEffect(Unit) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PrefsKeys.SHOW_DOWNLOAD_FAB) showDownloadFab = fabPrefs.getBoolean(PrefsKeys.SHOW_DOWNLOAD_FAB, true)
        }
        fabPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { fabPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var fabOffsetX by remember { mutableFloatStateOf(fabPrefs.getFloat(PrefsKeys.FAB_X, 0f)) }
    var fabOffsetY by remember { mutableFloatStateOf(fabPrefs.getFloat(PrefsKeys.FAB_Y, 0f)) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (showActiveDownloadsSheet) {
            ActiveDownloadsSheet(
                viewModel = movieViewModel,
                onDismiss = { showActiveDownloadsSheet = false },
                onPlay = { item ->
                    val encodedId = Uri.encode(item.id)
                    val encodedTitle = Uri.encode(item.title)
                    val encodedPath = Uri.encode(item.localFilePath)
                    navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                    showActiveDownloadsSheet = false
                }
            )
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                AnimatedVisibility(
                    visible = shouldShowBottomBar,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it }
                ) {
                    FloatingBottomNavBar(
                        navController = navController,
                        tabs = tabItems,
                        currentRoute = currentRoute ?: "home",
                        isSearchActive = isSearchActive,
                        searchQuery = searchQuery,
                        onOpenSearch = { movieViewModel.openSearch() },
                        onCloseSearch = { movieViewModel.closeSearch() },
                        onSearchQueryChange = { movieViewModel.onSearchQueryChange(it) },
                        onTriggerSearch = { movieViewModel.triggerSearch() }
                    )
                }
            },
            floatingActionButton = {
                val isPlayerRoute = currentRoute?.startsWith("offline_player") == true 
                                    || currentRoute?.startsWith("player") == true
                // Collected here, in the button's own scope, instead of at the
                // root of the app: a download pulse used to recompose the whole
                // screen behind it.
                val activeDownloads = movieViewModel.downloads.collectAsStateWithLifecycle().value
                    .filter {
                        it.status == "downloading" || it.status == "paused" || it.status == "queued"
                    }
                if (showDownloadFab && activeDownloads.isNotEmpty() && !isPlayerRoute && !isSearchActive) {
                    val config = LocalConfiguration.current
                    val screenWidthDp = config.screenWidthDp.toFloat()
                    val screenHeightDp = config.screenHeightDp.toFloat()
                    val fabHalfSize = 28f
                    
                    val overallProgress = remember(activeDownloads) {
                        val progresses = activeDownloads.map { it.progress }
                        if (progresses.isEmpty()) 0f 
                        else progresses.average().toFloat() / 100f
                    }
                    
                    AriaFloatingActionButton(
                        onClick = { showActiveDownloadsSheet = true },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
                        modifier = Modifier
                            .padding(bottom = if (shouldShowBottomBar) 0.dp else 16.dp)
                            .offset(x = fabOffsetX.dp, y = fabOffsetY.dp)
                            .pointerInput(screenWidthDp, screenHeightDp, shouldShowBottomBar) {
                                // Bounds measured from the anchor: the button sits 16dp from the
                                // edge above the nav bar, so it may only travel inward from there.
                                val margin = 16f
                                val bottomReserve = if (shouldShowBottomBar) 96f else 40f
                                val spanX = (screenWidthDp - margin * 2f - fabHalfSize * 2f).coerceAtLeast(0f)
                                val spanY = (screenHeightDp - margin * 2f - fabHalfSize * 2f - bottomReserve)
                                    .coerceAtLeast(0f)
                                detectDragGestures(
                                    onDragEnd = {
                                        fabPrefs.edit()
                                            .putFloat(PrefsKeys.FAB_X, fabOffsetX)
                                            .putFloat(PrefsKeys.FAB_Y, fabOffsetY)
                                            .apply()
                                    }
                                ) { change, dragAmount ->
                                    change.consume()
                                    fabOffsetX = (fabOffsetX - dragAmount.x).coerceIn(-spanX, 0f)
                                    fabOffsetY = (fabOffsetY + dragAmount.y).coerceIn(-spanY, 0f)
                                }
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(56.dp)
                        ) {
                            CircularProgressIndicator(
                                progress = { overallProgress },
                                modifier = Modifier.size(50.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                strokeWidth = 2.5.dp
                            )
                            Icon(
                                imageVector = AriaIcons.Download,
                                contentDescription = "التنزيلات",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            Box(modifier = Modifier.fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = "home",
                    modifier = Modifier.fillMaxSize(),
                enterTransition = {
                    val forward = isForwardNavigation(
                        initialState.destination.route,
                        targetState.destination.route,
                        isPopTransition = false
                    )
                    slideIn(forward, layoutDirection)
                },
                exitTransition = {
                    val forward = isForwardNavigation(
                        initialState.destination.route,
                        targetState.destination.route,
                        isPopTransition = false
                    )
                    slideOut(forward, layoutDirection)
                },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { slideOut(false, layoutDirection) }
            ) {
            composable("home") {
                HomeScreen(
                    viewModel = movieViewModel,
                    onNavigateToDetails = { id, type ->
                        navController.navigate("detail/$id/$type")
                    },
                    onNavigateToMovieBoxDetails = { id, type, title, posterUrl ->
                        navController.navigate(
                            "mb_details/$id/$type?title=${java.net.URLEncoder.encode(title, "UTF-8")}&posterUrl=${java.net.URLEncoder.encode(posterUrl, "UTF-8")}"
                        )
                    },
                    onNavigateToSettings = {
                        navController.navigate("settings")
                    },
                    onNavigateToWatchlist = {
                        navController.navigate("watchlist")
                    },
                    onNavigateToProfile = { navController.navigate("edit-name") },
                    onResumePlayback = { id, title, localPath ->
                        val encodedId = Uri.encode(id)
                        val encodedTitle = Uri.encode(title)
                        val encodedPath = Uri.encode(localPath)
                        if (localPath.isNotEmpty()) {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                        } else {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=")
                        }
                    },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    },
                    onSeeAllContinueWatching = { navController.navigate("history") },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    }
                )
            }

            composable("watchlist") {
                WatchlistScreen(
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onNavigateToDetails = { id, type ->
                        navController.navigate("detail/$id/$type")
                    },
                    onNavigateToMovieBoxDetails = { id, type, title, posterUrl ->
                        navController.navigate(
                            "mb_details/$id/$type?title=${java.net.URLEncoder.encode(title, "UTF-8")}&posterUrl=${java.net.URLEncoder.encode(posterUrl, "UTF-8")}"
                        )
                    },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    }
                )
            }

            composable(
                route = "downloads",
                enterTransition = {
                    val forward = isForwardNavigation(
                        initialState.destination.route,
                        targetState.destination.route,
                        isPopTransition = false
                    )
                    slideIn(forward, layoutDirection)
                },
                exitTransition = {
                    val forward = isForwardNavigation(
                        initialState.destination.route,
                        targetState.destination.route,
                        isPopTransition = false
                    )
                    slideOut(forward, layoutDirection)
                }
            ) {
                DownloadsScreen(
                    viewModel = movieViewModel,
                    onNavigateToPlayer = { id, title, localPath ->
                        val encodedId = Uri.encode(id)
                        val encodedTitle = Uri.encode(title)
                        val encodedPath = Uri.encode(localPath)
                        navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                    },
                    navController = navController
                )
            }

            composable("subtitle-downloads") {
                SubtitleDownloadsScreen(
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable("saved-images") {
                SavedImagesScreen(
                    onBackClick = { navController.popBackStack() },
                    onViewImage = { url, imgTitle, kind, localPath ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind&localPath=${Uri.encode(localPath)}"
                        )
                    }
                )
            }

            composable(
                route = "image_viewer?imageUrl={imageUrl}&title={title}&kind={kind}&localPath={localPath}",
                arguments = listOf(
                    navArgument("imageUrl") { type = NavType.StringType; defaultValue = "" },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("kind") { type = NavType.StringType; defaultValue = "poster" },
                    navArgument("localPath") { type = NavType.StringType; defaultValue = "" }
                )
            ) { entry ->
                ImageViewerScreen(
                    imageUrl = entry.arguments?.getString("imageUrl") ?: "",
                    title = entry.arguments?.getString("title") ?: "",
                    kind = entry.arguments?.getString("kind") ?: "poster",
                    localPath = entry.arguments?.getString("localPath") ?: "",
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable("settings") {
                SettingsScreen(
                    viewModel = movieViewModel,
                    onNavigateToEditName = { navController.navigate("edit-name") },
                    onNavigateToWatchlist = { navController.navigate("watchlist") },
                    onNavigateToSubtitleDownloads = { navController.navigate("subtitle-downloads") },
                    onNavigateToSavedImages = { navController.navigate("saved-images") },
                    onNavigateToTopLiked = { navController.navigate("top-liked") },
                    onNavigateToHistory = { navController.navigate("history") },
                    onNavigateToStats = { navController.navigate("stats") },
                    onNavigateToExtensions = { navController.navigate("extensions") },
                    onNavigateToExtensionsHome = {
                        navController.navigate("extensions-home")
                    },
                    onNavigateToPlaybackDownloads = {
                        navController.navigate("settings-playback-downloads")
                    }
                )
            }

            composable("settings-playback-downloads") {
                PlaybackDownloadSettingsScreen(
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable("extensions") {
                ExtensionsScreen(
                    onBackClick = { navController.popBackStack() }
                )
            }

            // The extensions section: their main-page rails live here,
            // reached from Settings only. Home stays TMDB and MAL only,
            // and the bottom bar carries no extensions tab.
            composable("extensions-home") {
                ExtensionsHomeScreen(
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    },
                    onSeeAll = { provider, label ->
                        navController.navigate(
                            "ext_browse?provider=${Uri.encode(provider)}" +
                                "&label=${Uri.encode(label)}"
                        )
                    },
                    onOpenManagement = { navController.navigate("extensions") }
                )
            }

            composable(
                route = "ext_browse?provider={provider}&label={label}",
                arguments = listOf(
                    navArgument("provider") {
                        type = NavType.StringType; defaultValue = ""
                    },
                    navArgument("label") {
                        type = NavType.StringType; defaultValue = ""
                    }
                )
            ) { backStackEntry ->
                ExtensionBrowseScreen(
                    providerName = backStackEntry.arguments
                        ?.getString("provider") ?: "",
                    label = backStackEntry.arguments
                        ?.getString("label") ?: "",
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    }
                )
            }

            composable(
                route = "ext_details?provider={provider}&url={url}&title={title}&posterUrl={posterUrl}",
                arguments = listOf(
                    navArgument("provider") { type = NavType.StringType; defaultValue = "" },
                    navArgument("url") { type = NavType.StringType; defaultValue = "" },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("posterUrl") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                ExtensionDetailScreen(
                    providerName = backStackEntry.arguments?.getString("provider") ?: "",
                    detailUrl = backStackEntry.arguments?.getString("url") ?: "",
                    titleParams = backStackEntry.arguments?.getString("title") ?: "",
                    posterParams = backStackEntry.arguments?.getString("posterUrl") ?: "",
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onPlayClick = { mediaId, playTitle, localPath ->
                        navController.navigate(
                            "offline_player/$mediaId/${Uri.encode(playTitle)}" +
                                "?localFilePath=${Uri.encode(localPath)}"
                        )
                    },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    },
                    onOpenExtensionDetail = { provider, url, itemTitle, itemPoster ->
                        navController.navigate(
                            "ext_details?provider=${Uri.encode(provider)}" +
                                "&url=${Uri.encode(url)}" +
                                "&title=${Uri.encode(itemTitle)}" +
                                "&posterUrl=${Uri.encode(itemPoster)}"
                        )
                    }
                )
            }

            composable(
                route = "mal_details/{malId}?title={title}&posterUrl={posterUrl}",
                arguments = listOf(
                    navArgument("malId") { type = NavType.IntType },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("posterUrl") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                com.aria.stream.ui.screens.MalDetailScreen(
                    malId = backStackEntry.arguments?.getInt("malId") ?: 0,
                    titleParams = backStackEntry.arguments?.getString("title") ?: "",
                    posterParams = backStackEntry.arguments?.getString("posterUrl") ?: "",
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onPlayClick = { mediaId, playTitle, localPath ->
                        navController.navigate(
                            "offline_player/$mediaId/${Uri.encode(playTitle)}" +
                                "?localFilePath=${Uri.encode(localPath)}"
                        )
                    },
                    onOpenExtensions = { navController.navigate("extensions") },
                    onOpenWatchOrder = { id ->
                        navController.navigate("mal_watch_order/$id")
                    },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    }
                )
            }

            composable(
                route = "mal_watch_order/{malId}",
                arguments = listOf(
                    navArgument("malId") { type = NavType.IntType }
                )
            ) { backStackEntry ->
                com.aria.stream.ui.screens.MalWatchOrderScreen(
                    malId = backStackEntry.arguments?.getInt("malId") ?: 0,
                    onBackClick = { navController.popBackStack() },
                    onOpenMal = { id, title, poster ->
                        navController.navigate(
                            "mal_details/$id?title=${Uri.encode(title)}" +
                                "&posterUrl=${Uri.encode(poster)}"
                        )
                    }
                )
            }

            composable("stats") {
                val stats by movieViewModel.watchStats.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) {
                    movieViewModel.ensureWatchStatsRestored()
                    movieViewModel.refreshWatchStats()
                }
                StatsScreen(
                    stats = stats,
                    onBackClick = { navController.popBackStack() },
                    onOpenTitle = { mediaKey, mediaType, workTitle, poster ->
                        openWork(mediaKey, mediaType, workTitle, poster)
                    },
                    onOpenLog = { navController.navigate("watch-log") },
                    onOpenTopTitles = { navController.navigate("top-titles") }
                )
            }

            composable("top-titles") {
                val stats by movieViewModel.watchStats.collectAsStateWithLifecycle()
                com.aria.stream.ui.screens.TopTitlesScreen(
                    titles = stats.titles,
                    onBackClick = { navController.popBackStack() },
                    onOpenTitle = { mediaKey, mediaType, workTitle, poster ->
                        openWork(mediaKey, mediaType, workTitle, poster)
                    },
                    onDeleteTitles = { keys ->
                        movieViewModel.deleteWatchStatsTitles(keys)
                    }
                )
            }

            composable("watch-log") {
                val stats by movieViewModel.watchStats.collectAsStateWithLifecycle()
                WatchLogScreen(
                    sessions = stats.sessions,
                    onBackClick = { navController.popBackStack() }
                )
            }






            composable("history") {
                HistoryScreen(
                    viewModel = movieViewModel,
                    onBack = { navController.popBackStack() },
                    onResume = { item ->
                        val playbackTitle = if (item.mediaType == "tv") {
                            "${item.title} - الموسم ${item.season} الحلقة ${item.episode}"
                        } else item.title
                        val localPath = item.localFilePath.takeIf {
                            it.isNotBlank() && (it.startsWith("content://") || java.io.File(it).exists())
                        }.orEmpty()
                        val encodedId = Uri.encode(item.id)
                        val encodedTitle = Uri.encode(playbackTitle)
                        if (localPath.isNotEmpty()) {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=${Uri.encode(localPath)}")
                        } else {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=")
                        }
                    },
                    onOpenLiked = { show ->
                        openWork(show.tmdbId, show.mediaType, show.title, show.posterPath)
                    },
                    onOpenDetails = { item ->
                        openWork(item.parentId, item.mediaType, item.title, item.posterPath)
                    },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    },
                    onViewPoster = { item ->
                        val raw = item.imagePath.ifBlank { item.posterPath }
                        val url = when {
                            raw.isBlank() -> ""
                            raw.startsWith("http") -> com.aria.stream.utils.fullQualityImageUrl(raw)
                            else -> "https://image.tmdb.org/t/p/original$raw"
                        }
                        if (url.isNotBlank()) {
                            navController.navigate(
                                "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(item.title)}&kind=${if (item.mediaType == "tv") "backdrop" else "poster"}"
                            )
                        }
                    }
                )
            }


            composable("edit-name") {
                EditNameScreen(
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable("top-liked") {
                TopLikedScreen(
                    onBackClick = { navController.popBackStack() },
                    onOpenShow = { tmdbId, mediaType, workTitle, poster ->
                        openWork(tmdbId, mediaType, workTitle, poster)
                    }
                )
            }

            composable(
                route = "detail/{mediaId}/{mediaType}",
                arguments = listOf(
                    navArgument("mediaId") { type = NavType.IntType },
                    navArgument("mediaType") { type = NavType.StringType }
                )
            ) { backStackEntry ->
                val mediaId = backStackEntry.arguments?.getInt("mediaId") ?: 0
                val mediaType = backStackEntry.arguments?.getString("mediaType") ?: "movie"

                DetailScreen(
                    mediaId = mediaId,
                    mediaType = mediaType,
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    },
                    onNavigateToPlayer = { id, title, localPath ->
                        val encodedId = Uri.encode(id)
                        val encodedTitle = Uri.encode(title)
                        val encodedPath = Uri.encode(localPath)
                        if (localPath.isNotEmpty()) {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                        } else {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=")
                        }
                    },
                    onNavigateToDetails = { id, type ->
                        navController.navigate("detail/$id/$type")
                    },
                    onOpenSimilar = { id, type ->
                        navController.navigate("similar/$id/$type")
                    }
                )

        }

        composable(
            route = "similar/{mediaId}/{mediaType}",
            arguments = listOf(
                navArgument("mediaId") { type = NavType.IntType },
                navArgument("mediaType") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val similarId = backStackEntry.arguments?.getInt("mediaId") ?: 0
            val similarType = backStackEntry.arguments?.getString("mediaType") ?: "movie"
            SimilarShowsScreen(
                mediaId = similarId,
                mediaType = similarType,
                viewModel = movieViewModel,
                onBackClick = { navController.popBackStack() },
                onOpenShow = { id, type -> navController.navigate("detail/$id/$type") }
            )
        }

        composable(
            route = "series_downloads/{seriesId}",
            arguments = listOf(
                navArgument("seriesId") { type = NavType.StringType }
            ),
            popExitTransition = { ExitTransition.None }
        ) { backStackEntry ->
            val seriesId = backStackEntry.arguments?.getString("seriesId") ?: ""
            SeriesDetailPage(
                seriesId = seriesId,
                viewModel = movieViewModel,
                onNavigateToPlayer = { id, title, localPath ->
                    val encodedId = Uri.encode(id)
                    val encodedTitle = Uri.encode(title)
                    val encodedPath = Uri.encode(localPath)
                    navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                },
                onBack = { navController.popBackStack() },
                onPillClick = { workTitle, poster ->
                    openWork(seriesId, "tv", workTitle, poster)
                }
            )
        }

            composable(
                route = "mb_details/{mediaId}/{mediaType}?title={title}&posterUrl={posterUrl}",
                arguments = listOf(
                    navArgument("mediaId") { type = NavType.StringType },
                    navArgument("mediaType") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("posterUrl") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                val mediaId = backStackEntry.arguments?.getString("mediaId") ?: ""
                val mediaType = backStackEntry.arguments?.getString("mediaType") ?: "movie"
                val title = backStackEntry.arguments?.getString("title") ?: ""
                val posterUrl = backStackEntry.arguments?.getString("posterUrl") ?: ""

                com.aria.stream.ui.screens.MovieBoxDetailScreen(
                    subjectId = mediaId,
                    mediaType = mediaType,
                    titleParams = title,
                    posterParams = posterUrl,
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    },
                    onPlayClick = { id, playTitle, season, episode ->
                        val routedId =
                            if (season > 0 && episode > 0) "$id-s$season-e$episode" else id
                        val encodedTitle = java.net.URLEncoder.encode(playTitle, "UTF-8")
                        navController.navigate("offline_player/$routedId/$encodedTitle?localFilePath=")
                    },
                    onNavigateToMovieBoxDetails = { id, type, itemTitle, itemPoster ->
                        navController.navigate(
                            "mb_details/$id/$type?title=${java.net.URLEncoder.encode(itemTitle, "UTF-8")}&posterUrl=${java.net.URLEncoder.encode(itemPoster, "UTF-8")}"
                        )
                    },
                    onGenreClick = { genre ->
                        navController.navigate(
                            "mb_genre/${java.net.URLEncoder.encode(genre, "UTF-8")}"
                        )
                    }
                )
            }

            composable(
                route = "mb_genre/{genre}",
                arguments = listOf(
                    navArgument("genre") { type = NavType.StringType }
                )
            ) { backStackEntry ->
                val genre = java.net.URLDecoder.decode(
                    backStackEntry.arguments?.getString("genre") ?: "", "UTF-8"
                )
                com.aria.stream.ui.screens.MovieBoxGenreScreen(
                    genre = genre,
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onOpenShow = { id, type, itemTitle, itemPoster ->
                        navController.navigate(
                            "mb_details/$id/$type?title=${java.net.URLEncoder.encode(itemTitle, "UTF-8")}&posterUrl=${java.net.URLEncoder.encode(itemPoster, "UTF-8")}"
                        )
                    }
                )
            }

            composable(
                route = "offline_player/{mediaId}/{title}?localFilePath={localFilePath}",
                enterTransition = { fadeIn() },
                exitTransition = { fadeOut() },
                arguments = listOf(
                    navArgument("mediaId") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                    navArgument("localFilePath") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                val rawMediaId = backStackEntry.arguments?.getString("mediaId") ?: ""
                val rawTitle = backStackEntry.arguments?.getString("title") ?: ""
                val rawPath = backStackEntry.arguments?.getString("localFilePath") ?: ""
                
                val mediaId = java.net.URLDecoder.decode(rawMediaId, "UTF-8")
                val decodedTitle = java.net.URLDecoder.decode(rawTitle, "UTF-8")
                val decodedPath = java.net.URLDecoder.decode(rawPath, "UTF-8")

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OfflinePlayerScreen(
                        mediaId = mediaId,
                        title = decodedTitle,
                        localFilePath = decodedPath,
                        viewModel = movieViewModel,
                        onBack = { navController.popBackStack() }
                    )
                }
            }


        }

        AnimatedVisibility(
            visible = isSearchActive && !isDetailRoute,
            enter = fadeIn() + slideInVertically { it / 8 },
            exit = fadeOut() + slideOutVertically { it / 8 }
        ) {
            FloatingSearchOverlay(
                viewModel = movieViewModel,
                onNavigateToDetails = { id, type ->
                    navController.navigate("detail/$id/$type")
                },
                onNavigateToMovieBoxDetails = { id, type, title, posterUrl ->
                    navController.navigate(
                        "mb_details/$id/$type?title=${java.net.URLEncoder.encode(title, "UTF-8")}&posterUrl=${java.net.URLEncoder.encode(posterUrl, "UTF-8")}"
                    )
                },
                onNavigateToExtensionDetail = { provider, url, title, posterUrl ->
                    navController.navigate(
                        "ext_details?provider=${Uri.encode(provider)}" +
                            "&url=${Uri.encode(url)}" +
                            "&title=${Uri.encode(title)}" +
                            "&posterUrl=${Uri.encode(posterUrl)}"
                    )
                },
                onNavigateToMalDetail = { malId, title, posterUrl ->
                    navController.navigate(
                        "mal_details/$malId" +
                            "?title=${Uri.encode(title)}" +
                            "&posterUrl=${Uri.encode(posterUrl)}"
                    )
                },
                onOpenWork = { parentId, type, workTitle, poster ->
                    openWork(parentId, type, workTitle, poster)
                }
            )
        }
    }
    }
    }
}

/** The bottom sheet listing everything that is downloading, paused or queued. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActiveDownloadsSheet(
    viewModel: MovieViewModel,
    onDismiss: () -> Unit,
    onPlay: (DownloadEntity) -> Unit
) {
    val activeDownloads = viewModel.downloads.collectAsStateWithLifecycle().value.filter {
        it.status == "downloading" || it.status == "paused" || it.status == "queued"
    }
    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "التنزيلات النشطة",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            if (activeDownloads.isEmpty()) {
                Text(
                    "لا توجد تنزيلات نشطة حاليًا",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            } else {
                val sortedDls = remember(activeDownloads) {
                    activeDownloads.sortedByDescending { it.addedAt }
                }
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    itemsByKey(sortedDls, id = { it.id }) { item ->
                        DownloadItemRow(
                            item = item,
                            viewModel = viewModel,
                            onPlayClick = { onPlay(item) }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}
