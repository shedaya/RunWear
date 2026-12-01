package com.runwear.app.makeitme

/**
 * Pure decision logic for RW-14 — kept free of Android/network types so
 * the acceptance-critical rules are unit-testable on the JVM:
 *
 * - [PersonalHeroCachePolicy]: the versioned-marker cache (acceptance 16).
 * - [MakeItMeUpsellRules]: the 6th-cell offer's frequency rules (spec §5.2).
 * - [PhotoQualityPolicy]: the in-flow reference-photo quality check
 *   (acceptance 2, spec §7 C3).
 * - [BillingIdentityPolicy]: when RevenueCat must be (re)linked to the
 *   Supabase user id (acceptance 17).
 * - [PhotoIntakePolicy]: which source a photo add comes from —
 *   camera beside library (RW-16.14).
 * - [SignedUrlPolicy]: how a Storage signedURL becomes a display
 *   URL (RW-16.15).
 * - [PersonalLookStatusPolicy]: the server's per-cell look state
 *   (RW-16.16) mapped onto the status the hero renders.
 */

/**
 * RW-16.16: the personal-look status for one cell, as the SERVER
 * reports it in get-personal-hero's `look_state` / `look_reason`
 * (v5+). This — not any local bookkeeping — decides what the user
 * sees at the hero: the persisted requested-cell set once suppressed
 * both re-requests AND the progress line for a cell, so a generation
 * the save flow had requested arrived (or failed) in total silence
 * (the G4 defect; spec §7 G4 superseded, G5/G6 added Nov 1, 2026).
 *
 * The server owns the truth: a look job in flight is MAKING; a
 * verified hero serving with nothing in flight is READY (the hero
 * itself is the state — no label); a terminal failure is FAILED
 * with a coarse reason class (the raw gate/moderation strings never
 * cross the wire); anything else is NONE.
 */
sealed interface PersonalLookStatus {
    data object None : PersonalLookStatus
    data object Making : PersonalLookStatus
    data object Ready : PersonalLookStatus
    data class Failed(val reason: Reason) : PersonalLookStatus

    enum class Reason { QUALITY_REFUSED, SERVICE_REFUSED, ERROR }
}

object PersonalLookStatusPolicy {

    /**
     * Map one get-personal-hero payload onto the status. A payload
     * with no state field at all (a pre-v5 server) falls back to the
     * one inference that was always safe: found means READY, a miss
     * means NONE.
     */
    fun fromServer(found: Boolean, lookState: String?, lookReason: String?): PersonalLookStatus =
        when (lookState) {
            "making" -> PersonalLookStatus.Making
            "ready" -> PersonalLookStatus.Ready
            "failed" -> PersonalLookStatus.Failed(reasonFromServer(lookReason))
            "none" -> PersonalLookStatus.None
            else -> if (found) PersonalLookStatus.Ready else PersonalLookStatus.None
        }

    fun reasonFromServer(lookReason: String?): PersonalLookStatus.Reason =
        when (lookReason) {
            "quality_refused" -> PersonalLookStatus.Reason.QUALITY_REFUSED
            "service_refused" -> PersonalLookStatus.Reason.SERVICE_REFUSED
            else -> PersonalLookStatus.Reason.ERROR
        }
}

/**
 * RW-26: HOW the personal hero on screen was served, under the
 * convergence architecture (design §1, frames 19–21):
 *
 * - EXACT — the cell's own banked photo. No badge.
 * - SCAFFOLD — the user's OWN banked photo carrying the exact
 *   prescription under the nearest conditions, served immediately
 *   while the exact photo generates in the background. It shows AT
 *   ONCE with an honest badge — and the surface stays SILENT: no
 *   upsell copy, no meter draped over home (§9).
 * - STOCK_QUIET — a gate-failed cell serves stock quietly: the home
 *   screen never badges it; the explanation lives one tap away in
 *   the looks library (frame 21).
 */
enum class PersonalServeKind {
    EXACT, SCAFFOLD, STOCK_QUIET,
    // RW-130 (Nov 7, 2026): the fallback ladder's tier 2 — the
    // user's own photo from a neighbouring scenario, served when
    // neither the exact cell nor a same-prescription scaffold is
    // banked. Like SCAFFOLD it is a NON-EXACT personal serve:
    // silent (no pill, no badge, no count), and it swaps silently
    // when the exact cell lands. An unknown serve_tier value from
    // a newer server must NEVER classify as SIMILAR or EXACT —
    // kindFor falls to EXACT only for the exact/absent markers the
    // shipped contract defines; see the forward-compat pin in
    // RwFixWave2PoliciesTest.
    SIMILAR
}

