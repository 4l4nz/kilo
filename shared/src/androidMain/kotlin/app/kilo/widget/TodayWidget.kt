package app.kilo.widget

import app.kilo.i18n.tr
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.widget.RemoteViews
import app.kilo.data.AppClock
import app.kilo.data.localNow
import app.kilo.shared.R
import app.kilo.training.AndroidWorkoutNotifier
import app.kilo.ui.today.TodayModel
import app.kilo.ui.today.TodayUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** Home-screen widget (PRD NT-03): what is left to eat and today's tasks. */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val sync = GlobalContext.get().get<TodayWidgetSync>()
        sync.start()
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                sync.refresh()
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDisabled(context: Context) {
        GlobalContext.get().get<TodayWidgetSync>().stop()
    }

    companion object {
        const val OPEN_TODAY = "today"
    }
}

/** What the widget shows; equal states skip the redraw. */
data class TodayWidgetState(
    val remaining: Int,
    val units: app.kilo.domain.Units,
    val over: Boolean,
    val ratio: Float,
    val tasks: List<Pair<String, Boolean>>,
) {
    val done: Int get() = tasks.count { it.second }

    companion object {
        fun of(s: TodayUiState) = TodayWidgetState(
            remaining = s.energy.remaining,
            units = s.units,
            over = s.energy.remaining < 0,
            ratio = s.energy.intakeRatio,
            tasks = s.tasks.map { (if (it.key == "weigh") tr("称重", "Weigh in") else it.title) to it.done },
        )
    }
}

/**
 * Keeps the widgets current: while Kilo's process is alive it follows the data and redraws on
 * change; the system's half-hourly update covers the rest (a new day while Kilo is not running).
 */
class TodayWidgetSync(context: Context, private val model: TodayModel, private val clock: AppClock) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private val ticker = flow {
        while (true) {
            emit(clock.localNow())
            delay(60_000)
        }
    }

    private fun ids(): IntArray =
        AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, TodayWidget::class.java))

    /** Starts following the data when at least one widget is on the home screen. */
    @Synchronized
    fun start() {
        if (job?.isActive == true || ids().isEmpty()) return
        job = scope.launch {
            model.state(flowOf(null), ticker)
                .map { it?.let(TodayWidgetState::of) }
                .distinctUntilChanged()
                .collect { render(it) }
        }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }

    /** One snapshot now, for the system's update broadcast. */
    suspend fun refresh() {
        val state = withTimeoutOrNull(8_000) { listOf(model.state(flowOf(null), flowOf(clock.localNow())).first()) } ?: return
        render(state.first()?.let(TodayWidgetState::of))
    }

    private fun render(state: TodayWidgetState?) {
        val ids = ids()
        if (ids.isEmpty()) return
        AppWidgetManager.getInstance(app).updateAppWidget(ids, TodayWidgetViews.build(app, state))
    }
}

object TodayWidgetViews {
    private val rows = intArrayOf(R.id.widget_row_0, R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3)
    private val cells = intArrayOf(
        R.id.widget_task_0, R.id.widget_task_1, R.id.widget_task_2, R.id.widget_task_3,
        R.id.widget_task_4, R.id.widget_task_5, R.id.widget_task_6, R.id.widget_task_7,
    )

