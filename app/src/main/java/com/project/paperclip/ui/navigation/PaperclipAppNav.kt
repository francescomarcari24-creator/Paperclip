package com.project.paperclip.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.project.paperclip.data.local.AccentColor
import com.project.paperclip.data.local.ThemeMode
import com.project.paperclip.data.model.ItemType
import com.project.paperclip.data.repository.ArchiveRepository
import com.project.paperclip.security.SecurityManager
import com.project.paperclip.security.SecurityPreferences
import com.project.paperclip.ui.addedit.AddEditItemScreen
import com.project.paperclip.ui.archive.ArchivedItemsScreen
import com.project.paperclip.ui.detail.ItemDetailScreen
import com.project.paperclip.ui.feed.FeedScreen
import com.project.paperclip.ui.foldertag.FolderTagManagerScreen
import com.project.paperclip.ui.lock.LockScreen
import com.project.paperclip.ui.onboarding.OnboardingScreen
import com.project.paperclip.ui.onboarding.NewsDialog
import com.project.paperclip.ui.onboarding.Welcome
import com.project.paperclip.ui.settings.Changelog
import com.project.paperclip.ui.settings.ChangelogVersion
import com.project.paperclip.update.UpdateChecker
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import com.project.paperclip.data.local.UiPreferences
import com.project.paperclip.ui.selection.ItemTypeSelectionScreen
import com.project.paperclip.ui.settings.DailyUpdatePrompt
import com.project.paperclip.ui.settings.SettingsScreen
import com.project.paperclip.ui.settings.SettingsSection
import com.project.paperclip.ui.sync.P2PSyncScreen
import com.project.paperclip.ui.trash.TrashScreen
import com.project.paperclip.ui.highlights.HighlightsScreen
import com.project.paperclip.ui.rules.RulesScreen
import com.project.paperclip.ui.feeds.RssFeedsScreen
import com.project.paperclip.ui.MainActivity
import com.project.paperclip.ui.sharing.ShareImportDialog
import android.net.Uri
import com.project.paperclip.ui.viewmodel.AddEditViewModel
import com.project.paperclip.ui.viewmodel.MainViewModel
import com.project.paperclip.util.AudioPlayerManager
import com.project.paperclip.util.P2PSyncManager
import kotlinx.coroutines.flow.first

object Destinations {
    const val LOCK = "lock"
    const val FEED = "feed"
    const val TYPE_SELECTION = "type_selection"
    const val ARCHIVED_ITEMS = "archived_items"
    const val DETAIL = "detail/{itemId}"
    const val ADD_EDIT = "add_edit?itemId={itemId}&initialType={initialType}&tool={tool}&capture={capture}"
    const val FOLDERS_TAGS = "folders_tags"
    const val SETTINGS = "settings"
    const val SETTINGS_SECTION = "settings?section={section}"
    const val P2P_SYNC = "p2p_sync"
    const val TRASH = "trash"
    const val HIGHLIGHTS = "highlights"
    const val RULES = "rules"
    const val RSS = "rss"
    const val SHARE_FOLDER = "share_folder/{folderId}"
    const val GUIDE = "guide"

    fun detailRoute(itemId: Long) = "detail/$itemId"
    fun shareFolderRoute(folderId: Long) = "share_folder/$folderId"
    fun settingsRoute(section: SettingsSection) = "settings?section=${section.name}"
    /** [capture]: a new photo or audio item opens straight on the in-app camera or recorder. */
    fun addEditRoute(itemId: Long = 0, initialType: String? = null, tool: Boolean = false, capture: Boolean = false): String {
        val base = if (!initialType.isNullOrEmpty()) "add_edit?itemId=$itemId&initialType=$initialType" else "add_edit?itemId=$itemId"
        return base + (if (tool) "&tool=true" else "") + (if (capture) "&capture=true" else "")
    }
}

