package com.spendtrack.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector

sealed class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
    val description: String = label,
    val isAnchored: Boolean = false,
) {
    data object Home : TopLevelDestination(
        route = "home",
        label = "Home",
        icon = Icons.Outlined.Home,
        selectedIcon = Icons.Filled.Home,
        description = "Overview, net worth & recent activity",
        isAnchored = true,
    )

    data object Spending : TopLevelDestination(
        route = "spending",
        label = "Transactions",
        icon = Icons.Outlined.Payments,
        selectedIcon = Icons.Filled.Payments,
        description = "Search & filter all transactions",
    )

    data object LoansOwed : TopLevelDestination(
        route = "loans_owed",
        label = "Ledger",
        icon = Icons.Outlined.People,
        selectedIcon = Icons.Filled.People,
        description = "Loans, EMIs & shared balances",
    )

    data object Settings : TopLevelDestination(
        route = "settings",
        label = "Settings",
        icon = Icons.Outlined.Settings,
        selectedIcon = Icons.Filled.Settings,
        description = "App preferences, accounts & tools",
    )

    data object Drafts : TopLevelDestination(
        route = "drafts",
        label = "Drafts",
        icon = Icons.Outlined.NotificationsActive,
        selectedIcon = Icons.Filled.NotificationsActive,
        description = "Pending SMS, UPI & email auto-drafts",
    )

    data object Budgets : TopLevelDestination(
        route = "budgets",
        label = "Budgets",
        icon = Icons.Outlined.PieChart,
        selectedIcon = Icons.Filled.PieChart,
        description = "Monthly category spending limits",
    )

    data object Accounts : TopLevelDestination(
        route = "accounts",
        label = "Accounts",
        icon = Icons.Outlined.AccountBalance,
        selectedIcon = Icons.Filled.AccountBalance,
        description = "Bank accounts, wallets & credit cards",
    )

    data object FixedDeposits : TopLevelDestination(
        route = "fixed_deposits",
        label = "FDs",
        icon = Icons.Outlined.Savings,
        selectedIcon = Icons.Filled.Savings,
        description = "Fixed deposits & maturity tracking",
    )

    data object Analytics : TopLevelDestination(
        route = "analytics",
        label = "Analytics",
        icon = Icons.Outlined.Analytics,
        selectedIcon = Icons.Filled.Analytics,
        description = "Spending insights & category charts",
    )

    data object Import : TopLevelDestination(
        route = "import_statement",
        label = "Import",
        icon = Icons.Outlined.FileOpen,
        selectedIcon = Icons.Filled.FileOpen,
        description = "Local PDF bank statement importer",
    )

    data object Recurring : TopLevelDestination(
        route = "recurring",
        label = "Recurring",
        icon = Icons.Outlined.Repeat,
        selectedIcon = Icons.Filled.Repeat,
        description = "Automated schedules & EMIs",
    )

    data object Health : TopLevelDestination(
        route = "data_health",
        label = "Health",
        icon = Icons.Outlined.HealthAndSafety,
        selectedIcon = Icons.Filled.HealthAndSafety,
        description = "Data health & balance audit",
    )
}

const val MIN_NAV_BAR_TABS = 3
const val MAX_NAV_BAR_TABS = 5

val topLevelDestinations: List<TopLevelDestination> = listOf(
    TopLevelDestination.Home,
    TopLevelDestination.Spending,
    TopLevelDestination.LoansOwed,
)

val allNavBarDestinations: List<TopLevelDestination> = listOf(
    TopLevelDestination.Home,
    TopLevelDestination.Spending,
    TopLevelDestination.LoansOwed,
    TopLevelDestination.Settings,
    TopLevelDestination.Drafts,
    TopLevelDestination.Budgets,
    TopLevelDestination.Accounts,
    TopLevelDestination.FixedDeposits,
    TopLevelDestination.Analytics,
    TopLevelDestination.Import,
    TopLevelDestination.Recurring,
    TopLevelDestination.Health,
)

private val destinationByRoute: Map<String, TopLevelDestination> =
    allNavBarDestinations.associateBy { it.route }

val defaultNavBarDestinationRoutes: List<String> =
    topLevelDestinations.map { it.route }

const val TOP_LEVEL_PAGER_ROUTE = "top_level_pager"

fun sanitizeNavBarDestinationRoutes(rawRoutes: List<String>): List<String> {
    val validUnique = LinkedHashSet<String>()
    validUnique.add(TopLevelDestination.Home.route)
    for (raw in rawRoutes) {
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty() && trimmed in destinationByRoute) {
            validUnique.add(trimmed)
        }
        if (validUnique.size >= MAX_NAV_BAR_TABS) break
    }
    if (validUnique.size < MIN_NAV_BAR_TABS) {
        for (defaultRoute in defaultNavBarDestinationRoutes) {
            validUnique.add(defaultRoute)
            if (validUnique.size >= MIN_NAV_BAR_TABS) break
        }
    }
    return validUnique.toList()
}

fun resolveNavBarDestinations(rawRoutes: List<String>): List<TopLevelDestination> =
    sanitizeNavBarDestinationRoutes(rawRoutes).mapNotNull { destinationByRoute[it] }

fun toggleNavBarDestination(
    currentRoutes: List<String>,
    targetRoute: String,
): List<String> {
    val sanitized = sanitizeNavBarDestinationRoutes(currentRoutes).toMutableList()
    if (targetRoute == TopLevelDestination.Home.route || targetRoute !in destinationByRoute) {
        return sanitized
    }
    if (targetRoute in sanitized) {
        if (sanitized.size <= MIN_NAV_BAR_TABS) return sanitized
        sanitized.remove(targetRoute)
    } else {
        if (sanitized.size >= MAX_NAV_BAR_TABS) return sanitized
        sanitized.add(targetRoute)
    }
    return sanitizeNavBarDestinationRoutes(sanitized)
}

fun moveNavBarDestination(
    currentRoutes: List<String>,
    targetRoute: String,
    delta: Int,
): List<String> {
    val sanitized = sanitizeNavBarDestinationRoutes(currentRoutes).toMutableList()
    if (targetRoute == TopLevelDestination.Home.route || delta == 0) return sanitized
    val index = sanitized.indexOf(targetRoute)
    if (index <= 0) return sanitized
    val targetIndex = (index + delta).coerceIn(1, sanitized.lastIndex)
    if (targetIndex == index) return sanitized
    val item = sanitized.removeAt(index)
    sanitized.add(targetIndex, item)
    return sanitizeNavBarDestinationRoutes(sanitized)
}

fun destinationForRoute(route: String): TopLevelDestination? = destinationByRoute[route]

fun topLevelIndexForRoute(
    route: String,
    destinations: List<TopLevelDestination> = topLevelDestinations,
): Int? = destinations.indexOfFirst { it.route == route }.takeIf { it >= 0 }

fun topLevelRouteForIndex(
    index: Int,
    destinations: List<TopLevelDestination> = topLevelDestinations,
): String = destinations[index.coerceIn(0, destinations.lastIndex)].route

fun isTopLevelTabRoute(
    route: String,
    destinations: List<TopLevelDestination> = topLevelDestinations,
): Boolean = topLevelIndexForRoute(route, destinations) != null
