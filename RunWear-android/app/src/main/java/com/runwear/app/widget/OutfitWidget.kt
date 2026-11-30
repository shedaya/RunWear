package com.runwear.app.widget

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.runwear.app.MainActivity
import com.runwear.app.R
import com.runwear.shared.data.repository.PreferencesRepository
import com.runwear.shared.data.repository.WeatherRepository
import com.runwear.shared.domain.model.ClothingCategory
import com.runwear.shared.domain.model.ClothingItem
import com.runwear.shared.domain.model.OutfitRecommendation
import com.runwear.shared.domain.model.WeatherConditions
import com.runwear.shared.domain.usecase.GetOutfitRecommendationUseCase
import com.runwear.shared.util.LocationProvider
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.datetime.toJavaLocalDateTime
import java.time.LocalDateTime

// Widget palette mirrors the phone app's kit (ui/theme RunWearColors).
// GEN-5 design pass (RW-28 Addendum 5): the widget carried the
// RETIRED cool-grey set (#0A0A0A / #262626 / #1A1A1A, pure-white
// ink, teal primary) long after the design adopted the cream +
// Warm Charcoal pair — the same off-system disease Sol named in
// Settings. The widget renders on the dark pair: ground #16130F,
// sheet #211D17, card #2A251E, warm ink #F5F1EA, muted #B8AEA0,
// and the pine dark accent #5CC79F as its primary.
// Display type is Bold system at display size (per the widgets/watch
// audit re-skin spec) — Glance composes its own type, and the app's
// one script face (Great Vibes) is wordmarks-only besides.
private val WidgetBackground = Color(0xFF16130F)
private val WidgetCard = Color(0xFF2A251E)

/**
 * The garment panel's raised surface (square compositions): a subtle
 * tint step above the tile background (#16130F). Glance has no shadow
 * primitive — the tint step plus rounded corners is the approximation.
 * The secondary chips keep the lighter WidgetCard tint so they still
 * read as raised on the panel.
 */
private val WidgetPanel = Color(0xFF211D17)
private val WidgetTextPrimary = Color(0xFFF5F1EA)
private val WidgetTextSecondary = Color(0xFFB8AEA0)
private val WidgetTextMuted = Color(0xFFB8AEA0)
private val WidgetPrimary = Color(0xFF5CC79F)

/**
 * Home-screen outfit widget (redesign spec §B.3).
 *
 * The widget has a MEMORY now: [provideGlance] renders the persisted
 * last-good data immediately when it exists and only pays for a reload when
 * that data is older than [WidgetFreshness.FRESH_ENOUGH_MS]. A failed reload
 * keeps the last-good on screen with its age — the error card exists only
 * for a widget that has NEVER loaded (fresh install) — and a tiny ↻ in the
 * corner of every state re-runs the load in place via [RefreshWidgetAction].
 */
class OutfitWidget : GlanceAppWidget() {

    // SizeMode.Exact since 1.2.0 (field regression, Oct 27 2026): with
    // SizeMode.Responsive the HOST chooses which of the declared size
    // buckets' RemoteViews to display and may substitute the smallest
    // bucket for a placement the largest bucket doesn't exactly fit —
    // the composition then renders at the bucket's size, not the tile's,
    // and the launcher stretches/letterboxes it. Exact hands the
    // composition the size the launcher actually reports, and
    // WidgetLayout's dispatch + slot budgets — which are written for
    // arbitrary sizes, not just the canonical buckets — do the rest.
    override val sizeMode = SizeMode.Exact

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // The persisted last-good is read FIRST and the Hilt entry
        // point is only resolved when a reload is actually needed —
        // the fresh path (the common one) shouldn't pay for, or depend
        // on, the DI graph at all. (Also the render-harness seam: a
        // seeded fresh store renders with no Hilt app present.)
        val store = WidgetLastGoodStore(context)
        val lastGood = store.read()
        val nowMs = System.currentTimeMillis()

        // WS-2: the widget's figures project the canonical store
        // through the user's unit preference, read here at render
        // time (never stored with the snapshot). Direct repository
        // construction keeps the fresh path's no-Hilt seam intact.
        val displayUnit = runCatching {
            PreferencesRepository(context.applicationContext)
                .preferencesFlow.first().temperatureUnit
        }.getOrDefault(com.runwear.shared.domain.model.TemperatureUnit.FAHRENHEIT)

