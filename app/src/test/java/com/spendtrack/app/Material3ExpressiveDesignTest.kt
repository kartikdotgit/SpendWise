package com.spendtrack.app

import com.spendtrack.app.ui.TOP_LEVEL_PAGER_ROUTE
import com.spendtrack.app.ui.isTopLevelTabRoute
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

/**
 * Verifies that Material 3 Expressive theme tokens, motion scheme, shape ramp,
 * and shared expressive UI primitives are wired consistently across app screens.
 */
class Material3ExpressiveDesignTest {

    private fun readMainSource(relativePath: String): String {
        val candidates = listOf(
            File("src/main/java/com/spendtrack/app/$relativePath"),
            File("app/src/main/java/com/spendtrack/app/$relativePath")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("$relativePath must exist", file)
        return file!!.readText()
    }

    @Test
    fun testThemeUsesExpressiveMotionAndShapes() {
        val theme = readMainSource("ui/theme/Theme.kt")
        assertTrue(theme.contains("MaterialExpressiveTheme("))
        assertTrue(theme.contains("MotionScheme.expressive()"))
        assertTrue(theme.contains("SpendTrackExpressiveShapes"))
        assertTrue(theme.contains("extraExtraLarge ="))
    }

    @Test
    fun testExpressivePrimitivesDefineM3ExpressiveApis() {
        val components = readMainSource("ui/components/ExpressiveComponents.kt")
        assertTrue(components.contains("ButtonGroupDefaults.ConnectedSpaceBetween"))
        assertTrue(components.contains("FilledTonalToggleButton"))
        assertTrue(components.contains("LinearWavyProgressIndicator"))
        assertTrue(components.contains("MaterialShapes."))
        assertTrue(components.contains("ButtonDefaults.shapes()"))
        assertTrue(components.contains("IconButtonDefaults.shapes()"))
    }

    @Test
    fun testAllPrimaryScreensUseExpressiveComponents() {
        val app = listOf(
            "ui/SpendTrackApp.kt",
            "ui/screens/DashboardScreen.kt",
            "ui/screens/SpendingScreen.kt",
            "ui/screens/LedgerAndLoansScreens.kt",
            "ui/screens/AccountsCategoriesBudgetsScreens.kt",
            "ui/screens/SettingsHomeScreen.kt",
            "ui/screens/CardPaymentScreen.kt",
        ).joinToString("\n", transform = ::readMainSource)
        val dashboardCards = readMainSource("ui/dashboard/DashboardComponents.kt")
        val addTx = readMainSource("ui/transactions/AddTransactionScreen.kt")
        val fd = readMainSource("ui/fd/FixedDepositsScreen.kt")
        val recurring = readMainSource("ui/recurring/RecurringTransactionsScreen.kt")
        val selector = readMainSource("ui/recurring/RecurrenceFrequencySelector.kt")
        val importer = readMainSource("importer/ui/ImportScreen.kt")
        val dialogs = readMainSource("ui/spending/DateFilterDialogs.kt")

        assertTrue(app.contains("ExpressiveScreenHeader("))
        assertTrue(app.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(app.contains("ExpressiveWavyProgressBar("))
        assertTrue(app.contains("ExpressiveEmptyStateCard("))

        assertTrue(dashboardCards.contains("ExpressiveWavyProgressBar("))
        assertTrue(dashboardCards.contains("ExpressiveEmptyStateCard("))

        assertTrue(addTx.contains("ExpressiveScreenHeader("))
        assertTrue(addTx.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(addTx.contains("ExpressiveSelectionField("))

        assertTrue(fd.contains("ExpressiveScreenHeader("))
        assertTrue(fd.contains("ExpressiveConnectedButtonGroup("))

        assertTrue(recurring.contains("ExpressiveScreenHeader("))
        assertTrue(recurring.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(selector.contains("ExpressiveConnectedButtonGroup("))

        assertTrue(importer.contains("ContainedLoadingIndicator("))
        assertTrue(importer.contains("ExpressiveConnectedButtonGroup("))
        assertTrue(importer.contains("ExpressiveTonalIconBadge("))

        assertTrue(dialogs.contains("ExpressiveDateButton("))
        assertTrue(dialogs.contains("extraExtraLarge"))
    }

    @Test
    fun testDesignEngineeringMotionAndSettingsAesthetics() {
        val motion = readMainSource("ui/animation/SpendTrackMotion.kt")
        val app = readMainSource("ui/screens/SettingsHomeScreen.kt")

        assertTrue(motion.contains("graphicsLayer"))
        assertTrue(motion.contains("ScaleRow"))
        assertTrue(motion.contains("ScaleButton"))
        assertTrue(motion.contains("ScaleIcon"))

        assertTrue(app.contains("expressiveSegmentShape("))
        assertTrue(app.contains("ExpressiveCountBadge("))
        assertTrue(app.contains("ExpressiveSettingsRow(") && app.contains("icon = Icons.Outlined.Palette"))
    }

    @Test
    fun testWidgetsUseExpressiveUiRealProgressBarsAndAtLeastThreeTopBudgets() {
        val widget = readMainSource("widget/SpendTrackWidget.kt")
        val quickWidget = readMainSource("widget/SpendTrackQuickActionWidget.kt")
        val provider = readMainSource("widget/WidgetDataProvider.kt")

        assertTrue(widget.contains("cornerRadius(28.dp)"))
        assertTrue(widget.contains("LinearProgressIndicator("))
        assertTrue(widget.contains("ColorFilter.tint("))
        assertEquals(3, Regex("ColorFilter\\.tint\\(GlanceTheme\\.colors\\.onPrimaryContainer\\)").findAll(widget).count())
        assertTrue(widget.contains("resolvedTopBudgets().take(3)"))
        assertTrue(widget.contains("val maxBudgets = if (isExpanded) 4 else 3"))
        assertFalse(widget.contains("text = \"+ Add\""))

        assertTrue(quickWidget.contains("cornerRadius(28.dp)"))
        assertTrue(quickWidget.contains("QuickActionPill("))
        assertTrue(quickWidget.contains("ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer)"))

        assertTrue(provider.contains("limit = 4"))
    }

    @Test
    fun testGeminiQuickCaptureWidgetLayoutAndRegistration() {
        val geminiWidget = readMainSource("widget/SpendTrackGeminiActionWidget.kt")
        val updater = readMainSource("widget/SpendTrackWidgetUpdater.kt")

        assertTrue(geminiWidget.contains("cornerRadius(28.dp)"))
        assertTrue(geminiWidget.contains("cornerRadius(36.dp)"))
        assertTrue(geminiWidget.contains("heroPillHeight"))
        assertTrue(geminiWidget.contains("wrapContentHeight()"))
        assertTrue(geminiWidget.contains("Alignment.Center"))
        assertTrue(geminiWidget.contains("outerPadding"))
        assertFalse(geminiWidget.contains("ic_spendtrack"))
        assertFalse(geminiWidget.contains("ic_widget_add"))
        assertTrue(geminiWidget.contains("ic_widget_expense"))
        assertTrue(geminiWidget.contains("\"Add Expense\""))
        assertTrue(geminiWidget.contains("QuickActionPill("))
        assertTrue(geminiWidget.contains("label = \"Income\""))
        assertTrue(geminiWidget.contains("label = \"Transfer\""))
        assertTrue(geminiWidget.contains("action = \"add_expense\""))
        assertTrue(geminiWidget.contains("action = \"add_income\""))
        assertTrue(geminiWidget.contains("action = \"add_transfer\""))
        assertTrue(geminiWidget.contains("ColorFilter.tint("))

        assertTrue(updater.contains("SpendTrackGeminiActionWidget().updateAll"))
        assertTrue(updater.contains("SpendTrackAllCardsGaugeWidget().updateAll"))
        assertTrue(updater.contains("SpendTrackCardGaugeWidget().updateAll"))

        val manifestCandidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        val manifest = manifestCandidates.first { it.exists() }.readText()
        assertTrue(manifest.contains("SpendTrackGeminiActionWidgetReceiver"))
        assertTrue(manifest.contains("spendtrack_gemini_action_widget_info"))
        assertTrue(manifest.contains("SpendTrackAllCardsGaugeWidgetReceiver"))
        assertTrue(manifest.contains("spendtrack_all_cards_gauge_widget_info"))
        assertTrue(manifest.contains("SpendTrackCardGaugeWidgetReceiver"))
        assertTrue(manifest.contains("spendtrack_card_gauge_widget_info"))
        assertTrue(manifest.contains("CardWidgetConfigActivity"))
    }

    @Test
    fun testCreditCardMeterGaugeWidgetsStructure() {
        val allWidget = readMainSource("widget/SpendTrackAllCardsGaugeWidget.kt")
        val specificWidget = readMainSource("widget/SpendTrackCardGaugeWidget.kt")
        val renderer = readMainSource("widget/CardGaugeBitmapRenderer.kt")
        val config = readMainSource("widget/CardWidgetConfigActivity.kt")

        assertTrue(allWidget.contains("CardGaugeBitmapRenderer.render"))
        assertTrue(allWidget.contains("All Credit Cards"))
        assertTrue(specificWidget.contains("CardWidgetPreferences.getSelectedCardId"))
        assertTrue(specificWidget.contains("CardWidgetConfigActivity::class.java"))
        assertTrue(renderer.contains("RECOMMENDED_STOP_FRACTION"))
        assertTrue(renderer.contains("\"30%\""))
        assertTrue(config.contains("Choose Credit Card"))
    }

    @Test
    fun testAnimationCraftStandardsAndReducedMotion() {
        val motion = readMainSource("ui/animation/SpendTrackMotion.kt")
        val app = readMainSource("ui/SpendTrackApp.kt")
        val card = readMainSource("ui/charts/SpendingAnalyticsCard.kt")
        val components = readMainSource("ui/components/ExpressiveComponents.kt")
        val importer = readMainSource("importer/ui/ImportScreen.kt")
        val addTx = readMainSource("ui/transactions/AddTransactionScreen.kt")
        val drafts = readMainSource("ui/notifications/NotificationDraftScreens.kt")

        // Motion helpers enforce reduced-motion opacity fades, unified curves, asymmetric timing
        assertTrue(motion.contains("reducedFadeTransition()"))
        assertTrue(motion.contains("DurationExit = 80"))
        assertTrue(motion.contains("expandEnter(reducedMotion"))
        assertTrue(motion.contains("expandExit(reducedMotion"))
        assertTrue(motion.contains("sizeSpec(reducedMotion"))
        assertTrue(motion.contains("val reducedMotion = rememberReducedMotionEnabled()"))

        // Navigation, overlays, skeletons, and forms respect reduced motion without harsh 0ms snaps or stacked layout/bounce
        assertFalse(app.contains("TabIconScale"))
        assertFalse(app.contains("BillPagerDotWidth"))
        assertFalse(app.contains("HeroTileRadius"))
        assertFalse(app.contains("FdBannerRadius"))
        assertFalse(app.contains("UtilityTileRadius"))
        assertFalse(app.contains("DataCardCorner"))
        assertFalse(app.contains("targetScale = 0.90f"))
        assertTrue(app.contains("overlayTransition("))
        assertTrue(app.contains("reducedMotion = reducedMotion"))
        assertTrue(app.contains("routeTransition(initialState, targetState, reducedMotion, orderedRoutes)"))
        assertTrue(app.contains("dampingRatio = 0.90f, stiffness = 600f"))

        assertFalse(card.contains("targetScale = 0.92f"))
        assertFalse(card.contains("EnterTransition.None togetherWith ExitTransition.None"))
        assertTrue(card.contains("numberTransition(reducedMotion)"))
        assertTrue(card.contains("!reducedMotion && ChartAnimationState.shouldAnimate(\"SpendingExpensesChart\")"))

        assertTrue(components.contains("if (reducedMotion) snap()"))
        assertTrue(components.contains("waveSpeed = if (reducedMotion) 0.dp else 12.dp"))
        assertTrue(importer.contains("SpendTrackMotion.reducedFadeTransition()"))
        assertTrue(addTx.contains("SpendTrackMotion.sizeSpec(reducedMotion)"))
        assertTrue(addTx.contains("SpendTrackMotion.expandEnter(reducedMotion)"))
        assertTrue(drafts.contains("SpendTrackMotion.sizeSpec(reducedMotion)"))
        assertTrue(drafts.contains("SpendTrackMotion.expandEnter(reducedMotion)"))
    }

    @Test
    fun testSwipeableTopLevelPagerNavigationAndModalGuard() {
        assertEquals(listOf("home", "spending", "loans_owed"), topLevelDestinations.map { it.route })
        assertEquals(0, topLevelIndexForRoute("home"))
        assertEquals(1, topLevelIndexForRoute("spending"))
        assertEquals(2, topLevelIndexForRoute("loans_owed"))
        assertNull(topLevelIndexForRoute("accounts"))
        assertNull(topLevelIndexForRoute("settings"))
        assertEquals("home", topLevelRouteForIndex(0))
        assertEquals("spending", topLevelRouteForIndex(1))
        assertEquals("loans_owed", topLevelRouteForIndex(2))
        assertEquals("home", topLevelRouteForIndex(-1))
        assertEquals("loans_owed", topLevelRouteForIndex(99))
        assertTrue(isTopLevelTabRoute("home"))
        assertTrue(isTopLevelTabRoute("spending"))
        assertTrue(isTopLevelTabRoute("loans_owed"))
        assertFalse(isTopLevelTabRoute("settings"))
        assertFalse(isTopLevelTabRoute("accounts"))

        val app = readMainSource("ui/SpendTrackApp.kt")
        assertTrue(app.contains(TOP_LEVEL_PAGER_ROUTE) || app.contains("TOP_LEVEL_PAGER_ROUTE"))
        assertTrue(app.contains("pageCount = { activeNavDestinations.size }"))
        assertTrue(app.contains("beyondViewportPageCount = 1"))
        assertTrue(app.contains("topLevelPagerState.animateScrollToPage("))
        assertTrue(app.contains("userScrollEnabled = canSwipeTabs"))
        assertTrue(app.contains("!dashboardModalOpen"))
        assertTrue(app.contains("!spendingModalOpen"))
        assertTrue(app.contains("!ledgerModalOpen"))
    }

    @Test
    fun testProfileAndAuthScreensUseExpressiveComponentsAndOverlays() {
        val profile = readMainSource("ui/profile/ProfileScreen.kt")
        val settings = readMainSource("ui/screens/SettingsHomeScreen.kt")
        val login = readMainSource("ui/auth/LoginScreen.kt")
        val signUp = readMainSource("ui/auth/SignUpScreen.kt")
        val otp = readMainSource("ui/auth/EmailOtpScreen.kt")
        val app = readMainSource("ui/SpendTrackApp.kt")

        assertTrue(profile.contains("ExpressiveScreenHeader("))
        assertTrue(profile.contains("ExpressiveSwitch("))
        assertTrue(profile.contains("MaterialShapes.Cookie12Sided"))
        assertTrue(profile.contains("Account & Privacy"))
        assertFalse(profile.contains("Security & Privacy"))
        assertFalse(profile.contains("Data & Backups"))

        assertTrue(settings.contains("Tier 1 — Identity Header"))
        assertTrue(settings.contains("Tier 2 — Integrated Sync & Action Strip"))
        assertTrue(settings.contains("leadingLabel = \"Import\""))
        assertFalse(settings.contains("CloudSyncSettingsSection("))

        assertTrue(login.contains("ExpressiveAuthTextField("))
        assertTrue(login.contains("MaterialShapes.Cookie9Sided"))
        assertTrue(signUp.contains("ExpressiveWavyProgressBar("))
        assertTrue(signUp.contains("ExpressiveAuthTextField("))
        assertTrue(otp.contains("ExpressiveWavyProgressBar("))
        assertTrue(otp.contains("ExpressiveOtpInputRow("))
        assertTrue(otp.contains("MaterialShapes.Cookie12Sided"))

        assertTrue(app.contains("Overlay.PROFILE"))
        assertTrue(app.contains("Overlay.AUTH_LOGIN"))
        assertTrue(app.contains("Overlay.AUTH_SIGN_UP"))
        assertTrue(app.contains("Overlay.AUTH_EMAIL_OTP"))
    }
}
