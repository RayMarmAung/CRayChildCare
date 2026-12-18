package com.cray.childcare.shared.model

enum class UsageEventKind {
    RESUMED,
    PAUSED_OR_STOPPED,
    SCREEN_OFF_OR_LOCKED,
    OTHER
}

data class UsageEventRecord(
    val kind: UsageEventKind,
    val packageName: String,
    val className: String = "",
    val timestampMs: Long = 0L
)

data class ResolvedUsageState(
    val activePackages: List<String>,
    val latestResumedTimestampMs: Long,
    val sawAnyLifecycleEvent: Boolean
)

/**
 * Pure, testable resolver for currently active foreground / split-screen / PiP user apps.
 * Combines AccessibilityService window state with component-level UsageEvents replay so:
 * - Multi-activity transitions inside the same app (ActivityA -> ActivityB, then ActivityA pauses)
 *   do NOT falsely clear the active app.
 * - Transient system overlays / permission dialogs / keyboards do NOT clear the active app.
 * - Returning to Home launcher or Settings or turning the screen off DOES clear active apps.
 * - If AccessibilityService is disconnected, newly connected without events yet, or missed a launch,
 *   UsageStatsManager seamlessly recovers the real foreground app.
 */
object ForegroundAppResolver {

    fun resolveFromUsageEvents(
        events: List<UsageEventRecord>,
        isHomeOrSettings: (String) -> Boolean,
        isReportableUserApp: (String) -> Boolean
    ): ResolvedUsageState {
        // Keyed by "packageName/className" so ActivityA pausing after ActivityB resumed
        // in the same package never removes the package from activeComponents.
        val activeComponents = linkedMapOf<String, Pair<String, Long>>()
        var sawAnyLifecycleEvent = false
        var latestResumedTs = 0L

        for (ev in events) {
            val pkg = ev.packageName
            when (ev.kind) {
                UsageEventKind.RESUMED -> {
                    sawAnyLifecycleEvent = true
                    if (isHomeOrSettings(pkg)) {
                        activeComponents.clear()
                    } else if (isReportableUserApp(pkg)) {
                        val key = "$pkg/${ev.className}"
                        activeComponents[key] = pkg to ev.timestampMs
                        if (ev.timestampMs > latestResumedTs) {
                            latestResumedTs = ev.timestampMs
                        }
                    }
                    // Transient system overlays / keyboards / self: ignore without clearing active apps.
                }
                UsageEventKind.PAUSED_OR_STOPPED -> {
                    sawAnyLifecycleEvent = true
                    if (ev.className.isNotBlank()) {
                        activeComponents.remove("$pkg/${ev.className}")
                    } else {
                        val it = activeComponents.entries.iterator()
                        while (it.hasNext()) {
                            val entry = it.next()
                            if (entry.value.first == pkg && entry.value.second < ev.timestampMs) {
                                it.remove()
                            }
                        }
                    }
                }
                UsageEventKind.SCREEN_OFF_OR_LOCKED -> {
                    sawAnyLifecycleEvent = true
                    activeComponents.clear()
                }
                UsageEventKind.OTHER -> Unit
            }
        }

        val ordered = activeComponents.values
            .sortedByDescending { it.second }
            .map { it.first }
            .distinct()
            .take(6)

        return ResolvedUsageState(
            activePackages = ordered,
            latestResumedTimestampMs = latestResumedTs,
            sawAnyLifecycleEvent = sawAnyLifecycleEvent
        )
    }

    fun mergeActivePackages(
        a11yVisibleWindows: Collection<String>,
        a11yForegroundPackage: String,
        a11yRunning: Boolean,
        a11yLastEventTimestampMs: Long,
        usageState: ResolvedUsageState?,
        isHomeOrSettings: (String) -> Boolean,
        isReportableUserApp: (String) -> Boolean
    ): List<String> {
        val pkgs = linkedSetOf<String>()
        a11yVisibleWindows.forEach { pkg ->
            if (isReportableUserApp(pkg)) pkgs.add(pkg)
        }
        if (isReportableUserApp(a11yForegroundPackage)) {
            pkgs.add(a11yForegroundPackage)
        }
        if (pkgs.isNotEmpty()) {
            return pkgs.take(6).toList()
        }

        val a11yConfirmsHomeOrSettings = a11yRunning &&
            a11yForegroundPackage.isNotBlank() &&
            isHomeOrSettings(a11yForegroundPackage)

        val usageApps = usageState?.activePackages.orEmpty()
        if (usageApps.isEmpty()) return emptyList()

        val usageNewerThanA11y = usageState != null &&
            usageState.latestResumedTimestampMs > a11yLastEventTimestampMs + 1500L

        return if (!a11yConfirmsHomeOrSettings || usageNewerThanA11y) {
            usageApps.take(6)
        } else {
            emptyList()
        }
    }
}