        val lastGoodState = lastGood?.toWidgetState(displayUnit)
        val freshEnough = lastGood != null &&
            WidgetFreshness.ageMs(lastGood.savedAtEpochMs, nowMs) < WidgetFreshness.FRESH_ENOUGH_MS

        // RW-EMU-2 two-phase render: the immediate state — the last-good
        // when one exists (fresh or stale; its age label says which),
        // otherwise Loading — is composed and posted FIRST, and the
        // reload swaps the state in place when it lands. The reload
        // used to be awaited before provideContent, so a widget that
        // needed one showed the host's own placeholder for the whole
        // load (up to the location chain's ~15 s bound) before any
        // authored state appeared.
        //
        // The reload MUST live in the composition's LaunchedEffect:
        // Glance's provideContent parks its caller for the rest of
        // the session (the content receiver suspends until the
        // session closes), so code placed after the provideContent
        // call in this function never runs while the widget is live.
        // (The first cut of this fix put the reload there; the
        // strengthened render gate caught it — the fresh-install
        // fixture never left the Loading state.)
        provideContent {
            val prefs = currentState<Preferences>()
            val refreshing = WidgetFreshness.isRefreshActive(
                prefs[RefreshFlag.KEY],
                System.currentTimeMillis()
            )
            var state by remember {
                mutableStateOf<WidgetState>(lastGoodState ?: WidgetState.Loading)
            }
            if (!freshEnough) {
                LaunchedEffect(Unit) {
                    // WidgetDataLoader maps its own failures to
                    // Outcome.Failed; the runCatching covers the one
                    // throw point outside it — entry-point resolution —
                    // so the session never throws into Glance's error
                    // layout (the RW-EMU-2 disease: the host's "Can't
                    // show content" card instead of the authored
                    // states). A failed reload with a last-good keeps
                    // it on screen; without one, the authored Error
                    // state renders, Retry included.
                    val outcome = runCatching {
                        WidgetDataLoader.load(
                            weatherRepository = entryPoint(context).weatherRepository(),
                            preferencesRepository = entryPoint(context).preferencesRepository(),
                            locationProvider = entryPoint(context).locationProvider(),
                            getOutfitRecommendation = entryPoint(context).getOutfitRecommendation()
                        )
                    }.getOrElse { e ->
                        Log.e("OutfitWidget", "loadWidgetData: reload failed before the loader", e)
                        WidgetDataLoader.Outcome.Failed(
                            WidgetErrorCategory.WEATHER, e.message ?: "Unknown error"
                        )
                    }
                    when (outcome) {
                        is WidgetDataLoader.Outcome.Success -> {
                            // Just persist; this session swaps its own
                            // state, and the publisher's updateAll
                            // belongs to out-of-band writes.
                            store.write(outcome.lastGood)
                            state = outcome.lastGood.toWidgetState(displayUnit)
                        }
                        WidgetDataLoader.Outcome.NoPermission ->
                            if (lastGood == null) state = WidgetState.NoPermission
                        is WidgetDataLoader.Outcome.Failed ->
                            if (lastGood == null) {
                                state = WidgetState.Error(outcome.category, outcome.detail)
                            }
                    }
                }
            }
            GlanceTheme {
                WidgetContent(state, refreshing)
            }
        }
    }
}

/** The ↻ corner icon: a real in-place reload, NOT an open-app shortcut (spec §B.3.3). */
class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        Log.w("OutfitWidget", "loadWidgetData: manual refresh tapped")
        RefreshFlag.set(context, glanceId)
        OutfitWidget().update(context, glanceId)
        try {
            val entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext,
                WidgetEntryPoint::class.java
            )
            when (val outcome = WidgetDataLoader.load(
                weatherRepository = entryPoint.weatherRepository(),
                preferencesRepository = entryPoint.preferencesRepository(),
                locationProvider = entryPoint.locationProvider(),
                getOutfitRecommendation = entryPoint.getOutfitRecommendation()
            )) {
                is WidgetDataLoader.Outcome.Success ->
                    WidgetPublisher.publish(context, outcome.lastGood)
                else -> {
                    RefreshFlag.clear(context, glanceId)
                    OutfitWidget().update(context, glanceId)
                }
            }
        } catch (e: Exception) {
            Log.e("OutfitWidget", "loadWidgetData: manual refresh failed", e)
            runCatching {
                RefreshFlag.clear(context, glanceId)
                OutfitWidget().update(context, glanceId)
            }
        }
    }
}

