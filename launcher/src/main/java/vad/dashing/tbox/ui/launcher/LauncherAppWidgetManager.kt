package vad.dashing.tbox.ui.launcher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import vad.dashing.tbox.LauncherSafeMode
import vad.dashing.tbox.R
import kotlin.math.ceil

private const val APP_WIDGET_HOST_ID = 0x44434C57 // "DCLW"

internal data class InstalledAppWidgetEntry(
    val providerInfo: AppWidgetProviderInfo,
    val appLabel: String,
    val widgetLabel: String,
    val packageName: String,
    val className: String,
    val minWidthDp: Int,
    val minHeightDp: Int,
)

internal object LauncherAppWidgetManager {
    private const val TAG = "LauncherAppWidgetMgr"

    @Volatile
    private var hostInstance: AppWidgetHost? = null

    @Volatile
    private var isListening = false

    @Volatile
    private var pendingBindCallback: ((appWidgetId: Int?) -> Unit)? = null

    private fun host(context: Context): AppWidgetHost {
        return hostInstance ?: synchronized(this) {
            hostInstance ?: AppWidgetHost(context.applicationContext, APP_WIDGET_HOST_ID).also {
                hostInstance = it
            }
        }
    }

    fun startListening(context: Context) {
        if (LauncherSafeMode.isActive) return
        if (isListening) return
        runCatching {
            host(context).startListening()
            isListening = true
        }.onFailure { err ->
            Log.w(TAG, "AppWidgetHost.startListening failed", err)
        }
    }

    fun stopListening(context: Context) {
        if (!isListening) return
        runCatching {
            host(context).stopListening()
        }.onFailure { err ->
            Log.w(TAG, "AppWidgetHost.stopListening failed", err)
        }
        isListening = false
    }

    fun deleteAppWidgetId(context: Context, appWidgetId: Int) {
        if (appWidgetId <= 0) return
        runCatching {
            host(context).deleteAppWidgetId(appWidgetId)
        }.onFailure { err ->
            Log.w(TAG, "deleteAppWidgetId($appWidgetId) failed", err)
        }
    }

