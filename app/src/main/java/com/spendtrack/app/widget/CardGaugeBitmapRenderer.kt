package com.spendtrack.app.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.util.LruCache
import com.spendtrack.app.ui.dashboard.CreditCardUsageCalculator
import com.spendtrack.app.ui.dashboard.CreditCardUsageSummary
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders an anti-aliased semi-circular meter gauge bitmap showing credit limit usage
 * against the 30% recommended usage stop threshold.
 */
object CardGaugeBitmapRenderer {

    private data class GaugeKey(
        val summary: CreditCardUsageSummary,
        val cardSelected: Boolean,
        val isLocked: Boolean,
        val isNight: Boolean,
        val primaryColor: Int,
    )

    private val bitmaps = LruCache<GaugeKey, Bitmap>(8)

    @Synchronized
    fun render(
        context: Context,
        summary: CreditCardUsageSummary,
        cardSelected: Boolean,
        isLocked: Boolean,
    ): Bitmap {
        val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val primaryColor = resolveDynamicColor(
            context,
            resId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isNight) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
            } else 0,
            fallback = if (isNight) Color.parseColor("#A8C7FA") else Color.parseColor("#0B57D0"),
        )
        val key = GaugeKey(summary, cardSelected, isLocked, isNight, primaryColor)
        return bitmaps[key] ?: drawGauge(key).also { bitmaps.put(key, it) }
    }

    private fun drawGauge(key: GaugeKey): Bitmap {
        val (summary, cardSelected, isLocked, isNight, primaryColor) = key
        val widthPx = 440
        val heightPx = 230
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val trackColor = if (isNight) Color.parseColor("#353841") else Color.parseColor("#E3E7EF")
        val textColor = if (isNight) Color.parseColor("#E8EAED") else Color.parseColor("#1F1F1F")
        val subTextColor = if (isNight) Color.parseColor("#B0B5C0") else Color.parseColor("#5F6368")
        val warningColor = if (isNight) Color.parseColor("#FFB74D") else Color.parseColor("#C76B00")
        val dangerColor = if (isNight) Color.parseColor("#F28B82") else Color.parseColor("#C5221F")
        val stopMarkerColor = if (isNight) Color.parseColor("#FFFFFF") else Color.parseColor("#1F1F1F")
        val haloColor = if (isNight) Color.parseColor("#1F2229") else Color.parseColor("#F8FAFD")

        val activeColor = when {
            isLocked || !summary.hasConfiguredLimit -> trackColor
            summary.utilizationPercent > 75f -> dangerColor
            summary.isOverRecommended -> warningColor
            else -> primaryColor
        }

        val strokeWidth = widthPx * 0.085f
        val topMargin = widthPx * 0.105f
        val bottomMargin = heightPx * 0.14f
        val maxRadiusByWidth = (widthPx - strokeWidth) / 2f - widthPx * 0.06f
        val maxRadiusByHeight = heightPx - bottomMargin - topMargin - strokeWidth / 2f
        val radius = minOf(maxRadiusByWidth, maxRadiusByHeight)
        val centerX = widthPx / 2f
        val centerY = heightPx - bottomMargin

        val arcRect = RectF(
            centerX - radius,
            centerY - radius,
            centerX + radius,
            centerY + radius,
        )

        // 1. Background semicircle track (180 deg -> 360 deg)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            strokeCap = Paint.Cap.ROUND
            color = trackColor
        }
        canvas.drawArc(arcRect, 180f, 180f, false, trackPaint)

        // 2. 0%..30% recommended zone soft highlight (54 deg = 30% of 180 deg)
        val recSweep = 180f * CreditCardUsageCalculator.RECOMMENDED_STOP_FRACTION
        val safeBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            strokeCap = Paint.Cap.BUTT
            color = Color.argb(
                36,
                Color.red(primaryColor),
                Color.green(primaryColor),
                Color.blue(primaryColor),
            )
        }
        canvas.drawArc(arcRect, 180f, recSweep, false, safeBandPaint)

        // 3. Active utilization arc
        val clampedProgress = if (isLocked || !summary.hasConfiguredLimit) 0f else summary.progress.coerceIn(0f, 1f)
        val activeSweep = 180f * clampedProgress
        if (activeSweep > 0.5f) {
            val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                this.strokeWidth = strokeWidth
                strokeCap = Paint.Cap.ROUND
                color = activeColor
            }
            canvas.drawArc(arcRect, 180f, activeSweep, false, activePaint)
        }

        // 4. Prominent 30% Recommended Usage Stop radial tick + outer label
        val stopAngleRad = Math.toRadians(180.0 + recSweep)
        val cosStop = cos(stopAngleRad).toFloat()
        val sinStop = sin(stopAngleRad).toFloat()
        val innerTick = radius - strokeWidth * 0.72f
        val outerTick = radius + strokeWidth * 0.72f

        val tickHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = widthPx * 0.022f
            strokeCap = Paint.Cap.ROUND
            color = haloColor
        }
        canvas.drawLine(
            centerX + cosStop * innerTick,
            centerY + sinStop * innerTick,
            centerX + cosStop * outerTick,
            centerY + sinStop * outerTick,
            tickHaloPaint,
        )

        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = widthPx * 0.011f
            strokeCap = Paint.Cap.ROUND
            color = stopMarkerColor
        }
        canvas.drawLine(
            centerX + cosStop * innerTick,
            centerY + sinStop * innerTick,
            centerX + cosStop * outerTick,
            centerY + sinStop * outerTick,
            tickPaint,
        )

        val labelRadius = radius + strokeWidth * 0.96f
        val recLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subTextColor
            textSize = widthPx * 0.052f
            textAlign = Paint.Align.RIGHT
            isFakeBoldText = true
        }
        canvas.drawText(
            "30%",
            centerX + cosStop * labelRadius,
            centerY + sinStop * labelRadius,
            recLabelPaint,
        )

        // 5. Current needle indicator dot on arc
        if (!isLocked && summary.hasConfiguredLimit) {
            val pointerAngleRad = Math.toRadians(180.0 + activeSweep)
            val px = centerX + cos(pointerAngleRad).toFloat() * radius
            val py = centerY + sin(pointerAngleRad).toFloat() * radius
            val outerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = haloColor
            }
            val innerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = activeColor
            }
            canvas.drawCircle(px, py, strokeWidth * 0.34f, outerDotPaint)
            canvas.drawCircle(px, py, strokeWidth * 0.22f, innerDotPaint)
        }

        // 6. Center gauge readout inside semicircle arch
        val pctText = when {
            isLocked -> "Locked"
            !cardSelected -> "Select card"
            !summary.hasConfiguredLimit -> "No limit"
            else -> "${summary.utilizationPercentRounded}%"
        }
        val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = if (!cardSelected || !summary.hasConfiguredLimit || isLocked) widthPx * 0.095f else widthPx * 0.145f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        canvas.drawText(pctText, centerX, centerY - radius * 0.26f, pctPaint)

        val statusText = when {
            isLocked -> "Unlock app"
            !cardSelected -> "Tap to choose"
            !summary.hasConfiguredLimit -> "Set credit limit"
            summary.isOverRecommended -> "Above 30% stop"
            else -> "Within 30% limit"
        }
        val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                isLocked || !summary.hasConfiguredLimit -> subTextColor
                summary.isOverRecommended -> activeColor
                else -> subTextColor
            }
            textSize = widthPx * 0.056f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = summary.isOverRecommended && !isLocked && summary.hasConfiguredLimit
        }
        canvas.drawText(statusText, centerX, centerY - radius * 0.03f, statusPaint)

        return bitmap
    }

    private fun resolveDynamicColor(context: Context, resId: Int, fallback: Int): Int {
        if (resId == 0) return fallback
        return runCatching { context.getColor(resId) }.getOrDefault(fallback)
    }
}