private fun WidgetLastGood.toWidgetState(
    displayUnit: com.runwear.shared.domain.model.TemperatureUnit
): WidgetState.Success = WidgetState.Success(
    weather = weather,
    outfit = outfit,
    locationName = locationName,
    lastUpdated = savedAtLocal,
    savedAtEpochMs = savedAtEpochMs,
    laterTodayLine = laterTodayLine,
    temperatureUnit = displayUnit
)

@Composable
private fun WidgetContent(state: WidgetState, refreshing: Boolean) {
    val size = LocalSize.current
    // 1.1.8 size system: dispatch and slot budgets come from WidgetLayout,
    // keyed on width AND height — never width alone (the pre-1.1.8 bug).
    val kind = WidgetLayout.layoutFor(size.width.value.toInt(), size.height.value.toInt())
    val (padH, padV) = WidgetLayout.paddingDp(kind)
    val fontScale = LocalContext.current.resources.configuration.fontScale
    val innerW = size.width.value - 2 * padH
    val innerH = size.height.value - 2 * padV

    Box(modifier = GlanceModifier.fillMaxSize()) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(WidgetBackground)
                .cornerRadius(16.dp)
                .clickable(actionStartActivity<MainActivity>())
                .padding(horizontal = padH.dp, vertical = padV.dp)
        ) {
            when (state) {
                is WidgetState.Loading -> LoadingContent(kind)
                is WidgetState.NoPermission -> NoPermissionContent(kind)
                is WidgetState.Error -> ErrorContent(state, kind)
                is WidgetState.Success -> when (kind) {
                    WidgetLayout.Kind.SMALL -> SmallWidgetContent(state, fontScale, innerW, innerH)
                    WidgetLayout.Kind.MEDIUM_SQUARE ->
                        SquareWidgetContent(state, WidgetLayout.Kind.MEDIUM_SQUARE, fontScale, innerW, innerH)
                    WidgetLayout.Kind.HORIZONTAL -> HorizontalWidgetContent(state, fontScale, innerW, innerH)
                    WidgetLayout.Kind.LARGE ->
                        SquareWidgetContent(state, WidgetLayout.Kind.LARGE, fontScale, innerW, innerH)
                }
            }
        }

        // Standing manual refresh — every state, corner, quiet (spec §B.3.3).
        Box(
            modifier = GlanceModifier.fillMaxSize().padding(6.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            RefreshAffordance(refreshing)
        }
    }
}

/**
 * Widget strings are resolved through Glance's own [LocalContext] —
 * NEVER androidx.compose.ui.res.stringResource: that reader requires
 * Compose UI's LocalConfiguration, which a Glance composition does not
 * provide, and it throws IllegalStateException on first use. RW-EMU-2:
 * every widget state carried at least one such call, so every
 * composition died and the host showed Glance's "Can't show content"
 * error layout instead of the authored states.
 */
@Composable
private fun widgetString(resId: Int): String = LocalContext.current.getString(resId)

@Composable
private fun RefreshAffordance(refreshing: Boolean) {
    if (refreshing) {
        CircularProgressIndicator(
            modifier = GlanceModifier.size(15.dp),
            color = ColorProvider(WidgetTextMuted)
        )
    } else {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_refresh),
            contentDescription = widgetString(R.string.widget_refresh),
            modifier = GlanceModifier
                .size(15.dp)
                .clickable(actionRunCallback<RefreshWidgetAction>()),
            colorFilter = ColorFilter.tint(ColorProvider(WidgetTextMuted))
        )
    }
}

/**
 * Weather segments in plan order: feels-like first (the square
 * compositions' hero number since 1.2.1), then its support segments —
 * actual and wind on the full form (Medium/Large); Small packs the
 * short form (feels-like + condition) into its weather line.
 */
private fun footerSegments(state: WidgetState.Success, full: Boolean): List<String> {
    val w = state.weather
    val feels = com.runwear.app.i18n.AppEnglish.WIDGET_FEELS_LIKE_TEMPLATE.format(formatTemperature(w.feelsLike, state.temperatureUnit))
    if (!full) return listOf(feels, w.weatherCode.description)
    return listOf(
        feels,
        com.runwear.app.i18n.AppEnglish.WIDGET_ACTUAL_TEMPLATE.format(formatTemperature(w.temperature, state.temperatureUnit)),
        com.runwear.app.i18n.AppEnglish.WIDGET_WIND_TEMPLATE.format(formatWind(w, state.temperatureUnit)),
        w.weatherCode.description
    )
}

