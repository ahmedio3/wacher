package com.aria.stream.ui.screens

import com.aria.stream.ui.components.AriaSheet

import com.aria.stream.utils.PrefsKeys

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.utils.userMessageFor
import com.aria.stream.ui.components.AriaIcons
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.BuildConfig
import com.aria.stream.auth.AuthManager
import com.aria.stream.auth.SignInOutcome
import com.aria.stream.ui.components.profile.ProfileAvatar
import com.aria.stream.ui.theme.PaletteMutedRed
import com.aria.stream.ui.theme.PaletteAppleBlue
import com.aria.stream.ui.theme.PalettePrimary
import com.aria.stream.ui.theme.PaletteSecondary
import com.aria.stream.ui.theme.PaletteSuccess
import com.aria.stream.ui.theme.PaletteTertiary
import com.aria.stream.ui.theme.FloatingMenuStyle
import com.aria.stream.ui.theme.readFloatingMenuStyle
import com.aria.stream.ui.theme.writeFloatingMenuStyle
import androidx.compose.ui.graphics.luminance
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch
import com.aria.stream.ui.components.AppVersionLabel
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.AriaSwitch
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.PressTier

/**
 * Settings, iOS/Telegram style: one page, logical groups as separate cards
 * on a contrasting grouped background. Simple choices and toggles are done
 * right here; only real content pages (watchlist, history, ...) navigate.
 */