    fun build(context: Context, state: TodayWidgetState?): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_today)
        views.setOnClickPendingIntent(android.R.id.background, openToday(context))
        views.setViewVisibility(R.id.widget_ring_text, View.GONE)
        views.setTextViewText(R.id.widget_title, tr("今日待办", "To do today"))
        if (state == null) {
            views.setImageViewBitmap(R.id.widget_ring, ring(context, 0f, false, null, "—", tr("千卡", "kcal")))
            views.setTextViewText(R.id.widget_count, "")
            rows.forEach { views.setViewVisibility(it, View.GONE) }
            return views
        }
        views.setImageViewBitmap(
            R.id.widget_ring,
            ring(context, state.ratio, state.over, if (state.over) tr("超出", "Over") else tr("还可以吃", "Left"), state.units.energyText(abs(state.remaining)), state.units.energyLabel),
        )
        views.setTextViewText(R.id.widget_count, "${state.done} / ${state.tasks.size}")
        rows.forEachIndexed { r, id -> views.setViewVisibility(id, if (r * 2 < state.tasks.size) View.VISIBLE else View.GONE) }
        cells.forEachIndexed { i, id ->
            val task = state.tasks.getOrNull(i)
            if (task == null) {
                views.setViewVisibility(id, View.INVISIBLE)
            } else {
                views.setViewVisibility(id, View.VISIBLE)
                views.setTextViewText(id, task.first)
                views.setTextColor(id, if (task.second) MUTED else ON_HERO)
                views.setTextViewCompoundDrawablesRelative(id, if (task.second) R.drawable.widget_task_done else R.drawable.widget_task_todo, 0, 0, 0)
            }
        }
        views.setContentDescription(
            android.R.id.background,
            (if (state.over) tr("超出 ", "Over ") else tr("还可以吃 ", "Left ")) + tr("${state.units.energyWithUnit(abs(state.remaining))},今日待办 ${state.done} / ${state.tasks.size}", "${state.units.energyWithUnit(abs(state.remaining))}, to do today ${state.done} / ${state.tasks.size}"),
        )
        return views
    }

    private fun openToday(context: Context): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.putExtra(AndroidWorkoutNotifier.EXTRA_OPEN, TodayWidget.OPEN_TODAY)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?: return null
        return PendingIntent.getActivity(context, 2, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /**
     * The intake ring with what is left in the middle, drawn like the Today page's: lime on a dark
     * track, orange once over budget, the number in Space Grotesk (widgets cannot load app fonts).
     */
    private fun ring(context: Context, ratio: Float, over: Boolean, label: String?, value: String, unitLabel: String): Bitmap {
        val density = context.resources.displayMetrics.density
        // Drawn at the largest size the layout lets it grow to, so scaling only ever shrinks it.
        val unit = 112 * density / 96
        val size = (96 * unit).roundToInt()
        val stroke = 9 * unit
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
        }
        val box = RectF(stroke / 2, stroke / 2, size - stroke / 2, size - stroke / 2)
        paint.color = TRACK
        canvas.drawArc(box, 0f, 360f, false, paint)
        val sweep = 360f * ratio.coerceIn(0f, 1f)
        if (sweep > 0f) {
            paint.color = if (over) BURN else LIME
            canvas.drawArc(box, -90f, sweep, false, paint)
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        val cx = size / 2f
        text.typeface = numberFont(context)
        text.textSize = 23 * unit
        text.color = if (over) BURN else ON_HERO
        val numberBaseline = size / 2f + 8 * unit
        canvas.drawText(value, cx, numberBaseline, text)
        text.typeface = Typeface.DEFAULT
        text.textSize = 10 * unit
        text.color = MUTED
        if (label != null) canvas.drawText(label, cx, numberBaseline - 25 * unit, text)
        canvas.drawText(unitLabel, cx, numberBaseline + 16 * unit, text)
        return bitmap
    }

    private var font: Typeface? = null

    private fun numberFont(context: Context): Typeface =
        font ?: runCatching { Typeface.createFromAsset(context.assets, "composeResources/app.kilo.resources/font/space_grotesk_bold.ttf") }
            .getOrDefault(Typeface.DEFAULT_BOLD)
            .also { font = it }

    private const val LIME = 0xFFC6F432.toInt()
    private const val TRACK = 0xFF2A2D33.toInt()
    private const val BURN = 0xFFFF5C39.toInt()
    private const val ON_HERO = 0xFFF3F4EF.toInt()
    private const val MUTED = 0xFFA4A8AE.toInt()
}