object ScaffoldRenderPolicy {

    fun kindFor(
        status: PersonalLookStatus,
        serveKindRaw: String?,
        found: Boolean
    ): PersonalServeKind = when {
        status is PersonalLookStatus.Failed -> PersonalServeKind.STOCK_QUIET
        found && serveKindRaw == "scaffold" -> PersonalServeKind.SCAFFOLD
        found && serveKindRaw == "similar" -> PersonalServeKind.SIMILAR
        else -> PersonalServeKind.EXACT
    }

    /** True for every non-exact personal serve (scaffold + similar):
     * the photo is the user's own but it is not the requested
     * cell's photo, so no exact-serve label may attach to it. */
    fun isNonExactServe(kind: PersonalServeKind): Boolean =
        kind == PersonalServeKind.SCAFFOLD || kind == PersonalServeKind.SIMILAR

    /** The home badge for a serve kind.
     * GEN-6 WAVE A (RW-34): NO serve kind carries a badge any more.
     * The owner ruled Nov 5, 2026 that the scaffold "Your photo"
     * label is not an approved pill — a scaffold serve is SILENT
     * (see HeroPillPolicy, which likewise resolves scaffold to no
     * pill). This seam stays so every legacy badge call site
     * resolves to silence rather than painting the removed label. */
    fun homeBadge(kind: PersonalServeKind): String? = null
}

/**
 * The named cache trap (acceptance 16): a stored personalized image is
 * replaced server-side (matrix cell lands, replenishment variant rotates
 * in, flagged regeneration completes) and the cell's version marker bumps.
 * The client must show the NEW image on next display — never keep serving
 * a stale cached URL, and never re-download when nothing changed.
 *
 * The server hands out signed URLs with a 1-hour TTL, so a cached URL is
 * only reusable inside a shorter freshness window AND at the same version.
 */
object PersonalHeroCachePolicy {

    /** Reuse window for a cached signed URL (server TTL is 1 h). */
    const val URL_FRESH_MS: Long = 50L * 60L * 1000L

    data class CachedEntry(
        val version: Int,
        val imageUrl: String,
        val fetchedAtMs: Long,
        /**
         * RW-16.27: the backend hero row id — what a personal flag
         * (flag_hero) addresses. The iOS cache entry carries it for
         * the same reason; Android's entry lacked it, which is part
         * of why Android had no personal-flag path. Null for entries
         * persisted before RW-16.27 (they re-derive it on the next
         * fresh serve).
         */
        val heroId: String? = null
    )

    sealed interface Decision {
        /** Show this URL (from cache or freshly served — same handling). */
        data class Serve(
            val imageUrl: String,
            val version: Int,
            val heroId: String? = null
        ) : Decision

        /** No verified personal hero for the cell: the pool hero serves. */
        data object NoPersonalHero : Decision
    }

    /**
     * Decide what to display for one cell.
     *
     * @param cached the locally persisted entry for the cell, if any.
     * @param found the server's `found` flag from get-personal-hero.
     * @param serverVersion the cell's current version marker (may be
     *   non-null even on a miss, when the cell row exists but no hero is
     *   verified yet).
     * @param serverUrl the freshly signed URL when [found] is true.
     * @param serverHeroId the serving hero's backend row id when
     *   [found] is true (get-personal-hero's `hero_id`).
     */
    fun decide(
        cached: CachedEntry?,
        found: Boolean,
        serverVersion: Int?,
        serverUrl: String?,
        nowMs: Long,
        serverHeroId: String? = null
    ): Decision {
        if (!found || serverUrl == null) return Decision.NoPersonalHero
        val version = serverVersion ?: cached?.version ?: 1
        if (cached != null &&
            cached.version == version &&
            cached.imageUrl.isNotBlank() &&
            nowMs - cached.fetchedAtMs in 0 until URL_FRESH_MS
        ) {
            // Same version, URL still fresh: reuse — no re-download, and
            // (critically) the version check above means a REPLACED image
            // (version bump) never takes this branch.
            return Decision.Serve(
                cached.imageUrl, version,
                heroId = cached.heroId ?: serverHeroId
            )
        }
        return Decision.Serve(serverUrl, version, heroId = serverHeroId)
    }
}

