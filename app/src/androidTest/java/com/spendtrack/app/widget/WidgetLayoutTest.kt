package com.spendtrack.app.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.VectorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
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
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalGlanceApi::class)
@RunWith(AndroidJUnit4::class)
class WidgetLayoutTest {
    @Test
    fun reviewDraftsCentersVisibleTextAboveTheCookieAtBothFontScales() = runBlocking {
        val draft = object : GlanceAppWidget() {
            override suspend fun provideGlance(context: Context, id: GlanceId) {
                provideContent { ReviewDraftsContent(ReviewDraftsUiState.Pending(4, 8, "Xx1017", 5000)) }
            }
        }
        for (context in configurations()) {
            for ((size, badgeDp) in listOf(DpSize(220.dp, 112.dp) to 60, DpSize(300.dp, 164.dp) to 88)) {
                render(context, draft, size) { root ->
                    val labels = assertLabels(root, setOf("Review drafts", "4", "To review", "Latest draft", "Xx1017", "₹50"))
                    val badge = root.descendants().filterIsInstance<ImageView>().single {
                        it.drawable is VectorDrawable && abs(it.width - context.px(badgeDp)) <= 1
                    }
                    val badgeBounds = root.boundsOf(badge)
                    val count = labels.getValue("4")
                    val countBounds = root.boundsOf(count)
                    val groupBounds = Rect(countBounds).apply { union(root.boundsOf(labels.getValue("To review"))) }
                    assertTrue(badgeBounds.contains(groupBounds))
                    assertNear(badgeBounds.centerX(), groupBounds.centerX())
                    assertNear(badgeBounds.centerY(), groupBounds.centerY())
                    assertEquals(widgetPalette(context).draftAmount.toArgb(), labels.getValue("₹50").currentTextColor)

                    val bitmap = root.snapshot()
                    try {
                        val palette = widgetPalette(context)
                        assertEquals(palette.badge.container.toArgb(),
                            bitmap.getPixel(badgeBounds.centerX(), badgeBounds.top + context.px(4)))
                        assertTrue("Count foreground pixels must be drawn over the cookie",
                            (countBounds.top until countBounds.bottom).any { y ->
                                (countBounds.left until countBounds.right).any { x ->
                                    bitmap.getPixel(x, y) == count.currentTextColor
                                }
                            })
                        assertEquals(palette.shell.toArgb(), bitmap.getPixel(root.width / 2, context.px(2)))
                        assertEquals(palette.draftCard.toArgb(),
                            bitmap.getPixel(root.width - context.px(36), root.height - context.px(if (badgeDp == 88) 19 else 11)))
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    @Test
    fun quickActionsTintFillsEveryCellWithEqualTenDpGutters() = runBlocking {
        val actions = QuickActionsWidget()
        for (context in configurations()) {
            for (size in listOf(DpSize(110.dp, 110.dp), DpSize(176.dp, 176.dp), DpSize(196.dp, 146.dp))) {
                render(context, actions, size) { root ->
                    val titles = setOf("Expense", "Income", "Transfer", "Owed")
                    assertLabels(root, titles)
                    val gutter = context.px(10)
                    val cellWidth = (root.width - 3 * gutter) / 2
                    val cellHeight = (root.height - 3 * gutter) / 2
                    val cells = root.descendants().filterIsInstance<ImageView>()
                        .filter { it.drawable is GradientDrawable }.map { root.boundsOf(it) }.filter {
                            abs(it.width() - cellWidth) <= 2 && abs(it.height() - cellHeight) <= 2
                        }.sortedWith(compareBy<Rect> { it.top }.thenBy { it.left }).toList()
                    assertEquals("Every tile drawable must fill its cell", 4, cells.size)

                    val palette = widgetPalette(context)
                    val tones = listOf(palette.expense, palette.income, palette.transfer, palette.owed)
                    val bitmap = root.snapshot()
                    try {
                        cells.forEachIndexed { index, cell ->
                            assertNear(gutter + index % 2 * (cellWidth + gutter), cell.left)
                            assertNear(gutter + index / 2 * (cellHeight + gutter), cell.top)
                            assertEquals(tones[index].container.toArgb(),
                                bitmap.getPixel(cell.left + cell.width() / 4, cell.top + context.px(6)))
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    @Test
    fun reviewDraftsHidesAmountAndMasksAccessibilityWhenAmountsHidden() = runBlocking {
        val draft = object : GlanceAppWidget() {
            override suspend fun provideGlance(context: Context, id: GlanceId) {
                provideContent {
                    ReviewDraftsContent(
                        ReviewDraftsUiState.Pending(
                            count = 2,
                            draftId = 9L,
                            label = "Paid ₹500 to Bob",
                            amountPaise = 50_000L,
                            amountsHidden = true,
                        ),
                    )
                }
            }
        }
        for (context in configurations()) {
            for (size in listOf(DpSize(220.dp, 112.dp), DpSize(300.dp, 164.dp))) {
                render(context, draft, size) { root ->
                    val labels = assertLabels(
                        root,
                        setOf("Review drafts", "2", "To review", "Latest draft", "Paid ₹•••• to Bob", "₹••••"),
                    )
                    val allTexts = root.descendants().filterIsInstance<TextView>().map { it.text.toString() }
                    assertTrue("Hidden amount must not appear", allTexts.none { it.contains("500") })
                    assertEquals("Amount hidden", labels.getValue("₹••••").contentDescription?.toString())
                }
            }
        }
    }

    private fun configurations(): List<Context> {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        return listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES).flatMap { night ->
            listOf(1.0f, 1.3f).map { scale ->
                target.createConfigurationContext(Configuration(target.resources.configuration).apply {
                    fontScale = scale
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
                })
            }
        }
    }

    private suspend fun render(
        context: Context,
        widget: GlanceAppWidget,
        size: DpSize,
        check: (FrameLayout) -> Unit,
    ) {
        val remoteViews = widget.compose(context, size = size)
        withContext(Dispatchers.Main) {
            val width = context.px(size.width.value.roundToInt())
            val height = context.px(size.height.value.roundToInt())
            val root = FrameLayout(context)
            root.addView(remoteViews.apply(context, root))
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, width, height)
            check(root)
        }
    }

    private fun assertLabels(root: FrameLayout, expected: Set<String>): Map<String, TextView> {
        val views = root.descendants().filterIsInstance<TextView>()
            .filter { it.text.toString() in expected }.associateBy { it.text.toString() }
        assertEquals(expected, views.keys)
        for (view in views.values) {
            val textLayout = requireNotNull(view.layout)
            assertEquals("Lines for ${view.text}", 1, textLayout.lineCount)
            assertEquals("Ellipsis for ${view.text}", 0, textLayout.getEllipsisCount(0))
            assertTrue("${view.text} falls outside the widget",
                Rect(0, 0, root.width, root.height).contains(root.boundsOf(view)))
            assertTrue("${view.text} is clipped vertically",
                textLayout.height <= view.height - view.totalPaddingTop - view.totalPaddingBottom)
        }
        return views
    }

    private fun FrameLayout.boundsOf(view: View): Rect = Rect().apply {
        view.getDrawingRect(this)
        offsetDescendantRectToMyCoords(view, this)
    }

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (index in 0 until childCount) yieldAll(getChildAt(index).descendants())
        }
    }

    private fun FrameLayout.snapshot(): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun Context.px(dp: Int): Int = (dp * resources.displayMetrics.density).roundToInt()

    private fun assertNear(expected: Int, actual: Int) {
        assertTrue("Expected $actual within 2 px of $expected", abs(expected - actual) <= 2)
    }
}
