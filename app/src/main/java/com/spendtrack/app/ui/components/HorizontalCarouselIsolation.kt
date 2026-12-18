package com.spendtrack.app.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

private object HorizontalCarouselNestedScrollIsolation : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = Offset(x = available.x, y = 0f)

    override suspend fun onPostFling(
        consumed: Velocity,
        available: Velocity,
    ): Velocity = Velocity(x = available.x, y = 0f)
}

/**
 * Prevents horizontal drag/fling gestures originating inside a child carousel from propagating
 * into an ancestor pager (including at boundaries, on single-item carousels, or across diagonal
 * reversals), while preserving vertical parent scrolling, child card clicks, and RTL behavior.
 */
internal fun Modifier.isolateHorizontalCarouselGestures(): Modifier =
    this
        .nestedScroll(HorizontalCarouselNestedScrollIsolation)
        .pointerInput(Unit) {
            val touchSlop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                var trackedId: PointerId = down.id
                var lastPosition: Offset = down.position
                var totalDx = 0f
                var totalDy = 0f
                // 0 = undecided, 1 = horizontal locked by child carousel, 2 = vertical yielded to parent
                var lockedAxis = 0

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val changes = event.changes
                    var primaryChange: PointerInputChange? = null
                    var firstPressed: PointerInputChange? = null
                    for (i in changes.indices) {
                        val candidate = changes[i]
                        if (candidate.pressed) {
                            if (firstPressed == null) firstPressed = candidate
                            if (candidate.id == trackedId) primaryChange = candidate
                        }
                    }

                    val activeChange = primaryChange ?: firstPressed
                    if (activeChange == null) {
                        if (lockedAxis == 1) {
                            for (i in changes.indices) {
                                changes[i].consume()
                            }
                        }
                        break
                    }

                    val prevPos = if (activeChange.id == trackedId) {
                        lastPosition
                    } else {
                        trackedId = activeChange.id
                        activeChange.previousPosition
                    }
                    val stepDx = activeChange.position.x - prevPos.x
                    val stepDy = activeChange.position.y - prevPos.y
                    lastPosition = activeChange.position

                    totalDx += stepDx
                    totalDy += stepDy

                    if (lockedAxis == 0) {
                        val absDx = abs(totalDx)
                        val absDy = abs(totalDy)
                        if (absDx > touchSlop || absDy > touchSlop) {
                            lockedAxis = if (absDx > absDy * 1.15f) 1 else 2
                        }
                    }

                    if (lockedAxis == 1) {
                        for (i in changes.indices) {
                            changes[i].consume()
                        }
                    }
                }
            }
        }