private fun actualSegment(state: WidgetState.Success): String =
    com.runwear.app.i18n.AppEnglish.WIDGET_ACTUAL_TEMPLATE.format(formatTemperature(state.weather.temperature, state.temperatureUnit))

/**
 * One garment row: the item's garment emoji as its marker + name (Sol,
 * Oct 28: emoji markers instead of line icons — the model's curated
 * per-item emoji: 👕 tee/long-sleeve, 🧥 jacket, 👖 tights, 🧢 hat,
 * 🧤 gloves, 🧣 buff). Emoji appear ONLY as item markers — header,
 * hero temperature, and guidance stay clean type. The outfit is the
 * hero at every size.
 */
@Composable
private fun GarmentRow(item: ClothingItem, textSp: Float, bold: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = item.icon,
            style = TextStyle(fontSize = textSp.sp),
            maxLines = 1
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        Text(
            text = item.displayName,
            style = TextStyle(
                color = ColorProvider(WidgetTextPrimary),
                fontSize = textSp.sp,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
            ),
            maxLines = 1
        )
    }
}

/** The combined mid+outer layer line; each layer carries its own emoji marker. */
@Composable
private fun LayerLine(layers: List<ClothingItem>, textSp: Float, maxLines: Int = 1) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = layers.joinToString(" + ") { "${it.icon} ${it.displayName}" },
            style = TextStyle(
                color = ColorProvider(WidgetTextSecondary),
                fontSize = textSp.sp
            ),
            maxLines = maxLines
        )
    }
}

