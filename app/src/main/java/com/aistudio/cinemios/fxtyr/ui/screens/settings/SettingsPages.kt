package com.aistudio.cinemios.fxtyr.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aistudio.cinemios.fxtyr.BuildConfig
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons
import com.aistudio.cinemios.fxtyr.ui.screens.LogoutConfirmDialog
import com.aistudio.cinemios.fxtyr.ui.screens.SectionLabel
import com.aistudio.cinemios.fxtyr.ui.screens.SettingsDivider
import com.aistudio.cinemios.fxtyr.ui.screens.SettingsGroup
import com.aistudio.cinemios.fxtyr.ui.screens.FloatingMenuStyleSheet
import com.aistudio.cinemios.fxtyr.ui.screens.LanguageSheet
import com.aistudio.cinemios.fxtyr.ui.screens.SettingsRow
import com.aistudio.cinemios.fxtyr.ui.screens.SignOutRow
import com.aistudio.cinemios.fxtyr.ui.theme.FloatingMenuStyle
import com.aistudio.cinemios.fxtyr.ui.theme.readFloatingMenuStyle
import com.aistudio.cinemios.fxtyr.ui.theme.writeFloatingMenuStyle
import com.aistudio.cinemios.fxtyr.ui.viewmodel.MovieViewModel

/** كل ما يخص مكتبتك: المحفوظات والترجمات والصور. */
@Composable
fun LibrarySettingsPage(
    viewModel: MovieViewModel,
    onBack: () -> Unit,
    onNavigateToWatchlist: () -> Unit,
    onNavigateToSubtitleDownloads: () -> Unit,
    onNavigateToSavedImages: () -> Unit
) {
    SettingsPageScaffold(
        title = "المكتبة",
        subtitle = "كل ما حفظته، في مكان واحد",
        onBack = onBack
    ) {
        SettingsGroup {
            SettingsRow(
                icon = IosIcons.BookmarkFilled,
                title = "قائمة المشاهدة والمفضلات",
                subtitle = "عرض وتصفح أعمالك المحفوظة",
                onClick = onNavigateToWatchlist
            )
            SettingsDivider()
            SettingsRow(
                icon = IosIcons.ClosedCaptions,
                title = "الترجمات المحملة",
                subtitle = "عرض وإدارة ملفات الترجمة المحفوظة",
                onClick = onNavigateToSubtitleDownloads
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Outlined.Image,
                title = "الصور المحفوظة",
                subtitle = "بوسترات وأغلفة حفظتها من صفحات التفاصيل",
                onClick = onNavigateToSavedImages
            )
        }
    }
}

/** الاستكشاف: قوائم يراها كل المستخدمين. */
@Composable
fun ExploreSettingsPage(
    viewModel: MovieViewModel,
    onBack: () -> Unit,
    onNavigateToTopLiked: () -> Unit
) {
    SettingsPageScaffold(
        title = "استكشف",
        subtitle = "قوائم مختارة من كل الحسابات",
        onBack = onBack
    ) {
        SettingsGroup {
            SettingsRow(
                icon = IosIcons.TrendingUp,
                title = "الأكثر إعجابًا",
                subtitle = "اللي عليهم أكبر عدد لايكات من كل الحسابات",
                onClick = onNavigateToTopLiked
            )
        }
    }
}

/** إعدادات الصفحة الرئيسية: ما يظهر فيها وترتيب الوصول إليه. */
@Composable
fun HomeSettingsPage(
    viewModel: MovieViewModel,
    onBack: () -> Unit
) {
    val showContinueWatching by viewModel.showContinueWatching.collectAsState()
    val showMyList by viewModel.showMyList.collectAsState()

    SettingsPageScaffold(
        title = "الرئيسية",
        subtitle = "اختر ما يظهر في صفحتك الأولى",
        onBack = onBack
    ) {
        SectionLabel(text = "الأقسام")
        Spacer(modifier = Modifier.height(8.dp))
        SettingsGroup {
            SettingsRow(
                icon = IosIcons.Play,
                title = "إظهار متابعة المشاهدة",
                subtitle = "صف يعرض ما توقفت عنده",
                onClick = { viewModel.setShowContinueWatching(!showContinueWatching) },
                trailing = {
                    Switch(
                        checked = showContinueWatching,
                        onCheckedChange = { viewModel.setShowContinueWatching(it) }
                    )
                }
            )
            SettingsDivider()
            SettingsRow(
                icon = IosIcons.BookmarkFilled,
                title = "إظهار قائمتي",
                subtitle = "صف يعرض المحفوظات في الرئيسية",
                onClick = { viewModel.setShowMyList(!showMyList) },
                trailing = {
                    Switch(
                        checked = showMyList,
                        onCheckedChange = { viewModel.setShowMyList(it) }
                    )
                }
            )
        }
    }
}

