package com.aria.stream.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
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
import com.aria.stream.BuildConfig
import com.aria.stream.ui.components.IosIcons
import com.aria.stream.ui.screens.LogoutConfirmDialog
import com.aria.stream.ui.screens.SectionLabel
import com.aria.stream.ui.screens.SettingsDivider
import com.aria.stream.ui.screens.SettingsGroup
import com.aria.stream.ui.screens.FloatingMenuStyleSheet
import com.aria.stream.ui.screens.LanguageSheet
import com.aria.stream.ui.screens.SettingsRow
import com.aria.stream.ui.screens.SignOutRow
import com.aria.stream.ui.theme.FloatingMenuStyle
import com.aria.stream.ui.theme.readFloatingMenuStyle
import com.aria.stream.ui.theme.writeFloatingMenuStyle
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.components.AppVersionLabel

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
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GeneralSettingsPage(
    viewModel: MovieViewModel,
    signedIn: Boolean,
    onBack: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = com.aria.stream.utils.AriaPrefs.get(context)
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
        // Default source per kind of title: anime AFY, everything else MB,
        // each changeable here. A pick in the player is for that playback.
        var animeSourceKey by remember {
            mutableStateOf(com.aria.stream.data.SourcePreference.getAnime(context))
        }
        var otherSourceKey by remember {
            mutableStateOf(com.aria.stream.data.SourcePreference.getOther(context))
        }
        SettingsGroup {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = IosIcons.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "مصدر البث الافتراضي",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "الأنمي على ${com.aria.stream.data.SourcePreference.label(animeSourceKey)}، وباقي العروض على ${com.aria.stream.data.SourcePreference.label(otherSourceKey)}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "للأنمي",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 4
                ) {
                    com.aria.stream.data.SourcePreference.animeOptions.forEach { key ->
                        val selected = animeSourceKey == key
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    animeSourceKey = key
                                    com.aria.stream.data.SourcePreference.setAnime(context, key)
                                }
                        ) {
                            Text(
                                text = com.aria.stream.data.SourcePreference.label(key),
                                fontFamily = com.aria.stream.ui.theme.JetBrainsMonoFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "للمسلسلات والأفلام",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 4
                ) {
                    com.aria.stream.data.SourcePreference.otherOptions.forEach { key ->
                        val selected = otherSourceKey == key
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    otherSourceKey = key
                                    com.aria.stream.data.SourcePreference.setOther(context, key)
                                }
                        ) {
                            Text(
                                text = com.aria.stream.data.SourcePreference.label(key),
                                fontFamily = com.aria.stream.ui.theme.JetBrainsMonoFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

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
        AppVersionLabel()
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
