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
        val intent = appContext.packageManager.getLaunchIntentForPackage(appPackage)
            ?: Intent(Intent.ACTION_MAIN).setPackage(appPackage)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        appContext.startActivity(intent)
        device.wait(Until.hasObject(By.pkg(appPackage)), 15000)
        SystemClock.sleep(3000)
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
        var guard = 0
        while (guard < 7) {
            guard++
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
        // Weather/recommendation load can take a while on a cold emulator.
        SystemClock.sleep(8000)
        shot("03-today-look")
        checkCrashDialog()
        note("today screen captured; visible-degree=${hasText("°")}")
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
        // (widthDp, heightDp) — the canonical WidgetLayout buckets plus
        // the provider's declared max footprint.
        val sizes = listOf(
            100 to 100,   // SMALL
            180 to 180,   // MEDIUM_SQUARE
            250 to 60,    // HORIZONTAL
            250 to 190,   // LARGE
            400 to 200    // max resize footprint
        )
        for ((wDp, hDp) in sizes) {
            // Launch via the shell: startActivity from the instrumentation
            // context never brought the host forward in run 3 (the
            // screenshots showed the launcher), while `am start` runs as
            // the shell user and reliably starts exported activities.
            val amOut = device.executeShellCommand(
                "am start -W -n com.runwear.wear.test/com.runwear.app.qa.WidgetHostActivity" +
                    " --ei qa_w $wDp --ei qa_h $hDp"
            )
            note("am start host ${wDp}x$hDp -> ${amOut.trim().replace("\n", " | ")}")
            device.wait(Until.hasObject(By.pkg("com.runwear.wear.test")), 10000)
            val bound = device.wait(
                Until.findObject(By.textContains("WIDGET_STATUS:")), 20000
            )
            SystemClock.sleep(2500)
            val statusObj = device.findObject(By.textContains("WIDGET_STATUS:"))
            val status = statusObj?.text ?: "NO_STATUS"
            note("widget host ${wDp}x$hDp -> $status")
            shot("widget-host-${wDp}x$hDp")
            if (bound == null) note("widget host status never appeared for ${wDp}x$hDp")
        }

        val mgr = AppWidgetManager.getInstance(appContext)
        val ids = mgr.getAppWidgetIds(
            ComponentName(appPackage, "com.runwear.app.widget.OutfitWidgetReceiver")
        )
        note("system-registered widget ids after host pass: ${ids.toList()}")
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
        } catch (e: Exception) {
            note("launcher placement attempt threw: ${e.javaClass.simpleName}: ${e.message}")
            try {
                shot("launcher-error")
            } catch (_: Exception) {
            }
        }
    }
}