/**
 * RW-16.27: why a user flagged one of their OWN personalized heroes —
 * the Android mirror of iOS's PersonalHeroFlagReason (same codes,
 * same labels, same order). [code] is the value the backend's
 * flag_hero action validates (the pool flag vocabulary plus the
 * personal one); the first entry is the spec §4 control, verbatim.
 * For a personal photo every reason routes to flag_hero, never to
 * the pool insert — the pool payload cannot identify a personal
 * hero and would retire nothing.
 */
enum class PersonalHeroFlagReason(val code: String, val label: String) {
    DOESNT_LOOK_LIKE_ME("doesnt_look_like_me", "This doesn't look like me"),
    // GEN-6 WAVE C (RW-62): the settled follow-on reasons
    // (design-spec §17, frame 45) — "Wrong outfit for the weather",
    // then "Something else". The gen-5 backend vocabulary
    // ("Looks broken" / "Inappropriate" / "Doesn't match the
    // outfit") is retired from this sheet.
    WRONG_OUTFIT("outfit_mismatch", "Wrong outfit for the weather"),
    SOMETHING_ELSE("looks_broken", "Something else")
}

/**
 * WS-6 (D-17): the personal flag sheet's presentation hierarchy,
 * per design frame 45 — the lead phrase is the sheet's HEADING,
 * not a row under a generic header, and its consequence is stated
 * in the sheet ("We'll stop showing this photo and make it
 * again."). The heading is itself the lead reason's control
 * (tapping it files DOESNT_LOOK_LIKE_ME); the remaining reasons
 * follow as rows. Pure, so the gate pins the hierarchy.
 */
object PersonalFlagSheetContent {

    /** The reason the heading states — and selects. */
    val headingReason: PersonalHeroFlagReason = PersonalHeroFlagReason.DOESNT_LOOK_LIKE_ME

    /** The heading text: the lead phrase itself. */
    val heading: String = headingReason.label

    /** The consequence line under the heading (frame 45, verbatim). */
    const val HEADING_CONSEQUENCE: String = "We'll stop showing this photo and make it again."

    /** The reasons that remain rows, in their settled order. */
    val rowReasons: List<PersonalHeroFlagReason> =
        PersonalHeroFlagReason.entries.filter { it != headingReason }
}

/**
 * Spec §5.2 frequency rules for the 6th-new-cell subscription card:
 * shown when a free user's allowance is spent and a genuinely new cell
 * has no personal hero; if dismissed, it may reappear on a LATER new
 * cell at most once a week, and never twice for the same cell.
 */
object MakeItMeUpsellRules {

    const val WEEK_MS: Long = 7L * 24L * 3600L * 1000L
    // RW-128 (Sol ruled Nov 7, 2026): the free allowance is 10,
    // landed as ONE aligned change — server gates and both clients
    // together. This constant is the single client source; every
    // free-count string derives from it so the surfaces can never
    // disagree about the number again.
    const val FREE_ALLOWANCE: Int = 10

    fun shouldShow(
        personalizationOn: Boolean,
        entitled: Boolean,
        freeGenerationsUsed: Int,
        cellHasPersonalHero: Boolean,
        cellGenerationPending: Boolean,
        combinationId: String,
        lastDismissedAtMs: Long,
        lastDismissedCell: String?,
        nowMs: Long
    ): Boolean {
        if (!personalizationOn || entitled) return false
        if (freeGenerationsUsed < FREE_ALLOWANCE) return false
        if (cellHasPersonalHero || cellGenerationPending) return false
        if (lastDismissedCell != null && lastDismissedCell == combinationId) return false
        if (lastDismissedAtMs > 0L && nowMs - lastDismissedAtMs < WEEK_MS) return false
        return true
    }
}

/** The in-flow rejection classes (spec §7 C3a–C3d + §10.4). */
enum class PhotoRejection {
    FACE_UNCLEAR,
    MULTIPLE_PEOPLE,
    TOO_DARK,
    TOO_CLOSE,
    /** WS-6 (F-1): the subject face's in-plane roll is beyond the
     *  gate and was not a correctable quarter-turn — the photo is
     *  sideways/tilted and must be retaken upright. */
    ROTATED,

    /** GEN-6 WAVE A (RW-50): the face is too small in the frame —
     *  design-spec §10.4's class, which the gen-5 enum lacked, so
     *  the settled copy could never render. */
    FACE_TOO_SMALL,

