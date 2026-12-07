package com.spendtrack.app

import androidx.compose.ui.text.font.FontFamily
import com.spendtrack.app.ui.MAX_NAV_BAR_TABS
import com.spendtrack.app.ui.MIN_NAV_BAR_TABS
import com.spendtrack.app.ui.TOP_LEVEL_PAGER_ROUTE
import com.spendtrack.app.ui.TopLevelDestination
import com.spendtrack.app.ui.allNavBarDestinations
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.defaultNavBarDestinationRoutes
import com.spendtrack.app.ui.isTopLevelTabRoute
import com.spendtrack.app.ui.moveNavBarDestination
import com.spendtrack.app.ui.resolveNavBarDestinations
import com.spendtrack.app.ui.resolveSafeBackTarget
import com.spendtrack.app.ui.sanitizeNavBarDestinationRoutes
import com.spendtrack.app.ui.theme.AppNavBarStyle
import com.spendtrack.app.ui.theme.AppThemeMode
import com.spendtrack.app.ui.theme.SpendTrackExpressiveTypography
import com.spendtrack.app.ui.theme.ThemePreferences
import com.spendtrack.app.ui.theme.spendTrackTypography
import com.spendtrack.app.ui.toggleNavBarDestination
import com.spendtrack.app.ui.topLevelDestinations
import com.spendtrack.app.ui.topLevelIndexForRoute
import com.spendtrack.app.ui.topLevelRouteForIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppearanceCustomizationTest {

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/$relativePath"),
            File("app/src/main/java/com/spendtrack/app/$relativePath"),
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("$relativePath must exist", file)
        return file!!.readText()
    }

    private fun resFontDir(): File {
        val candidates = listOf(
            File("src/main/res/font"),
            File("app/src/main/res/font"),
        )
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    @Test
    fun themePreferences_parseValidAndInvalidEnumValuesWithSafeDefaults() {
        assertEquals(AppThemeMode.SYSTEM, ThemePreferences.parseMode(null))
        assertEquals(AppThemeMode.SYSTEM, ThemePreferences.parseMode("INVALID"))
        assertEquals(AppThemeMode.DARK, ThemePreferences.parseMode("DARK"))

        assertEquals(AppNavBarStyle.FLOATING_PILL, ThemePreferences.parseNavBarStyle(null))
        assertEquals(AppNavBarStyle.FLOATING_PILL, ThemePreferences.parseNavBarStyle("UNKNOWN"))
        assertEquals(AppNavBarStyle.MATERIAL, ThemePreferences.parseNavBarStyle("MATERIAL"))
    }

    @Test
    fun navBarCustomization_defaultsBoundsPersistenceAndUnknownIdFallback() {
        assertEquals(3, MIN_NAV_BAR_TABS)
        assertEquals(5, MAX_NAV_BAR_TABS)
        assertEquals(listOf("home", "spending", "loans_owed"), defaultNavBarDestinationRoutes)
        assertEquals(listOf("Home", "Transactions", "Ledger"), topLevelDestinations.map { it.label })

        // Verify all 12 real destinations are wired (3 defaults + 9 selectable add-ons)
        assertEquals(12, allNavBarDestinations.size)

        // Blank, null, or corrupt stored values gracefully fall back to valid defaults
        assertEquals(defaultNavBarDestinationRoutes, ThemePreferences.parseNavBarDestinationIds(null))
        assertEquals(defaultNavBarDestinationRoutes, ThemePreferences.parseNavBarDestinationIds(""))
        assertEquals(defaultNavBarDestinationRoutes, ThemePreferences.parseNavBarDestinationIds("corrupt,bad_id"))

        // Home is always anchored first, duplicates are removed, and unknown IDs are dropped
        val repaired = sanitizeNavBarDestinationRoutes(listOf("budgets", "unknown_x", "home", "budgets", "analytics"))
        assertEquals(listOf("home", "budgets", "analytics"), repaired)

        // Truncates cleanly at max 5 items
        val overMax = sanitizeNavBarDestinationRoutes(
            listOf("home", "spending", "loans_owed", "drafts", "budgets", "settings", "accounts")
        )
        assertEquals(listOf("home", "spending", "loans_owed", "drafts", "budgets"), overMax)

        // Persistence serialization round-trip
        val serialized = ThemePreferences.serializeNavBarDestinationIds(
            listOf("home", "spending", "loans_owed", "drafts", "analytics")
        )
        assertEquals("home,spending,loans_owed,drafts,analytics", serialized)
        assertEquals(
            listOf("home", "spending", "loans_owed", "drafts", "analytics"),
            ThemePreferences.parseNavBarDestinationIds(serialized)
        )
    }

    @Test
    fun navBarCustomization_toggleReorderAndRouteResolution() {
        var routes = defaultNavBarDestinationRoutes

        // Cannot drop below 3 tabs and cannot remove anchored Home
        assertEquals(routes, toggleNavBarDestination(routes, TopLevelDestination.Home.route))
        assertEquals(routes, toggleNavBarDestination(routes, TopLevelDestination.Spending.route))

        // Add optional tabs up to max 5
        routes = toggleNavBarDestination(routes, TopLevelDestination.Drafts.route)
        routes = toggleNavBarDestination(routes, TopLevelDestination.Budgets.route)
        assertEquals(listOf("home", "spending", "loans_owed", "drafts", "budgets"), routes)

        // Adding a 6th tab is blocked
        val blockedSixth = toggleNavBarDestination(routes, TopLevelDestination.Settings.route)
        assertEquals(routes, blockedSixth)

        // Reorder preserves Home at index 0 and moves non-Home tabs cleanly
        routes = moveNavBarDestination(routes, TopLevelDestination.Budgets.route, -1)
        assertEquals(listOf("home", "spending", "loans_owed", "budgets", "drafts"), routes)
        // Moving index-1 item above Home is blocked
        routes = moveNavBarDestination(routes, TopLevelDestination.Spending.route, -1)
        assertEquals("home", routes.first())

        // Removing down to 3 works, then stops at 3
        routes = toggleNavBarDestination(routes, TopLevelDestination.Drafts.route)
        routes = toggleNavBarDestination(routes, TopLevelDestination.LoansOwed.route)
        assertEquals(listOf("home", "spending", "budgets"), routes)
        assertEquals(routes, toggleNavBarDestination(routes, TopLevelDestination.Budgets.route))

        // Route resolution for custom destinations (Material & Floating modes share the resolved list)
        val resolved = resolveNavBarDestinations(routes)
        assertEquals(0, topLevelIndexForRoute("home", resolved))
        assertEquals(1, topLevelIndexForRoute("spending", resolved))
        assertEquals(2, topLevelIndexForRoute("budgets", resolved))
        assertNull(topLevelIndexForRoute("loans_owed", resolved))
        assertTrue(isTopLevelTabRoute("budgets", resolved))
        assertFalse(isTopLevelTabRoute("loans_owed", resolved))
        assertEquals("budgets", topLevelRouteForIndex(2, resolved))

        // Removing a previously visited tab falls back safely to Home on Back
        assertEquals("home", resolveSafeBackTarget("loans_owed", resolved))
        assertEquals("budgets", resolveSafeBackTarget("budgets", resolved))
        assertEquals("accounts", resolveSafeBackTarget("accounts", resolved))
    }

    @Test
    fun customFontsRemovedAndAllTypographySlotsUseSystemDefaultFont() {
        val fontDir = resFontDir()
        assertFalse("Bundled res/font directory must be removed", fontDir.exists())

        val typography = spendTrackTypography()
        listOf(
            typography.displayLarge,
            typography.displayMedium,
            typography.displaySmall,
            typography.headlineLarge,
            typography.headlineMedium,
            typography.headlineSmall,
            typography.titleLarge,
            typography.titleMedium,
            typography.titleSmall,
            typography.bodyLarge,
            typography.bodyMedium,
            typography.bodySmall,
            typography.labelLarge,
            typography.labelMedium,
            typography.labelSmall,
        ).forEach { style ->
            assertEquals(FontFamily.Default, style.fontFamily)
        }
        assertEquals(FontFamily.Default, SpendTrackExpressiveTypography.bodyLarge.fontFamily)

        val themeSource = readMainSource("ui/theme/Theme.kt")
        val prefsSource = readMainSource("ui/theme/ThemePreferences.kt")
        assertFalse(themeSource.contains("AppFontFamily"))
        assertFalse(prefsSource.contains("AppFontFamily"))
        assertFalse(themeSource.contains("FontVariation"))

        val lineChartSource = readMainSource("ui/charts/LineAreaChartSupport.kt")
        assertTrue(lineChartSource.contains("LocalFontFamilyResolver.current"))
        assertTrue(lineChartSource.contains("typeface = axisTypeface"))
    }

    @Test
    fun appWiresMaterialScaffoldExtendedFabAndCustomizableNavBarInAppearanceSettings() {
        val appSource = readMainSource("ui/SpendTrackApp.kt")
        val settingsSubSource = readMainSource("ui/screens/SettingsSubScreens.kt")
        val settingsHomeSource = readMainSource("ui/screens/SettingsHomeScreen.kt")

        assertTrue(appSource.contains("AppNavBarStyle.FLOATING_PILL"))
        assertTrue(appSource.contains("AppNavBarStyle.MATERIAL"))
        assertTrue(appSource.contains("Scaffold("))
        assertTrue(appSource.contains("ExtendedFloatingActionButton("))
        assertTrue(appSource.contains("MaterialNavigationBar("))
        assertTrue(appSource.contains("NavigationBar("))
        assertTrue(appSource.contains("NavigationBarDefaults.windowInsets"))
        assertTrue(appSource.contains("NavigationBarItem("))
        assertTrue(appSource.contains("alwaysShowLabel = true"))
        assertTrue(appSource.contains("FloatingControls("))
        assertTrue(appSource.contains("RoundedCornerShape(fabCornerRadius)"))
        assertFalse(appSource.contains("appFont"))

        assertTrue(settingsSubSource.contains("ExpressiveSettingsSectionHeader(\"Navigation bar\")"))
        assertTrue(settingsSubSource.contains("Customize nav bar icons"))
        assertFalse(settingsSubSource.contains("ExpressiveSettingsSectionHeader(\"Font\")"))
        assertTrue(settingsSubSource.contains("AppNavBarStyle.entries.forEachIndexed"))
        assertFalse(settingsSubSource.contains("AppFontFamily"))
        assertTrue(settingsHomeSource.contains("Theme, true black & nav bar"))
    }

    @Test
    fun routeTransition_followsCustomPinnedTabOrderIncludingAddOnDestinations() {
        val customOrder = listOf(
            TopLevelDestination.Home.route,
            TopLevelDestination.Settings.route,
            TopLevelDestination.Drafts.route,
            TopLevelDestination.Budgets.route,
            TopLevelDestination.Analytics.route,
        )

        // Forward moves along custom pinned order (including routes outside the original 5)
        assertTrue(SpendTrackMotion.isForwardRouteNavigation("home", "drafts", customOrder))
        assertTrue(SpendTrackMotion.isForwardRouteNavigation("settings", "drafts", customOrder))
        assertTrue(SpendTrackMotion.isForwardRouteNavigation("drafts", "budgets", customOrder))
        assertTrue(SpendTrackMotion.isForwardRouteNavigation("budgets", "analytics", customOrder))

        // Backward moves in reverse order (even though "settings" is placed before "drafts")
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("drafts", "settings", customOrder))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("analytics", "budgets", customOrder))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("drafts", "home", customOrder))

        // Pushing from top-level pager to an unpinned route is forward; returning is backward
        assertTrue(SpendTrackMotion.isForwardRouteNavigation(TOP_LEVEL_PAGER_ROUTE, "recurring", customOrder))
        assertFalse(SpendTrackMotion.isForwardRouteNavigation("recurring", TOP_LEVEL_PAGER_ROUTE, customOrder))

        // Transition helper accepts custom order both in standard and reduced motion modes
        assertNotNull(SpendTrackMotion.routeTransition("drafts", "analytics", reducedMotion = false, orderedRoutes = customOrder))
        assertNotNull(SpendTrackMotion.routeTransition("analytics", "drafts", reducedMotion = true, orderedRoutes = customOrder))
    }

    @Test
    fun priority1UiAndAccessibilityInvariantsHoldAcrossUpdatedScreens() {
        val badgeSource = readMainSource("ui/components/ExpressiveSettings.kt")
        val auditSource = readMainSource("ui/screens/DataHealthAuditScreen.kt")
        val spendingSource = readMainSource("ui/screens/SpendingScreen.kt")
        val settingsHomeSource = readMainSource("ui/screens/SettingsHomeScreen.kt")
        val netWorthSource = readMainSource("ui/dashboard/NetWorthBreakdownScreen.kt")
        val settingsSubSource = readMainSource("ui/screens/SettingsSubScreens.kt")
        val dashboardSource = readMainSource("ui/screens/DashboardScreen.kt")
        val appSource = readMainSource("ui/SpendTrackApp.kt")
        val importerSource = readMainSource("importer/ui/ImportScreen.kt")

        assertTrue(badgeSource.contains("containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh"))
        assertTrue(badgeSource.contains("contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant"))
        assertTrue(auditSource.contains("containerColor = if (isHealthy) MaterialTheme.colorScheme.primaryContainer"))
        assertTrue(auditSource.contains("contentColor = if (isHealthy) MaterialTheme.colorScheme.onPrimaryContainer"))

        assertFalse(spendingSource.contains("effectiveBottomContentPadding"))
        assertFalse(spendingSource.contains(".navigationBarsPadding()"))
        assertFalse(settingsHomeSource.contains("bottom = bottomContentPadding + 24.dp"))
        assertTrue(netWorthSource.contains("28.dp + navBarsBottom"))
        assertEquals(4, Regex("24\\.dp \\+ navBarsBottom").findAll(settingsSubSource).count())

        assertTrue(settingsSubSource.contains("key(dest.route)"))
        assertTrue(settingsSubSource.contains(".selectable("))
        assertTrue(settingsSubSource.contains(".toggleable("))
        assertTrue(settingsSubSource.contains("onClick = null"))
        assertTrue(settingsSubSource.contains("onCheckedChange = null"))

        assertTrue(dashboardSource.contains("pagerState.animateScrollToPage(nextPage)"))
        assertTrue(dashboardSource.contains(".copy(fontWeight = FontWeight.Bold)\n        .tabular()"))
        assertTrue(appSource.contains("LocalLayoutDirection.current == LayoutDirection.Rtl"))
        assertTrue(appSource.contains("if (isRtl) -pagerPosition else pagerPosition"))
        assertTrue(appSource.contains("\"Add Loan or Owed Entry\""))

        assertTrue(appSource.contains("SpendTrackThemeTokens.semanticColors.positive"))
        assertTrue(importerSource.contains("SpendTrackThemeTokens.semanticColors.positive"))
        assertTrue(importerSource.contains("SpendTrackThemeTokens.semanticColors.warning"))
        assertFalse(importerSource.contains("Color(0xFF2E7D32)"))
        assertFalse(importerSource.contains("Color(0xFFE65100)"))
    }

    @Test
    fun overlayTransition_distinguishesOpenDismissAndStackedSubOverlayDirections() {
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.OPEN,
            SpendTrackMotion.classifyOverlayTransition("NONE", "TRANSACTION"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.DISMISS,
            SpendTrackMotion.classifyOverlayTransition("TRANSACTION", "NONE"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("NOTIFICATION_AUTO_DRAFT", "EDIT_DRAFT"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("EDIT_DRAFT", "NOTIFICATION_AUTO_DRAFT"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("RECURRING_TRANSACTIONS", "TRANSACTION"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("TRANSACTION", "RECURRING_TRANSACTIONS"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.PUSH,
            SpendTrackMotion.classifyOverlayTransition("NOTIFICATION_AUTO_DRAFT", "TEST_PARSER_SANDBOX"),
        )
        assertEquals(
            SpendTrackMotion.OverlayTransitionType.POP,
            SpendTrackMotion.classifyOverlayTransition("TEST_PARSER_SANDBOX", "NOTIFICATION_AUTO_DRAFT"),
        )

        listOf(
            "NONE" to "TRANSACTION",
            "TRANSACTION" to "NONE",
            "NOTIFICATION_AUTO_DRAFT" to "EDIT_DRAFT",
            "EDIT_DRAFT" to "NOTIFICATION_AUTO_DRAFT",
        ).forEach { (from, to) ->
            assertNotNull(SpendTrackMotion.overlayTransition(from, to, reducedMotion = false))
            assertNotNull(SpendTrackMotion.overlayTransition(from, to, reducedMotion = true))
        }
    }

    @Test
    fun priority2UiPolishMotionHygieneAndTouchTargetInvariantsHold() {
        val expressiveComponents = readMainSource("ui/components/ExpressiveComponents.kt")
        val expressiveSettings = readMainSource("ui/components/ExpressiveSettings.kt")
        val settingsHome = readMainSource("ui/screens/SettingsHomeScreen.kt")
        val settingsSub = readMainSource("ui/screens/SettingsSubScreens.kt")
        val dashboard = readMainSource("ui/screens/DashboardScreen.kt")
        val spending = readMainSource("ui/screens/SpendingScreen.kt")
        val drafts = readMainSource("ui/notifications/NotificationDraftScreens.kt")
        val analyticsCard = readMainSource("ui/charts/SpendingAnalyticsCard.kt")
        val app = readMainSource("ui/SpendTrackApp.kt")
        val ledger = readMainSource("ui/screens/LedgerAndLoansScreens.kt")

        // Item 1: Interactive controls retain LocalIndication instead of stripping ripple under Reduced Motion
        assertTrue(expressiveComponents.contains("indication = LocalIndication.current"))
        assertTrue(expressiveSettings.contains("indication = LocalIndication.current"))
        assertTrue(settingsHome.contains("indication = LocalIndication.current"))
        assertTrue(settingsSub.contains("indication = LocalIndication.current"))
        assertTrue(dashboard.contains("indication = LocalIndication.current"))
        assertTrue(spending.contains("indication = LocalIndication.current"))
        assertTrue(drafts.contains("indication = LocalIndication.current"))

        // Item 3: Smooth bottom chrome visibility & FloatingControls parity
        assertTrue(app.contains("chromeEnter(reducedMotion)"))
        assertTrue(app.contains("fabEnter(reducedMotion)"))
        assertTrue(app.contains("showFloatingFab = activePagerRoute != TopLevelDestination.Settings.route"))

        // Item 4: SettingsHomeScreen reduced motion & inner container animateContentSize
        assertFalse(Regex("LazyColumn\\([\\s\\S]{0,160}\\.animateContentSize\\(").containsMatchIn(settingsHome))
        assertTrue(settingsHome.contains("animateDpAsState"))
        assertTrue(settingsHome.contains("animateColorAsState"))
        assertTrue(settingsHome.contains("if (reducedMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec()"))

        // Item 5: 48dp interactive hit targets & nav header weight guard
        assertTrue(settingsSub.contains("modifier = Modifier.weight(1f)"))
        assertFalse(settingsSub.contains(".size(34.dp)"))
        assertTrue(analyticsCard.contains(".size(48.dp)"))
        assertFalse(analyticsCard.contains(".size(32.dp)\n                            .pressScale("))
        assertTrue(app.contains(".size(48.dp)\n                                .pressScale(deleteInteractionSource"))

        // Item 6: SquareOffConfirmDialog expressive tokens & themes.xml sans-serif
        assertTrue(ledger.contains("shape = MaterialTheme.shapes.extraLarge,\n        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,\n        title = { Text(\"Square off"))

        val themesXml = listOf(
            File("src/main/res/values/themes.xml"),
            File("app/src/main/res/values/themes.xml"),
        ).first { it.exists() }.readText()
        assertTrue(themesXml.contains("<item name=\"android:fontFamily\">sans-serif</item>"))
    }

    @Test
    fun dashboardKpiSizingTrendPillFloatingNavAndM3ExpressiveIconInvariantsHold() {
        val dashboard = readMainSource("ui/screens/DashboardScreen.kt")
        val app = readMainSource("ui/SpendTrackApp.kt")

        // 1. Dashboard KPI sizing & auto-scale safety against truncation (without SubcomposeLayout inside IntrinsicSize.Max)
        assertTrue(dashboard.contains("fontSize = 15.5.sp"))
        assertTrue(dashboard.contains("letterSpacing = (-0.3).sp"))
        assertTrue(dashboard.contains("TextAutoSize.StepBased("))
        assertFalse(dashboard.contains("BoxWithConstraints("))
        assertTrue(dashboard.contains("onSizeChanged { innerWidthPx = it.width }"))
        val smallMetricSection = dashboard.substring(dashboard.indexOf("internal fun SmallMetric("))
        assertTrue(smallMetricSection.contains("horizontalArrangement = Arrangement.SpaceBetween"))
        assertTrue(smallMetricSection.contains("MetricTrendPill(trend)"))
        assertFalse(smallMetricSection.contains("safetyBufferPx"))

        // 2. Unified opaque trend pill container across Net Worth & 2x2 KPI cards
        assertTrue(app.contains(".compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)"))
        assertFalse(app.contains("MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)"))

        // 3. Floating nav bar unconsumed bottom inset, 18.dp resting margin & larger squircle FAB
        assertTrue(app.contains("val consumeFullInnerInsets = showBottomNav && navBarStyle == AppNavBarStyle.MATERIAL"))
        assertTrue(app.contains(".padding(bottom = 18.dp)"))
        assertTrue(app.contains("val preferredFabSize = if (tabCount >= 5) 64.dp else 68.dp"))
        assertTrue(app.contains("val fabCornerRadius = if (tabCount >= 5) 20.dp else 22.dp"))
        assertTrue(app.contains("val preferredGap = 12.dp"))
        assertTrue(app.contains("if (tabCount >= 5) 26.dp else 28.dp"))

        // 4. Material 3 Expressive Rupee launcher icons (adaptive, monochrome & legacy mipmaps)
        fun readRes(relPath: String): File = listOf(
            File("src/main/res/$relPath"),
            File("app/src/main/res/$relPath"),
        ).first { it.exists() }

        val bg = readRes("drawable/ic_spendtrack_background.xml").readText()
        val fg = readRes("drawable/ic_spendtrack_foreground.xml").readText()
        val mono = readRes("drawable/ic_spendtrack_monochrome.xml").readText()
        val widgetIcon = readRes("drawable/ic_spendtrack.xml").readText()

        assertTrue(bg.contains("#161B2E"))
        assertTrue(fg.contains("#C2CEFF"))
        assertTrue(fg.contains("#161B2E"))
        assertTrue(fg.contains("836.00,540.00"))
        assertTrue(fg.contains("458.00,404.00"))
        assertTrue(mono.contains("android:fillType=\"evenOdd\""))
        assertTrue(mono.contains("836.00,540.00"))
        assertTrue(widgetIcon.contains("android:viewportWidth=\"24\""))

        listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi").forEach { density ->
            assertTrue("Missing mipmap-$density/ic_spendtrack.png", readRes("mipmap-$density/ic_spendtrack.png").length() > 0L)
            assertTrue("Missing mipmap-$density/ic_spendtrack_round.png", readRes("mipmap-$density/ic_spendtrack_round.png").length() > 0L)
        }
    }
}
