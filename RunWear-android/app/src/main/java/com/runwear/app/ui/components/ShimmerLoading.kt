package com.runwear.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runwear.app.ui.theme.RunWearColors

/**
 * Shimmer effect brush for loading placeholders.
 * Creates a smooth left-to-right shimmer animation.
 */
@Composable
fun shimmerBrush(): Brush {
    val shimmerColors = listOf(
        RunWearColors.SurfaceElevated,
        RunWearColors.Surface.copy(alpha = 0.5f),
        RunWearColors.SurfaceElevated
    )

    val transition = rememberInfiniteTransition(label = "shimmer")
    val translateAnimation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerTranslate"
    )

    return Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(translateAnimation - 500, translateAnimation - 500),
        end = Offset(translateAnimation, translateAnimation)
    )
}

/**
 * Shimmer loading placeholder for hero section.
 * Shows animated skeleton while loading.
 */
@Composable
fun HeroShimmerPlaceholder(
    modifier: Modifier = Modifier
) {
    val brush = shimmerBrush()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RunWearColors.Background)
    ) {
        // Full shimmer background
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(brush)
        )

        // Content placeholders
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(20.dp)
        ) {
            // Date/Time buttons placeholder
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 20.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(100.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(brush)
                )
                Box(
                    modifier = Modifier
                        .width(90.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(brush)
                )
            }

            // "Feels Like" label placeholder
            Box(
                modifier = Modifier
                    .width(80.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(brush)
            )

            Spacer(Modifier.height(8.dp))

            // Temperature placeholder
            Box(
                modifier = Modifier
                    .width(140.dp)
                    .height(80.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(brush)
            )

            Spacer(Modifier.height(12.dp))

            // Weather info placeholder
            Box(
                modifier = Modifier
                    .width(180.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(brush)
            )

            Spacer(Modifier.height(16.dp))

            // Weather pills placeholder
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .width(70.dp)
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(brush)
                )
                Box(
                    modifier = Modifier
                        .width(60.dp)
                        .height(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(brush)
                )
            }
        }
    }
}

/**
 * GEN-6 WAVE C (RW-60): the settled home-loading line (final-design
 * frame 46). It appears on the home loading surface alongside the
 * phase status line — the gen-5 skeleton rotated location/forecast
 * captions and the settled line existed nowhere in the module.
 */
object HomeLoadingCopy {
    const val FIRST_RECOMMENDATION: String = com.runwear.app.i18n.AppEnglish.LOADING_FIRST_RECOMMENDATION
}

/**
 * The status line for the no-content startup wait, derived from what the
 * load is actually blocked on. [locationName] is the state default
 * "Getting location..." until a fix is adopted and named.
 *
 * RW-EMU-1: during a first look the line is driven by the chain's
 * own step state (FirstLookStep, written by the ViewModel as the
 * chain advances) — WEATHER always reads as the forecast step,
 * LOCATING as the location step — instead of being inferred from
 * the place name, which is what let the skeleton keep saying it was
 * finding the location over a finished, failed state (diagnosis
 * §3). Outside a first look (IDLE) the legacy inference stands.
 */
fun loadingStatusText(
    step: com.runwear.app.ui.viewmodel.FirstLookStep,
    hasLocationPermission: Boolean,
    locationName: String
): String = when {
    step == com.runwear.app.ui.viewmodel.FirstLookStep.WEATHER ->
        com.runwear.app.i18n.AppEnglish.LOADING_FORECAST
    step == com.runwear.app.ui.viewmodel.FirstLookStep.LOCATING &&
        !hasLocationPermission -> com.runwear.app.i18n.AppEnglish.LOADING_GETTING_YOUR_LOCATION
    step == com.runwear.app.ui.viewmodel.FirstLookStep.LOCATING ->
        com.runwear.app.i18n.AppEnglish.LOADING_FINDING_LOCATION
    !hasLocationPermission -> com.runwear.app.i18n.AppEnglish.LOADING_GETTING_YOUR_LOCATION
    locationName == com.runwear.app.i18n.AppEnglish.LOADING_GETTING_LOCATION_STATE -> com.runwear.app.i18n.AppEnglish.LOADING_FINDING_LOCATION
    else -> com.runwear.app.i18n.AppEnglish.LOADING_FORECAST
}

