package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.trip.TripReportData

/**
 * Exports the "Trip report" list widget when the engine is turned off.
 *
 * The report is taken from [CanDataRepository.tripReportData] and is written to the regular
 * DCL logs directory (`Download/DCLlogs`) with the `PeterCockroaches` file prefix. Export only
 * happens when a trip-report widget is actually placed on a desktop page or in the top shade.
 */
internal object LauncherTripReportExport {
    private const val TAG = "TripReportExport"
    private const val FILE_PREFIX = "PeterCockroaches"
    private const val REPORT_FILE_DATE_PATTERN = "yyyyMMdd_HHmmss"

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun onEngineStopped(context: Context) {
        val appCtx = context.applicationContext
        val report = CanDataRepository.tripReportData.value
        if (report.startTimeMs <= 0L) return
        val widgets = activeTripReportWidgets(appCtx)
        if (widgets.isEmpty()) return

        val text = buildTripReportExportText(appCtx, report, widgets.first())
        val timestampMs = report.endTimeMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val stamp = SimpleDateFormat(REPORT_FILE_DATE_PATTERN, Locale.US).format(Date(timestampMs))

        ioScope.launch {
            runCatching {
                val dir = DclLogRecorder.getLogsDirectory(appCtx)
                if (!dir.exists()) dir.mkdirs()
                val file = uniqueReportFile(dir, "${FILE_PREFIX}_${stamp}")
                file.writeText(text, Charsets.UTF_8)
                Log.i(TAG, "Trip report saved: ${file.absolutePath} bytes=${file.length()}")
            }.onFailure { err ->
                Log.w(TAG, "Failed to save trip report: ${err.message}", err)
            }
        }
    }

    private fun uniqueReportFile(dir: File, baseName: String): File {
        var candidate = File(dir, "$baseName.txt")
        var suffix = 2
        while (candidate.exists()) {
            candidate = File(dir, "${baseName}_$suffix.txt")
            suffix += 1
        }
        return candidate
    }

    internal fun activeTripReportWidgets(context: Context): List<CustomWidgetSpec> {
        val specs = LauncherCustomWidgetStore.loadWidgets(context).associateBy { it.id }
        val usedWidgetIds = linkedSetOf<String>()
        LauncherHomeStore.loadAllPagesItems(context)
            .filterIsInstance<LauncherHomeItem.CustomWidget>()
            .forEach { usedWidgetIds += it.widgetId }
        LauncherTopShadeConfigStore.getTiles(context)
            .filter { it.type == TopShadeTileType.CUSTOM_WIDGET }
            .forEach { tile ->
                LauncherCustomWidgetStore.widgetIdFromTopShadeActionKey(tile.actionKey)
                    ?.let { usedWidgetIds += it }
            }
        return usedWidgetIds.mapNotNull { specs[it] }.filter(::isTripReportWidget)
    }

    internal fun isTripReportWidget(spec: CustomWidgetSpec): Boolean =
        spec.kind == CustomWidgetKind.LIST &&
            spec.blocks.any { it.type == CustomWidgetBlockType.METRIC && it.key in TRIP_REPORT_METRIC_KEYS }

    private fun buildTripReportExportText(
        context: Context,
        report: TripReportData,
        widget: CustomWidgetSpec,
    ): String = buildString {
        // The first line repeats the trip start date/time as the trip's readable title,
        // matching the layout of the on-screen report.
        append(formatTripReportDateTime(report.startTimeMs)).append('\n')
        widget.blocks.forEach { block ->
            if (block.type != CustomWidgetBlockType.METRIC || block.key !in TRIP_REPORT_METRIC_KEYS) {
                return@forEach
            }
            val titleRes = CustomWidgetMetricCatalog.find(block.key)?.titleRes ?: return@forEach
            val label = block.customLabel.ifBlank { context.getString(titleRes) }
            val value = formatTripReportMetric(context, block.key, report) ?: "--"
            append(label).append(' ').append(value).append('\n')
        }
    }
}
