package com.spendtrack.app.notifications.island

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandPromotionAndFocusTest {
    @Test
    fun promotionExtraIsWrittenOnAndroid36EvenWhenTheFrameworkSetterIsUnavailable() {
        val versions = listOf(
            Triple(36, 3_600_000, false),
            Triple(36, 3_600_001, true),
            Triple(37, 3_700_000, true),
        )
        versions.forEach { (sdkInt, sdkIntFull, expectsSetter) ->
            val extras = mutableMapOf<String, Boolean>()
            var setterCalled = false
            assertTrue(writePromotionRequest(
                sdkInt, sdkIntFull, ResolvedIslandPath.ANDROID_LIVE_UPDATES, true, extras::put,
            ) {
                assertEquals(true, extras["android.requestPromotedOngoing"])
                setterCalled = true
            })
            assertEquals(mapOf("android.requestPromotedOngoing" to true), extras)
            assertEquals(expectsSetter, setterCalled)
        }
    }

    @Test
    fun onlyOngoingAndroidCandidatesOnSupportedVersionsRequestPromotion() {
        val android = ResolvedIslandPath.ANDROID_LIVE_UPDATES
        val unsupported = listOf(
            Triple(35, android, true),
            Triple(36, android, false),
            Triple(36, ResolvedIslandPath.HYPEROS_FOCUS, true),
            Triple(36, ResolvedIslandPath.STANDARD_FALLBACK, true),
        )
        unsupported.forEach { (sdkInt, path, ongoing) ->
            assertFalse(writePromotionRequest(
                sdkInt, sdkInt * 100_000 + 1, path, ongoing,
                { _, _ -> error("Unexpected promotion extra on $path") },
                { error("Unexpected framework setter on $path") },
            ))
        }
    }

    @Test
    fun autoOnlyTriesFocusAfterAnAndroidCandidateFailsOnHyperOs() {
        val android = ResolvedIslandPath.ANDROID_LIVE_UPDATES
        val focus = ResolvedIslandPath.HYPEROS_FOCUS
        val standard = ResolvedIslandPath.STANDARD_FALLBACK
        val eligible = IslandChannelInspection("draft_pills", 4, groupBlocked = false, appNotificationsEnabled = true)
        assertNull(eligible.promotionFailure())
        assertEquals(android, IslandRoutingPolicy.resolveAfterAndroidCheck(IslandEngineMode.AUTO, android, true, null))

        val failures = listOf(
            eligible.copy(importance = 1).promotionFailure(),
            eligible.copy(importance = 0).promotionFailure(),
            eligible.copy(importance = null).promotionFailure(),
            eligible.copy(groupBlocked = true).promotionFailure(),
            eligible.copy(appNotificationsEnabled = false).promotionFailure(),
            notificationInspection.copy(hasPromotableCharacteristics = false, promotionRequested = false).promotionFailure(),
            notificationInspection.copy(hasPromotableCharacteristics = null).promotionFailure(),
        )
        failures.forEach { failure ->
            assertEquals(focus, IslandRoutingPolicy.resolveAfterAndroidCheck(IslandEngineMode.AUTO, android, true, failure))
            assertEquals(standard, IslandRoutingPolicy.resolveAfterAndroidCheck(IslandEngineMode.AUTO, android, false, failure))
            assertEquals(standard, IslandRoutingPolicy.resolveAfterAndroidCheck(IslandEngineMode.LIVE_UPDATES_ONLY, android, true, failure))
            assertEquals(focus, IslandRoutingPolicy.resolveAfterAndroidCheck(IslandEngineMode.FORCE_HYPEROS_FOCUS, focus, true, failure))
        }
    }

    @Test
    fun focusTimeoutRoundsUpInMinutesAndReopenPreservesTheToolkitTemplate() {
        assertNull(HyperOsFocusPayload.timeoutMinutes(null))
        assertNull(HyperOsFocusPayload.timeoutMinutes(0))
        assertEquals(1L, HyperOsFocusPayload.timeoutMinutes(15_000))
        assertEquals(1L, HyperOsFocusPayload.timeoutMinutes(60_000))
        assertEquals(2L, HyperOsFocusPayload.timeoutMinutes(60_001))

        val original = Json.parseToJsonElement(toolkitJson).jsonObject
        val originalParam = original.getValue("param_v2").jsonObject
        listOf(true to "reopen", false to "close").forEach { (reopen, expected) ->
            val payload = HyperOsFocusPayload.withReopenValue(toolkitJson, reopen)
            val param = payload.getValue("param_v2").jsonObject
            assertEquals(JsonPrimitive(expected), param["reopen"])
            assertEquals(originalParam - "reopen", param - "reopen")
            assertEquals(original - "param_v2", payload - "param_v2")
        }
    }

    @Test
    fun focusValidationRequiresEveryReferencedPictureAndAction() {
        val payload = HyperOsFocusPayload.withReopenValue(toolkitJson, true)
        val picture = "miui.focus.pic_spendwise_main"
        val action = "miui.focus.action_dismiss"
        val open = "miui.focus.action_open"
        assertEquals(setOf(picture, action, open), HyperOsFocusPayload.missingResources(payload, emptySet(), emptySet()))
        assertEquals(setOf(action), HyperOsFocusPayload.missingResources(payload, setOf(picture), setOf(open)))
        assertEquals(emptySet<String>(), HyperOsFocusPayload.missingResources(payload, setOf(picture), setOf(action, open)))
    }

    @Test
    fun diagnosticRoundTripPreservesPrePostChecksAndFallback() {
        val diagnostic = IslandPostDiagnostics(
            attemptId = "test-attempt", notificationId = 700901, label = "Test Instant Pill", timestampMs = 1L,
            engineMode = IslandEngineMode.AUTO,
            attemptedPath = ResolvedIslandPath.ANDROID_LIVE_UPDATES, postedPath = ResolvedIslandPath.HYPEROS_FOCUS,
            sdkInt = 36, sdkIntFull = 3_600_000, canPostPromotedNotifications = true,
            hyperOsVersion = "OS3.0.304.0.WOLINXM", hyperOsFocusProtocol = 3, hasHyperOsFocusPermission = true,
            channel = IslandChannelInspection("draft_pills", 4, groupBlocked = false, appNotificationsEnabled = true),
            attemptedNotification = notificationInspection.copy(hasPromotableCharacteristics = false),
            fallbackNotification = notificationInspection.copy(hasPromotableCharacteristics = false, promotionRequested = false),
            androidFailure = "Android rejected the notification characteristics",
            focusPayload = HyperOsAttachmentResult(attached = true, paramJsonBytes = 320, pictureCount = 1),
            promotedOngoing = false,
        )
        val json = diagnostic.debugSummary()
        assertTrue(json.contains("\"sdk_full\": 3600000"))
        assertTrue(json.contains("\"post_FLAG_PROMOTED_ONGOING\": false"))
        assertEquals(diagnostic, Json.decodeFromString<IslandPostDiagnostics>(json))
    }

    private val notificationInspection = IslandNotificationInspection(
        hasPromotableCharacteristics = true, ongoing = true, promotionRequested = true, autoCancel = true,
        hasTitle = true, style = "Standard", hasSupportedStyle = true, colorized = false, groupSummary = false,
        customViews = false, shortCriticalTextLength = 3, actionCount = 1,
    )

    private val toolkitJson = """
        {
          "param_v2": {
            "protocol": 3,
            "business": "spendwise_test_draft",
            "ticker": "miui.focus.pic_this_is_display_text",
            "timeout": 1,
            "updatable": true,
            "reopen": true,
            "param_island": {
              "islandTimeout": 15,
              "smallIslandArea": {"picInfo": {"pic": "miui.focus.pic_spendwise_main"}},
              "bigIslandArea": {"picInfo": {"pic": "miui.focus.pic_spendwise_main"}}
            },
            "baseInfo": {"picFunction": "miui.focus.pic_spendwise_main", "actions": ["miui.focus.action_open"]},
            "textButton": [{"action": "miui.focus.action_dismiss"}]
          }
        }
    """.trimIndent()
}
