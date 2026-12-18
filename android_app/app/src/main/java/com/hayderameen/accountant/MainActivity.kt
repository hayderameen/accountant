package com.hayderameen.accountant

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.fragment.app.FragmentActivity
import com.hayderameen.accountant.data.auth.Biometrics
import com.hayderameen.accountant.ui.screens.LockScreen
import com.hayderameen.accountant.widget.QuickAddWidgetBase
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import com.hayderameen.accountant.ui.theme.Motion
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hayderameen.accountant.ui.RequestLocalNetworkIfNeeded
import com.hayderameen.accountant.ui.components.LocalContainer
import com.hayderameen.accountant.ui.components.SyncBanner
import com.hayderameen.accountant.data.Session
import com.hayderameen.accountant.ui.screens.AccountLedgerScreen
import com.hayderameen.accountant.ui.screens.AutomationsScreen
import com.hayderameen.accountant.ui.screens.ChangePasswordScreen
import com.hayderameen.accountant.ui.screens.ImportScreen
import com.hayderameen.accountant.ui.screens.StatsScreen
import com.hayderameen.accountant.ui.screens.AccountsScreen
import com.hayderameen.accountant.ui.screens.AddScreen
import com.hayderameen.accountant.ui.screens.AuthScreen
import com.hayderameen.accountant.ui.screens.CategoriesScreen
import com.hayderameen.accountant.ui.screens.CategoryLedgerScreen
import com.hayderameen.accountant.ui.screens.DashboardScreen
import com.hayderameen.accountant.ui.screens.LedgerScreen
import com.hayderameen.accountant.ui.screens.LoanDetailScreen
import com.hayderameen.accountant.ui.screens.LoansScreen
import com.hayderameen.accountant.ui.screens.MoreScreen
import com.hayderameen.accountant.ui.screens.SearchScreen
import com.hayderameen.accountant.ui.screens.SettingsScreen
import com.hayderameen.accountant.ui.theme.AccountantTheme
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.launch

/** A FragmentActivity because the system biometric prompt is hosted in a fragment. */
class MainActivity : FragmentActivity() {
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleWidgetIntent(intent)
    }

    /** Quick add widget: remember which type to start the Add wizard with. */
    private fun handleWidgetIntent(intent: Intent?) {
        val type = intent?.getStringExtra(QuickAddWidgetBase.EXTRA_ADD_TYPE) ?: return
        val container = (application as AccountantApp).container
        container.lock.openedFromWidget()
        container.addRequest.value = type
    }

    override fun onDestroy() {
        // Closing the app (Back out, or swiped away from recents) locks it again.
        // Rotation also destroys the activity, but isn't finishing.
        if (isFinishing) (application as AccountantApp).container.lock.relock()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AccountantApp).container
        // A recreated activity (rotation) still carries the old intent: handle it once.
        if (savedInstanceState == null) handleWidgetIntent(intent)
        setContent {
            AccountantTheme {
                CompositionLocalProvider(LocalContainer provides container) {
                    Root()
                }
            }
        }
    }
}

private object Routes {
    /** The five tabs, in one swipeable pager. */
    const val HOME = "home"
    const val DASHBOARD = "dashboard"
    const val LEDGER = "ledger"
    const val ADD = "add"
    const val LOANS = "loans"
    const val MORE = "more"
    const val LOAN = "loan/{id}"
    const val ACCOUNTS = "accounts"
    const val ACCOUNT = "account/{id}"
    const val CATEGORIES = "categories"
    const val CATEGORY = "category/{id}"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val STATS = "stats"
    const val AUTOMATIONS = "automations"
    const val IMPORT = "import"
    const val CHANGE_PASSWORD = "change-password"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.DASHBOARD, "Home", Icons.Filled.Home),
    Tab(Routes.LEDGER, "Ledger", Icons.AutoMirrored.Filled.ReceiptLong),
    Tab(Routes.ADD, "Add", Icons.Filled.AddCircle),
    Tab(Routes.LOANS, "Loans", Icons.Filled.AccountBalanceWallet),
    Tab(Routes.MORE, "More", Icons.Filled.Menu),
)