    /** GEN-6 WAVE A (RW-50): the head is turned away beyond the
     *  guided capture's straight-on gate — §10.4 judges head-turn
     *  on upload as well as in the guided checks. */
    TURNED_AWAY,

    /** RW-180 (Nov 26, 2026): the source image itself is too
     *  small — below the resolution floor — so no crop of it can
     *  carry the face detail the generator reads. Judged on the
     *  ORIGINAL pixel dimensions, before any downscale. */
    TOO_LOW_RESOLUTION
}

/**
 * The reference-photo quality gate's decision (acceptance 2): a failing
 * photo is rejected IN the flow with a specific reason, never uploaded.
 * Inputs are measured by [PhotoQualityChecker] (ML Kit face detection +
 * a bitmap luminance sample); the decision itself is pure.
 *
 * RW-26 F7 harmonization: the check order is ONE order on both
 * platforms — face-count first (none -> FACE_UNCLEAR, more than one ->
 * MULTIPLE_PEOPLE), then darkness, then too-close. Android previously
 * judged darkness before face count; iOS judged count before darkness;
 * both now use this order. PhotoIntakePolicy defines routing only (no
 * check order), so the harmonized order lives here.
 *
 * GEN-6 WAVE A (RW-50): the order gains the two §10.4 judgements
 * the gen-5 gate never made on upload — head-turn (after the roll
 * gate, against the guided capture's own straight-on threshold)
 * and face-too-small (after darkness, against the guided capture's
 * own minimum face fraction) — so the upload door and the guided
 * door judge a photo by the same checks, and every §10.4 rejection
 * class is reachable.
 */
object PhotoQualityPolicy {

    /** Mean luminance (0.0–1.0) below which a photo is "too dark". */
    const val MIN_MEAN_LUMINANCE: Double = 0.16

    /** A face wider than this fraction of the frame is "cropped too close". */
    const val MAX_FACE_WIDTH_FRACTION: Float = 0.80f

    /**
     * RW-180 (Nov 26, 2026): the FACE's own mean luminance floor.
     * The whole-frame mean can pass on a bright background while
     * the face itself sits in shadow (backlit) — the dawn/dusk
     * failure class the calibration kept hitting. Judged two ways:
     * the face's absolute mean, and the face against its own frame
     * (a face far darker than its surroundings is backlit however
     * bright the frame reads). Grounding (Nov 26 calibration refs,
     * measured): the three accepted references read face means
     * 0.35–0.43 and face/frame ratios 0.79–1.02 — both lines sit
     * well clear of them.
     */
    const val MIN_FACE_MEAN_LUMINANCE: Double = 0.14

    /** Face mean below this fraction of the frame mean = backlit. */
    const val MIN_FACE_TO_FRAME_LUMINANCE_RATIO: Double = 0.60

    /**
     * RW-180: the resolution floor, judged on the ORIGINAL image
     * (the checker downscales for measurement; the floor reads the
     * source bounds). Below ~1 MP / an 800 px short edge the face
     * crop the generator reads is too coarse to hold identity.
     * Grounding: the weakest real reference on record (960×1280,
     * 1.23 MP) passes this floor and is rejected by the face-size
     * line instead — resolution is the floor for a different class
     * (thumbnails, messaging-compressed images), not a second
     * verdict on the same photo.
     */
    const val MIN_IMAGE_SHORT_EDGE_PX: Int = 800
    const val MIN_IMAGE_PIXELS: Long = 1_000_000L

