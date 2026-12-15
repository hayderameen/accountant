package com.hayderameen.accountant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.navigation.NavGraph.Companion.findStartDestination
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AccountantApp).container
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
    when (val current = session) {
        Unit -> Box(Modifier.fillMaxSize())
        null -> AuthScreen()
        is Session -> {
            if (!current.expired) workOffline = false
            if (current.expired && !workOffline) {
                AuthScreen(
                    expired = current,
                    pendingChanges = pending,
                    onContinueOffline = { workOffline = true },
                    onSignOut = { scope.launch { container.signOut() } },
                )
            } else {
                MainScaffold(onSignInAgain = { workOffline = false })
            }
        }
    }
}

@Composable
private fun MainScaffold(onSignInAgain: () -> Unit) {
    val container = LocalContainer.current
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val syncState by container.sync.state.collectAsStateWithLifecycle()
    val pending by remember { container.db.dao().outboxCount() }.collectAsStateWithLifecycle(0)
    val meta by container.prefs.syncMeta.collectAsStateWithLifecycle(null)

    val session by container.prefs.session.collectAsStateWithLifecycle(null)
    RequestLocalNetworkIfNeeded(session?.apiUrl)

    // Coming back to the app: push anything pending and pull fresh data.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { container.sync.requestSync() }

    Scaffold(
        containerColor = Palette.ink,
        bottomBar = { BottomBar(nav) },
    ) { padding ->
        Column(Modifier.padding(padding)) {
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
            NavHost(nav, startDestination = Routes.DASHBOARD, modifier = Modifier.fillMaxSize()) {
                composable(Routes.DASHBOARD) {
                    DashboardScreen(
                        openLoan = { nav.navigate("loan/$it") },
                        openLoans = { nav.switchTab(Routes.LOANS) },
                    )
                }
                composable(Routes.LEDGER) { LedgerScreen(openSearch = { nav.navigate(Routes.SEARCH) }) }
                composable(Routes.ADD) { AddScreen(onSaved = { nav.switchTab(Routes.DASHBOARD) }) }
                composable(Routes.LOANS) { LoansScreen(openLoan = { nav.navigate("loan/$it") }) }
                composable(Routes.MORE) {
                    MoreScreen(
                        openAccounts = { nav.navigate(Routes.ACCOUNTS) },
                        openCategories = { nav.navigate(Routes.CATEGORIES) },
                        openSearch = { nav.navigate(Routes.SEARCH) },
                        openSettings = { nav.navigate(Routes.SETTINGS) },
                        openStats = { nav.navigate(Routes.STATS) },
                        openAutomations = { nav.navigate(Routes.AUTOMATIONS) },
                        openImport = { nav.navigate(Routes.IMPORT) },
                    )
                }
                composable(Routes.STATS) { StatsScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.AUTOMATIONS) { AutomationsScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.IMPORT) {
                    ImportScreen(onBack = { nav.popBackStack() }, onDone = { nav.switchTab(Routes.DASHBOARD) })
                }
                composable(Routes.LOAN) { entry ->
                    LoanDetailScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
                }
                composable(Routes.ACCOUNTS) {
                    AccountsScreen(onBack = { nav.popBackStack() }, openAccount = { nav.navigate("account/$it") })
                }
                composable(Routes.ACCOUNT) { entry ->
                    AccountLedgerScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
                }
                composable(Routes.CATEGORIES) {
                    CategoriesScreen(onBack = { nav.popBackStack() }, openCategory = { nav.navigate("category/$it") })
                }
                composable(Routes.CATEGORY) { entry ->
                    CategoryLedgerScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
                }
                composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
                composable(Routes.SEARCH) { SearchScreen(onBack = { nav.popBackStack() }) }
            }
        }
    }
}

/** Tabs always open at their root; detail screens are dropped. */
private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id)
        launchSingleTop = true
    }
}

@Composable
private fun BottomBar(nav: NavHostController) {
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    // Detail screens highlight the tab they belong to.
    val selected = when (current) {
        Routes.LOAN -> Routes.LOANS
        Routes.ACCOUNTS, Routes.ACCOUNT, Routes.CATEGORIES, Routes.CATEGORY, Routes.SETTINGS,
        Routes.STATS, Routes.AUTOMATIONS, Routes.IMPORT -> Routes.MORE
        Routes.SEARCH -> Routes.LEDGER
        else -> current
    }
    NavigationBar(containerColor = Palette.raised) {
        tabs.forEach { tab ->
            NavigationBarItem(
                selected = selected == tab.route,
                onClick = { nav.switchTab(tab.route) },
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
