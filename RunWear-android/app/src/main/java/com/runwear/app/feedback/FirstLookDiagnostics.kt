package com.runwear.app.feedback

import com.runwear.shared.domain.usecase.GetOutfitRecommendationUseCase
import org.json.JSONObject

/**
 * RW-EMU-1: the first look's outcome record.
 *
 * The first-look dead end was invisible in production data — it was
 * found by a camera, not by metrics (diagnosis §5.13). This files
 * one automated report per first-look outcome (content reached, or
 * a failure form shown) under the automated `diagnostics` category,
 * through the same [TelemetryClient] door as [HeroServeDiagnostics]:
 * step names, outcome and failure bucket, and the elapsed time —
 * never coordinates, never a place name.
 *
 * Filing is best-effort and fire-and-forget, like the hero-serve
 * filings: a failed send is dropped, never queued.
 */
object FirstLookDiagnostics {

    fun payload(
        step: String,
        outcome: String,
        bucket: String,
        durationMs: Long,
        appVersion: String,
        installId: String
    ): JSONObject {
        // The bundle rides the intake's strict allowlist
        // (runwear-feedback/1), so it carries only the allowlisted
        // engineVersion and every first-look fact rides in the text.
        val bundle = JSONObject().apply {
            put("engineVersion", GetOutfitRecommendationUseCase.ENGINE_VERSION)
        }
        return TelemetryPayloads.feedback(
            appVersion = appVersion,
            installId = installId,
            categoryId = FeedbackRouting.automatedCategoryId(AutomatedReportCategory.DIAGNOSTICS),
            text = "first_look step=$step outcome=$outcome bucket=$bucket durationMs=$durationMs",
            replyEmail = null,
            entryPoint = "first_look",
            bundle = bundle
        )
    }
}