@Composable
private fun Root() {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    // `Unit` until DataStore answers; avoid flashing the sign-in screen.
    val session by remember { container.prefs.session }.collectAsStateWithLifecycle(initialValue = Unit as Any?)
    val pending by remember { container.db.dao().outboxCount() }.collectAsStateWithLifecycle(0)
    // An expired session asks to sign in again, but the user may keep working offline.
    var workOffline by rememberSaveable { mutableStateOf(false) }
    val unlocked by container.lock.unlocked.collectAsStateWithLifecycle()
    val widgetPass by container.lock.widgetPass.collectAsStateWithLifecycle()
    when (val current = session) {
        Unit -> Box(Modifier.fillMaxSize())
        null -> AuthScreen()
        is Session -> {
            if (!current.expired) workOffline = false
            val locked = current.appLock && !unlocked
            // Opened from a widget button: Add only, until the user unlocks.
            val addOnly = locked && widgetPass && current.widgetSkipsLock
            when {
                locked && !addOnly -> LockScreen(onUnlocked = container.lock::unlock)
                current.expired && !workOffline && !addOnly -> AuthScreen(
                    expired = current,
                    pendingChanges = pending,
                    onContinueOffline = { workOffline = true },
                    onSignOut = { scope.launch { container.signOut() } },
                )
                else -> MainScaffold(onSignInAgain = { workOffline = false }, addOnly = addOnly)
            }
        }
    }
}

/**
 * [addOnly]: the app is locked but was opened from a widget button. Only the
 * Add screen shows; going anywhere else asks to unlock first, then continues.
 */