    fun decide(
        faceCount: Int,
        largestFaceWidthFraction: Float,
        meanLuminance: Double,
        subjectHeadRollDegrees: Float = 0f,
        maxAbsHeadTurnDegrees: Float = 0f,
        faceMeanLuminance: Double = meanLuminance,
        imageShortEdgePx: Int = Int.MAX_VALUE,
        imagePixelCount: Long = Long.MAX_VALUE
    ): PhotoRejection? {
        if (faceCount == 0) return PhotoRejection.FACE_UNCLEAR
        if (faceCount > 1) return PhotoRejection.MULTIPLE_PEOPLE
        // WS-6 (F-1): the roll gate sits right after the face-count
        // checks — orientation is a framing defect of the one subject
        // face, judged before exposure/framing-size. A photo reaching
        // here with roll beyond the gate was not EXIF-correctable and
        // not a clean quarter-turn (the checker corrects those), so
        // it is rejected for retake, never waved through sideways.
        if (!IntakeOrientation.rollWithinGate(subjectHeadRollDegrees)) {
            return PhotoRejection.ROTATED
        }
        // GEN-6 (RW-50): head-turn, judged on upload per §10.4 with
        // the guided capture's straight-on gate as the threshold.
        if (maxAbsHeadTurnDegrees > GuidedSelfieChecks.MAX_HEAD_TURN_DEGREES) {
            return PhotoRejection.TURNED_AWAY
        }
        if (meanLuminance < MIN_MEAN_LUMINANCE) return PhotoRejection.TOO_DARK
        // RW-180: the face's own light — underexposed face, or a
        // face dark against a bright frame (backlit). Same TOO_DARK
        // class and copy: the remedy is identical (face the light).
        if (faceMeanLuminance < MIN_FACE_MEAN_LUMINANCE ||
            faceMeanLuminance < meanLuminance * MIN_FACE_TO_FRAME_LUMINANCE_RATIO
        ) {
            return PhotoRejection.TOO_DARK
        }
        // GEN-6 (RW-50): face-too-small — the §10.4 class the gen-5
        // enum lacked; the threshold is the guided checks' own.
        if (largestFaceWidthFraction < GuidedSelfieChecks.MIN_FACE_WIDTH_FRACTION) {
            return PhotoRejection.FACE_TOO_SMALL
        }
        // RW-180: resolution floor — after face size, so a photo
        // that fails both reports the framing problem first (the
        // calibration's far-away reference reads FACE_TOO_SMALL).
        if (imageShortEdgePx < MIN_IMAGE_SHORT_EDGE_PX ||
            imagePixelCount < MIN_IMAGE_PIXELS
        ) {
            return PhotoRejection.TOO_LOW_RESOLUTION
        }
        if (largestFaceWidthFraction > MAX_FACE_WIDTH_FRACTION) return PhotoRejection.TOO_CLOSE
        return null
    }

    /** The spec §7 C3 / §10.4 string for a rejection. */
    fun stringFor(rejection: PhotoRejection): String = when (rejection) {
        PhotoRejection.FACE_UNCLEAR -> MakeItMeStrings.C3A_REJECT_FACE_UNCLEAR
        PhotoRejection.MULTIPLE_PEOPLE -> MakeItMeStrings.C3B_REJECT_MULTIPLE
        PhotoRejection.TOO_DARK -> MakeItMeStrings.C3C_REJECT_TOO_DARK
        PhotoRejection.TOO_CLOSE -> MakeItMeStrings.C3D_REJECT_TOO_CLOSE
        PhotoRejection.ROTATED -> MakeItMeStrings.C3G_REJECT_ROTATED
        PhotoRejection.FACE_TOO_SMALL -> MakeItMeStrings.C3H_REJECT_FACE_TOO_SMALL
        PhotoRejection.TURNED_AWAY -> MakeItMeStrings.C3I_REJECT_TURNED_AWAY
        PhotoRejection.TOO_LOW_RESOLUTION -> MakeItMeStrings.C3J_REJECT_LOW_RESOLUTION
    }
}

/**
 * Acceptance 17: RevenueCat's app_user_id must BE the Supabase user id,
 * so a Play purchase is findable by the backend (the webhook consumer
 * and the reconcile-personal-entitlement backstop both key on the
 * Supabase uid). Until the client links the two, the SDK runs under a
 * generated "$RCAnonymousID:…" id and Android purchases are invisible
 * to the server — the exact failure RW-16.12 proved on iOS's billing
 * hop. (iOS configures Purchases with the Supabase uid from the start;
 * Android configures at process start, before any session exists, so
 * the link happens via logIn as soon as the anonymous session lands.)
 *
 * The rule: link exactly when there is a Supabase uid to link TO and
 * RevenueCat is not already running under it. Re-linking the same id
 * is skipped — logIn is not free (it can merge identities), so the
 * sync points (bootstrap, entitlement change, purchase) stay cheap
 * and idempotent.
 */
object BillingIdentityPolicy {

    fun shouldLogIn(currentRcAppUserId: String?, supabaseUserId: String?): Boolean {
        val uid = supabaseUserId?.takeIf { it.isNotBlank() } ?: return false
        return currentRcAppUserId != uid
    }
}

