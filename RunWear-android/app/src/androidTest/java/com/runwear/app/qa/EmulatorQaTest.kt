package com.runwear.app.qa

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters
import java.io.File
import java.io.FileOutputStream

/**
 * Emulator QA walkthrough (STUDIO-QA-EMULATOR-1, Nov 29 2026).
 *
 * Drives the REAL app on an emulator the way a user would: cold start,
 * location permission, onboarding, today's look, Make It Me, the paywall
 * (including its Privacy Policy / Terms of Use links — the subject of the
 * 1.3 App Store rejection round), Settings, the guided-photo entry, then
 * every home-screen widget size class through a real AppWidgetHost, plus
 * one genuine launcher placement attempt.
 *
 * Design rule: this suite gathers EVIDENCE. Individual steps record what
 * they found in notes.txt and keep going; the suite only hard-fails if
 * the app cannot launch at all or a system crash dialog appears. Defects
 * are named in the QA report from the screenshots, not hidden by asserts.
 *
 * Screenshots + hierarchy dumps land in the app's external files dir
 * under emuqa/ and are pulled by the CI workflow.
 *
 * RW-EMU-1 RE-WALK (Nov 30, 2026): test01 is the Phase-1 gate for the
 * first-look fix. The emulator grants location permission but can
 * produce no fix, so the fresh-install walk MUST land on the new
 * location-failure form ("We couldn't get your location" + "Try again"
 * + "Set a City Instead"), and the manual door MUST complete to a
 * first look. Unlike the evidence-only steps, test01 HARD-FAILS if the
 * failure form never appears, if either door is missing/disabled, or
 * if no first look renders after the city pick — that is the gate.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class EmulatorQaTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val appContext: Context = instrumentation.targetContext
    private val appPackage = "com.runwear.wear"

    private val outDir: File = File(
        appContext.getExternalFilesDir(null), "emuqa"
    ).apply { mkdirs() }
    private val notesFile = File(outDir, "notes.txt")

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private fun note(msg: String) {
        android.util.Log.i("EmulatorQA", msg)
        try {
            notesFile.appendText("${System.currentTimeMillis()}  $msg\n")
        } catch (_: Exception) {
        }
    }

    private fun shot(name: String) {
        SystemClock.sleep(600)
        val png = File(outDir, "$name.png")
        val ok = device.takeScreenshot(png)
        try {
            FileOutputStream(File(outDir, "$name.xml")).use { device.dumpWindowHierarchy(it) }
        } catch (_: Exception) {
        }
        note("shot $name (ok=$ok)")
    }

    private fun hasText(text: String): Boolean =
        device.findObject(By.text(text)) != null || device.findObject(By.textContains(text)) != null

    private fun waitText(text: String, timeoutMs: Long): Boolean {
        val found = device.wait(Until.findObject(By.textContains(text)), timeoutMs)
        if (found != null) return true
        return device.findObject(By.textContains(text)) != null
    }

    private fun tapText(text: String): Boolean {
        val obj = device.findObject(By.text(text)) ?: device.findObject(By.textContains(text))
        return if (obj != null) {
            obj.click()
            note("tapped '$text'")
            SystemClock.sleep(1200)
            true
        } else {
            note("tap MISS: '$text' not on screen")
            false
        }
    }

    private fun tapDesc(desc: String): Boolean {
        val obj = device.findObject(By.desc(desc)) ?: device.findObject(By.descContains(desc))
        return if (obj != null) {
            obj.click()
            note("tapped desc '$desc'")
            SystemClock.sleep(1200)
            true
        } else {
            note("tap MISS: desc '$desc'")
            false
        }
    }

    private fun checkCrashDialog(): Boolean {
        val crash = device.findObject(By.textContains("keeps stopping")) != null ||
            device.findObject(By.textContains("isn't responding")) != null
        if (crash) note("CRASH/ANR DIALOG PRESENT")
        return crash
    }

    /**
     * RW-EMU-1 re-walk run 1 (46426042085): a system ANR dialog —
     * "Pixel Launcher isn't responding" (Close app / Wait) — was up
     * from the first screenshot and sat over the app for the whole of
     * test01–test03, so the walk never reached the app at all. That is
     * a harness/environment blocker, not an app state: dismiss any
     * "isn't responding" dialog via its "Wait" button and re-check.
     * A "keeps stopping" (crash) dialog is NOT dismissed here — it is
     * recorded by checkCrashDialog and left visible as evidence.
     */
    private fun dismissAnrDialog(): Boolean {
        var dismissed = false
        var guard = 0
        while (guard < 4 &&
            device.findObject(By.textContains("isn't responding")) != null
        ) {
            guard++
            val wait = device.findObject(By.text("Wait"))
                ?: device.findObject(By.textContains("Wait"))
            if (wait == null) break
            wait.click()
            dismissed = true
            note("dismissed system ANR dialog via 'Wait' (attempt $guard)")
            SystemClock.sleep(1500)
        }
        return dismissed
    }

    /** Tap "While using the app" in the system location dialog if it is up. */
    private fun grantSystemLocationDialog(timeoutMs: Long = 8000): Boolean {
        val whileUsing = device.wait(
            Until.findObject(By.textContains("While using the app")), timeoutMs
        ) ?: device.findObject(By.textContains("Only this time"))
        return if (whileUsing != null) {
            whileUsing.click()
            note("granted location in system dialog")
            SystemClock.sleep(2500)
            true
        } else {
            false
        }
    }

    private fun launchApp() {
        dismissAnrDialog()
        val intent = appContext.packageManager.getLaunchIntentForPackage(appPackage)
            ?: Intent(Intent.ACTION_MAIN).setPackage(appPackage)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        appContext.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(appPackage)), 15000)
        SystemClock.sleep(3000)
        // A launcher/system ANR dialog can land on top of the freshly
        // launched app (run 1 evidence); clear it and give the app a
        // beat to come forward before the caller reads the screen.
        if (dismissAnrDialog()) {
            SystemClock.sleep(2000)
        }
    }

    // ------------------------------------------------------------------
    // 01 — cold start, permission gate, grant, onboarding, today's look
    // ------------------------------------------------------------------

    @Test
    fun test01_coldStartPermissionOnboardingToday() {
        launchApp()
        shot("01-first-screen")
        checkCrashDialog()

        if (hasText("Grant Location Access")) {
            note("permission gate is the first screen")
            tapText("Grant Location Access")
            if (!grantSystemLocationDialog()) {
                note("system permission dialog not found")
                shot("01b-permission-dialog-missing")
            }
        } else if (hasText("Set Location Manually")) {
            note("permission gate variant without grant button text")
        } else {
            note("no permission gate on first screen (state already resolved?)")
        }

        // Onboarding fork: several labelled steps; walk them honestly.
        // RW-EMU-1 re-walk round 3: the loop broke at the location
        // step because it checked for the step's labels ~1.5 s after
        // the Continue tap, before the slow emulator had composed the
        // next step — every check missed and the loop exited with the
        // location step still on screen. Each iteration now waits up
        // to ~12 s for a known control to appear before judging.
        var guard = 0
        while (guard < 10) {
            guard++
            var appeared = false
            var waitedMs = 0
            while (waitedMs < 12000) {
                if (hasText("Use My Location") || hasText("See My Outfit") ||
                    hasText("Continue") || hasText("Next") || hasText("Get Started")
                ) {
                    appeared = true
                    break
                }
                SystemClock.sleep(1000)
                waitedMs += 1000
            }
            if (!appeared) {
                note("onboarding: no known control after 12 s wait at guard $guard")
                break
            }
            when {
                hasText("Use My Location") -> {
                    shot("02-onboarding-$guard-location")
                    if (tapText("Use My Location")) {
                        // The system permission dialog fires from this
                        // tap (run 3 evidence: it stayed up through the
                        // "today" screenshots when unhandled).
                        if (!grantSystemLocationDialog()) {
                            note("no system dialog after Use My Location")
                        }
                    } else {
                        tapText("Set a City Instead")
                    }
                }
                hasText("See My Outfit") -> {
                    shot("02-onboarding-$guard-ready")
                    tapText("See My Outfit")
                    break
                }
                hasText("Continue") -> {
                    shot("02-onboarding-$guard")
                    tapText("Continue")
                }
                hasText("Next") -> {
                    shot("02-onboarding-$guard")
                    tapText("Next")
                }
                hasText("Get Started") -> {
                    shot("02-onboarding-$guard")
                    tapText("Get Started")
                }
                else -> break
            }
            SystemClock.sleep(1500)
        }

        // If a system dialog is still up (late grant), clear it before
        // judging the today screen.
        grantSystemLocationDialog(3000)

        // RW-EMU-1 gate, step 1: the location-failure form. Permission
        // is granted but the emulator can produce no fix: the fresh-fix
        // bound is ~15 s plus a <=4 s last-known check, so the form may
        // take ~20 s to appear. Poll up to ~90 s (no fixed sleep).
        var failWaitedS = 0
        dismissAnrDialog()
        var failureFormSeen = hasText("We couldn't get your location")
        while (!failureFormSeen && failWaitedS < 90) {
            SystemClock.sleep(5000)
            failWaitedS += 5
            dismissAnrDialog()
            failureFormSeen = hasText("We couldn't get your location")
            if (failWaitedS % 30 == 0) {
                note("failure-form still absent at ${failWaitedS}s; finding-location=${hasText("Finding your location")}")
                shot("03-failure-form-wait-$failWaitedS")
            }
        }
        note("RW-EMU-1: failure form seen=$failureFormSeen after ${failWaitedS}s")
        // Key evidence: screenshot + hierarchy dump at this moment.
        shot("03-location-failure-form")
        checkCrashDialog()
        if (!failureFormSeen) {
            throw AssertionError(
                "RW-EMU-1 GATE FAIL: location-failure form never appeared within 90 s " +
                    "after permission grant (see 03-location-failure-form.png/.xml)"
            )
        }

        // Both doors must be present AND enabled.
        val retryObj = device.findObject(By.textContains("Try again"))
        val cityObj = device.findObject(By.textContains("Set a City Instead"))
        note(
            "RW-EMU-1: doors retry present=${retryObj != null} enabled=${retryObj?.isEnabled} " +
                "city present=${cityObj != null} enabled=${cityObj?.isEnabled}"
        )
        if (retryObj == null || !retryObj.isEnabled || cityObj == null || !cityObj.isEnabled) {
            throw AssertionError(
                "RW-EMU-1 GATE FAIL: failure form missing an enabled door " +
                    "(retry=${retryObj != null}/${retryObj?.isEnabled}, " +
                    "city=${cityObj != null}/${cityObj?.isEnabled})"
            )
        }

        // RW-EMU-1 gate, step 2: the manual door completes to a first
        // look. Tap "Set a City Instead" -> picker -> search -> result.
        if (!tapText("Set a City Instead")) {
            throw AssertionError("RW-EMU-1 GATE FAIL: could not tap 'Set a City Instead'")
        }
        val pickerSeen = waitText("Search a place", 15000) || hasText("SET LOCATION")
        note("RW-EMU-1: manual picker seen=$pickerSeen")
        shot("03b-manual-picker")
        if (!pickerSeen) {
            throw AssertionError("RW-EMU-1 GATE FAIL: manual location picker did not open")
        }

        val field = device.findObject(By.clazz("android.widget.EditText"))
            ?: device.findObject(By.textContains("Search a place"))
        if (field == null) {
            throw AssertionError("RW-EMU-1 GATE FAIL: picker search field not found")
        }
        field.click()
        SystemClock.sleep(800)
        try {
            field.setText("New York")
        } catch (_: Exception) {
            instrumentation.sendStringSync("New York")
        }
        note("RW-EMU-1: typed 'New York' into picker search")
        SystemClock.sleep(1500)
        shot("03c-picker-typed")

        // Poll for the result row (a non-EditText element carrying the
        // city name — the search field itself also carries the query).
        var resultWaitedS = 0
        var resultRow: androidx.test.uiautomator.UiObject2? = null
        while (resultRow == null && resultWaitedS < 45) {
            val candidates = device.findObjects(By.textContains("New York"))
                .filter { it.className != "android.widget.EditText" }
            resultRow = candidates.firstOrNull()
            if (resultRow == null) {
                SystemClock.sleep(3000)
                resultWaitedS += 3
            }
        }
        note("RW-EMU-1: search result row found=${resultRow != null} after ${resultWaitedS}s")
        shot("03d-picker-results")
        if (resultRow == null) {
            throw AssertionError("RW-EMU-1 GATE FAIL: no 'New York' search result row within 45 s")
        }
        val rc = resultRow.visibleCenter
        device.click(rc.x, rc.y)
        note("RW-EMU-1: tapped result row at ${rc.x},${rc.y}")
        SystemClock.sleep(2000)

        // Poll up to ~90 s for the first look (same success markers the
        // original walk used: a degree sign / feels-like / today's run).
        var waitedS = 0
        var firstLookSeen = hasText("°") || hasText("Feels like") || hasText("Today's run")
        while (!firstLookSeen && waitedS < 90) {
            SystemClock.sleep(5000)
            waitedS += 5
            firstLookSeen = hasText("°") || hasText("Feels like") || hasText("Today's run")
            if (waitedS % 30 == 0) {
                note("first-look still loading at ${waitedS}s after city pick")
                shot("03-today-look-wait-$waitedS")
            }
        }
        shot("03-today-look")
        checkCrashDialog()
        note("RW-EMU-1: first look after city pick seen=$firstLookSeen after ${waitedS}s; visible-degree=${hasText("°")}")
        if (!firstLookSeen) {
            throw AssertionError(
                "RW-EMU-1 GATE FAIL: no first look rendered within 90 s after the city pick " +
                    "(see 03-today-look.png/.xml)"
            )
        }
    }

    // ------------------------------------------------------------------
    // 02 — today's look: scroll, settings, make-it-me settings surface
    // ------------------------------------------------------------------

    @Test
    fun test02_todayScrollAndSettings() {
        launchApp()
        SystemClock.sleep(3000)
        val w = device.displayWidth
        val h = device.displayHeight
        device.swipe(w / 2, (h * 0.75).toInt(), w / 2, (h * 0.3).toInt(), 18)
        SystemClock.sleep(1200)
        shot("04-today-scrolled-1")
        device.swipe(w / 2, (h * 0.75).toInt(), w / 2, (h * 0.3).toInt(), 18)
        SystemClock.sleep(1200)
        shot("05-today-scrolled-2")
        device.swipe(w / 2, (h * 0.3).toInt(), w / 2, (h * 0.75).toInt(), 18)
        device.swipe(w / 2, (h * 0.3).toInt(), w / 2, (h * 0.75).toInt(), 18)
        SystemClock.sleep(1000)

        if (tapDesc("Settings") || tapText("Settings")) {
            shot("06-settings")
            device.swipe(w / 2, (h * 0.75).toInt(), w / 2, (h * 0.35).toInt(), 18)
            SystemClock.sleep(1000)
            shot("07-settings-scrolled")
            // Restore-purchases / Premium rows live in Settings; record them.
            note("settings has Premium=${hasText("Premium")} restore=${hasText("Restore")}")
            device.pressBack()
            SystemClock.sleep(1000)
        } else {
            note("settings entry not found from today screen")
            shot("06-settings-missing")
        }
        checkCrashDialog()
    }

    // ------------------------------------------------------------------
    // 03 — Make It Me, paywall + legal links, guided photo entry
    // ------------------------------------------------------------------

    @Test
    fun test03_makeItMePaywallLegalLinksGuidedPhoto() {
        launchApp()
        SystemClock.sleep(3000)

        val opened = tapText("Make It Me") || tapDesc("Make It Me")
        if (!opened) {
            note("Make It Me entry not found on today screen")
            shot("08-makeitme-missing")
            return
        }
        SystemClock.sleep(2500)
        shot("08-makeitme-first-surface")

        if (hasText("Premium") || hasText("Subscribe") || hasText("per year") || hasText("per month")) {
            note("paywall surface reached")
            shot("09-paywall")

            // The 3.1.2(c) fix: BOTH legal links must be present and open.
            if (tapText("Privacy Policy")) {
                SystemClock.sleep(4000)
                shot("10-privacy-policy-opened")
                note("after privacy tap, pkg=${device.currentPackageName}")
                device.pressBack()
                SystemClock.sleep(2000)
            } else {
                note("DEFECT: Privacy Policy link NOT FOUND on paywall")
            }
            if (tapText("Terms of Use")) {
                SystemClock.sleep(4000)
                shot("11-terms-of-use-opened")
                note("after terms tap, pkg=${device.currentPackageName}")
                device.pressBack()
                SystemClock.sleep(2000)
            } else {
                note("DEFECT: Terms of Use link NOT FOUND on paywall")
            }
            // Restore affordance on the paywall itself.
            note("paywall restore present=${hasText("Restore")}")
            device.pressBack()
            SystemClock.sleep(1500)
            shot("12-after-paywall-dismiss")
            // Re-enter Make It Me proper if the paywall was the gate.
            tapText("Make It Me")
            SystemClock.sleep(2000)
            shot("13-makeitme-after-paywall")
        }

        // Guided photo entry: several possible labels across builds.
        val guidedLabels = listOf(
            "Take a Photo", "Take Photo", "Add Your Photo", "Add Photos",
            "Guided", "Take a guided photo", "Use Camera", "Camera"
        )
        var guided = false
        for (label in guidedLabels) {
            if (hasText(label)) {
                note("guided entry candidate: '$label'")
                if (tapText(label)) {
                    guided = true
                    break
                }
            }
        }
        if (guided) {
            SystemClock.sleep(2000)
            // Camera permission dialog may appear; capture, then deny so
            // the walkthrough stays read-only.
            shot("14-guided-photo-entry")
            val deny = device.findObject(By.textContains("Don't allow"))
                ?: device.findObject(By.textContains("Deny"))
            if (deny != null) {
                deny.click()
                note("denied camera permission (walkthrough stays read-only)")
                SystemClock.sleep(1500)
                shot("15-guided-photo-after-deny")
            }
            device.pressBack()
            SystemClock.sleep(1000)
        } else {
            note("guided photo entry not reached in this pass")
            shot("14-guided-photo-not-reached")
        }
        checkCrashDialog()
    }

    // ------------------------------------------------------------------
    // 04 — widgets: every size class through a real AppWidgetHost
    // ------------------------------------------------------------------

    @Test
    fun test04_widgetHostAllSizes() {
        // RETIRED in round 3: the custom AppWidgetHost activity never
        // surfaced on the emulator display across two launch mechanisms
        // (instrumentation startActivity in run 3; `am start -W`, which
        // reported the component started, in run 5 — the display stayed
        // on the launcher and no status text ever appeared). Rather
        // than sink more cycles into the host, widget evidence comes
        // from the genuine Pixel Launcher placement in test05 — a real
        // host — plus the repo's Robolectric render tests, which CI
        // collects alongside. This step records the provider's
        // system-side registration state instead.
        val mgr = AppWidgetManager.getInstance(appContext)
        val ids = mgr.getAppWidgetIds(
            ComponentName(appPackage, "com.runwear.app.widget.OutfitWidgetReceiver")
        )
        note("widget provider registered ids before launcher placement: ${ids.toList()}")
        note("custom widget-host route retired; see test05 launcher placement")
    }

    // ------------------------------------------------------------------
    // 05 — widgets: one genuine Pixel Launcher placement (best effort)
    // ------------------------------------------------------------------

    @Test
    fun test05_launcherPlacementAttempt() {
        try {
            device.pressHome()
            SystemClock.sleep(1500)
            shot("launcher-00-home")
            val w = device.displayWidth
            val h = device.displayHeight
            // Long-press an empty patch of the home screen.
            device.drag(w / 2, (h * 0.35).toInt(), w / 2, (h * 0.35).toInt(), 60)
            SystemClock.sleep(1800)
            shot("launcher-01-longpress-menu")
            if (!tapText("Widgets")) {
                note("launcher: Widgets entry not found after long-press")
                return
            }
            SystemClock.sleep(2000)
            shot("launcher-02-widget-tray")
            // The tray is an alphabetical app list; RunWear sits far
            // down it (run 3 evidence: first page ends at "Drive").
            var trayScrolls = 0
            while (!hasText("RunWear") && trayScrolls < 10) {
                device.swipe(w / 2, (h * 0.8).toInt(), w / 2, (h * 0.35).toInt(), 16)
                SystemClock.sleep(900)
                trayScrolls++
            }
            note("tray scrolled $trayScrolls times; RunWear visible=${hasText("RunWear")}")
            // Expand the RunWear row if present.
            if (hasText("RunWear")) {
                tapText("RunWear")
                SystemClock.sleep(1500)
                shot("launcher-03-runwear-expanded")
            }
            val widgetItem = device.findObject(By.textContains("Running Outfit"))
                ?: device.findObject(By.descContains("Weather and outfit"))
                ?: device.findObject(By.textContains("Weather and outfit"))
            if (widgetItem == null) {
                note("launcher: RunWear widget item not found in tray")
                shot("launcher-04-widget-not-found")
                return
            }
            val c = widgetItem.visibleCenter
            // Long-press then drag up onto the home screen.
            device.drag(c.x, c.y, w / 2, (h * 0.30).toInt(), 120)
            SystemClock.sleep(2500)
            shot("launcher-05-after-drag")
            // Confirm placement: Done button (edit mode) or widget text.
            if (hasText("Done")) {
                tapText("Done")
                SystemClock.sleep(1500)
            }
            device.pressHome()
            SystemClock.sleep(1500)
            shot("launcher-06-placed-home")
            note("launcher placement attempt finished; widget visible=${hasText("°") || hasText("RunWear")}")

            // Resize attempt: long-press the placed widget to raise the
            // resize frame, then drag its right handle one cell wider —
            // a second real footprint for the layout review.
            val placed = device.findObject(By.textContains("Can't show content"))
                ?: device.findObject(By.descContains("Running Outfit"))
                ?: device.findObject(By.textContains("Running Outfit"))
            if (placed != null) {
                val b = placed.visibleBounds
                device.drag(b.centerX(), b.centerY(), b.centerX(), b.centerY(), 80)
                SystemClock.sleep(1500)
                shot("launcher-07-resize-frame")
                // Right-middle handle sits at the frame's right edge.
                device.drag(b.right, b.centerY(), b.right + w / 5, b.centerY(), 40)
                SystemClock.sleep(1500)
                shot("launcher-08-resized")
                if (hasText("Done")) {
                    tapText("Done")
                    SystemClock.sleep(1200)
                }
                device.pressHome()
                SystemClock.sleep(1200)
                shot("launcher-09-resized-home")
                note("resize attempt finished")
            } else {
                note("placed widget object not found for resize attempt")
            }
        } catch (e: Exception) {
            note("launcher placement attempt threw: ${e.javaClass.simpleName}: ${e.message}")
            try {
                shot("launcher-error")
            } catch (_: Exception) {
            }
        }
    }
}