@Composable
private fun MainScaffold(onSignInAgain: () -> Unit, addOnly: Boolean = false) {
    val container = LocalContainer.current
    val activity = LocalActivity.current as FragmentActivity
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val syncState by container.sync.state.collectAsStateWithLifecycle()
    val pending by remember { container.db.dao().outboxCount() }.collectAsStateWithLifecycle(0)
    val meta by container.prefs.syncMeta.collectAsStateWithLifecycle(null)
    val addPage = tabs.indexOfFirst { it.route == Routes.ADD }
    // Locked widget launch starts on Add, so no other screen shows even for a frame.
    val pager = rememberPagerState(initialPage = if (addOnly) addPage else 0, pageCount = { tabs.size })

    /** Runs [then] now, or after a successful unlock when only Add is allowed. */
    fun unlockThen(then: () -> Unit) {
        if (!addOnly || !Biometrics.available(activity)) {
            if (addOnly) container.lock.unlock()
            then()
            return
        }
        Biometrics.prompt(activity, "Unlock Accountant", "Unlock to see the rest of the app") { ok, message ->
            if (ok) {
                container.lock.unlock()
                then()
            } else if (message != null) {
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val focus = LocalFocusManager.current

    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    RequestLocalNetworkIfNeeded(session?.apiUrl)

    // Coming back to the app: push anything pending and pull fresh data.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { container.sync.requestSync() }
    // Widget tap: drop any detail screen and jump straight to Add (no slide).
    // The type goes to the Add screen only once it is showing, so nothing cancels the jump.
    val addRequest by container.addRequest.collectAsStateWithLifecycle()
    var addType by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(addRequest) {
        val type = addRequest ?: return@LaunchedEffect
        if (nav.currentBackStackEntry?.destination?.route != Routes.HOME) {
            nav.popBackStack(Routes.HOME, inclusive = false)
        }
        pager.scrollToPage(tabs.indexOfFirst { it.route == Routes.ADD })
        addType = type
        container.addRequest.value = null
    }
    // Swiping away from Add should not leave its keyboard open.
    LaunchedEffect(pager.settledPage) { focus.clearFocus() }

    /** Shows [route]'s tab: slides the pager, or drops detail screens first. */
    fun showTab(route: String) {
        val page = tabs.indexOfFirst { it.route == route }.coerceAtLeast(0)
        val onHome = nav.currentBackStackEntry?.destination?.route == Routes.HOME
        scope.launch {
            if (onHome) {
                pager.animateScrollToPage(page, animationSpec = tween(Motion.PAGE_MS, easing = Motion.enterEasing))
            } else {
                // The tab is underneath the detail screen: set it, then slide the detail away.
                pager.scrollToPage(page)
                nav.popBackStack(Routes.HOME, inclusive = false)
            }
        }
    }

    Scaffold(
        containerColor = Palette.ink,
        bottomBar = {
            BottomBar(nav, pager.currentPage) { route ->
                if (route == Routes.ADD) showTab(route) else unlockThen { showTab(route) }
            }
        },
    ) { padding ->
        // consumeWindowInsets: screens using imePadding then subtract the tab bar
        // the keyboard covers, instead of adding the two together.
        Column(Modifier.padding(padding).consumeWindowInsets(padding)) {
            SyncBanner(
                running = syncState.running,
                pending = pending,
                lastSyncedAt = meta?.lastSyncedAt,
                error = syncState.error,
                signedOut = session?.expired == true,
                onSyncNow = {
                    if (session?.expired == true) onSignInAgain()
                    else scope.launch { container.sync.syncNow() }
                },
            )
            NavHost(
                nav,
                startDestination = Routes.HOME,
                modifier = Modifier.fillMaxSize(),
                enterTransition = enter,
                exitTransition = exit,
                popEnterTransition = popEnter,
                popExitTransition = popExit,
                predictivePopEnterTransition = predictivePopEnter,
                predictivePopExitTransition = predictivePopExit,
            ) {
                screen(Routes.HOME) {
                    // Back from another tab returns to Home before leaving the app.
                    BackHandler(enabled = pager.currentPage != 0) {
                        // Locked on Add from a widget: Back closes the app instead of unlocking.
                        if (addOnly) activity.finish() else showTab(Routes.DASHBOARD)
                    }
                    HorizontalPager(
                        state = pager,
                        // Swiping to another tab would show it without unlocking.
                        userScrollEnabled = !addOnly,
                        modifier = Modifier.fillMaxSize(),
                        beyondViewportPageCount = 1,
                        key = { tabs[it].route },
                    ) { page ->
                        Box(Modifier.fillMaxSize()) {
                            when (tabs[page].route) {
                                Routes.DASHBOARD -> DashboardScreen(
                                    openLoan = { nav.navigate("loan/$it") },
                                    openLoans = { showTab(Routes.LOANS) },
                                )
                                Routes.LEDGER -> LedgerScreen(openSearch = { nav.navigate(Routes.SEARCH) })
                                Routes.ADD -> AddScreen(
                                    onSaved = {
                                        // From a locked widget launch, stay here: going to Home would ask to unlock.
                                        if (addOnly) Toast.makeText(activity, "Saved", Toast.LENGTH_SHORT).show()
                                        else showTab(Routes.DASHBOARD)
                                    },
                                    hideBalances = addOnly,
                                    requestedType = addType,
                                    onRequestHandled = { addType = null },
                                )
                                Routes.LOANS -> LoansScreen(openLoan = { nav.navigate("loan/$it") })
                                Routes.MORE -> MoreScreen(
                                    openAccounts = { nav.navigate(Routes.ACCOUNTS) },
                                    openCategories = { nav.navigate(Routes.CATEGORIES) },
                                    openSearch = { nav.navigate(Routes.SEARCH) },
                                    openSettings = { nav.navigate(Routes.SETTINGS) },
                                    openStats = { nav.navigate(Routes.STATS) },
                                    openAutomations = { nav.navigate(Routes.AUTOMATIONS) },
                                    openImport = { nav.navigate(Routes.IMPORT) },
                                    openChangePassword = { nav.navigate(Routes.CHANGE_PASSWORD) },
                                )
                            }
                        }
                    }
                }
                screen(Routes.CHANGE_PASSWORD) { ChangePasswordScreen(onBack = { nav.popBackStack() }) }
                screen(Routes.STATS) { StatsScreen(onBack = { nav.popBackStack() }) }
                screen(Routes.AUTOMATIONS) { AutomationsScreen(onBack = { nav.popBackStack() }) }
                screen(Routes.IMPORT) {
                    ImportScreen(onBack = { nav.popBackStack() }, onDone = { showTab(Routes.DASHBOARD) })
                }
                screen(Routes.LOAN) { entry ->
                    LoanDetailScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
                }
                screen(Routes.ACCOUNTS) {
                    AccountsScreen(onBack = { nav.popBackStack() }, openAccount = { nav.navigate("account/$it") })
                }
                screen(Routes.ACCOUNT) { entry ->
                    AccountLedgerScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
                }
                screen(Routes.CATEGORIES) {
                    CategoriesScreen(onBack = { nav.popBackStack() }, openCategory = { nav.navigate("category/$it") })
                }
                screen(Routes.CATEGORY) { entry ->
                    CategoryLedgerScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
                }
                screen(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
                screen(Routes.SEARCH) { SearchScreen(onBack = { nav.popBackStack() }) }
            }
        }
    }
}

// ── Transitions (same motion as the my-pr app) ──────────────────────────
// Forward: the new screen slides in from the right while the old one drifts a
// quarter-width left. Back reverses it. During a predictive-back swipe the same
// motion follows the finger, so it uses linear easing: the gesture is the curve.

private typealias NavScope = AnimatedContentTransitionScope<NavBackStackEntry>

private fun spec(easing: Easing = Motion.navEasing) = tween<IntOffset>(Motion.NAV_MS, easing = easing)

private val enter: NavScope.() -> EnterTransition = { slideInHorizontally(spec()) { it } }
private val exit: NavScope.() -> ExitTransition = { slideOutHorizontally(spec()) { -it / 4 } }
private val popEnter: NavScope.() -> EnterTransition = { slideInHorizontally(spec()) { -it / 4 } }
private val popExit: NavScope.() -> ExitTransition = { slideOutHorizontally(spec()) { it } }
private val predictivePopEnter: NavScope.(Int) -> EnterTransition = { slideInHorizontally(spec(LinearEasing)) { -it / 4 } }
private val predictivePopExit: NavScope.(Int) -> ExitTransition = { slideOutHorizontally(spec(LinearEasing)) { it } }

/** A destination on an opaque page, so two screens never show through each other mid-slide. */
private fun NavGraphBuilder.screen(route: String, content: @Composable (NavBackStackEntry) -> Unit) =
    composable(route) { entry ->
        Box(Modifier.fillMaxSize().background(Palette.ink)) { content(entry) }
    }

@Composable
private fun BottomBar(nav: NavHostController, page: Int, onTab: (String) -> Unit) {
    val entry by nav.currentBackStackEntryAsState()
    // On the home pager the page decides; detail screens highlight the tab they belong to.
    val selected = when (entry?.destination?.route) {
        null, Routes.HOME -> tabs[page].route
        Routes.LOAN -> Routes.LOANS
        Routes.SEARCH -> Routes.LEDGER
        else -> Routes.MORE
    }
    NavigationBar(containerColor = Palette.raised) {
        tabs.forEach { tab ->
            NavigationBarItem(
                selected = selected == tab.route,
                onClick = { onTab(tab.route) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Palette.blueBright,
                    selectedTextColor = Palette.blueBright,
                    indicatorColor = Color(0x290A84FF),
                    unselectedIconColor = Palette.paperMuted,
                    unselectedTextColor = Palette.paperMuted,
                ),
            )
        }
    }
}