/**
 * RW-137 (2026-11-25, subscription-as-identity — Sol's ruling,
 * Nov 7, 2026: "Premium keeps your looks. New phone or reinstall —
 * restore your purchase and they're back."): the client's reading
 * of the bank outcome the entitlement reconcile resolves
 * SERVER-SIDE. The personal bank is keyed to the SUBSCRIPTION, not
 * the device uid, so there is no client-side re-keying step left:
 * the reconcile response's `bank` object already names the bank
 * this caller resolves to, and this policy only decides what the
 * Restore Purchases action says about it and whether the resolved
 * bank holds reference photos.
 *
 * The states are the server's: "restored" (the bank belonged to a
 * prior uid of the same subscription), "own" (the bank is already
 * the caller's), and "new" (no bank existed for the subscription
 * yet). A null state means no bank was resolved (a pre-RW-137
 * response or a resolution outage) — the subscription itself is
 * still active, and the copy says only that.
 */
object BankOutcomePolicy {

    const val SUBSCRIPTION_ACTIVE: String = "Your subscription is active."

    const val RESTORED_NO_LOOKS: String =
        "Restored — your subscription is back. No saved looks were found for it."

    const val NEW_NO_LOOKS: String =
        "Your subscription is active. No saved looks were found for it."

    fun restoredWithLooks(looks: Int): String =
        if (looks == 1) {
            "Restored — your subscription and your 1 saved look is back."
        } else {
            "Restored — your subscription and your $looks saved looks are back."
        }

    fun ownWithLooks(looks: Int): String =
        if (looks == 1) {
            "Your subscription is active — 1 saved look on this account."
        } else {
            "Your subscription is active — $looks saved looks on this account."
        }

    /**
     * The Restore Purchases message for one bank outcome. Null
     * when the caller is not entitled — the not-entitled flow
     * (no-subscription failure) owns that case and this policy
     * must not paper over it.
     */
    fun restoreMessage(entitled: Boolean, bankState: String?, bankLooks: Int): String? {
        if (!entitled) return null
        return when (bankState) {
            "restored" ->
                if (bankLooks > 0) restoredWithLooks(bankLooks) else RESTORED_NO_LOOKS
            "own" ->
                if (bankLooks > 0) ownWithLooks(bankLooks) else SUBSCRIPTION_ACTIVE
            "new" -> NEW_NO_LOOKS
            // No bank resolved, or a state this build doesn't know:
            // the subscription is active and nothing more is proven.
            else -> SUBSCRIPTION_ACTIVE
        }
    }

    /** True when the resolved bank holds reference photos — a
     *  restored user whose photos live in the bank must not be
     *  prompted to re-upload them. */
    fun hasBankReferences(bankRefs: Int): Boolean = bankRefs > 0
}

/**
 * RW-16.14: the photo intake offers the camera beside the library
 * (Sol, Oct 31: "Both apps should allow camera not just photo
 * roll"). The capture runs through the platform camera intent
 * (ActivityResultContracts.TakePicture into a FileProvider file),
 * which needs NO camera permission in the manifest and returns a
 * full-resolution photo — the same Uri shape the library picker
 * produces, so a capture enters the identical PhotoQualityChecker
 * path with no second pipeline.
 *
 * The rule mirrors the iOS PhotoIntakeRouting: a library request is
 * never diverted; a camera request goes to the camera when one can
 * be launched, and otherwise falls back to the library WITH the
 * honest note — never a dead end. (The intent route has no
 * permission-denied state; the only can't is "no camera to launch",
 * which the screens layer also covers if the launch itself throws.)
 */
object PhotoIntakePolicy {

    enum class Source { CAMERA, LIBRARY }

    sealed interface Route {
        data object Camera : Route
        data object Library : Route

        /** Camera asked for but unusable: library, with the reason shown. */
        data class LibraryWithNote(val note: String) : Route
    }

    /** Verbatim-identical to the iOS routing's unavailable note. */
    const val CAMERA_UNAVAILABLE_NOTE = "No camera is available here — choose from your library instead."

    fun route(requested: Source, cameraAvailable: Boolean): Route = when (requested) {
        Source.LIBRARY -> Route.Library
        Source.CAMERA ->
            if (cameraAvailable) Route.Camera
            else Route.LibraryWithNote(CAMERA_UNAVAILABLE_NOTE)
    }
}