@Composable
fun SettingsScreen(
    viewModel: MovieViewModel,
    onNavigateToEditName: () -> Unit = {},
    onNavigateToWatchlist: () -> Unit = {},
    onNavigateToSubtitleDownloads: () -> Unit = {},
    onNavigateToSavedImages: () -> Unit = {},
    onNavigateToTopLiked: () -> Unit = {},
    onNavigateToHistory: () -> Unit = {},
    onNavigateToStats: () -> Unit = {},
    onNavigateToExtensions: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var user by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser) }
    var showAuthSheet by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }
    var showMenuStyleSheet by remember { mutableStateOf(false) }
    var showAnimeSourceSheet by remember { mutableStateOf(false) }
    var showOtherSourceSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    // Which source's default-quality sheet is open, by source key.
    var qualitySheetSource by remember { mutableStateOf<String?>(null) }
    var showClearCacheDialog by remember { mutableStateOf(false) }

    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val isArabicPosters by viewModel.isArabicPosters.collectAsStateWithLifecycle()
    val showContinueWatching by viewModel.showContinueWatching.collectAsStateWithLifecycle()
    val showMyList by viewModel.showMyList.collectAsStateWithLifecycle()
    val downloadList by viewModel.downloads.collectAsStateWithLifecycle()
    val runningDownloads = downloadList.count { it.status == "downloading" || it.status == "queued" }
    val pausedDownloads = downloadList.count { it.status == "paused" }

    val prefs = remember { com.aria.stream.utils.AriaPrefs.get(context) }
    var showDownloadFab by remember { mutableStateOf(prefs.getBoolean(PrefsKeys.SHOW_DOWNLOAD_FAB, true)) }
    var floatingMenuStyle by remember { mutableStateOf(readFloatingMenuStyle(context)) }
    var hapticsEnabled by remember {
        mutableStateOf(prefs.getBoolean(PrefsKeys.HAPTICS_ENABLED, true))
    }
    var animeSourceKey by remember {
        mutableStateOf(com.aria.stream.data.SourcePreference.getAnime(context))
    }
    var otherSourceKey by remember {
        mutableStateOf(com.aria.stream.data.SourcePreference.getOther(context))
    }

    // Playback and download settings (1.4.3). Every value here is written
    // through PlaybackSettings and read back by the player, the download
    // queue and the download sheet, so a row is never decoration.
    var defaultSpeed by remember {
        mutableFloatStateOf(com.aria.stream.utils.PlaybackSettings.defaultSpeed(context))
    }
    val qualityBySource = remember {
        mutableStateMapOf<String, Int>().apply {
            com.aria.stream.utils.PlaybackSettings.qualitySources.forEach { source ->
                put(source, com.aria.stream.utils.PlaybackSettings.playbackQuality(context, source))
            }
        }
    }
    var wifiOnlyDownloads by remember {
        mutableStateOf(com.aria.stream.utils.PlaybackSettings.wifiOnlyDownloads(context))
    }
    var autoPlayNext by remember {
        mutableStateOf(com.aria.stream.utils.PlaybackSettings.autoPlayNextEpisode(context))
    }
    var autoSkipIntro by remember {
        mutableStateOf(com.aria.stream.utils.PlaybackSettings.autoSkipIntro(context))
    }
    // Storage sizes are read off the disk; null until the first read lands.
    var downloadsSize by remember { mutableStateOf<Long?>(null) }
    var cacheSize by remember { mutableStateOf<Long?>(null) }
    var clearingCache by remember { mutableStateOf(false) }
    val settingsScope = rememberCoroutineScope()
    LaunchedEffect(downloadList.size) {
        val (downloads, cache) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.aria.stream.utils.PlaybackSettings.downloadsSize(context) to
                com.aria.stream.utils.PlaybackSettings.cacheSize(context)
        }
        downloadsSize = downloads
        cacheSize = cache
    }

    DisposableEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener { authState ->
            user = authState.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(user?.uid) {
        if (user != null) {
            try {
                com.aria.stream.data.social.SocialRepository.syncProfile()
            } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                // the profile mirror is a nicety; likes still carry the name
            }
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                user = FirebaseAuth.getInstance().currentUser
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(settingsGroupedBackground())
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 118.dp)
    ) {
        SettingsHeader()

        Spacer(modifier = Modifier.height(18.dp))

        ProfileCard(
            user = user,
            onClick = {
                if (user == null) showAuthSheet = true else onNavigateToEditName()
            }
        )

        Spacer(modifier = Modifier.height(24.dp))
        SectionLabel(text = "مكتبتي")
        Spacer(modifier = Modifier.height(8.dp))
        SettingsGroup {
            SettingsRow(
                icon = AriaIcons.BookmarkFilled,
                iconBackground = PaletteAppleBlue,
                title = "قائمتي",
                onClick = onNavigateToWatchlist
            )
            SettingsDivider()
            SettingsRow(
                icon = AriaIcons.ClosedCaptions,
                iconBackground = PaletteSecondary,
                title = "الترجمات المنزلة",
                onClick = onNavigateToSubtitleDownloads
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Outlined.Image,
                iconBackground = PaletteTertiary,
                title = "الصور المحفوظة",
                onClick = onNavigateToSavedImages
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        SectionLabel(text = "استكشف")
        Spacer(modifier = Modifier.height(8.dp))
        SettingsGroup {
            SettingsRow(
                icon = AriaIcons.History,
                iconBackground = PalettePrimary,
                title = "السجل",
                subtitle = "ما شاهدته وما أعجبك",
                onClick = onNavigateToHistory
            )
            SettingsDivider()
            SettingsRow(
                icon = AriaIcons.TrendingUp,
                iconBackground = PaletteSuccess,
                title = "إحصائياتي",
                subtitle = "وقت المشاهدة والحلقات والأعمال",
                onClick = onNavigateToStats
            )
            SettingsDivider()
            SettingsRow(
                icon = AriaIcons.Star,
                iconBackground = PaletteMutedRed,
                title = "الأكثر إعجابًا",
                subtitle = "من كل الحسابات",
                onClick = onNavigateToTopLiked
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        SectionLabel(text = "البث والتنزيل")
        Spacer(modifier = Modifier.height(8.dp))
        SettingsGroup {
            SettingsRow(
                icon = AriaIcons.Play,
                iconBackground = PaletteAppleBlue,
                title = "مصدر الأنمي الافتراضي",
                value = com.aria.stream.data.SourcePreference.label(animeSourceKey),
                onClick = { showAnimeSourceSheet = true }
            )
            SettingsDivider()
            SettingsRow(
                icon = AriaIcons.PlayCircle,
                iconBackground = PalettePrimary,
                title = "مصدر المسلسلات والأفلام",
                value = com.aria.stream.data.SourcePreference.label(otherSourceKey),
                onClick = { showOtherSourceSheet = true }
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.Speed,
                iconBackground = PaletteTertiary,
                title = "سرعة التشغيل الافتراضية",
                subtitle = "السرعة التي يبدأ بها كل تشغيل",
                value = com.aria.stream.utils.PlaybackSettings.speedLabel(defaultSpeed),
                onClick = { showSpeedSheet = true }
            )
            // One default quality per stream source: AFY anime and a
            // MovieBox film rarely offer the same ladder, so each source
            // keeps its own starting point.
            com.aria.stream.utils.PlaybackSettings.qualitySources.forEach { source ->
                SettingsDivider()
                SettingsRow(
                    icon = Icons.Default.HighQuality,
                    iconBackground = PaletteSecondary,
                    title = "جودة ${com.aria.stream.utils.PlaybackSettings.sourceName(source)} الافتراضية",
                    value = "${qualityBySource[source] ?: 480}p",
                    onClick = { qualitySheetSource = source }
                )
            }
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.SkipNext,
                iconBackground = PaletteAppleBlue,
                title = "تشغيل الحلقة التالية تلقائيًا",
                subtitle = "عند انتهاء الحلقة تبدأ التي بعدها",
                onClick = {
                    val next = !autoPlayNext
                    com.aria.stream.utils.PlaybackSettings.setAutoPlayNextEpisode(context, next)
                    autoPlayNext = next
                },
                trailing = {
                    AriaSwitch(
                        checked = autoPlayNext,
                        onCheckedChange = {
                            com.aria.stream.utils.PlaybackSettings.setAutoPlayNextEpisode(context, it)
                            autoPlayNext = it
                        }
                    )
                }
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.FastForward,
                iconBackground = PalettePrimary,
                title = "تخطي المقدمة تلقائيًا",
                subtitle = "من دون الضغط على زر التخطي",
                onClick = {
                    val next = !autoSkipIntro
                    com.aria.stream.utils.PlaybackSettings.setAutoSkipIntro(context, next)
                    autoSkipIntro = next
                },
                trailing = {
                    AriaSwitch(
                        checked = autoSkipIntro,
                        onCheckedChange = {
                            com.aria.stream.utils.PlaybackSettings.setAutoSkipIntro(context, it)
                            autoSkipIntro = it
                        }
                    )
                }
            )
        }
        Text(
            text = "اختيار المصدر أو الجودة أو السرعة من المشغل بيكون للتشغيل الحالي بس، ومبيغيرش الافتراضي هنا. الجودة الافتراضية تُستخدم عند بدء التشغيل وعند فتح التنزيل.",
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )

        Spacer(modifier = Modifier.height(16.dp))
        SettingsGroup {
            SettingsRow(
                icon = Icons.Default.Wifi,
                iconBackground = PaletteAppleBlue,
                title = "التنزيل عبر الواي فاي فقط",
                subtitle = "على بيانات الهاتف تنتظر التنزيلات حتى يعود الواي فاي",
                onClick = {
                    val next = !wifiOnlyDownloads
                    com.aria.stream.utils.PlaybackSettings.setWifiOnlyDownloads(context, next)
                    wifiOnlyDownloads = next
                    com.aria.stream.ui.viewmodel.DownloadController.current()?.applyWifiPolicy()
                },
                trailing = {
                    AriaSwitch(
                        checked = wifiOnlyDownloads,
                        onCheckedChange = {
                            com.aria.stream.utils.PlaybackSettings.setWifiOnlyDownloads(context, it)
                            wifiOnlyDownloads = it
                            com.aria.stream.ui.viewmodel.DownloadController.current()?.applyWifiPolicy()
                        }
                    )
                }
            )
            SettingsDivider()
            SettingsRow(
                icon = AriaIcons.Download,
                iconBackground = PaletteSuccess,
                title = "أيقونة التنزيلات النشطة",
                subtitle = when {
                    runningDownloads > 0 && pausedDownloads > 0 ->
                        "تنزيل نشط الآن • $pausedDownloads متوقف مؤقتًا"
                    runningDownloads > 0 -> "تنزيل نشط الآن ($runningDownloads)"
                    pausedDownloads > 0 -> "تنزيل متوقف مؤقتًا ($pausedDownloads)"
                    else -> "تظهر تلقائيًا عند بدء تنزيل"
                },
                onClick = {
                    val next = !showDownloadFab
                    prefs.edit().putBoolean(PrefsKeys.SHOW_DOWNLOAD_FAB, next).apply()
                    showDownloadFab = next
                },
                trailing = {
                    AriaSwitch(
                        checked = showDownloadFab,
                        onCheckedChange = {
                            prefs.edit().putBoolean(PrefsKeys.SHOW_DOWNLOAD_FAB, it).apply()
                            showDownloadFab = it
                        }
                    )
                }
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.Storage,
                iconBackground = PaletteSecondary,
                title = "حجم التنزيلات",
                subtitle = "الفيديوهات والترجمات المنزلة على الجهاز",
                value = downloadsSize?.let {
                    com.aria.stream.utils.formatSizeWithUnit(it)
                } ?: "…"
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.Cached,
                iconBackground = PaletteTertiary,
                title = "حجم الكاش",
                subtitle = "صور وملفات مؤقتة يعيد التطبيق تحميلها عند الحاجة",
                value = cacheSize?.let {
                    com.aria.stream.utils.formatSizeWithUnit(it)
                } ?: "…"
            )
            SettingsDivider()
            SettingsRow(
                icon = AriaIcons.Trash,
                iconBackground = PaletteMutedRed,
                title = "مسح الكاش",
                subtitle = if (clearingCache) "جاري المسح…" else "لا يمس التنزيلات ولا الإعدادات",
                onClick = { if (!clearingCache) showClearCacheDialog = true }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        SectionLabel(text = "الإضافات")
        Spacer(modifier = Modifier.height(8.dp))
        SettingsGroup {
            val installedExtensions by com.aria.stream.extensions.ExtensionHost.installed
                .collectAsStateWithLifecycle()
            val enabledExtensions = installedExtensions.count { it.enabled }
            SettingsRow(
                icon = Icons.Default.Extension,
                iconBackground = PaletteTertiary,
                title = "إضافات CloudStream",
                subtitle = when {
                    installedExtensions.isEmpty() ->
                        "مستودعات وإضافات خارجية، بحث كل إضافة لوحدها"
                    enabledExtensions > 0 ->
                        "$enabledExtensions مفعّلة من ${installedExtensions.size} منزّلة"
                    else -> "${installedExtensions.size} منزّلة، كلها معطّلة"
                },
                onClick = onNavigateToExtensions
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        SectionLabel(text = "المظهر")
        Spacer(modifier = Modifier.height(8.dp))
        SettingsGroup {
            SettingsRow(
                icon = Icons.Default.DarkMode,
                iconBackground = PalettePrimary,
                title = "الوضع الليلي",
                onClick = { viewModel.setDarkMode(!isDarkMode) },
                trailing = {
                    AriaSwitch(
                        checked = isDarkMode,
                        onCheckedChange = { viewModel.setDarkMode(it) }
                    )
                }
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.Language,
                iconBackground = PaletteAppleBlue,
                title = "لغة العناوين والبوسترات",
                value = if (isArabicPosters) "العربية" else "English",
                onClick = { showLanguageSheet = true }
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Outlined.Palette,
                iconBackground = PaletteTertiary,
                title = "لون القوائم العائمة",
                value = floatingMenuStyle.label,
                onClick = { showMenuStyleSheet = true }
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.Vibration,
                iconBackground = PaletteSecondary,
                title = "الاهتزاز اللمسي",
                subtitle = "اهتزاز خفيف عند الضغط المطول وتبديل التابات",
                onClick = {
                    val next = !hapticsEnabled
                    prefs.edit().putBoolean(PrefsKeys.HAPTICS_ENABLED, next).apply()
                    hapticsEnabled = next
                    // Turning it on answers with one felt tick, so he can
                    // tell at once that the phone actually vibrates.
                    if (next) {
                        com.aria.stream.ui.components.vibrateLight(context)
                    }
                },
                trailing = {
                    AriaSwitch(
                        checked = hapticsEnabled,
                        onCheckedChange = {
                            prefs.edit().putBoolean(PrefsKeys.HAPTICS_ENABLED, it).apply()
                            hapticsEnabled = it
                            if (it) {
                                com.aria.stream.ui.components.vibrateLight(context)
                            }
                        }
                    )
                }
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        SectionLabel(text = "أقسام الصفحة الأولى")
        Spacer(modifier = Modifier.height(8.dp))
        SettingsGroup {
            SettingsRow(
                icon = AriaIcons.PlayCircle,
                iconBackground = PaletteSecondary,
                title = "متابعة المشاهدة",
                subtitle = "صف يعرض ما توقفت عنده",
                onClick = { viewModel.setShowContinueWatching(!showContinueWatching) },
                trailing = {
                    AriaSwitch(
                        checked = showContinueWatching,
                        onCheckedChange = { viewModel.setShowContinueWatching(it) }
                    )
                }
            )
            SettingsDivider()
            SettingsRow(
                icon = AriaIcons.Bookmark,
                iconBackground = PaletteAppleBlue,
                title = "قائمتي",
                subtitle = "صف يعرض المحفوظات",
                onClick = { viewModel.setShowMyList(!showMyList) },
                trailing = {
                    AriaSwitch(
                        checked = showMyList,
                        onCheckedChange = { viewModel.setShowMyList(it) }
                    )
                }
            )
        }

        if (user != null) {
            Spacer(modifier = Modifier.height(24.dp))
            SectionLabel(text = "الحساب")
            Spacer(modifier = Modifier.height(8.dp))
            SignOutRow(onClick = { showLogoutDialog = true })
        }

        Spacer(modifier = Modifier.height(26.dp))
        AppVersionLabel()
    }

    if (showAuthSheet) {
        AuthSheet(
            onDismiss = { showAuthSheet = false },
            onSignedIn = { signedInUser ->
                user = signedInUser
                showAuthSheet = false
            }
        )
    }

    if (showLanguageSheet) {
        LanguageSheet(
            isArabic = isArabicPosters,
            onSelectArabic = { arabic ->
                viewModel.setArabicPosters(arabic)
                showLanguageSheet = false
            },
            onDismiss = { showLanguageSheet = false }
        )
    }

    if (showMenuStyleSheet) {
        FloatingMenuStyleSheet(
            selected = floatingMenuStyle,
            onSelect = { style ->
                writeFloatingMenuStyle(context, style)
                floatingMenuStyle = style
                showMenuStyleSheet = false
            },
            onDismiss = { showMenuStyleSheet = false }
        )
    }

    if (showAnimeSourceSheet) {
        SourceSheet(
            title = "مصدر الأنمي الافتراضي",
            options = com.aria.stream.data.SourcePreference.animeOptions,
            selected = animeSourceKey,
            onSelect = { key ->
                animeSourceKey = key
                com.aria.stream.data.SourcePreference.setAnime(context, key)
                showAnimeSourceSheet = false
            },
            onDismiss = { showAnimeSourceSheet = false }
        )
    }

    if (showOtherSourceSheet) {
        SourceSheet(
            title = "مصدر المسلسلات والأفلام الافتراضي",
            options = com.aria.stream.data.SourcePreference.otherOptions,
            selected = otherSourceKey,
            onSelect = { key ->
                otherSourceKey = key
                com.aria.stream.data.SourcePreference.setOther(context, key)
                showOtherSourceSheet = false
            },
            onDismiss = { showOtherSourceSheet = false }
        )
    }

    if (showSpeedSheet) {
        PlaybackOptionSheet(
            title = "سرعة التشغيل الافتراضية",
            subtitle = "السرعة التي يبدأ بها كل تشغيل. تغييرها من المشغل يخص التشغيل الحالي فقط.",
            options = com.aria.stream.utils.PlaybackSettings.speedOptions.map {
                com.aria.stream.utils.PlaybackSettings.speedLabel(it)
            },
            selectedIndex = com.aria.stream.utils.PlaybackSettings.speedOptions
                .indexOf(defaultSpeed).coerceAtLeast(0),
            onSelect = { index ->
                val speed = com.aria.stream.utils.PlaybackSettings.speedOptions[index]
                com.aria.stream.utils.PlaybackSettings.setDefaultSpeed(context, speed)
                defaultSpeed = speed
                showSpeedSheet = false
            },
            onDismiss = { showSpeedSheet = false }
        )
    }

    qualitySheetSource?.let { source ->
        PlaybackOptionSheet(
            title = "جودة ${com.aria.stream.utils.PlaybackSettings.sourceName(source)} الافتراضية",
            subtitle = "الجودة التي يبدأ بها التشغيل من هذا المصدر، وتظهر عند فتح التنزيل. إن لم تتوفر اختار التطبيق أقرب جودة متاحة.",
            options = com.aria.stream.utils.PlaybackSettings.qualityOptions.map { "${it}p" },
            selectedIndex = com.aria.stream.utils.PlaybackSettings.qualityOptions
                .indexOf(qualityBySource[source] ?: 480).coerceAtLeast(0),
            onSelect = { index ->
                val quality = com.aria.stream.utils.PlaybackSettings.qualityOptions[index]
                com.aria.stream.utils.PlaybackSettings.setQuality(context, source, quality)
                qualityBySource[source] = quality
                qualitySheetSource = null
            },
            onDismiss = { qualitySheetSource = null }
        )
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "مسح الكاش؟",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            },
            text = {
                Text(
                    text = "سيتم حذف الصور والملفات المؤقتة (${cacheSize?.let { com.aria.stream.utils.formatSizeWithUnit(it) } ?: ""}). التنزيلات والإعدادات وقائمتك لن تتأثر، وسيعيد التطبيق تحميل الصور عند الحاجة.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            },
            confirmButton = {
                AriaTextButton(onClick = {
                    showClearCacheDialog = false
                    clearingCache = true
                    settingsScope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.aria.stream.utils.PlaybackSettings.clearCache(context)
                        }
                        cacheSize = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.aria.stream.utils.PlaybackSettings.cacheSize(context)
                        }
                        clearingCache = false
                    }
                }) {
                    Text(
                        text = "مسح الكاش",
                        fontWeight = FontWeight.Bold,
                        color = PaletteMutedRed
                    )
                }
            },
            dismissButton = {
                AriaTextButton(onClick = { showClearCacheDialog = false }) {
                    Text(
                        text = "إلغاء",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                }
            }
        )
    }

    if (showLogoutDialog) {
        LogoutConfirmDialog(
            onDismiss = { showLogoutDialog = false },
            onConfirm = {
                FirebaseAuth.getInstance().signOut()
                showLogoutDialog = false
            }
        )
    }
}

/**
 * One-choice sheet for the playback settings (speed, per-source quality),
 * in the same shape as the source and language sheets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackOptionSheet(
    title: String,
    subtitle: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
            options.forEachIndexed { index, label ->
                LanguageOption(
                    label = label,
                    subtitle = if (index == selectedIndex) "الاختيار الحالي" else "",
                    selected = index == selectedIndex,
                    onClick = { onSelect(index) }
                )
            }
        }
    }
}

/** Telegram-style grouped background: clearly different from the cards. */
@Composable
internal fun settingsGroupedBackground(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.background.luminance() < 0.5f) {
        scheme.surfaceContainerLowest
    } else {
        scheme.surfaceContainerHighest
    }
}

/** Card colour that stands out on [settingsGroupedBackground]. */
@Composable
internal fun settingsCardColor(): Color {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.background.luminance() < 0.5f) {
        scheme.surfaceContainerHigh
    } else {
        scheme.surfaceContainerLowest
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceSheet(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            options.forEach { key ->
                LanguageOption(
                    label = com.aria.stream.data.SourcePreference.label(key),
                    subtitle = when (key) {
                        com.aria.stream.data.SourcePreference.ANIMEIFY -> "Animeify • ترجمة عربية"
                        com.aria.stream.data.SourcePreference.HIANIME -> "HiAnime • ترجمة إنجليزية"
                        com.aria.stream.data.SourcePreference.STREMIO -> "Stremio"
                        else -> "MovieBox"
                    },
                    selected = selected == key,
                    onClick = { onSelect(key) }
                )
            }
        }
    }
}

@Composable
internal fun SettingsHeader() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = "الإعدادات",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "خصّص تجربتك كما تحب",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
    }
}

@Composable
private fun ProfileCard(
    user: FirebaseUser?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    val photoUrl = user?.photoUrl?.toString()

    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = settingsCardColor()),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)),
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .pressClickable(tier = PressTier.Large, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.13f)
                        )
                    )
                )
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ProfileAvatar(
                    photoUrl = photoUrl,
                    showOnlineDot = user != null
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = user?.displayName?.takeIf { it.isNotBlank() } ?: "مرحباً بك",
                            modifier = Modifier.weight(1f, fill = false),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = user?.email ?: "سجّل الدخول عشان إعجاباتك واسمك يفضلوا معاك",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    imageVector = AriaIcons.ChevronLeft,
                    contentDescription = if (user == null) "تسجيل الدخول" else "تعديل الاسم",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 4.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
    )
}

