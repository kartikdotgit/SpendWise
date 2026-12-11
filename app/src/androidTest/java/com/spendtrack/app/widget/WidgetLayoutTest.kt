package com.spendtrack.app.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@OptIn(ExperimentalGlanceApi::class)
@RunWith(AndroidJUnit4::class)
class WidgetLayoutTest {
    @Test
    fun compactAndExpandedWidgetsKeepTheirLabelsVisibleAtLargeFontScale() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val context = target.createConfigurationContext(Configuration(target.resources.configuration).apply {
                fontScale = 1.3f
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            })
            val draft = object : GlanceAppWidget() {
                override suspend fun provideGlance(context: Context, id: GlanceId) {
                    provideContent { ReviewDraftsContent(ReviewDraftsUiState.Pending(2, 8, "Xx1017", 100)) }
                }
            }
            val draftLabels = setOf("Review drafts", "2", "To review", "Latest draft", "Xx1017", "₹1")
            assertLabels(context, draft, DpSize(220.dp, 112.dp), draftLabels)
            assertLabels(context, draft, DpSize(300.dp, 164.dp), draftLabels)

            val actions = QuickActionsWidget()
            val actionsLabels = setOf("Expense", "Income", "Transfer", "Owed")
            assertLabels(context, actions, DpSize(110.dp, 110.dp), actionsLabels)
            assertLabels(context, actions, DpSize(176.dp, 176.dp), actionsLabels)
        }
    }

    private suspend fun assertLabels(context: Context, widget: GlanceAppWidget, size: DpSize, labels: Set<String>) {
        val remoteViews = widget.compose(context, size = size)
        withContext(Dispatchers.Main) {
            val density = context.resources.displayMetrics.density
            val width = (size.width.value * density).roundToInt()
            val height = (size.height.value * density).roundToInt()
            val root = FrameLayout(context)
            root.addView(remoteViews.apply(context, root))
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, width, height)
            val views = root.textViews().filter { it.text.toString() in labels }.toList()
            assertEquals(labels, views.mapTo(mutableSetOf()) { it.text.toString() })
            for (view in views) {
                val textLayout = requireNotNull(view.layout)
                assertEquals("Lines for ${view.text} at $size", 1, textLayout.lineCount)
                assertEquals("Ellipsis for ${view.text} at $size", 0, textLayout.getEllipsisCount(0))
                val bounds = Rect()
                view.getDrawingRect(bounds)
                root.offsetDescendantRectToMyCoords(view, bounds)
                assertTrue("${view.text} falls outside $size", Rect(0, 0, width, height).contains(bounds))
                assertTrue("${view.text} is clipped vertically at $size",
                    textLayout.height <= view.height - view.totalPaddingTop - view.totalPaddingBottom)
            }
        }
    }

    private fun View.textViews(): Sequence<TextView> = sequence {
        if (this@textViews is TextView) yield(this@textViews)
        if (this@textViews is ViewGroup) {
            for (index in 0 until childCount) yieldAll(getChildAt(index).textViews())
        }
    }
}
