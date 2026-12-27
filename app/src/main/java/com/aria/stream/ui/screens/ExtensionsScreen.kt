package com.aria.stream.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.extensions.InstalledExtension
import com.aria.stream.extensions.OpenSettingsResult
import com.aria.stream.extensions.RepositoryInfo
import com.aria.stream.extensions.SavedRepository
import com.aria.stream.extensions.SitePluginInfo
import com.aria.stream.extensions.UpdateInfo
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.AriaSwitch
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.SkeletonBlock
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.theme.PaletteMutedRed
import com.aria.stream.utils.ArabicPlural
import com.aria.stream.utils.formatSizeWithUnit
import kotlinx.coroutines.launch

/**
 * Extension control page (الإعدادات › الإضافات): add a repository by short
 * code (arb) or URL, browse its plugins, install / enable / disable /
 * delete, and check for updates by hand. Nothing installs or updates on
 * its own, and the first enable asks the trust question once.
 */
@Composable
fun ExtensionsScreen(onBackClick: () -> Unit) {
    val context = LocalContext.current
    val activity = androidx.activity.compose.LocalActivity.current
    val scope = rememberCoroutineScope()
    val manager = remember { ExtensionHost.manager(context) }

    val installed by ExtensionHost.installed.collectAsStateWithLifecycle()
    val loadFailures by ExtensionHost.loadFailures.collectAsStateWithLifecycle()
    val repositories by ExtensionHost.repositories.collectAsStateWithLifecycle()
    val providers by ExtensionHost.providers.collectAsStateWithLifecycle()

    var repoPlugins by remember {
        mutableStateOf<Map<String, Pair<RepositoryInfo, List<SitePluginInfo>>>>(emptyMap())
    }
    var loadingRepos by remember { mutableStateOf<Set<String>>(emptySet()) }
    var repoErrors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var busy by remember { mutableStateOf<Set<String>>(emptySet()) }
    var updates by remember { mutableStateOf<Map<String, UpdateInfo>>(emptyMap()) }
    var checkingUpdates by remember { mutableStateOf(false) }
    var bannerError by remember { mutableStateOf<String?>(null) }

    var addInput by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }

    // One repository open at a time: the main page lists repositories
    // only, each opening its own page of plugins and controls.
    var openRepoUrl by remember { mutableStateOf<String?>(null) }

    var pendingTrustAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingDelete by remember { mutableStateOf<InstalledExtension?>(null) }
    var pendingRepoDelete by remember { mutableStateOf<SavedRepository?>(null) }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun loadRepo(url: String) {
        if (url in loadingRepos) return
        loadingRepos = loadingRepos + url
        repoErrors = repoErrors - url
        scope.launch {
            manager.fetchRepositoryPlugins(url)
                .onSuccess { repoPlugins = repoPlugins + (url to it) }
                .onFailure {
                    repoErrors = repoErrors + (url to ExtensionHost.errorMessage(it))
                }
            loadingRepos = loadingRepos - url
        }
    }

    LaunchedEffect(Unit) {
        // Repository plugin lists load only when a repository is
        // opened, never all of them on entry.
        ExtensionHost.refresh(context)
    }

    /** Runs [action] after the one-time trust warning, when it is due. */
    fun withTrust(action: () -> Unit) {
        if (ExtensionHost.trustAcknowledged(context)) action()
        else pendingTrustAction = action
    }

    fun install(plugin: SitePluginInfo, repositoryUrl: String?, isUpdate: Boolean) {
        val act = activity ?: return
        withTrust {
            if (plugin.internalName in busy) return@withTrust
            val wasEnabled = installed
                .firstOrNull { it.internalName == plugin.internalName }?.enabled
            busy = busy + plugin.internalName
            bannerError = null
            scope.launch {
                manager.install(plugin, repositoryUrl, act)
                    .onSuccess {
                        // An update keeps the switch where the user left it.
                        if (isUpdate && wasEnabled == false) {
                            manager.setEnabled(plugin.internalName, false, act)
                        }
                        updates = updates - plugin.internalName
                        toast(
                            if (isUpdate) "تم تحديث ${plugin.name}"
                            else "تم تثبيت ${plugin.name}، وستجدها في منتقي البحث"
                        )
                    }
                    .onFailure { bannerError = ExtensionHost.errorMessage(it) }
                ExtensionHost.refresh(context)
                busy = busy - plugin.internalName
            }
        }
    }

    fun toggle(record: InstalledExtension, enabled: Boolean) {
        val act = activity ?: return
        val run: () -> Unit = {
            if (record.internalName !in busy) {
                busy = busy + record.internalName
                bannerError = null
                scope.launch {
                    manager.setEnabled(record.internalName, enabled, act)
                        .onFailure { bannerError = ExtensionHost.errorMessage(it) }
                    ExtensionHost.refresh(context)
                    busy = busy - record.internalName
                }
            }
        }
        if (enabled) withTrust(run) else run()
    }

    fun uninstall(record: InstalledExtension) {
        if (record.internalName in busy) return
        busy = busy + record.internalName
        bannerError = null
        scope.launch {
            manager.uninstall(record.internalName)
                .onSuccess { toast("تم حذف ${record.name}") }
                .onFailure { bannerError = ExtensionHost.errorMessage(it) }
            updates = updates - record.internalName
            ExtensionHost.refresh(context)
            busy = busy - record.internalName
        }
    }

    fun checkUpdates() {
        if (checkingUpdates) return
        checkingUpdates = true
        bannerError = null
        scope.launch {
            manager.checkForUpdates()
                .onSuccess { result ->
                    updates = result.updates
                        .associateBy { it.installed.internalName }
                    // «All updated» only when the whole check ran:
                    // a dead repository or an extension no answering
                    // repository lists leaves the answer partial.
                    val incomplete = result.failedRepositories > 0 ||
                        result.uncheckedExtensions > 0
                    toast(
                        when {
                            result.updates.isNotEmpty() && incomplete ->
                                "توجد تحديثات متاحة: " +
                                    ArabicPlural.extensions(
                                        result.updates.size
                                    ) +
                                    "، ولم يكتمل فحص كل المستودعات"
                            result.updates.isNotEmpty() ->
                                "توجد تحديثات متاحة: " +
                                    ArabicPlural.extensions(
                                        result.updates.size
                                    )
                            incomplete ->
                                "لم يكتمل الفحص: تعذّر الوصول إلى بعض " +
                                    "المستودعات، فلا يمكن تأكيد أن كل " +
                                    "الإضافات محدّثة"
                            else -> "كل الإضافات محدّثة"
                        }
                    )
                }
                .onFailure { bannerError = ExtensionHost.errorMessage(it) }
            checkingUpdates = false
        }
    }

    val installedByName = remember(installed) { installed.associateBy { it.internalName } }

    val openSaved = repositories.firstOrNull { it.url == openRepoUrl }

    // Each repository page starts unfiltered; a filter typed in one
    // must not hide another repository's plugins.
    LaunchedEffect(openRepoUrl) { filter = "" }

    // Back from a repository page returns to the repository list,
    // like the floating back button, instead of leaving the screen.
    BackHandler(enabled = openSaved != null) { openRepoUrl = null }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(settingsGroupedBackground())
    ) {
      if (openSaved == null) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = FloatingControlsHeight + 8.dp, bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "intro") {
                Text(
                    text = "إضافات CloudStream الجاهزة تعمل داخل التطبيق. " +
                        "لكل إضافة بحثها المستقل من منتقي البحث، ولا يوجد تبديل تلقائي بين المصادر.",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            bannerError?.let { message ->
                item(key = "banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(PaletteMutedRed.copy(alpha = 0.12f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = message,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        AriaIconButton(onClick = { bannerError = null }) {
                            Icon(
                                imageVector = AriaIcons.Close,
                                contentDescription = "إغلاق",
                                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            item(key = "add-repo") {
                SettingsGroup {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "إضافة مستودع",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        OutlinedTextField(
                            value = addInput,
                            onValueChange = {
                                addInput = it
                                addError = null
                            },
                            label = { Text("رمز المستودع أو رابطه") },
                            placeholder = {
                                Text(
                                    text = "arb",
                                    fontFamily = JetBrainsMonoFontFamily
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        addError?.let { message ->
                            Text(
                                text = message,
                                fontSize = 12.sp,
                                color = PaletteMutedRed
                            )
                        }
                        AriaButton(
                            onClick = {
                                if (adding || addInput.isBlank()) return@AriaButton
                                adding = true
                                addError = null
                                scope.launch {
                                    manager.addRepository(addInput.trim())
                                        .onSuccess { info ->
                                            addInput = ""
                                            ExtensionHost.refresh(context)
                                            toast("تمت إضافة مستودع ${info.name}")
                                            openRepoUrl = info.sourceUrl
                                            loadRepo(info.sourceUrl)
                                        }
                                        .onFailure {
                                            addError = ExtensionHost.errorMessage(it)
                                        }
                                    adding = false
                                }
                            },
                            enabled = !adding && addInput.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(
                                text = if (adding) "جارٍ الإضافة…" else "إضافة المستودع",
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "جرّب الرمز arb للمستودع العربي، أو الصق رابط مستودع كامل.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                        )
                    }
                }
            }

            if (installed.isNotEmpty()) {
                item(key = "installed-label") {
                    Spacer(modifier = Modifier.height(8.dp))
                    SectionLabel(text = "المنزّلة على الجهاز")
                }
                item(key = "installed") {
                    SettingsGroup {
                        installed.forEachIndexed { index, record ->
                            if (index > 0) SettingsDivider()
                            val update = updates[record.internalName]
                            val isBusy = record.internalName in busy
                            val loadedProviders = providers
                                .filter { it.extensionInternalName == record.internalName }
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ExtensionTile(name = record.name, iconUrl = null)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = record.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = when {
                                                isBusy -> "جارٍ التنفيذ…"
                                                update != null ->
                                                    "يوجد تحديث متاح (نسخة ${update.available.version})"
                                                record.enabled && loadedProviders.isNotEmpty() ->
                                                    "مفعّلة • ${loadedProviders.joinToString("، ") { it.providerName }}"
                                                record.enabled &&
                                                    loadFailures[record.internalName] != null ->
                                                    "مفعّلة لكن لم تعمل: ${loadFailures[record.internalName]}"
                                                record.enabled -> "مفعّلة"
                                                else -> "معطّلة"
                                            },
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onBackground
                                                .copy(alpha = 0.65f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AriaSwitch(
                                        checked = record.enabled,
                                        onCheckedChange = { toggle(record, it) },
                                        enabled = !isBusy
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 8.dp)
                                ) {
                                    if (update != null) {
                                        AriaButton(
                                            onClick = {
                                                install(update.available, update.repositoryUrl, true)
                                            },
                                            enabled = !isBusy,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.height(44.dp)
                                        ) {
                                            Text("تحديث", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                    }
                                    if (manager.isLoaded(record.internalName)) {
                                        AriaOutlinedButton(
                                            onClick = {
                                                val act = activity
                                                when (
                                                    if (act == null) {
                                                        OpenSettingsResult.Failed
                                                    } else {
                                                        manager.openSettings(
                                                            record.internalName, act
                                                        )
                                                    }
                                                ) {
                                                    OpenSettingsResult.Opened -> Unit
                                                    OpenSettingsResult.None ->
                                                        toast("لا توجد إعدادات لهذه الإضافة")
                                                    OpenSettingsResult.Failed ->
                                                        toast("تعذّر فتح إعدادات الإضافة")
                                                }
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.height(44.dp)
                                        ) {
                                            Text("إعدادات الإضافة", fontSize = 13.sp)
                                        }
                                    }
                                    AriaOutlinedButton(
                                        onClick = { pendingDelete = record },
                                        enabled = !isBusy,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.height(44.dp)
                                    ) {
                                        Text(
                                            text = "حذف",
                                            fontSize = 13.sp,
                                            color = PaletteMutedRed
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "check-updates") {
                    AriaOutlinedButton(
                        onClick = { checkUpdates() },
                        enabled = !checkingUpdates,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(
                            imageVector = AriaIcons.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = if (checkingUpdates) "جارٍ فحص التحديثات…"
                            else "فحص التحديثات يدويًا",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "لا يحدث التحديث تلقائيًا أبدًا؛ الفحص هنا يُعلمك فقط بوجود جديد من عدمه.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
                    )
                }
            }

            if (repositories.isEmpty()) {
                item(key = "no-repos") {
                    Text(
                        text = "لا توجد مستودعات بعد. اكتب arb في الأعلى واضغط إضافة المستودع " +
                            "لتظهر الإضافات العربية.",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp)
                    )
                }
            } else {
                item(key = "repos-label") {
                    Spacer(modifier = Modifier.height(8.dp))
                    SectionLabel(text = "المستودعات")
                }
                item(key = "repos") {
                    SettingsGroup {
                        repositories.forEachIndexed { index, saved ->
                            if (index > 0) SettingsDivider()
                            val loaded = repoPlugins[saved.url]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pressClickable {
                                        openRepoUrl = saved.url
                                        if (saved.url !in repoPlugins) loadRepo(saved.url)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ExtensionTile(name = saved.name, iconUrl = null)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = loaded?.first?.name?.ifBlank { saved.name }
                                            ?: saved.name.ifBlank { "مستودع" },
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (loaded != null) {
                                            ArabicPlural.extensions(loaded.second.size) +
                                                " • اضغط لعرضها والتحكم فيها"
                                        } else {
                                            "اضغط لعرض الإضافات والتحكم فيها"
                                        },
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = AriaIcons.ChevronLeft,
                                    contentDescription = "فتح المستودع",
                                    tint = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = 0.65f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
      } else {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = FloatingControlsHeight + 8.dp, bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val saved = openSaved
            bannerError?.let { message ->
                item(key = "banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(PaletteMutedRed.copy(alpha = 0.12f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = message,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        AriaIconButton(onClick = { bannerError = null }) {
                            Icon(
                                imageVector = AriaIcons.Close,
                                contentDescription = "إغلاق",
                                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            val openLoaded = repoPlugins[saved.url]
            if ((openLoaded?.second?.size ?: 0) > 8) {
                item(key = "filter") {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        label = { Text("تصفية الإضافات بالاسم") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
                val loaded = repoPlugins[saved.url]
                val isLoading = saved.url in loadingRepos
                val error = repoErrors[saved.url]
                item(key = "repo-${saved.url}") {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = loaded?.first?.name?.ifBlank { saved.name }
                                    ?: saved.name.ifBlank { "مستودع" },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    isLoading -> "جارٍ تحميل قائمة الإضافات…"
                                    loaded != null -> ArabicPlural.extensions(loaded.second.size)
                                    else -> saved.url
                                },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        AriaIconButton(onClick = { loadRepo(saved.url) }) {
                            Icon(
                                imageVector = AriaIcons.Refresh,
                                contentDescription = "تحديث القائمة",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        AriaIconButton(onClick = { pendingRepoDelete = saved }) {
                            Icon(
                                imageVector = AriaIcons.Trash,
                                contentDescription = "حذف المستودع",
                                tint = PaletteMutedRed,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                when {
                    isLoading && loaded == null -> item(key = "repo-skeleton-${saved.url}") {
                        SettingsGroup {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                repeat(4) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        SkeletonItem(
                                            width = 40.dp,
                                            height = 40.dp,
                                            cornerRadius = 12.dp
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            SkeletonBlock(height = 14.dp, cornerRadius = 6.dp)
                                            SkeletonBlock(
                                                height = 11.dp,
                                                cornerRadius = 6.dp,
                                                modifier = Modifier.fillMaxWidth(0.55f)
                                            )
                                        }
                                        SkeletonItem(
                                            width = 72.dp,
                                            height = 36.dp,
                                            cornerRadius = 12.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                    error != null && loaded == null -> item(key = "repo-error-${saved.url}") {
                        SettingsGroup {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = error,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                AriaOutlinedButton(
                                    onClick = { loadRepo(saved.url) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.height(44.dp)
                                ) {
                                    Text("إعادة المحاولة", fontSize = 13.sp)
                                }
                            }
                        }
                    }
                    loaded != null -> {
                        val visible = loaded.second.filter { plugin ->
                            filter.isBlank() ||
                                plugin.name.contains(filter.trim(), ignoreCase = true) ||
                                plugin.internalName.contains(filter.trim(), ignoreCase = true)
                        }
                        if (visible.isEmpty()) {
                            item(key = "repo-empty-${saved.url}") {
                                Text(
                                    text = if (filter.isBlank()) "لا توجد إضافات في هذا المستودع."
                                    else "لا توجد إضافة بهذا الاسم في المستودع.",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = 0.65f),
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                                )
                            }
                        } else {
                            items(
                                visible,
                                key = { "plugin-${saved.url}-${it.internalName}" }
                            ) { plugin ->
                                val record = installedByName[plugin.internalName]
                                val isBusy = plugin.internalName in busy
                                SettingsGroup {
                                    Row(
                                        modifier = Modifier.padding(
                                            horizontal = 14.dp, vertical = 11.dp
                                        ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        ExtensionTile(name = plugin.name, iconUrl = plugin.iconUrl)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = plugin.name,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = pluginSubtitle(plugin, record, isBusy),
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onBackground
                                                    .copy(alpha = 0.65f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        when {
                                            record == null -> AriaButton(
                                                onClick = { install(plugin, saved.url, false) },
                                                enabled = !isBusy,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.height(44.dp)
                                            ) {
                                                Text(
                                                    text = if (isBusy) "جارٍ…" else "تنزيل",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp
                                                )
                                            }
                                            plugin.version > record.version -> AriaButton(
                                                onClick = { install(plugin, saved.url, true) },
                                                enabled = !isBusy,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.height(44.dp)
                                            ) {
                                                Text(
                                                    text = if (isBusy) "جارٍ…" else "تحديث",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp
                                                )
                                            }
                                            else -> Text(
                                                text = if (record.enabled) "منزّلة" else "معطّلة",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

        }
      }

        FloatingScreenControls(
            title = openSaved?.let { saved ->
                repoPlugins[saved.url]?.first?.name?.ifBlank { saved.name }
                    ?: saved.name.ifBlank { "مستودع" }
            } ?: "الإضافات",
            onBack = { if (openSaved != null) openRepoUrl = null else onBackClick() },
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }

    pendingTrustAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingTrustAction = null },
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "قبل تفعيل أول إضافة",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            },
            text = {
                Text(
                    text = ExtensionHost.TRUST_WARNING,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                )
            },
            confirmButton = {
                AriaTextButton(onClick = {
                    pendingTrustAction = null
                    ExtensionHost.acknowledgeTrust(context)
                    action()
                }) {
                    Text(
                        text = "فهمت، أكمل",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            dismissButton = {
                AriaTextButton(onClick = { pendingTrustAction = null }) {
                    Text(
                        text = "إلغاء",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                }
            }
        )
    }

    pendingDelete?.let { record ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "حذف ${record.name}؟",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            },
            text = {
                Text(
                    text = "ستُزال من الجهاز ومن منتقي البحث. وستبقى التنزيلات التي نزّلتها منها موجودة.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            },
            confirmButton = {
                AriaTextButton(onClick = {
                    pendingDelete = null
                    uninstall(record)
                }) {
                    Text(
                        text = "حذف",
                        fontWeight = FontWeight.Bold,
                        color = PaletteMutedRed
                    )
                }
            },
            dismissButton = {
                AriaTextButton(onClick = { pendingDelete = null }) {
                    Text(
                        text = "إلغاء",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                }
            }
        )
    }

    pendingRepoDelete?.let { saved ->
        AlertDialog(
            onDismissRequest = { pendingRepoDelete = null },
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = "حذف المستودع؟",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            },
            text = {
                Text(
                    text = "سيُزال من القائمة، وستبقى الإضافات المنزّلة منه تعمل على الجهاز.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
            },
            confirmButton = {
                AriaTextButton(onClick = {
                    pendingRepoDelete = null
                    manager.removeRepository(saved.url)
                    if (openRepoUrl == saved.url) openRepoUrl = null
                    repoPlugins = repoPlugins - saved.url
                    repoErrors = repoErrors - saved.url
                    ExtensionHost.refresh(context)
                }) {
                    Text(
                        text = "حذف",
                        fontWeight = FontWeight.Bold,
                        color = PaletteMutedRed
                    )
                }
            },
            dismissButton = {
                AriaTextButton(onClick = { pendingRepoDelete = null }) {
                    Text(
                        text = "إلغاء",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                }
            }
        )
    }
}

/** Plugin icon when the index carries one, else a calm initial tile. */
@Composable
private fun ExtensionTile(name: String, iconUrl: String?) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (!iconUrl.isNullOrBlank()) {
            coil.compose.AsyncImage(
                model = iconUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Extension,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun pluginSubtitle(
    plugin: SitePluginInfo,
    record: InstalledExtension?,
    isBusy: Boolean,
): String {
    val parts = mutableListOf<String>()
    plugin.fileSize?.takeIf { it > 0 }?.let { parts.add(formatSizeWithUnit(it)) }
    if (plugin.version > 0) parts.add("نسخة ${plugin.version}")
    plugin.language?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    when {
        isBusy -> parts.add("جارٍ التنفيذ…")
        record != null && plugin.version > record.version -> parts.add("يوجد تحديث متاح")
        record != null && record.enabled -> parts.add("منزّلة ومفعّلة")
        record != null -> parts.add("منزّلة ومعطّلة")
    }
    plugin.description?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    return parts.joinToString(" • ")
}