@Composable
internal fun SettingsGroup(
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = settingsCardColor(),
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

@Composable
internal fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    valueColor: Color = MaterialTheme.colorScheme.primary,
    iconTint: Color = Color.White,
    iconBackground: Color = PaletteSecondary,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val clickModifier = if (onClick != null) {
        Modifier.pressClickable(tier = PressTier.Large, onClick = onClick)
    } else {
        Modifier
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(clickModifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                // Telegram-style tile: generously rounded (not a circle) with a
                // vertical gradient, lighter at the top, deeper at the bottom.
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            androidx.compose.ui.graphics.lerp(iconBackground, Color.White, 0.38f),
                            iconBackground,
                            androidx.compose.ui.graphics.lerp(iconBackground, Color.Black, 0.12f)
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        when {
            trailing != null -> trailing()
            value != null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = value,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = valueColor
                    )
                    // A value with nowhere to go (a size, say) gets no
                    // chevron: the arrow promises a page behind the row.
                    if (onClick != null) {
                        Icon(
                            imageVector = AriaIcons.ChevronLeft,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            onClick != null -> {
                Icon(
                    imageVector = AriaIcons.ChevronLeft,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 58.dp, end = 14.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    )
}

@Composable
internal fun SignOutRow(onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = settingsCardColor(),
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressClickable(tier = PressTier.Large, onClick = onClick)
                .padding(vertical = 15.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Logout,
                contentDescription = null,
                tint = PaletteMutedRed,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = "تسجيل الخروج",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = PaletteMutedRed
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LanguageSheet(
    isArabic: Boolean,
    onSelectArabic: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "لغة العناوين والبوسترات",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "القصص والأوصاف تظل بالعربية دائمًا.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )

            Spacer(modifier = Modifier.height(2.dp))

            LanguageOption(
                label = "العربية",
                subtitle = "Arabic",
                selected = isArabic,
                onClick = { onSelectArabic(true) }
            )
            LanguageOption(
                label = "English",
                subtitle = "الإنجليزية",
                selected = !isArabic,
                onClick = { onSelectArabic(false) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FloatingMenuStyleSheet(
    selected: FloatingMenuStyle,
    onSelect: (FloatingMenuStyle) -> Unit,
    onDismiss: () -> Unit
) {
    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "لون القوائم العائمة",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "سطح الكبسولة والقائمة المنسدلة. يخص الوضع الفاتح فقط، والوضع الغامق كما هو.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )

            Spacer(modifier = Modifier.height(2.dp))

            LanguageOption(
                label = "أبيض",
                subtitle = "سطح أبيض صريح",
                selected = selected == FloatingMenuStyle.White,
                onClick = { onSelect(FloatingMenuStyle.White) }
            )
            LanguageOption(
                label = "زي زر الرجوع",
                subtitle = "نفس سطح الزر الدائري في صفحة التفاصيل",
                selected = selected == FloatingMenuStyle.LikeBackButton,
                onClick = { onSelect(FloatingMenuStyle.LikeBackButton) }
            )
        }
    }
}

@Composable
private fun LanguageOption(
    label: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)

    Surface(
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        tonalElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                Color.Transparent
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .pressClickable(tier = PressTier.Large, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }

            if (selected) {
                Icon(
                    imageVector = AriaIcons.CheckmarkCircle,
                    contentDescription = "محدد",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .border(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f),
                            shape = CircleShape
                        )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuthSheet(
    onDismiss: () -> Unit,
    onSignedIn: (FirebaseUser?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "تسجيل الدخول",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "سجّل الدخول عشان إعجاباتك واسمك يفضلوا معاك على أي جهاز.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )

            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    errorMessage = null
                },
                label = { Text("البريد الإلكتروني") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    errorMessage = null
                },
                label = { Text("كلمة المرور") },
                singleLine = true,
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                trailingIcon = {
                    AriaIconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) {
                                Icons.Default.VisibilityOff
                            } else {
                                Icons.Default.Visibility
                            },
                            contentDescription = if (passwordVisible) {
                                "إخفاء كلمة المرور"
                            } else {
                                "إظهار كلمة المرور"
                            }
                        )
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (errorMessage != null) {
                Text(
                    text = errorMessage.orEmpty(),
                    fontSize = 12.sp,
                    color = PaletteMutedRed,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            AriaButton(
                onClick = {
                    errorMessage = null
                    isLoading = true
                    FirebaseAuth.getInstance()
                        .signInWithEmailAndPassword(email.trim(), password)
                        .addOnCompleteListener { task ->
                            if (task.isSuccessful) {
                                isLoading = false
                                onSignedIn(FirebaseAuth.getInstance().currentUser)
                            } else {
                                FirebaseAuth.getInstance()
                                    .createUserWithEmailAndPassword(email.trim(), password)
                                    .addOnCompleteListener { createTask ->
                                        isLoading = false
                                        if (createTask.isSuccessful) {
                                            onSignedIn(FirebaseAuth.getInstance().currentUser)
                                        } else {
                                            errorMessage = userMessageFor(createTask.exception, "فشل تسجيل الدخول، تحقق من بياناتك.")
                                        }
                                    }
                            }
                        }
                },
                enabled = !isLoading && email.isNotBlank() && password.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(
                        text = "تسجيل الدخول / إنشاء حساب",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.surfaceVariant
                )
                Text(
                    text = "أو",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            AriaOutlinedButton(
                onClick = {
                    errorMessage = null
                    isLoading = true
                    scope.launch {
                        val result = AuthManager.signInWithGoogle(context)
                        isLoading = false
                        when (result) {
                            is SignInOutcome.Success ->
                                onSignedIn(FirebaseAuth.getInstance().currentUser)
                            is SignInOutcome.Failure ->
                                errorMessage = result.message
                        }
                    }
                },
                enabled = !isLoading,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onBackground
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "G",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF4285F4)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "الاستمرار باستخدام Google",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
internal fun LogoutConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "تسجيل الخروج",
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        },
        text = {
            Text(
                text = "هل تريد تسجيل الخروج من حسابك؟ بياناتك المحفوظة على الجهاز لن تتأثر.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
        },
        confirmButton = {
            AriaTextButton(onClick = onConfirm) {
                Text(
                    text = "تسجيل الخروج",
                    fontWeight = FontWeight.Bold,
                    color = PaletteMutedRed
                )
            }
        },
        dismissButton = {
            AriaTextButton(onClick = onDismiss) {
                Text(
                    text = "إلغاء",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            }
        }
    )
}