@Composable
private fun SmallWidgetContent(
    state: WidgetState.Success,
    fontScale: Float,
    innerW: Float,
    innerH: Float
) {
    // 1.1.8: top-anchored outfit stack with the weather line anchored to
    // the bottom — never a centered block floating in a void. Layers are
    // always shown; secondary garments get the compact "+N more" line
    // whenever the height budget allows (see WidgetLayout.planSmall).
    val outfit = state.outfit
    val plan = WidgetLayout.plan(
        kind = WidgetLayout.Kind.SMALL,
        outfit = outfit,
        laterTodayLine = null,
        footerSegments = footerSegments(state, full = false),
        droppableFooterSegment = null,
        innerWidthDp = innerW,
        innerHeightDp = innerH,
        fontScale = fontScale
    )
    val layers = listOfNotNull(outfit.topMid, outfit.topOuter)

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Text(
            text = WidgetFreshness.smallEyebrow(
                state.lastUpdated, state.savedAtEpochMs, System.currentTimeMillis()
            ),
            style = TextStyle(
                color = ColorProvider(WidgetTextMuted),
                fontSize = plan.eyebrowSp.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
        Spacer(modifier = GlanceModifier.height(3.dp))
        GarmentRow(outfit.topBase, plan.heroSp, bold = true)
        if (layers.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.height(2.dp))
            LayerLine(layers, plan.layerSp)
        }
        Spacer(modifier = GlanceModifier.height(2.dp))
        GarmentRow(outfit.bottom, plan.bottomSp, bold = false)
        if (plan.secondaryLine != null) {
            Spacer(modifier = GlanceModifier.height(3.dp))
            Text(
                text = plan.secondaryLine,
                style = TextStyle(
                    color = ColorProvider(WidgetTextMuted),
                    fontSize = plan.microSp.sp
                ),
                maxLines = 1
            )
        }
        if (plan.footerLines.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.defaultWeight())
            Text(
                text = plan.footerLines.first(),
                style = TextStyle(
                    color = ColorProvider(WidgetTextMuted),
                    fontSize = plan.footerSp.sp
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SquareWidgetContent(
    state: WidgetState.Success,
    kind: WidgetLayout.Kind,
    fontScale: Float,
    innerW: Float,
    innerH: Float
) {
    // The square composition after the hierarchy pass (Oct 28 2026):
    // a whisper header (location + freshness on ONE muted line, inset
    // clear of the ↻ corner — no FOR NOW eyebrow, no two-column
    // header, no brand row), the hero temperature block ON TOP, the
    // outfit zoned on one raised panel, and the later-today guidance
    // as one unboxed line under the panel — budgeted at its wrapped
    // line count, never clipped. Two text colors only: primary and
    // the muted secondary. Free height is distributed between the
    // zones by the weighted spacers, never pooled in a void.
    val outfit = state.outfit
    val plan = WidgetLayout.plan(
        kind = kind,
        outfit = outfit,
        laterTodayLine = state.laterTodayLine,
        footerSegments = footerSegments(state, full = true),
        droppableFooterSegment = actualSegment(state),
        innerWidthDp = innerW,
        innerHeightDp = innerH,
        fontScale = fontScale
    )
    val chipSp = if (kind == WidgetLayout.Kind.LARGE) {
        WidgetLayout.Sizes.LARGE_CHIP
    } else {
        WidgetLayout.Sizes.MEDIUM_CHIP
    }

    Column(modifier = GlanceModifier.fillMaxSize()) {
        Text(
            text = "${state.locationName} · ${WidgetFreshness.updatedLabel(
                state.lastUpdated, state.savedAtEpochMs, System.currentTimeMillis()
            )}",
            style = TextStyle(
                color = ColorProvider(WidgetTextSecondary),
                fontSize = plan.metaSp.sp
            ),
            maxLines = 1,
            modifier = GlanceModifier.fillMaxWidth().padding(end = 22.dp)
        )
        Spacer(modifier = GlanceModifier.defaultWeight())
        HeroBlock(state, plan)
        Spacer(modifier = GlanceModifier.height(WidgetLayout.HERO_PANEL_GAP_DP.dp))
        GarmentPanel(state, plan, chipSp)
        Spacer(modifier = GlanceModifier.defaultWeight())
        if (plan.showLaterToday && state.laterTodayLine != null) {
            Spacer(modifier = GlanceModifier.height(WidgetLayout.PANEL_GUIDANCE_GAP_DP.dp))
            Text(
                text = state.laterTodayLine,
                style = TextStyle(
                    color = ColorProvider(WidgetTextSecondary),
                    fontSize = plan.laterSp.sp
                ),
                maxLines = plan.laterTodayLines
            )
        }
    }
}

/**
 * The hero temperature block: "FEELS LIKE" eyebrow (small caps,
 * muted), the feels-like number as the tile's dominant element, and
 * its support segments merged into ONE muted line under it (the plan
 * packs them at segment boundaries — a second line only when the
 * tile is too narrow for the merged line whole).
 */
@Composable
private fun HeroBlock(state: WidgetState.Success, plan: WidgetLayout.SlotPlan) {
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        if (plan.showTempLabel) {
            Text(
                text = widgetString(R.string.widget_feels_like_caps),
                style = TextStyle(
                    color = ColorProvider(WidgetTextSecondary),
                    fontSize = WidgetLayout.Sizes.TEMP_LABEL.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Spacer(modifier = GlanceModifier.height(2.dp))
        }
        Text(
            text = formatTemperature(state.weather.feelsLike, state.temperatureUnit),
            style = TextStyle(
                color = ColorProvider(WidgetTextPrimary),
                fontSize = plan.tempSp.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
        if (plan.footerLines.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.height(3.dp))
            plan.footerLines.forEach { line ->
                Text(
                    text = line,
                    style = TextStyle(
                        color = ColorProvider(WidgetTextSecondary),
                        fontSize = plan.footerSp.sp
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

/** The worn-garment stack: base, combined layer line, bottom — never sheds. */
@Composable
private fun GarmentStack(state: WidgetState.Success, plan: WidgetLayout.SlotPlan) {
    val outfit = state.outfit
    val layers = listOfNotNull(outfit.topMid, outfit.topOuter)
    GarmentRow(outfit.topBase, plan.heroSp, bold = true)
    if (layers.isNotEmpty()) {
        Spacer(modifier = GlanceModifier.height(2.dp))
        LayerLine(layers, plan.layerSp, plan.layerLines)
    }
    Spacer(modifier = GlanceModifier.height(2.dp))
    GarmentRow(outfit.bottom, plan.heroSp, bold = true)
}

/**
 * The garment panel: the whole outfit — worn rows, the layer line,
 * and the secondary zone (budgeted chips with the "+N more" marker,
 * or the compact line) — zoned on ONE raised surface. Glance has no
 * shadow primitive; the raised read is a background tint step from
 * the tile background plus rounded corners, and the secondary chips
 * keep the lighter card tint so they still read as raised on it.
 */
@Composable
private fun GarmentPanel(
    state: WidgetState.Success,
    plan: WidgetLayout.SlotPlan,
    chipSp: Float
) {
    Box(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(WidgetPanel)
            .cornerRadius(16.dp)
            .padding(
                horizontal = WidgetLayout.PANEL_PAD_H_DP.dp,
                vertical = WidgetLayout.PANEL_PAD_V_DP.dp
            )
    ) {
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            GarmentStack(state, plan)
            if (plan.secondaryMode != WidgetLayout.SecondaryMode.NONE) {
                Spacer(modifier = GlanceModifier.height(WidgetLayout.PANEL_SEC_GAP_DP.dp))
                SecondaryZone(plan, chipSp)
            }
        }
    }
}

@Composable
private fun HorizontalWidgetContent(
    state: WidgetState.Success,
    fontScale: Float,
    innerW: Float,
    innerH: Float
) {
    // 1.1.8: the outfit summary is the largest text in the strip again
    // (pre-fix the temperature outranked it), garment names are no longer
    // truncated to two words — the plan keeps the items whose full names
    // fit the two-line budget — and the weather stack gains the condition,
    // with the data's age appended when stale.
    val plan = WidgetLayout.plan(
        kind = WidgetLayout.Kind.HORIZONTAL,
        outfit = state.outfit,
        laterTodayLine = null,
        footerSegments = emptyList(),
        droppableFooterSegment = null,
        innerWidthDp = innerW,
        innerHeightDp = innerH,
        fontScale = fontScale
    )
    val nowMs = System.currentTimeMillis()
    val conditionLine = state.weather.weatherCode.description + if (
        WidgetFreshness.isStale(state.savedAtEpochMs, nowMs)
    ) {
        " · ${WidgetFreshness.ageShortUpper(WidgetFreshness.ageMs(state.savedAtEpochMs, nowMs))}"
    } else {
        ""
    }

    Row(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = plan.summaryItems.joinToString(" • "),
                style = TextStyle(
                    color = ColorProvider(WidgetTextPrimary),
                    fontSize = plan.heroSp.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 2
            )
        }

        Spacer(modifier = GlanceModifier.width(12.dp))

        // Divider
        Box(
            modifier = GlanceModifier
                .width(1.dp)
                .height(30.dp)
                .background(WidgetCard)
        ) {}

        Spacer(modifier = GlanceModifier.width(12.dp))

        // Weather as a supporting stack: feels-like, condition, wind.
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatTemperature(state.weather.feelsLike, state.temperatureUnit),
                style = TextStyle(
                    color = ColorProvider(WidgetTextPrimary),
                    fontSize = WidgetLayout.Sizes.HORIZ_TEMP.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Text(
                text = conditionLine,
                style = TextStyle(
                    color = ColorProvider(WidgetTextMuted),
                    fontSize = WidgetLayout.Sizes.HORIZ_SUB.sp
                ),
                maxLines = 1
            )
            if (plan.showWind) {
                Text(
                    text = com.runwear.app.i18n.AppEnglish.WIDGET_WIND_TEMPLATE.format(formatWind(state.weather, state.temperatureUnit)),
                    style = TextStyle(
                        color = ColorProvider(WidgetTextMuted),
                        fontSize = WidgetLayout.Sizes.HORIZ_WIND.sp
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

/** The "+N more" marker chip: secondary items the row's width budget couldn't fit stay represented — a computed count, never an ellipsis. */
@Composable
private fun OverflowChip(hiddenCount: Int, chipSp: Float) {
    Box(
        modifier = GlanceModifier
            .background(WidgetCard)
            .cornerRadius(8.dp)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Text(
            text = "+$hiddenCount more",
            style = TextStyle(
                color = ColorProvider(WidgetTextSecondary),
                fontSize = chipSp.sp
            ),
            maxLines = 1
        )
    }
}

/** The plan's secondary row: budgeted chips plus the overflow marker. */
@Composable
private fun SecondaryChipsRow(plan: WidgetLayout.SlotPlan, chipSp: Float) {
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        plan.chips.forEachIndexed { index, item ->
            if (index > 0) Spacer(modifier = GlanceModifier.width(6.dp))
            OutfitItemChip(item)
        }
        if (plan.showOverflowMarker) {
            if (plan.chips.isNotEmpty()) Spacer(modifier = GlanceModifier.width(6.dp))
            OverflowChip(plan.chipsHiddenCount, chipSp)
        }
    }
}

/** Renders the plan's secondary zone exactly as the plan decided it. */
@Composable
private fun SecondaryZone(plan: WidgetLayout.SlotPlan, chipSp: Float) {
    when (plan.secondaryMode) {
        WidgetLayout.SecondaryMode.CHIPS -> SecondaryChipsRow(plan, chipSp)
        WidgetLayout.SecondaryMode.LINE -> Text(
            text = plan.secondaryLine ?: "",
            style = TextStyle(
                color = ColorProvider(WidgetTextSecondary),
                fontSize = plan.secondaryLineSp.sp
            ),
            maxLines = 1
        )
        WidgetLayout.SecondaryMode.NONE -> {}
    }
}

@Composable
private fun OutfitItemChip(item: ClothingItem) {
    Row(
        modifier = GlanceModifier
            .background(WidgetCard)
            .cornerRadius(8.dp)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = item.icon,
            style = TextStyle(fontSize = 11.sp),
            maxLines = 1
        )
        Spacer(modifier = GlanceModifier.width(4.dp))
        Text(
            text = item.displayName,
            style = TextStyle(
                color = ColorProvider(WidgetTextPrimary),
                fontSize = 11.sp
            ),
            maxLines = 1
        )
    }
}

/**
 * Non-success states are size-aware (1.1.8): at Small the compact centered
 * treatment is honest for 100×100; in a strip the state is a single row;
 * at Medium/Large the state uses the same top-anchored shell hierarchy as
 * Success instead of a small block floating in a big black rectangle.
 */
@Composable
private fun LoadingContent(kind: WidgetLayout.Kind) {
    when (kind) {
        WidgetLayout.Kind.SMALL -> CenteredStateText("RunWear", widgetString(R.string.widget_loading))
        WidgetLayout.Kind.HORIZONTAL -> StripStateText(widgetString(R.string.widget_loading_strip))
        WidgetLayout.Kind.MEDIUM_SQUARE, WidgetLayout.Kind.LARGE ->
            AnchoredStateText(widgetString(R.string.widget_loading_outfit), null)
    }
}

@Composable
private fun NoPermissionContent(kind: WidgetLayout.Kind) {
    when (kind) {
        WidgetLayout.Kind.SMALL -> CenteredStateText(widgetString(R.string.widget_location_needed), widgetString(R.string.widget_tap_to_enable))
        WidgetLayout.Kind.HORIZONTAL -> StripStateText(widgetString(R.string.widget_location_strip))
        WidgetLayout.Kind.MEDIUM_SQUARE, WidgetLayout.Kind.LARGE ->
            AnchoredStateText(widgetString(R.string.widget_location_needed), widgetString(R.string.widget_tap_enable_location))
    }
}

/**
 * Never-succeeded-only (spec §B.3.1): a fresh install that has never loaded
 * gets the plain-words reason and a REAL retry — never two generic lines
 * that wait for the user to fix the widget.
 */
@Composable
private fun ErrorContent(state: WidgetState.Error, kind: WidgetLayout.Kind) {
    when (kind) {
        WidgetLayout.Kind.SMALL -> Column(
            modifier = GlanceModifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.category.headline,
                style = TextStyle(
                    color = ColorProvider(WidgetTextPrimary),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                ),
                maxLines = 1
            )
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = state.category.reason,
                style = TextStyle(
                    color = ColorProvider(WidgetTextSecondary),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                ),
                maxLines = 2
            )
            Spacer(modifier = GlanceModifier.height(8.dp))
            RetryRow()
        }
        WidgetLayout.Kind.HORIZONTAL -> Row(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.category.reason,
                style = TextStyle(
                    color = ColorProvider(WidgetTextPrimary),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 2,
                modifier = GlanceModifier.defaultWeight()
            )
            Spacer(modifier = GlanceModifier.width(8.dp))
            RetryRow()
        }
        WidgetLayout.Kind.MEDIUM_SQUARE, WidgetLayout.Kind.LARGE -> Column(
            modifier = GlanceModifier.fillMaxSize()
        ) {
            StateBrandRow()
            Spacer(modifier = GlanceModifier.height(10.dp))
            Text(
                text = state.category.headline,
                style = TextStyle(
                    color = ColorProvider(WidgetTextPrimary),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = state.category.reason,
                style = TextStyle(
                    color = ColorProvider(WidgetTextSecondary),
                    fontSize = 12.sp
                ),
                maxLines = 2
            )
            Spacer(modifier = GlanceModifier.height(10.dp))
            RetryRow()
        }
    }
}

@Composable
private fun CenteredStateText(headline: String, sub: String) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = headline,
            style = TextStyle(
                color = ColorProvider(WidgetTextPrimary),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            ),
            maxLines = 1
        )
        Spacer(modifier = GlanceModifier.height(4.dp))
        Text(
            text = sub,
            style = TextStyle(
                color = ColorProvider(WidgetPrimary),
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun StripStateText(text: String) {
    Row(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = ColorProvider(WidgetTextPrimary),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
    }
}

/** Medium/Large state shell: the Success brand row, then the message in the content zone. */
@Composable
private fun AnchoredStateText(headline: String, sub: String?) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        StateBrandRow()
        Spacer(modifier = GlanceModifier.height(10.dp))
        Text(
            text = headline,
            style = TextStyle(
                color = ColorProvider(WidgetTextPrimary),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 2
        )
        if (sub != null) {
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = sub,
                style = TextStyle(
                    color = ColorProvider(WidgetPrimary),
                    fontSize = 12.sp
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StateBrandRow() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = GlanceModifier
                .size(8.dp)
                .background(WidgetPrimary)
                .cornerRadius(2.dp)
        ) {}
        Spacer(modifier = GlanceModifier.width(6.dp))
        Text(
            text = "RunWear",
            style = TextStyle(
                color = ColorProvider(WidgetTextPrimary),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        )
    }
}

@Composable
private fun RetryRow() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = GlanceModifier.clickable(actionRunCallback<RefreshWidgetAction>())
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_refresh),
            contentDescription = null,
            modifier = GlanceModifier.size(13.dp),
            colorFilter = ColorFilter.tint(ColorProvider(WidgetPrimary))
        )
        Spacer(modifier = GlanceModifier.width(5.dp))
        Text(
            text = widgetString(R.string.widget_retry),
            style = TextStyle(
                color = ColorProvider(WidgetPrimary),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        )
    }
}

/** WS-2: a canonical °F value projected through the render-time unit. */
private fun formatTemperature(
    valueFahrenheit: Double,
    unit: com.runwear.shared.domain.model.TemperatureUnit
): String = unit.formatTemperature(valueFahrenheit)

/** Wind in the app's own unit convention (WeatherConditionsRow): mph, or km/h when Celsius. */
private fun formatWind(
    weather: WeatherConditions,
    unit: com.runwear.shared.domain.model.TemperatureUnit
): String = unit.formatWind(weather.windSpeed)

sealed class WidgetState {
    object Loading : WidgetState()
    object NoPermission : WidgetState()
    data class Error(
        val category: WidgetErrorCategory,
        /** Raw diagnostic detail — logged, and kept on the state for debugging; the UI shows [category] copy. */
        val detail: String
    ) : WidgetState()
    data class Success(
        val weather: WeatherConditions,
        val outfit: OutfitRecommendation,
        val locationName: String,
        val lastUpdated: LocalDateTime,
        val savedAtEpochMs: Long,
        val laterTodayLine: String?,
        /** WS-2: the render-time unit projection (never persisted with the data). */
        val temperatureUnit: com.runwear.shared.domain.model.TemperatureUnit =
            com.runwear.shared.domain.model.TemperatureUnit.FAHRENHEIT
    ) : WidgetState()
}

/** Resolved lazily by callers that genuinely need a reload (see provideGlance). */
internal fun entryPoint(context: Context): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(
        context.applicationContext,
        WidgetEntryPoint::class.java
    )

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun weatherRepository(): WeatherRepository
    fun preferencesRepository(): PreferencesRepository
    fun locationProvider(): LocationProvider
    fun getOutfitRecommendation(): GetOutfitRecommendationUseCase
}

class OutfitWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = OutfitWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        // First placement: make sure the recovery backstop exists even if
        // the app itself hasn't been opened yet.
        WidgetRefreshScheduler.schedule(context)
    }
}