/**
 * Branded loading state for the no-content first load. The shimmer
 * skeleton's palette (Surface #1A1A1A / SurfaceElevated #262626 over
 * Background #0A0A0A) has almost no contrast, so on a real display the
 * first-ever load read as a dead black screen for the full GPS + network
 * wait. This state is unmistakably alive and on brand instead: wordmark,
 * spinner, and a line saying what the app is waiting for.
 */
@Composable
fun BrandedLoadingScreen(
    statusText: String,
    modifier: Modifier = Modifier
) {
    // GEN-6 WAVE C (DA-24): a loading placeholder must be shaped
    // like the screen it precedes. The gen-5 branded state was a
    // logo alone on a blank ground (~1 s after the permission
    // grant read as a dead screen); it now renders the home
    // skeleton — photo block, sheet lines, outfit rows — with the
    // caller's status line.
    HomeSkeletonScreen(statusText = statusText, modifier = modifier)
}

/**
 * Shimmer loading placeholder for outfit cards.
 */
@Composable
fun OutfitCardShimmer(
    modifier: Modifier = Modifier
) {
    val brush = shimmerBrush()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(brush)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Icon placeholder
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(RunWearColors.Surface)
            )

            Column(modifier = Modifier.weight(1f)) {
                // Title placeholder
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(RunWearColors.Surface)
                )
                Spacer(Modifier.height(4.dp))
                // Subtitle placeholder
                Box(
                    modifier = Modifier
                        .width(60.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(RunWearColors.Surface)
                )
            }
        }
    }
}

/**
 * Multiple shimmer cards for loading state.
 */
@Composable
fun OutfitListShimmer(
    itemCount: Int = 4,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        repeat(itemCount) {
            OutfitCardShimmer()
        }
    }
}

/**
 * RW-26 (frame 46): the loading state is the HOME SCREEN'S OWN
 * SKELETON — photo zone, sheet header stack, outfit cards — never a
 * spinner over blank. The status line stays as a quiet caption at
 * the sheet's foot so the wait still says what it is waiting for.
 */
@Composable
fun HomeSkeletonScreen(
    statusText: String,
    modifier: Modifier = Modifier,
    /**
     * RW-EMU-1: the escape affordance — present from the first
     * frame of a first-look load, so a slow (or stuck) wait always
     * has the manual door in reach. Null on later loads, where the
     * skeleton is a brief refresh state over known content paths.
     */
    onSetCityInstead: (() -> Unit)? = null
) {
    Column(modifier = modifier.fillMaxSize().background(RunWearColors.Background)) {
        // Photo zone skeleton
        Box(
            modifier = Modifier.fillMaxWidth().height(340.dp)
                .background(RunWearColors.BgCard)
        ) {
            Text(
                text = "RunWear",
                fontFamily = com.runwear.app.ui.theme.GreatVibesFontFamily,
                fontSize = 29.sp,
                color = RunWearColors.TextPrimary,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp)
            )
        }
        // Sheet skeleton: label, location line, hero numeral, pills.
        Column(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(RunWearColors.Surface)
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            HeroShimmerPlaceholder(modifier = Modifier.height(190.dp))
        }
        OutfitListShimmer(itemCount = 3, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(16.dp))
        // RW-60: the settled loading line (frame 46).
        Text(
            text = HomeLoadingCopy.FIRST_RECOMMENDATION,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = RunWearColors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = statusText,
            fontSize = 13.sp,
            color = RunWearColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        if (onSetCityInstead != null) {
            androidx.compose.material3.TextButton(
                onClick = onSetCityInstead,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = com.runwear.app.i18n.AppStrings.firstLookEscape(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = RunWearColors.PineAccent
                )
            }
        }
    }
}
