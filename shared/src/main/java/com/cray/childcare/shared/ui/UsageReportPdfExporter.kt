package com.cray.childcare.shared.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.SystemAppFilter
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

enum class UsagePeriod(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    YEARLY("Yearly")
}

enum class AdviceTone {
    REDUCE,
    KEEP,
    INCREASE,
    NEUTRAL
}

data class UsageAdvice(
    val tone: AdviceTone,
    val headline: String,
    val detail: String
)

data class UsageBarBucket(
    val label: String,
    val minutes: Int,
    val targetMinutes: Int
)

data class AppUsageSlice(
    val packageName: String,
    val appName: String,
    val seconds: Long,
    val percent: Float,
    val colorHex: Long
)

data class UsageReportData(
    val child: ChildProfile,
    val period: UsagePeriod,
    val totalMinutes: Int,
    val averageDailyMinutes: Int,
    val dailyLimitMinutes: Int,
    val activeDays: Int,
    val daysOverLimit: Int,
    val buckets: List<UsageBarBucket>,
    val appSlices: List<AppUsageSlice>,
    val advice: UsageAdvice
)

object UsageReportPdfExporter {

    private val PIE_PALETTE = listOf(
        0xFF5B4FE8L,
        0xFFFF7043L,
        0xFF00A896L,
        0xFFE91E63L,
        0xFFFFA000L,
        0xFF26A69AL
    )

    fun formatMinutes(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        val h = m / 60
        val rem = m % 60
        return when {
            h > 0 && rem > 0 -> "${h}h ${rem}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    fun buildUsageReportData(
        child: ChildProfile,
        period: UsagePeriod,
        appNameResolver: (String) -> String,
        today: LocalDate = LocalDate.now()
    ): UsageReportData {
        val todayKey = today.toString()
        val todayLiveMins = (child.effectiveUsedSecondsToday(today.toString()) / 60L).toInt()
        val limitMins = child.effectiveDailyLimitMinutes(today).coerceAtLeast(15)

        fun minutesForDate(date: LocalDate): Int {
            val k = date.toString()
            return if (k == todayKey) {
                maxOf(todayLiveMins, child.dailyHistoryMinutes[k] ?: 0)
            } else {
                child.dailyHistoryMinutes[k] ?: 0
            }
        }

        val buckets = mutableListOf<UsageBarBucket>()
        var totalMinutes = 0
        var activeDays = 0
        var daysOverLimit = 0

        when (period) {
            UsagePeriod.DAILY -> {
                val mins = minutesForDate(today)
                totalMinutes = mins
                activeDays = if (mins > 0) 1 else 0
                daysOverLimit = if (mins >= limitMins) 1 else 0
                buckets.add(UsageBarBucket("Today", mins, limitMins))
            }
            UsagePeriod.WEEKLY -> {
                for (offset in 6 downTo 0) {
                    val d = today.minusDays(offset.toLong())
                    val mins = minutesForDate(d)
                    val dayLimit = child.effectiveDailyLimitMinutes(d)
                    totalMinutes += mins
                    if (mins > 0) activeDays++
                    if (mins >= dayLimit) daysOverLimit++
                    val label = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3)
                    buckets.add(UsageBarBucket(label, mins, dayLimit))
                }
            }
            UsagePeriod.MONTHLY -> {
                // Last 4 weeks (28 days) grouped into 4 weekly buckets W1..W4
                for (weekIdx in 3 downTo 0) {
                    val endOffset = weekIdx * 7
                    val startOffset = endOffset + 6
                    var weekSum = 0
                    var weekTarget = 0
                    for (off in startOffset downTo endOffset) {
                        val d = today.minusDays(off.toLong())
                        val mins = minutesForDate(d)
                        val dayLimit = child.effectiveDailyLimitMinutes(d)
                        weekSum += mins
                        weekTarget += dayLimit
                        if (mins > 0) activeDays++
                        if (mins >= dayLimit) daysOverLimit++
                    }
                    totalMinutes += weekSum
                    val label = if (weekIdx == 0) "This Wk" else "W-${weekIdx}"
                    buckets.add(UsageBarBucket(label, weekSum, weekTarget))
                }
            }
            UsagePeriod.YEARLY -> {
                // Last 12 months ending in current month
                val currentYm = YearMonth.from(today)
                val historyByMonth = mutableMapOf<String, Int>()
                child.dailyHistoryMinutes.forEach { (dateStr, mins) ->
                    if (dateStr.length >= 7 && dateStr != todayKey) {
                        val ymKey = dateStr.substring(0, 7)
                        historyByMonth[ymKey] = (historyByMonth[ymKey] ?: 0) + mins
                    }
                }
                val todayYmKey = todayKey.substring(0, 7)
                historyByMonth[todayYmKey] = (historyByMonth[todayYmKey] ?: 0) + minutesForDate(today)

                val cutoffDateStr = currentYm.minusMonths(11).atDay(1).toString()
                child.dailyHistoryMinutes.forEach { (dateStr, mins) ->
                    if (dateStr >= cutoffDateStr && dateStr != todayKey && mins > 0) {
                        activeDays++
                        if (mins >= limitMins) daysOverLimit++
                    }
                }
                if (minutesForDate(today) > 0) {
                    activeDays++
                    if (minutesForDate(today) >= limitMins) daysOverLimit++
                }

                for (mOffset in 11 downTo 0) {
                    val ym = currentYm.minusMonths(mOffset.toLong())
                    val ymKey = ym.toString()
                    val sum = historyByMonth[ymKey] ?: 0
                    totalMinutes += sum
                    val monthLabel = ym.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3)
                    buckets.add(UsageBarBucket(monthLabel, sum, limitMins * ym.lengthOfMonth()))
                }
            }
        }