    fun getInstalledProviders(context: Context): List<InstalledAppWidgetEntry> {
        val appCtx = context.applicationContext
        val awm = runCatching { AppWidgetManager.getInstance(appCtx) }.getOrNull() ?: return emptyList()
        val pm = appCtx.packageManager
        val density = appCtx.resources.displayMetrics.density.coerceAtLeast(1f)
        val raw = runCatching { awm.installedProviders }.getOrDefault(emptyList())
        return raw.mapNotNull { info ->
            val component = info.provider ?: return@mapNotNull null
            val pkg = component.packageName
            val appLabel = runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(pkg)
            val widgetLabel = runCatching {
                info.loadLabel(pm)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: appLabel
            val minW = ceil(info.minWidth / density).toInt().coerceAtLeast(40)
            val minH = ceil(info.minHeight / density).toInt().coerceAtLeast(40)
            InstalledAppWidgetEntry(
                providerInfo = info,
                appLabel = appLabel,
                widgetLabel = widgetLabel,
                packageName = pkg,
                className = component.className,
                minWidthDp = minW,
                minHeightDp = minH,
            )
        }.sortedWith(compareBy({ it.appLabel.lowercase() }, { it.widgetLabel.lowercase() }))
    }

    fun loadPreviewDrawable(context: Context, info: AppWidgetProviderInfo): Drawable? {
        val densityDpi = context.resources.displayMetrics.densityDpi
        return runCatching {
            info.loadPreviewImage(context, densityDpi) ?: info.loadIcon(context, densityDpi)
        }.getOrNull()
    }

    fun calculateSuggestedSpan(
        minWidthDp: Int,
        minHeightDp: Int,
        cellWidthDp: Float = 84f,
        cellHeightDp: Float = 72f,
        maxCols: Int = 8,
        maxRows: Int = 6,
    ): Pair<Int, Int> {
        val spanX = ceil((minWidthDp.coerceAtLeast(40) / cellWidthDp).toDouble()).toInt().coerceIn(1, maxCols.coerceAtLeast(1))
        val spanY = ceil((minHeightDp.coerceAtLeast(40) / cellHeightDp).toDouble()).toInt().coerceIn(1, maxRows.coerceAtLeast(1))
        return spanX to spanY
    }

    fun createHostView(
        context: Context,
        appWidgetId: Int,
        onActivityLaunched: (() -> Unit)? = null,
    ): AppWidgetHostView? {
        if (appWidgetId <= 0 || LauncherSafeMode.isActive) return null
        val appCtx = context.applicationContext
        val awm = runCatching { AppWidgetManager.getInstance(appCtx) }.getOrNull() ?: return null
        val info = runCatching { awm.getAppWidgetInfo(appWidgetId) }.getOrNull() ?: return null
        val wrappedContext = AppWidgetInterceptContextWrapper(
            base = context,
            providerPackage = info.provider?.packageName,
            onActivityLaunched = onActivityLaunched,
        )
        return runCatching {
            startListening(appCtx)
            host(appCtx).createView(wrappedContext, appWidgetId, info)?.apply {
                setAppWidget(appWidgetId, info)
            }
        }.onFailure { err ->
            Log.w(TAG, "createView($appWidgetId) failed", err)
        }.getOrNull()
    }

    fun updateHostViewSize(view: AppWidgetHostView, widthDp: Int, heightDp: Int) {
        val w = widthDp.coerceAtLeast(40)
        val h = heightDp.coerceAtLeast(40)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                view.updateAppWidgetSize(Bundle(), listOf(SizeF(w.toFloat(), h.toFloat())))
            } else {
                @Suppress("DEPRECATION")
                view.updateAppWidgetSize(null, w, h, w, h)
            }
        }
    }

    /**
     * Binds [provider] directly if permission is granted, or launches system bind consent via [activity].
     * Returns bound appWidgetId asynchronously via [onResult].
     */
    fun requestAllocateAndBind(
        activity: Activity,
        provider: ComponentName,
        launchBindIntent: (Intent) -> Unit,
        launchConfigureIntent: ((appWidgetId: Int) -> Boolean)? = null,
        onResult: (Int?) -> Unit,
    ) {
        val appCtx = activity.applicationContext
        val awm = runCatching { AppWidgetManager.getInstance(appCtx) }.getOrNull()
        if (awm == null) {
            onResult(null)
            return
        }
        val widgetHost = host(appCtx)
        val appWidgetId = runCatching { widgetHost.allocateAppWidgetId() }.getOrElse {
            Log.e(TAG, "allocateAppWidgetId failed", it)
            onResult(null)
            return
        }
        val bound = runCatching { awm.bindAppWidgetIdIfAllowed(appWidgetId, provider) }.getOrDefault(false)
        if (bound) {
            val handledConfig = launchConfigureIntent?.invoke(appWidgetId) == true
            if (!handledConfig) {
                onResult(appWidgetId)
            }
            return
        }
        pendingBindCallback?.invoke(null)
        pendingBindCallback = { grantedId ->
            if (grantedId == null) {
                deleteAppWidgetId(appCtx, appWidgetId)
                onResult(null)
            } else {
                val handledConfig = launchConfigureIntent?.invoke(grantedId) == true
                if (!handledConfig) {
                    onResult(grantedId)
                }
            }
        }
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
        }
        runCatching {
            launchBindIntent(intent)
        }.onFailure { err ->
            Log.e(TAG, "Failed to launch ACTION_APPWIDGET_BIND", err)
            pendingBindCallback = null
            deleteAppWidgetId(appCtx, appWidgetId)
            onResult(null)
        }
    }

    fun onBindActivityResult(resultCode: Int, data: Intent?) {
        val cb = pendingBindCallback
        pendingBindCallback = null
        if (cb == null) return
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: -1
        if (resultCode == Activity.RESULT_OK && id > 0) {
            cb(id)
        } else {
            cb(null)
        }
    }

    fun getProviderInfo(context: Context, appWidgetId: Int): AppWidgetProviderInfo? {
        if (appWidgetId <= 0) return null
        val awm = runCatching { AppWidgetManager.getInstance(context.applicationContext) }.getOrNull() ?: return null
        return runCatching { awm.getAppWidgetInfo(appWidgetId) }.getOrNull()
    }

    fun bindFromSettingsOrDesktop(
        context: Context,
        entry: InstalledAppWidgetEntry,
        onResult: (appWidgetId: Int?) -> Unit,
    ) {
        val activity = (context as? vad.dashing.tbox.LauncherHomeActivity)
            ?: vad.dashing.tbox.LauncherHomeActivityHolder.instance
        val provider = entry.providerInfo.provider
        if (activity == null || provider == null) {
            onResult(null)
            return
        }
        activity.requestBindAndConfigureAppWidget(
            provider = provider,
            configureComponent = entry.providerInfo.configure,
            onResult = onResult,
        )
    }
}

private class AppWidgetScaleContainer(context: Context) : android.widget.FrameLayout(context) {
    private var childHostView: AppWidgetHostView? = null
    private var targetHostWidthPx: Int = 0
    private var targetHostHeightPx: Int = 0
    private var targetTotalScale: Float = 1.0f

    init {
        clipChildren = false
        clipToPadding = false
    }

