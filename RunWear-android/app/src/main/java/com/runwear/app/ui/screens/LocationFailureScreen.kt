package com.runwear.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runwear.app.i18n.AppStrings
import com.runwear.app.ui.theme.RunWearColors
import com.runwear.shared.util.LocationErrorReason

/**
 * RW-EMU-1: the location-failure surface.
 *
 * Before this screen existed, a first look that failed for location
 * reasons (permission granted, but no fix — indoors, underground, a
 * cold GPS, a new device) left the user on the loading skeleton
 * forever: the ViewModel recorded the failure in state
 * (`showLocationSetup` + `locationErrorReason`) and no surface
 * rendered it (diagnosis §3). The root router now routes that state
 * here (MainActivity, via FirstLookPolicy).
 *
 * The form is the diagnosis's §7.1 contract: the plain-language
 * reason, a primary Retry that re-runs the current-location flow,
 * and the manual door ("Set a City Instead") into the same picker
 * onboarding uses — never a dead end. For PERMISSION_DENIED the
 * primary action is the grant instead (the root router normally
 * sends that state to PermissionScreen first; this branch keeps the
 * surface correct if it is ever routed here directly).
 *
 * Layout mirrors PermissionScreen: centered status screen on
 * RunWearColors.Background, max-width 600dp column, full-width 52dp
 * primary / outlined actions.
 */
@Composable
fun LocationFailureScreen(
    reason: LocationErrorReason?,
    onRetry: () -> Unit,
    onSetCity: () -> Unit,
    onGrantPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPermissionDenied = reason == LocationErrorReason.PERMISSION_DENIED

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RunWearColors.Background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(32.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.LocationOff,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = RunWearColors.PineAccent
            )

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = AppStrings.firstLookFailTitle(),
                fontFamily = FontFamily.Default,
                fontSize = 28.sp,
                letterSpacing = 0.48.sp,
                color = RunWearColors.TextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = AppStrings.locFailReason(
                    reason ?: LocationErrorReason.UNAVAILABLE
                ),
                fontSize = 14.sp,
                color = RunWearColors.TextSecondary,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )

            Spacer(modifier = Modifier.height(32.dp))

            if (isPermissionDenied) {
                Button(
                    onClick = onGrantPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RunWearColors.Primary
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        "Grant Location Access",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                }
            } else {
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RunWearColors.Primary
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        AppStrings.tryAgain(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onSetCity,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, RunWearColors.SurfaceElevated),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = RunWearColors.TextPrimary
                )
            ) {
                Text(
                    AppStrings.setCityInstead(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp
                )
            }
        }
    }
}