/**
 * RW-16.15: the Storage API's `signedURL` is relative to the
 * STORAGE endpoint root (`/storage/v1`), NOT the host root. vc21
 * joined it to the bare host, so every Your Photos tile URL 404'd
 * and Coil painted nothing over the bare tile box — the photos had
 * saved fine; they could simply never display (proven live in the
 * RW-16.15 trace: host-root join → HTTP 404, `/storage/v1` join →
 * 206 image/jpeg, against the user's real reference photo).
 *
 * The rule: absolute URLs pass through untouched; a relative
 * signedURL resolves under `/storage/v1`.
 */
object SignedUrlPolicy {

    fun resolve(baseUrl: String, signedURL: String): String = when {
        signedURL.startsWith("http") -> signedURL
        signedURL.startsWith("/") -> "$baseUrl/storage/v1$signedURL"
        else -> "$baseUrl/storage/v1/$signedURL"
    }
}

/**
 * RW-16.15(iv): the session-replacement guard.
 *
 * The anonymous Supabase identity IS the user's account: photos,
 * profile, entitlement, and the free-generation counter all key off
 * it, and nothing anywhere can re-merge a replacement into it. The
 * pre-guard session flow treated ANY refresh failure as a dead
 * session: it cleared the stored session and minted a fresh
 * anonymous uid, silently orphaning everything under the old one.
 * That fold was unsafe because the refresh helper could not tell a
 * definitive server rejection (refresh token unknown/revoked — the
 * identity really is gone) from a transient transport failure (the
 * refresh may even have SUCCEEDED server-side: Supabase refresh
 * tokens rotate on use, so a response lost in transit leaves the
 * client's stored token dead while the account is perfectly alive).
 *
 * The rule this policy owns:
 *  - no stored session → mint (fresh install, post-erasure);
 *  - stored session with a live token → reuse;
 *  - refresh succeeds → store and use the refreshed session;
 *  - refresh DEFINITIVELY REJECTED by the server (the token
 *    endpoint refused the token itself: HTTP 400/401/403) → the
 *    identity is gone; clear and mint is the legitimate recovery;
 *  - refresh outcome UNKNOWN (transport error, 5xx, unparseable —
 *    and 408/409/425/429: a rate-limited or otherwise transiently
 *    refused refresh says nothing about the token's validity, and
 *    GoTrue rate-limits this endpoint) → KEEP the stored session
 *    untouched and let this call fail; the next call retries the
 *    refresh. A stored uid is never replaced on an unproven failure.
 */
object SessionGuardPolicy {

    /** What the refresh attempt established — nothing in between. */
    enum class RefreshOutcome { SUCCEEDED, REJECTED, UNKNOWN }

    enum class Action {
        MINT_FRESH,
        REUSE_STORED,
        USE_REFRESHED,
        CLEAR_AND_MINT,
        KEEP_STORED_AND_FAIL
    }

    /**
     * The HTTP-status half of the refresh classification (the
     * success half also needs the body: parseable → SUCCEEDED,
     * unparseable → UNKNOWN; the service decides that part).
     * REJECTED is restricted to 400/401/403 — the statuses with
     * which the token endpoint definitively refuses a refresh
     * token. Every other non-success status is UNKNOWN: 408, 409,
     * 425, and 429 (rate limiting) are transient server states, and
     * a 5xx is a server failure — none of them proves the stored
     * token invalid, so none of them may cost the user their uid.
     */
    fun classifyHttpFailure(statusCode: Int): RefreshOutcome = when (statusCode) {
        400, 401, 403 -> RefreshOutcome.REJECTED
        else -> RefreshOutcome.UNKNOWN
    }

    fun decide(
        hasStoredSession: Boolean,
        storedTokenValid: Boolean,
        refreshOutcome: RefreshOutcome?
    ): Action = when {
        !hasStoredSession -> Action.MINT_FRESH
        storedTokenValid -> Action.REUSE_STORED
        else -> when (refreshOutcome) {
            RefreshOutcome.SUCCEEDED -> Action.USE_REFRESHED
            RefreshOutcome.REJECTED -> Action.CLEAR_AND_MINT
            RefreshOutcome.UNKNOWN, null -> Action.KEEP_STORED_AND_FAIL
        }
    }
}