@Composable
fun PaperclipAppNav(
    pendingOpenItemId: Long?,
    onPendingOpenItemHandled: () -> Unit,
    pendingAddType: String?,
    onPendingAddHandled: () -> Unit,
    /** A `.paperclip` file opened from another app, to import once past the lock screen. */
    pendingShareImport: Uri?,
    onShareImportHandled: () -> Unit,
    repository: ArchiveRepository,
    mainViewModel: MainViewModel,
    addEditViewModel: AddEditViewModel,
    audioPlayerManager: AudioPlayerManager,
    securityManager: SecurityManager,
    securityPreferences: SecurityPreferences,
    p2pSyncManager: P2PSyncManager,
    onExportBackupClick: () -> Unit,
    onImportBackupClick: () -> Unit
) {
    val navController = rememberNavController()
    val isLockEnabledState by securityPreferences.isLockEnabledFlow.collectAsState(initial = null)
    val isUnlocked by securityManager.isUnlocked.collectAsState()

    if (isLockEnabledState == null) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
        return
    }

    val isLockEnabled = isLockEnabledState ?: false
    val startDestination = if (isLockEnabled && !isUnlocked) Destinations.LOCK else Destinations.FEED

    val folders by mainViewModel.folders.collectAsState()
    val tags by mainViewModel.tags.collectAsState()

    // Unlocked from outside the lock screen (the home screen widget, see MainActivity.onStart)
    // while it is showing: leave it, as its own unlock does
    LaunchedEffect(isUnlocked) {
        if (isUnlocked && navController.currentDestination?.route == Destinations.LOCK) {
            navController.navigate(Destinations.FEED) {
                popUpTo(Destinations.LOCK) { inclusive = true }
            }
        }
    }

    // A tapped reminder notification opens its item, once past the lock screen
    val canOpenItem = !isLockEnabled || isUnlocked
    LaunchedEffect(pendingOpenItemId, canOpenItem) {
        val itemId = pendingOpenItemId ?: return@LaunchedEffect
        if (!canOpenItem) return@LaunchedEffect
        navController.currentBackStackEntryFlow.first { it.destination.route != Destinations.LOCK }
        navController.navigate(Destinations.detailRoute(itemId)) { launchSingleTop = true }
        onPendingOpenItemHandled()
    }

    if (pendingShareImport != null && canOpenItem) {
        ShareImportDialog(uri = pendingShareImport, onDone = onShareImportHandled)
    }

    // First start of the day: a newer version on GitHub is offered, once past the lock screen
    if (canOpenItem) DailyUpdatePrompt()

    // Past the lock screen: the guide after a new install (later from the settings), the news
    // after an update
    val context = LocalContext.current
    val uiPreferences = remember { UiPreferences(context.applicationContext) }
    var news by remember { mutableStateOf<List<ChangelogVersion>>(emptyList()) }
    LaunchedEffect(canOpenItem) {
        if (!canOpenItem) return@LaunchedEffect
        val current = UpdateChecker.installedVersion(context)
        val lastSeen = uiPreferences.lastSeenVersionFlow.first()
        if (lastSeen == current) return@LaunchedEffect
        uiPreferences.setLastSeenVersion(current)
        val welcome = Welcome.decide(current, lastSeen, Welcome.isFreshInstall(context), Changelog.load(context))
        navController.currentBackStackEntryFlow.first { it.destination.route != Destinations.LOCK }
        when (welcome) {
            Welcome.Guide -> navController.navigate(Destinations.GUIDE) { launchSingleTop = true }
            is Welcome.News -> news = welcome.versions
            Welcome.Nothing -> Unit
        }
    }
    if (news.isNotEmpty()) {
        NewsDialog(
            versions = news,
            onDone = { news = emptyList() },
            onOpenGuide = { navController.navigate(Destinations.GUIDE) { launchSingleTop = true } }
        )
    }

    // A home screen widget button opens the editor for a new item, once past the lock screen
    LaunchedEffect(pendingAddType, canOpenItem) {
        val addType = pendingAddType ?: return@LaunchedEffect
        if (!canOpenItem) return@LaunchedEffect
        navController.currentBackStackEntryFlow.first { it.destination.route != Destinations.LOCK }
        // An editor left open shares the form ViewModel and resets it when it leaves the screen:
        // close it and wait for it to be gone before preparing the new form
        if (navController.currentDestination?.route == Destinations.ADD_EDIT) {
            navController.popBackStack(Destinations.FEED, inclusive = false)
            navController.visibleEntries.first { entries -> entries.none { it.destination.route == Destinations.ADD_EDIT } }
        }
        val type = ItemType.entries.firstOrNull { it.name == addType }
        if (addType == MainActivity.ADD_SCAN) {
            // The launcher shortcut: a new PDF, straight on the document scanner
            addEditViewModel.loadItem(0)
            addEditViewModel.itemType.value = ItemType.PDF
            navController.navigate(Destinations.addEditRoute(0, ItemType.PDF.name, tool = true))
        } else if (type == null) {
            navController.navigate(Destinations.TYPE_SELECTION) { launchSingleTop = true }
        } else {
            addEditViewModel.loadItem(0)
            addEditViewModel.itemType.value = type
            val capture = type == ItemType.PHOTO || type == ItemType.AUDIO
            navController.navigate(Destinations.addEditRoute(0, type.name, capture = capture))
        }
        onPendingAddHandled()
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        // Forward navigation is the exact mirror of back navigation: the new screen slides in
        // from the right over the current one, which drifts a quarter width to the left.
        enterTransition = { slideInFromEnd() },
        exitTransition = { slideOutBehind() },
        // Back navigation: the current screen slides left-to-right, revealing the previous one
        // beneath. No fades, so the preview of the previous screen is fully visible.
        popEnterTransition = { slideInFromBehind() },
        popExitTransition = { slideOutToEnd() },
        // The predictive back gesture uses its own transitions (default: scale down to 70%),
        // so it must be given the same slide to follow the finger horizontally.
        predictivePopEnterTransition = { slideInFromBehind() },
        predictivePopExitTransition = { slideOutToEnd() }
    ) {
        composable(Destinations.LOCK) {
            LockScreen(
                securityManager = securityManager,
                securityPreferences = securityPreferences,
                onUnlocked = {
                    navController.navigate(Destinations.FEED) {
                        popUpTo(Destinations.LOCK) { inclusive = true }
                    }
                }
            )
        }

        composable(Destinations.FEED) {
            FeedScreen(
                viewModel = mainViewModel,
                audioPlayerManager = audioPlayerManager,
                onAddNewItemClick = {
                    navController.navigate(Destinations.TYPE_SELECTION)
                },
                onItemClick = { itemId ->
                    navController.navigate(Destinations.detailRoute(itemId))
                },
                onEditItemClick = { itemId ->
                    addEditViewModel.loadItem(itemId)
                    navController.navigate(Destinations.addEditRoute(itemId))
                },
                onManageFoldersTagsClick = {
                    navController.navigate(Destinations.FOLDERS_TAGS)
                },
                onOpenArchivedClick = {
                    navController.navigate(Destinations.ARCHIVED_ITEMS)
                },
                onOpenSettingsClick = {
                    navController.navigate(Destinations.SETTINGS)
                }
            )
        }

        composable(Destinations.TYPE_SELECTION) {
            ItemTypeSelectionScreen(
                onTypeSelected = { selectedType, openTool ->
                    addEditViewModel.loadItem(0)
                    addEditViewModel.itemType.value = selectedType
                    navController.navigate(Destinations.addEditRoute(0, selectedType.name, openTool))
                },
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(Destinations.ARCHIVED_ITEMS) {
            ArchivedItemsScreen(
                viewModel = mainViewModel,
                audioPlayerManager = audioPlayerManager,
                onBackClick = { navController.popBackStack() },
                onItemClick = { itemId ->
                    navController.navigate(Destinations.detailRoute(itemId))
                },
                onEditItemClick = { itemId ->
                    addEditViewModel.loadItem(itemId)
                    navController.navigate(Destinations.addEditRoute(itemId))
                },
                onOpenTrashClick = { navController.navigate(Destinations.TRASH) }
            )
        }

        composable(Destinations.TRASH) {
            TrashScreen(
                viewModel = mainViewModel,
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(
            route = Destinations.DETAIL,
            arguments = listOf(
                navArgument("itemId") { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val itemId = backStackEntry.arguments?.getLong("itemId") ?: 0L
            ItemDetailScreen(
                itemId = itemId,
                repository = repository,
                mainViewModel = mainViewModel,
                audioPlayerManager = audioPlayerManager,
                onBackClick = { navController.popBackStack() },
                onEditClick = { id ->
                    addEditViewModel.loadItem(id)
                    navController.navigate(Destinations.addEditRoute(id))
                },
                onItemDeleted = { navController.popBackStack() }
            )
        }

        composable(
            route = Destinations.ADD_EDIT,
            arguments = listOf(
                navArgument("itemId") {
                    type = NavType.LongType
                    defaultValue = 0L
                },
                navArgument("initialType") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("tool") {
                    type = NavType.BoolType
                    defaultValue = false
                },
                navArgument("capture") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val itemId = backStackEntry.arguments?.getLong("itemId") ?: 0L
            val initialTypeName = backStackEntry.arguments?.getString("initialType")
            val openTool = backStackEntry.arguments?.getBoolean("tool") ?: false
            val openCapture = backStackEntry.arguments?.getBoolean("capture") ?: false
            val initialType = try {
                if (!initialTypeName.isNullOrEmpty()) ItemType.valueOf(initialTypeName) else null
            } catch (_: Exception) {
                null
            }

            AddEditItemScreen(
                viewModel = addEditViewModel,
                folders = folders,
                tags = tags,
                itemId = itemId,
                initialType = initialType,
                openTool = openTool,
                openCapture = openCapture,
                onBackClick = { navController.popBackStack() },
                onSaved = {
                    navController.navigate(Destinations.FEED) {
                        popUpTo(Destinations.FEED) { inclusive = true }
                    }
                },
                onExitToFeed = { navController.popBackStack(Destinations.FEED, inclusive = false) }
            )
        }

        composable(Destinations.FOLDERS_TAGS) {
            FolderTagManagerScreen(
                viewModel = mainViewModel,
                onBackClick = { navController.popBackStack() },
                onOpenSharedFolder = { navController.navigate(Destinations.shareFolderRoute(it)) }
            )
        }

        composable(
            route = Destinations.SHARE_FOLDER,
            arguments = listOf(navArgument("folderId") { type = NavType.LongType })
        ) { backStackEntry ->
            P2PSyncScreen(
                p2pSyncManager = p2pSyncManager,
                onBackClick = { navController.popBackStack() },
                shareFolderId = backStackEntry.arguments?.getLong("folderId")
            )
        }

        composable(
            route = Destinations.SETTINGS_SECTION,
            arguments = listOf(
                navArgument("section") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val section = backStackEntry.arguments?.getString("section")
                ?.let { name -> SettingsSection.entries.firstOrNull { it.name == name } }
            val themeMode by mainViewModel.themeMode.collectAsState()
            val accentColor by mainViewModel.accentColor.collectAsState()
            val resurfaceSettings by mainViewModel.resurfaceSettings.collectAsState()
            SettingsScreen(
                themeMode = themeMode ?: ThemeMode.SYSTEM,
                onThemeModeChange = mainViewModel::setThemeMode,
                accentColor = accentColor ?: AccentColor.SYSTEM,
                onAccentColorChange = mainViewModel::setAccentColor,
                securityManager = securityManager,
                securityPreferences = securityPreferences,
                section = section,
                onOpenSection = { navController.navigate(Destinations.settingsRoute(it)) },
                onBackClick = { navController.popBackStack() },
                onExportBackupClick = onExportBackupClick,
                onImportBackupClick = onImportBackupClick,
                onOpenP2PSyncClick = {
                    navController.navigate(Destinations.P2P_SYNC)
                },
                onOpenTrashClick = { navController.navigate(Destinations.TRASH) },
                onOpenHighlightsClick = { navController.navigate(Destinations.HIGHLIGHTS) },
                onOpenRulesClick = { navController.navigate(Destinations.RULES) },
                onOpenRssClick = { navController.navigate(Destinations.RSS) },
                onOpenGuideClick = { navController.navigate(Destinations.GUIDE) },
                resurfaceSettings = resurfaceSettings,
                onResurfaceSettingsChange = mainViewModel::setResurfaceSettings
            )
        }

        composable(Destinations.GUIDE) {
            OnboardingScreen(onDone = { navController.popBackStack() })
        }

        composable(Destinations.RSS) {
            RssFeedsScreen(onBackClick = { navController.popBackStack() })
        }

        composable(Destinations.RULES) {
            RulesScreen(folders = folders, tags = tags, onBackClick = { navController.popBackStack() })
        }

        composable(Destinations.HIGHLIGHTS) {
            HighlightsScreen(
                viewModel = mainViewModel,
                onBackClick = { navController.popBackStack() },
                onItemClick = { itemId -> navController.navigate(Destinations.detailRoute(itemId)) }
            )
        }

        composable(Destinations.P2P_SYNC) {
            P2PSyncScreen(
                p2pSyncManager = p2pSyncManager,
                onBackClick = { navController.popBackStack() }
            )
        }
    }
}

private const val NAV_ANIM_MS = 380

// Starts moving on the first frame (FastOutSlowIn starts from zero velocity, which reads as a
// lag after tapping back) but at a moderate speed: the first frames also compose the screen
// being revealed and often run late, and a steep start turns that delay into a visible jump.
private val NAV_EASING = CubicBezierEasing(0.2f, 0.2f, 0f, 1f)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.slideInFromEnd(): EnterTransition =
    slideIntoContainer(
        towards = AnimatedContentTransitionScope.SlideDirection.Start,
        animationSpec = tween(NAV_ANIM_MS, easing = NAV_EASING)
    )

private fun AnimatedContentTransitionScope<NavBackStackEntry>.slideOutBehind(): ExitTransition =
    slideOutOfContainer(
        towards = AnimatedContentTransitionScope.SlideDirection.Start,
        animationSpec = tween(NAV_ANIM_MS, easing = NAV_EASING),
        targetOffset = { it / 4 }
    )

private fun AnimatedContentTransitionScope<NavBackStackEntry>.slideInFromBehind(): EnterTransition =
    slideIntoContainer(
        towards = AnimatedContentTransitionScope.SlideDirection.End,
        animationSpec = tween(NAV_ANIM_MS, easing = NAV_EASING),
        initialOffset = { it / 4 }
    )

private fun AnimatedContentTransitionScope<NavBackStackEntry>.slideOutToEnd(): ExitTransition =
    slideOutOfContainer(
        towards = AnimatedContentTransitionScope.SlideDirection.End,
        animationSpec = tween(NAV_ANIM_MS, easing = NAV_EASING)
    )
