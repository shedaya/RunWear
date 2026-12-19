package com.runwear.wear.presentation.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold

/**
 * F-0427 — the shared scroll host for every scrollable Wear surface.
 *
 * Why this file exists: Google Play rejected 1.2.41 (vc10056) on
 * Dec 16, 2026 under Wear App Quality Guidelines — "Missing
 * scrollbar": "Your app does not display the scroll bar when the
 * user interacts with a scrollable view." The audit behind the fix
 * found all five scrollable surfaces (Hero, Outfit, Tips, Error,
 * Permission) composed with NO scaffold and NO indicator at all.
 *
 * The cure is the stack AccliMate ships and Play accepts: the
 * Material 2 [Scaffold] with its [PositionIndicator] slot filled,
 * the indicator bound to the SAME scroll state the surface scrolls
 * with. The indicator fades in while the user interacts with the
 * scrollable view and auto-hides afterwards — the behaviour the
 * guideline names. JetGuide's earlier Material 3 ScrollIndicator
 * overlay attempt drew a REPEAT "Missing scrollbar" citation in
 * this studio; do not reintroduce that route.
 *
 * Only the positionIndicator slot is filled. The M2 Scaffold's
 * other slots (vignette, pageIndicator, timeText) default to null
 * in this artifact version and stay unset, so each surface keeps
 * its shipped visuals exactly — the indicator is the only new
 * element. The rest of the Wear UI stays on Material 3; M2 is
 * carried solely for this host (see wear/build.gradle.kts).
 *
 * Two hosts, one per scroll engine the app uses:
 * - [WearListScrollHost] for ScalingLazyColumn surfaces (Outfit,
 *   Tips), bound to the list's [ScalingLazyListState].
 * - [WearColumnScrollHost] for plain `verticalScroll` Column
 *   surfaces (Hero, Error, Permission), bound to the [ScrollState].
 *
 * The gate that pins this behaviour is WearScrollbarGateTest
 * (per-surface, mid-scroll, round + square).
 */
@Composable
internal fun WearListScrollHost(
    listState: ScalingLazyListState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Scaffold(
        modifier = modifier,
        // Black-background fix (Dec 19, 2026): the Scaffold's own
        // backdrop is pinned to pure black explicitly, so no slot
        // of this host can ever paint a non-black ground behind a
        // surface (Wear App Quality "Background not black",
        // rejection of 1.2.42 / submission #12).
        backgroundColor = Color.Black,
        positionIndicator = {
            PositionIndicator(scalingLazyListState = listState)
        },
        content = content
    )
}

@Composable
internal fun WearColumnScrollHost(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Scaffold(
        modifier = modifier,
        // See WearListScrollHost: pure-black Scaffold backdrop.
        backgroundColor = Color.Black,
        positionIndicator = {
            PositionIndicator(scrollState = scrollState)
        },
        content = content
    )
}