/**
 * Gen-3 WS-D/X-9 (Nov 4, 2026): THE single meter seam for Android.
 *
 * Diagnosis of why gen-2's W-18 discipline did not hold on Android:
 * W-18's "one counter, one spelling seam" (a shared FreeLooksMeter)
 * was implemented on iOS only — no such type existed in the Android
 * codebase. Android Settings composed its meter directly from
 * `PersonalState.freeGenerationsUsed`, a server mirror that (a) the
 * server increments ONLY when a look is DELIVERED, and (b) the
 * client re-read only at ViewModel init / explicit refresh — never
 * when Settings opened, and never with any in-flight input. The
 * repository DID learn about in-flight looks (noteLookStatus /
 * cellLookFor → lastKnownStatus), but that map was private,
 * per-cell, and never surfaced to Settings, so while a generation
 * was visibly in flight the Settings block could only print the
 * settled delivered count ("0 of 5 free looks used") — a number
 * that is true of deliveries and false as a description of the
 * user's state at that moment. A re-read patch on the same seam
 * cannot fix this: re-reading the same delivered-only counter at
 * the charge moment still yields 0 while the first look is making.
 * The fix is a different input, not a fresher read of the old one:
 * this seam composes the status block from BOTH the delivered
 * count AND the repository's any-look-making state (now exposed
 * on PersonalState), so the block can never present a settled
 * number while the flow says a look is in flight.
 */
object FreeLooksMeter {

    /** The free allowance every surface meters against. */
    const val ALLOWANCE: Int = MakeItMeUpsellRules.FREE_ALLOWANCE

    /**
     * GEN-6 WAVE A (DA-08): the displayed used count, clamped to
     * the allowance. The server counter is delivered-truth, but a
     * surface must never print "7 of 5".
     */
    fun displayedUsed(deliveredUsed: Int): Int =
        deliveredUsed.coerceIn(0, ALLOWANCE)

    /**
     * GEN-6 WAVE A (DA-08): the displayed in-flight count. The two
     * meter inputs double-count: the repository's per-cell status
     * map still says Making for a cell whose delivery has ALREADY
     * incremented the delivered counter whenever the delivery was
     * learned through a counter refresh (bank fill, another
     * surface) rather than through that cell's own status read —
     * so raw used + raw making printed 6 and 7 against an
     * allowance of 5 in the owner's recording. The in-flight count
     * a surface may show is bounded by the allowance the delivered
     * count has not already consumed: used + making ≤ allowance on
     * EVERY surface, by construction.
     */
    fun displayedMaking(deliveredUsed: Int, looksMaking: Int): Int =
        looksMaking.coerceIn(0, ALLOWANCE - displayedUsed(deliveredUsed))

    /** The status block's lines, composed as ONE block: status
     *  line first, meter line second. Subscribed users carry no
     *  meter — their settled subscribed line stands instead. */
    fun block(deliveredUsed: Int, looksMaking: Int, subscribed: Boolean): List<String> =
        if (subscribed) {
            listOf(MakeItMeStrings.S3_STATUS, MakeItMeStrings.S5_STATE_C_SUB)
        } else {
            listOf(
                statusLine(displayedMaking(deliveredUsed, looksMaking) > 0),
                meterLine(deliveredUsed, looksMaking)
            )
        }

    fun statusLine(lookMaking: Boolean): String =
        if (lookMaking) MakeItMeStrings.S26_MAKING_STATUS else MakeItMeStrings.S3_STATUS

    /**
     * The meter line: the DELIVERED count, and — while looks are
     * generating — the in-flight looks stated as pending in the
     * same line, so the number can never read as settled truth
     * the flow contradicts. Both numbers pass through the DA-08
     * clamp above, so their sum can never exceed the allowance.
     *
     * GEN-5 (RW-29 FA-10): the pending count is the REAL
     * in-flight count from the repository's per-cell status map.
     * The gen-4 seam took a single Boolean, so the line always
     * read "1 look is being made" however many looks were
     * actually in flight.
     */
    fun meterLine(deliveredUsed: Int, looksMaking: Int): String {
        val base = MakeItMeStrings.s4FreeUsed(displayedUsed(deliveredUsed))
        val making = displayedMaking(deliveredUsed, looksMaking)
        return when {
            making <= 0 -> base
            making == 1 -> "$base · 1 look is being made"
            else -> "$base · $making looks are being made"
        }
    }

    /**
     * The paywall's meter line, from the same seam and inputs.
     * GEN-5 (RW-28 item 29): the line is the VERBATIM settled
     * string — the in-flight state is carried by the hero pill and
     * the generating states, never by appending prose to the meter.
     * GEN-6 (DA-08): the used count is the clamped display count.
     */
    fun paywallLine(deliveredUsed: Int, lookMaking: Boolean): String =
        MakeItMeStrings.u2MeterLine(displayedUsed(deliveredUsed))
}
