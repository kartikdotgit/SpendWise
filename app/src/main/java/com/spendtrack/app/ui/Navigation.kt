package com.spendtrack.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector

sealed class TopLevelDestination(val route: String, val label: String, val icon: ImageVector) {
    data object Home : TopLevelDestination("home", "Dashboard", Icons.Outlined.Home)
    data object Spending : TopLevelDestination("spending", "Spending", Icons.Outlined.Payments)
    data object Accounts : TopLevelDestination("accounts", "Accounts", Icons.Outlined.AccountBalance)
    data object LoansOwed : TopLevelDestination("loans_owed", "Ledger", Icons.Outlined.People)
    data object Settings : TopLevelDestination("settings", "Settings", Icons.Outlined.Settings)
}

val topLevelDestinations = listOf(TopLevelDestination.Home, TopLevelDestination.Spending, TopLevelDestination.LoansOwed)

const val TOP_LEVEL_PAGER_ROUTE = "top_level_pager"

fun topLevelIndexForRoute(route: String): Int? =
    topLevelDestinations.indexOfFirst { it.route == route }.takeIf { it >= 0 }

fun topLevelRouteForIndex(index: Int): String =
    topLevelDestinations[index.coerceIn(0, topLevelDestinations.lastIndex)].route

fun isTopLevelTabRoute(route: String): Boolean =
    topLevelIndexForRoute(route) != null