        val averageDailyMinutes = if (activeDays > 0) totalMinutes / activeDays else 0
        val advice = computeAdvice(
            period = period,
            totalMinutes = totalMinutes,
            averageDailyMinutes = averageDailyMinutes,
            dailyLimitMinutes = limitMins,
            daysOverLimit = daysOverLimit
        )

        // Build APK usage slices for pie chart across the selected period (Daily / Weekly / Monthly / Yearly)
        val rawAppsSeconds = LinkedHashMap<String, Long>()
        fun addTodayLiveApps() {
            child.effectiveTopAppsSecondsToday(today.toString()).forEach { (pkg, sec) ->
                if (sec > 0L) rawAppsSeconds[pkg] = maxOf(rawAppsSeconds[pkg] ?: 0L, sec)
            }
            child.effectivePerAppUsedSecondsToday().forEach { (pkg, sec) ->
                if (sec > 0L) rawAppsSeconds[pkg] = maxOf(rawAppsSeconds[pkg] ?: 0L, sec)
            }
        }
        val appHist = child.dailyAppHistoryMinutes ?: emptyMap()
        when (period) {
            UsagePeriod.DAILY -> addTodayLiveApps()
            UsagePeriod.WEEKLY -> {
                addTodayLiveApps()
                for (off in 1..6) {
                    val key = today.minusDays(off.toLong()).toString()
                    appHist[key]?.forEach { (pkg, mins) ->
                        rawAppsSeconds[pkg] = (rawAppsSeconds[pkg] ?: 0L) + mins * 60L
                    }
                }
            }
            UsagePeriod.MONTHLY -> {
                addTodayLiveApps()
                for (off in 1..27) {
                    val key = today.minusDays(off.toLong()).toString()
                    appHist[key]?.forEach { (pkg, mins) ->
                        rawAppsSeconds[pkg] = (rawAppsSeconds[pkg] ?: 0L) + mins * 60L
                    }
                }
            }
            UsagePeriod.YEARLY -> {
                addTodayLiveApps()
                val cutoffStr = YearMonth.from(today).minusMonths(11).atDay(1).toString()
                appHist.forEach { (dateStr, appMap) ->
                    if (dateStr >= cutoffStr && dateStr != todayKey) {
                        appMap.forEach { (pkg, mins) ->
                            rawAppsSeconds[pkg] = (rawAppsSeconds[pkg] ?: 0L) + mins * 60L
                        }
                    }
                }
            }
        }