    fun attachHostView(view: AppWidgetHostView) {
        if (childHostView === view && view.parent === this) return
        removeAllViews()
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        childHostView = view
        addView(
            view,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT,
            ),
        )
    }

    fun applySizing(hostWidthPx: Int, hostHeightPx: Int, totalScale: Float) {
        val w = hostWidthPx.coerceAtLeast(1)
        val h = hostHeightPx.coerceAtLeast(1)
        val sizeChanged = targetHostWidthPx != w || targetHostHeightPx != h
        targetHostWidthPx = w
        targetHostHeightPx = h
        targetTotalScale = totalScale
        childHostView?.let { hv ->
            hv.scaleX = totalScale
            hv.scaleY = totalScale
            if (hv.width > 0 && hv.height > 0) {
                hv.pivotX = hv.width / 2f
                hv.pivotY = hv.height / 2f
            }
            if (sizeChanged) {
                hv.requestLayout()
                requestLayout()
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val containerW = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val containerH = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        setMeasuredDimension(
            resolveSize(containerW, widthMeasureSpec),
            resolveSize(containerH, heightMeasureSpec),
        )
        val childW = if (targetHostWidthPx > 0) targetHostWidthPx else containerW
        val childH = if (targetHostHeightPx > 0) targetHostHeightPx else containerH
        childHostView?.measure(
            MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val hv = childHostView ?: return
        val containerW = (right - left).coerceAtLeast(1)
        val containerH = (bottom - top).coerceAtLeast(1)
        val childW = hv.measuredWidth.coerceAtLeast(1)
        val childH = hv.measuredHeight.coerceAtLeast(1)
        val childLeft = (containerW - childW) / 2
        val childTop = (containerH - childH) / 2
        hv.layout(childLeft, childTop, childLeft + childW, childTop + childH)
        hv.pivotX = childW / 2f
        hv.pivotY = childH / 2f
        hv.scaleX = targetTotalScale
        hv.scaleY = targetTotalScale
    }
}

@Composable
internal fun LauncherAppWidgetHostView(
    appWidgetId: Int,
    scale: Float = 1.0f,
    dpi: Int = APP_WIDGET_DPI_AUTO,
    isDragMode: Boolean = false,
    onActivityLaunched: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val composeDensity = LocalDensity.current
    val currentOnActivityLaunched by rememberUpdatedState(onActivityLaunched)

    if (LauncherSafeMode.isActive) {
        AppWidgetFallbackBox(
            message = stringResource(R.string.widget_builder_app_widget_safe_mode),
            modifier = modifier,
        )
        return
    }

    var hostView by remember(appWidgetId) {
        mutableStateOf(
            LauncherAppWidgetManager.createHostView(
                context = context,
                appWidgetId = appWidgetId,
                onActivityLaunched = { currentOnActivityLaunched?.invoke() },
            ),
        )
    }

    DisposableEffect(appWidgetId) {
        LauncherAppWidgetManager.startListening(context)
        if (hostView == null) {
            hostView = LauncherAppWidgetManager.createHostView(
                context = context,
                appWidgetId = appWidgetId,
                onActivityLaunched = { currentOnActivityLaunched?.invoke() },
            )
        }
        onDispose { }
    }

    val view = hostView
    if (view == null) {
        AppWidgetFallbackBox(
            message = stringResource(R.string.widget_builder_app_widget_unavailable),
            modifier = modifier,
        )
        return
    }

    DisposableEffect(view) {
        val listener = android.view.View.OnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
            v.pivotX = (right - left) / 2f
            v.pivotY = (bottom - top) / 2f
        }
        view.addOnLayoutChangeListener(listener)
        onDispose {
            view.removeOnLayoutChangeListener(listener)
        }
    }

    var lastReportedSize by remember(view) { mutableStateOf<Pair<Int, Int>?>(null) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp)),
    ) {
        val containerWidthPx = with(composeDensity) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val containerHeightPx = with(composeDensity) { maxHeight.roundToPx() }.coerceAtLeast(1)
        val metrics = LocalResources.current.displayMetrics
        val hostLayout = computeAppWidgetHostLayout(
            containerWidthPx = containerWidthPx,
            containerHeightPx = containerHeightPx,
            systemDensity = metrics.density,
            systemDensityDpi = metrics.densityDpi,
            appWidgetDpi = dpi,
            appWidgetScale = scale,
        )
        AndroidView(
            factory = { ctx ->
                AppWidgetScaleContainer(ctx).apply {
                    attachHostView(view)
                    applySizing(
                        hostWidthPx = hostLayout.hostWidthPx,
                        hostHeightPx = hostLayout.hostHeightPx,
                        totalScale = hostLayout.totalScale,
                    )
                }
            },
            update = { container ->
                container.attachHostView(view)
                val sizePair = hostLayout.reportWidthDp to hostLayout.reportHeightDp
                if (lastReportedSize != sizePair) {
                    LauncherAppWidgetManager.updateHostViewSize(
                        view = view,
                        widthDp = hostLayout.reportWidthDp,
                        heightDp = hostLayout.reportHeightDp,
                    )
                    lastReportedSize = sizePair
                }
                view.setPadding(0, 0, 0, 0)
                container.applySizing(
                    hostWidthPx = hostLayout.hostWidthPx,
                    hostHeightPx = hostLayout.hostHeightPx,
                    totalScale = hostLayout.totalScale,
                )
                view.isEnabled = !isDragMode
                view.descendantFocusability = if (isDragMode) {
                    android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                } else {
                    android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
                }
            },
            onRelease = { container ->
                container.removeAllViews()
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun AppWidgetFallbackBox(
    message: String,
    modifier: Modifier = Modifier,
) {
    val isDark = LauncherThemeState.darkTheme
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(14.dp))
            .background(if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f))
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = message,
                color = if (isDark) Color.White.copy(alpha = 0.72f) else Color(0xFF4B5563),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}
