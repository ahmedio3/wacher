package com.aistudio.cinemios.fxtyr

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
import com.aistudio.cinemios.fxtyr.ui.navigation.isForwardNavigation
import com.aistudio.cinemios.fxtyr.ui.navigation.slideIn
import com.aistudio.cinemios.fxtyr.ui.navigation.slideOut
import androidx.activity.compose.BackHandler
import com.aistudio.cinemios.fxtyr.data.local.DownloadEntity
import com.aistudio.cinemios.fxtyr.ui.screens.*
import com.aistudio.cinemios.fxtyr.ui.screens.settings.AppearanceSettingsPage
import com.aistudio.cinemios.fxtyr.ui.screens.settings.ExploreSettingsPage
import com.aistudio.cinemios.fxtyr.ui.screens.settings.GeneralSettingsPage
import com.aistudio.cinemios.fxtyr.ui.screens.settings.HomeSettingsPage
import com.aistudio.cinemios.fxtyr.ui.screens.settings.LibrarySettingsPage
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons
import com.aistudio.cinemios.fxtyr.ui.components.downloads.DownloadItemRow
import com.aistudio.cinemios.fxtyr.ui.components.downloads.SeriesDetailPage
import com.aistudio.cinemios.fxtyr.ui.components.navigation.FloatingBottomNavBar
import com.aistudio.cinemios.fxtyr.ui.components.navigation.FloatingSearchOverlay
import com.aistudio.cinemios.fxtyr.ui.components.navigation.NavigationTabItem
import com.aistudio.cinemios.fxtyr.ui.theme.AppIcons
import com.aistudio.cinemios.fxtyr.ui.theme.FLOATING_MENU_STYLE_KEY
import com.aistudio.cinemios.fxtyr.ui.theme.FloatingMenuStyle
import com.aistudio.cinemios.fxtyr.ui.theme.LocalFloatingMenuStyle
import com.aistudio.cinemios.fxtyr.ui.theme.MyApplicationTheme
import com.aistudio.cinemios.fxtyr.ui.viewmodel.MovieViewModel
import com.aistudio.cinemios.fxtyr.ui.viewmodel.ViewModelFactory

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
            val prefs = context.getSharedPreferences("watchera_prefs", MODE_PRIVATE)
            var isDarkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
            var floatingMenuStyle by remember {
                mutableStateOf(
                    FloatingMenuStyle.fromKey(
                        prefs.getString(FLOATING_MENU_STYLE_KEY, FloatingMenuStyle.White.key)
                    )
                )
            }

            // Listen for preference changes reactively (no polling loop)
            DisposableEffect(Unit) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    when (key) {
                        "dark_mode" -> isDarkMode = prefs.getBoolean("dark_mode", false)
                        FLOATING_MENU_STYLE_KEY -> floatingMenuStyle = FloatingMenuStyle.fromKey(
                            prefs.getString(FLOATING_MENU_STYLE_KEY, FloatingMenuStyle.White.key)
                        )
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
                CompositionLocalProvider(LocalFloatingMenuStyle provides floatingMenuStyle) {
                    MainAppContainer(deepLinkState = deepLinkState)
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
        val share = com.aistudio.cinemios.fxtyr.utils.ShareLinks
        val segments: List<String> = when {
            // https://<host>/show/<movie|tv>/<id>
            uri.scheme == "https" &&
                (uri.host == share.HOST || uri.host == "www.${share.HOST}" || uri.host == share.LEGACY_HOST) ->
                listOf(uri.pathSegments.getOrNull(1) ?: "", uri.pathSegments.getOrNull(2) ?: "")
            // wacher://show/<movie|tv>/<id> and the legacy cinemios://show/...
            (uri.scheme == share.SCHEME || uri.scheme == share.LEGACY_SCHEME) && uri.host == "show" ->
                listOf(uri.pathSegments.getOrNull(0) ?: "", uri.pathSegments.getOrNull(1) ?: "")
            else -> return null
        }
        val mediaType = segments[0]
        val id = segments[1]
        if (mediaType != "movie" && mediaType != "tv") return null
        if (id.isEmpty() || id.length > 19 || !id.all { it.isDigit() }) return null
        // Short numbers are TMDB titles; 19-digit ones are MovieBox subjects.
        return if (share.isMovieBoxId(id)) "mb_details/$id/$mediaType" else "detail/$id/$mediaType"
    }


}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppContainer(deepLinkState: androidx.compose.runtime.MutableState<String?> = androidx.compose.runtime.mutableStateOf(null)) {
    val navController = rememberNavController()
    val context = LocalContext.current.applicationContext as android.app.Application
    
    val movieViewModel: MovieViewModel = viewModel(
        factory = ViewModelFactory(context)
    )

    LaunchedEffect(Unit) {
        movieViewModel.resumePendingDownloads()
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

    val isSearchActive by movieViewModel.isSearchActive.collectAsState()
    val searchQuery by movieViewModel.searchQuery.collectAsState()
    val isMovieBoxMode by movieViewModel.isMovieBoxSearchMode.collectAsState()

    val isDetailRoute = currentRoute?.startsWith("detail") == true ||
                        currentRoute?.startsWith("mb_details") == true ||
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
            filledIcon = AppIcons.HomeFilled,
            outlinedIcon = AppIcons.HomeOutline
        ),
        NavigationTabItem(
            route = "downloads",
            label = "التحميلات",
            filledIcon = AppIcons.Library,
            outlinedIcon = AppIcons.Library
        ),
        NavigationTabItem(
            route = "settings",
            label = "الإعدادات",
            filledIcon = AppIcons.SettingsFilled,
            outlinedIcon = AppIcons.SettingsOutline
        )
    )

    val shouldShowBottomBar = currentRoute in listOf("home", "downloads", "settings")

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
    val fabPrefs = remember { context.getSharedPreferences("watchera_prefs", android.content.Context.MODE_PRIVATE) }
    var showDownloadFab by remember { mutableStateOf(fabPrefs.getBoolean("show_dl_fab", true)) }
    DisposableEffect(Unit) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "show_dl_fab") showDownloadFab = fabPrefs.getBoolean("show_dl_fab", true)
        }
        fabPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { fabPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var fabOffsetX by remember { mutableFloatStateOf(fabPrefs.getFloat("fab_x", 0f)) }
    var fabOffsetY by remember { mutableFloatStateOf(fabPrefs.getFloat("fab_y", 0f)) }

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
                val activeDownloads = movieViewModel.downloads.collectAsState().value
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
                    
                    FloatingActionButton(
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
                                            .putFloat("fab_x", fabOffsetX)
                                            .putFloat("fab_y", fabOffsetY)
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
                                imageVector = IosIcons.Download,
                                contentDescription = "التحميلات",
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
                            navController.navigate("player/$encodedId/$encodedTitle?localFilePath=")
                        }
                    },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    },
                    onSeeAllContinueWatching = { navController.navigate("history") }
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
                    onNavigateToLibrary = { navController.navigate("settings-library") },
                    onNavigateToExploreSettings = { navController.navigate("settings-explore") },
                    onNavigateToHomeSettings = { navController.navigate("settings-home") },
                    onNavigateToAppearance = { navController.navigate("settings-appearance") },
                    onNavigateToGeneral = { navController.navigate("settings-general") },
                    onNavigateToHistory = { navController.navigate("history") }
                )
            }

            composable("settings-library") {
                LibrarySettingsPage(
                    viewModel = movieViewModel,
                    onBack = { navController.popBackStack() },
                    onNavigateToWatchlist = { navController.navigate("watchlist") },
                    onNavigateToSubtitleDownloads = { navController.navigate("subtitle-downloads") },
                    onNavigateToSavedImages = { navController.navigate("saved-images") }
                )
            }

            composable("settings-explore") {
                ExploreSettingsPage(
                    viewModel = movieViewModel,
                    onBack = { navController.popBackStack() },
                    onNavigateToTopLiked = { navController.navigate("top-liked") }
                )
            }

            composable("settings-home") {
                HomeSettingsPage(
                    viewModel = movieViewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable("settings-appearance") {
                AppearanceSettingsPage(
                    viewModel = movieViewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable("settings-general") {
                GeneralSettingsPage(
                    viewModel = movieViewModel,
                    signedIn = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser != null,
                    onBack = { navController.popBackStack() },
                    onSignedOut = { navController.popBackStack() }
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
                            navController.navigate("player/$encodedId/$encodedTitle?localFilePath=")
                        }
                    },
                    onOpenLiked = { show ->
                        val id = show.tmdbId.toIntOrNull()
                        if (id != null) navController.navigate("detail/$id/${show.mediaType}")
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
                    onOpenShow = { tmdbId, mediaType ->
                        navController.navigate("detail/$tmdbId/$mediaType")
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
                            navController.navigate("player/$encodedId/$encodedTitle?localFilePath=")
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
                onPillClick = {
                    val id = seriesId.toIntOrNull() ?: 0
                    if (id > 0) navController.navigate("detail/$id/tv")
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

                com.aistudio.cinemios.fxtyr.ui.screens.MovieBoxDetailScreen(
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
                        navController.navigate("player/$routedId/$encodedTitle?localFilePath=")
                    },
                    onNavigateToMovieBoxDetails = { id, type, itemTitle, itemPoster ->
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

            composable(
                route = "player/{mediaId}/{title}?localFilePath={localFilePath}",
                enterTransition = { fadeIn() },
                exitTransition = { fadeOut() },
                arguments = listOf(
                    navArgument("mediaId") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                    navArgument("localFilePath") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                val mediaId = backStackEntry.arguments?.getString("mediaId") ?: ""
                val rawTitle = backStackEntry.arguments?.getString("title") ?: ""
                val rawPath = backStackEntry.arguments?.getString("localFilePath") ?: ""
                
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
    val activeDownloads = viewModel.downloads.collectAsState().value.filter {
        it.status == "downloading" || it.status == "paused" || it.status == "queued"
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "التحميلات النشطة",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            if (activeDownloads.isEmpty()) {
                Text(
                    "لا يوجد تحميلات نشطة حالياً",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            } else {
                val sortedDls = remember(activeDownloads) {
                    activeDownloads.sortedByDescending { it.addedAt }
                }
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(sortedDls, key = { it.id }) { item ->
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