        val userApps = rawAppsSeconds.entries
            .filterNot { (pkg, _) -> SystemAppFilter.isSystemOrNonUserPackage(pkg) }
            .sortedByDescending { it.value }

        val totalAppSecs = userApps.sumOf { it.value }.coerceAtLeast(1L)
        val top5 = userApps.take(5)
        val otherSecs = userApps.drop(5).sumOf { it.value }
        val appSlices = mutableListOf<AppUsageSlice>()
        top5.forEachIndexed { idx, (pkg, sec) ->
            appSlices.add(
                AppUsageSlice(
                    packageName = pkg,
                    appName = appNameResolver(pkg),
                    seconds = sec,
                    percent = (sec.toFloat() / totalAppSecs.toFloat()) * 100f,
                    colorHex = PIE_PALETTE[idx % PIE_PALETTE.size]
                )
            )
        }
        if (otherSecs > 0L) {
            appSlices.add(
                AppUsageSlice(
                    packageName = "other",
                    appName = "Other Apps",
                    seconds = otherSecs,
                    percent = (otherSecs.toFloat() / totalAppSecs.toFloat()) * 100f,
                    colorHex = 0xFF90A4AEL
                )
            )
        }

        return UsageReportData(
            child = child,
            period = period,
            totalMinutes = totalMinutes,
            averageDailyMinutes = averageDailyMinutes,
            dailyLimitMinutes = limitMins,
            activeDays = activeDays,
            daysOverLimit = daysOverLimit,
            buckets = buckets,
            appSlices = appSlices,
            advice = advice
        )
    }

    private fun computeAdvice(
        period: UsagePeriod,
        totalMinutes: Int,
        averageDailyMinutes: Int,
        dailyLimitMinutes: Int,
        daysOverLimit: Int
    ): UsageAdvice {
        if (totalMinutes <= 0) {
            return UsageAdvice(
                tone = AdviceTone.NEUTRAL,
                headline = "No usage recorded yet",
                detail = "Keep tracking to get personalized screen-time recommendations."
            )
        }
        val pct = ((averageDailyMinutes.toFloat() / dailyLimitMinutes.coerceAtLeast(1)) * 100f).toInt()
        val suggestReduce = pct >= 95 || (period == UsagePeriod.WEEKLY && daysOverLimit >= 3) ||
            (period == UsagePeriod.MONTHLY && daysOverLimit >= 10)
        val suggestIncrease = pct < 50

        return when {
            suggestReduce -> UsageAdvice(
                tone = AdviceTone.REDUCE,
                headline = "Reduce Screen Time",
                detail = "Avg ${formatMinutes(averageDailyMinutes)}/day ($pct% of ${formatMinutes(dailyLimitMinutes)} limit, $daysOverLimit day(s) over). Consider reducing limit by 10–15m or adding shorter breaks."
            )
            suggestIncrease -> UsageAdvice(
                tone = AdviceTone.INCREASE,
                headline = "Healthy Low Usage — Can Reward / Increase",
                detail = "Avg ${formatMinutes(averageDailyMinutes)}/day ($pct% of ${formatMinutes(dailyLimitMinutes)} limit). Great self-control! You can safely increase by +10–15m or award bonus stars."
            )
            else -> UsageAdvice(
                tone = AdviceTone.KEEP,
                headline = "Balanced Screen Time — Keep Current Limit",
                detail = "Avg ${formatMinutes(averageDailyMinutes)}/day ($pct% of ${formatMinutes(dailyLimitMinutes)} limit). Usage is well within healthy range."
            )
        }
    }

    fun exportReportToPdf(
        context: Context,
        uri: Uri,
        report: UsageReportData,
        recentLogs: List<ActivityLog>
    ): Boolean {
        return try {
            val doc = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas

            drawPdfContent(canvas, report, recentLogs)
            doc.finishPage(page)

            val out = context.contentResolver.openOutputStream(uri) ?: run {
                doc.close()
                return false
            }
            out.use { doc.writeTo(it) }
            doc.close()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun drawPdfContent(
        canvas: Canvas,
        report: UsageReportData,
        recentLogs: List<ActivityLog>
    ) {
        val margin = 36f
        val pageWidth = 595f
        val contentWidth = pageWidth - margin * 2

        val bgPaint = Paint().apply { color = Color.WHITE }
        canvas.drawRect(0f, 0f, pageWidth, 842f, bgPaint)

        // Header banner
        val headerPaint = Paint().apply { color = Color.parseColor("#5B4FE8") }
        canvas.drawRoundRect(RectF(margin, 28f, pageWidth - margin, 96f), 12f, 12f, headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E8E6FF")
            textSize = 11f
        }
        val dateStr = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()).format(Date())
        canvas.drawText("CRayChildCare — ${report.period.label} Usage Report", margin + 16f, 56f, titlePaint)
        canvas.drawText("Child: ${report.child.name}   |   Generated: $dateStr", margin + 16f, 78f, subPaint)

        var y = 112f

        // KPI Row (4 compact boxes)
        val kpis = listOf(
            "Total (${report.period.label})" to formatMinutes(report.totalMinutes),
            "Daily Avg" to formatMinutes(report.averageDailyMinutes),
            "Daily Limit" to formatMinutes(report.dailyLimitMinutes),
            "Over Limit" to "${report.daysOverLimit} day(s)"
        )
        val kpiGap = 8f
        val kpiW = (contentWidth - kpiGap * 3) / 4f
        val kpiBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5F6FA") }
        val kpiLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#616161")
            textSize = 9.5f
        }
        val kpiValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#212121")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        kpis.forEachIndexed { idx, (label, value) ->
            val left = margin + idx * (kpiW + kpiGap)
            canvas.drawRoundRect(RectF(left, y, left + kpiW, y + 48f), 8f, 8f, kpiBg)
            canvas.drawText(label, left + 10f, y + 18f, kpiLabelPaint)
            canvas.drawText(value, left + 10f, y + 38f, kpiValPaint)
        }
        y += 62f

        // Advice Banner
        val (advBgHex, advTextHex) = when (report.advice.tone) {
            AdviceTone.REDUCE -> "#FFEBEE" to "#B71C1C"
            AdviceTone.INCREASE -> "#E3F2FD" to "#0D47A1"
            AdviceTone.KEEP -> "#E8F5E9" to "#1B5E20"
            AdviceTone.NEUTRAL -> "#F5F5F5" to "#424242"
        }
        val advBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(advBgHex) }
        canvas.drawRoundRect(RectF(margin, y, pageWidth - margin, y + 52f), 8f, 8f, advBgPaint)
        val advHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(advTextHex)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val advBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(advTextHex)
            textSize = 9.5f
        }
        canvas.drawText("Advice: ${report.advice.headline}", margin + 12f, y + 20f, advHeadPaint)
        drawWrappedText(canvas, report.advice.detail, margin + 12f, y + 36f, contentWidth - 24f, 12f, advBodyPaint)
        y += 68f

        // Usage Bar Chart
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#212121")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("${report.period.label} Screen Time Breakdown", margin, y, sectionPaint)
        y += 10f

        val chartHeight = 125f
        val chartBottom = y + chartHeight
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E0E0E0")
            strokeWidth = 1f
        }
        canvas.drawLine(margin, chartBottom, pageWidth - margin, chartBottom, axisPaint)

        val maxBucketVal = (report.buckets.maxOfOrNull { it.minutes } ?: 60)
            .coerceAtLeast(report.dailyLimitMinutes)
            .coerceAtLeast(30)
        val count = report.buckets.size.coerceAtLeast(1)
        val slotW = contentWidth / count
        val barW = (slotW * 0.52f).coerceIn(14f, 38f)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#616161")
            textSize = 8.5f
            textAlign = Paint.Align.CENTER
        }
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        report.buckets.forEachIndexed { idx, bucket ->
            val cx = margin + slotW * idx + slotW / 2f
            val frac = (bucket.minutes.toFloat() / maxBucketVal.toFloat()).coerceIn(0.04f, 1f)
            val bh = (chartHeight - 24f) * frac
            val over = bucket.minutes >= bucket.targetMinutes && bucket.targetMinutes > 0
            barPaint.color = if (over) Color.parseColor("#E53935") else Color.parseColor("#5B4FE8")
            canvas.drawRoundRect(
                RectF(cx - barW / 2f, chartBottom - bh, cx + barW / 2f, chartBottom),
                4f, 4f, barPaint
            )
            canvas.drawText(formatMinutes(bucket.minutes), cx, chartBottom - bh - 4f, labelPaint)
            canvas.drawText(bucket.label, cx, chartBottom + 13f, labelPaint)
        }
        y = chartBottom + 32f

        // APK Usage Pie Chart + Legend
        canvas.drawText("App Usage Breakdown (Pie Chart)", margin, y, sectionPaint)
        y += 12f

        if (report.appSlices.isEmpty()) {
            canvas.drawText("No user app usage recorded today yet.", margin, y + 16f, kpiLabelPaint)
            y += 34f
        } else {
            val pieDiameter = 126f
            val pieRect = RectF(margin + 8f, y, margin + 8f + pieDiameter, y + pieDiameter)
            var startAngle = -90f
            val slicePaint = Paint(Paint.ANTI_ALIAS_FLAG)
            report.appSlices.forEach { slice ->
                val sweep = (slice.percent / 100f) * 360f
                slicePaint.color = slice.colorHex.toInt()
                canvas.drawArc(pieRect, startAngle, sweep, true, slicePaint)
                startAngle += sweep
            }
            // Donut hole
            val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            canvas.drawCircle(pieRect.centerX(), pieRect.centerY(), pieDiameter * 0.27f, holePaint)
            val centerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#212121")
                textSize = 10f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(formatMinutes(report.totalMinutes), pieRect.centerX(), pieRect.centerY() + 4f, centerTextPaint)

            // Legend on right side
            val legendX = margin + pieDiameter + 28f
            var ly = y + 14f
            val legendPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#212121")
                textSize = 10f
            }
            report.appSlices.forEach { slice ->
                slicePaint.color = slice.colorHex.toInt()
                canvas.drawRoundRect(RectF(legendX, ly - 9f, legendX + 10f, ly + 1f), 2f, 2f, slicePaint)
                val mins = (slice.seconds / 60L).coerceAtLeast(1L)
                val pctInt = slice.percent.toInt().coerceAtLeast(1)
                canvas.drawText("${slice.appName} — ${mins}m ($pctInt%)", legendX + 16f, ly, legendPaint)
                ly += 19f
            }
            y += pieDiameter + 24f
        }

        // Recent Activity Logs
        val childLogs = recentLogs
            .filter { it.childId == null || it.childId == report.child.id || it.childName == report.child.name }
            .take(8)
        if (childLogs.isNotEmpty() && y < 740f) {
            canvas.drawText("Recent Activity Events", margin, y, sectionPaint)
            y += 14f
            val logFmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
            val logPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#424242")
                textSize = 9.5f
            }
            childLogs.forEach { log ->
                if (y < 810f) {
                    val line = "• [${logFmt.format(Date(log.timestamp))}] ${log.message}"
                    canvas.drawText(line.take(92), margin, y, logPaint)
                    y += 14f
                }
            }
        }
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        startY: Float,
        maxWidth: Float,
        lineHeight: Float,
        paint: Paint
    ) {
        val words = text.split(" ")
        var line = StringBuilder()
        var y = startY
        for (word in words) {
            val test = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(test) > maxWidth && line.isNotEmpty()) {
                canvas.drawText(line.toString(), x, y, paint)
                line = StringBuilder(word)
                y += lineHeight
            } else {
                line = StringBuilder(test)
            }
        }
        if (line.isNotEmpty()) {
            canvas.drawText(line.toString(), x, y, paint)
        }
    }
}