/** المظهر: اللغة والوضع الليلي. */
@Composable
fun AppearanceSettingsPage(
    viewModel: MovieViewModel,
    onBack: () -> Unit
) {
    val isArabicPosters by viewModel.isArabicPosters.collectAsState()
    val isDarkMode by viewModel.isDarkMode.collectAsState()
    var showLanguageSheet by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var floatingMenuStyle by remember { mutableStateOf(readFloatingMenuStyle(context)) }
    var showMenuStyleSheet by remember { mutableStateOf(false) }

    SettingsPageScaffold(
        title = "المظهر",
        subtitle = "اللغة والألوان",
        onBack = onBack
    ) {
        SettingsGroup {
            SettingsRow(
                icon = Icons.Default.Language,
                title = "لغة العناوين والبوسترات",
                subtitle = "القصص والأوصاف تظل بالعربية دائمًا",
                value = if (isArabicPosters) "العربية" else "English",
                onClick = { showLanguageSheet = true }
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Outlined.Palette,
                title = "لون القوائم العائمة",
                subtitle = "سطح الكبسولة والقائمة في الوضع الفاتح",
                value = floatingMenuStyle.label,
                onClick = { showMenuStyleSheet = true }
            )
            SettingsDivider()
            SettingsRow(
                icon = Icons.Default.DarkMode,
                title = "الوضع الليلي",
                subtitle = "خلفية داكنة مريحة للعين",
                onClick = { viewModel.setDarkMode(!isDarkMode) },
                trailing = {
                    Switch(
                        checked = isDarkMode,
                        onCheckedChange = { viewModel.setDarkMode(it) }
                    )
                }
            )
        }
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
}

/** عام: سلوك التطبيق والحساب. */
@Composable
fun GeneralSettingsPage(
    viewModel: MovieViewModel,
    signedIn: Boolean,
    onBack: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = context.getSharedPreferences("watchera_prefs", Context.MODE_PRIVATE)
    var showDownloadFab by remember { mutableStateOf(prefs.getBoolean("show_dl_fab", true)) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    val downloadList by viewModel.downloads.collectAsState()
    val runningDownloads = downloadList.count { it.status == "downloading" || it.status == "queued" }
    val pausedDownloads = downloadList.count { it.status == "paused" }

    SettingsPageScaffold(
        title = "عام",
        subtitle = "سلوك التطبيق وحسابك",
        onBack = onBack
    ) {
        SettingsGroup {
            SettingsRow(
                icon = IosIcons.Download,
                title = "أيقونة التحميلات النشطة",
                subtitle = when {
                    runningDownloads > 0 && pausedDownloads > 0 ->
                        "تحميل نشط الآن • $pausedDownloads متوقف مؤقتًا"
                    runningDownloads > 0 -> "تحميل نشط الآن ($runningDownloads)"
                    pausedDownloads > 0 -> "تحميل متوقف مؤقتًا ($pausedDownloads)"
                    else -> "لا يوجد تحميل نشط — الأيقونة تظهر تلقائيًا عند بدء تحميل"
                },
                onClick = {
                    val next = !showDownloadFab
                    prefs.edit().putBoolean("show_dl_fab", next).apply()
                    showDownloadFab = next
                },
                trailing = {
                    Switch(
                        checked = showDownloadFab,
                        onCheckedChange = {
                            prefs.edit().putBoolean("show_dl_fab", it).apply()
                            showDownloadFab = it
                        }
                    )
                }
            )
        }

        if (signedIn) {
            Spacer(modifier = Modifier.height(22.dp))
            SignOutRow(onClick = { showLogoutDialog = true })
        }

        Spacer(modifier = Modifier.height(26.dp))
        Text(
            text = "Watchera • الإصدار ${BuildConfig.VERSION_NAME}",
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f)
        )
    }

    if (showLogoutDialog) {
        LogoutConfirmDialog(
            onDismiss = { showLogoutDialog = false },
            onConfirm = {
                com.google.firebase.auth.FirebaseAuth.getInstance().signOut()
                showLogoutDialog = false
                onSignedOut()
            }
        )
    }
}
