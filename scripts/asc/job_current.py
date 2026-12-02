"""AC-66 (Dec 2, 2026): AccliMate listing revamp via Sol's chosen Route B.
Cancel submission 5f696010 -> poll until the cancellation completes and
version 1.2 is editable -> apply the revamped metadata (name, subtitle,
promotional text, description, keywords) -> byte-exact read-back -> fresh
review submission (version item only) -> read back WAITING_FOR_REVIEW.
Build 28 and the 1.2 What's New are NOT touched; both are asserted
unchanged before submitting. Drop-in replacement for job_current.py in
the ops/asc-submit-2026-12-02 lane (uses asc_common.call).

v2 fix (Dec 2): the app has TWO appInfos (live 1.1's READY_FOR_SALE one and
the editable one tracking 1.2) — v1 asserted exactly 1 and died in the
probe, before any cancellation. v2 resolves the editable appInfo by state
after the cancellation completes.

v3 fix (Dec 2): a late-delivered v2 run (GitHub outage) DID request the
cancellation, then polled for PREPARE_FOR_SUBMISSION — but ASC puts a
cancelled version in DEVELOPER_REJECTED, so v2 timed out and stopped
before editing (by design). v3 treats DEVELOPER_REJECTED as the editable
state it is: it resumes from submission COMPLETE + version
DEVELOPER_REJECTED (or PREPARE_FOR_SUBMISSION), applies the metadata,
and resubmits."""
import json, sys, time
from asc_common import call

APP = "6828337210"  # AccliMate
OLD_SUBMISSION = "5f696010-4058-4b95-abdb-0fe506b0876c"
NAME = "AccliMate: Running Metrics"
SUBTITLE = "Race, Heat, Hill, & Altitude"
PROMO = "Advanced running metrics from the training you already do — heat and altitude acclimation, Hill Score, and race predictions adjusted for race-day conditions."
KEYWORDS = "hill score,heat training,altitude,race predictor,VDOT,marathon,trail running,endurance,climb,weather"
DESCRIPTION = "You record the run. AccliMate tells you what it did to you.\n\nAccliMate turns the training already in Apple Health into the advanced metrics serious runners train by: heat acclimation, altitude acclimation, a Hill Score for your climbing, and race predictions adjusted for the conditions you will actually face. There is nothing to log and no account to create.\n\nHEAT & ALTITUDE ACCLIMATION\nTwo percentages, 0 to 100, updated as you train. The heat score follows your staged progression as adaptation builds over one to two weeks of warm training — and fades when the training stops. The altitude score credits dose the way altitude actually works: the hours you live up high count, not just the workouts, and adaptation you have earned before comes back faster the second time.\n\nHILL SCORE\nA 0–100 score for how you climb, split into Hill Strength for steep climbs and Hill Endurance for long, gradual ones, built from the routes and heart rate of your last four weeks of running. And if your routes do not have the climbs to judge, AccliMate says so — it never invents a number.\n\nRACE PREDICTOR\nFinish-time estimates from your own fitness (VDOT-based), adjusted for the heat and altitude of race day, so the goal you train toward is the one the conditions allow.\n\nTHE READINGS YOU KNOW FROM FLAGSHIP WATCHES\nHeat acclimation percentages, altitude acclimation, hill scoring, and race prediction — these are the advanced metrics runners know from flagship watches. Garmin offers all four, down to a Hill Score split into strength and endurance. Coros scores altitude acclimation with its Altitude Acclimation Index and predicts race times in EvoLab. Polar breaks down every climb with Hill Splitter and estimates finish times from Running Index. Suunto follows altitude acclimation through blood oxygen. AccliMate computes that same class of readings from the training already on your phone — and adjusts its race predictions for the heat and altitude of race day — on the iPhone and Apple Watch you already own. AccliMate is independent software; it is not made by or endorsed by Garmin, Coros, Polar, or Suunto.\n\nBUILT ON PUBLISHED SCIENCE — AND IT SHOWS ITS WORK\nEvery model is published research (heat: Périard and colleagues; altitude: Gore and colleagues; climbing cost: Minetti and colleagues), and every number shows the sessions that drove it, the conditions they were done in, and the citation behind it — open Sources & evidence inside the app. These are estimates, honestly labelled, not measurements dressed up as exact.\n\nAT HOME AND ON YOUR WRIST\nWidgets keep both acclimation scores, your Hill Score, and your predicted times on your home screen. On Apple Watch, complications carry the same readings, and the Ultra view puts every metric side by side. Your history builds from your last 90 days of training the first time the app sets up, and a new day is added each day after that, whether or not you open the app.\n\nYour heart-rate zones are derived from your own recorded data, and you can enter your age so the maximum-heart-rate estimate has a floor. Distances, temperatures, and altitudes can be shown in metric or imperial.\n\nEstimated from your workouts and local weather. Not a medical measurement — individual heat response varies widely."
WHATS_NEW_EXPECTED = ("Introducing Hill Score \u2014 a new tab that scores the climbs in "
                      "your runs, with a Hill Score widget and watch complications. Plus "
                      "improvements and bug fixes.")

def get(path):
    st, r = call("GET", path)
    return r

# ---- 1. Probe -------------------------------------------------------------
subs = get(f"/v1/apps/{APP}/reviewSubmissions?limit=50").get("data", [])
sub = next((s for s in subs if s["id"] == OLD_SUBMISSION), None)
assert sub, "old submission not found"
sub_state = sub.get("attributes", {}).get("state")
print("old submission state:", sub_state)

vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=20").get("data", [])
ver = next(v for v in vers if v.get("attributes", {}).get("versionString") == "1.2")
VID = ver["id"]
vstate = ver.get("attributes", {}).get("appStoreState")
print("version 1.2:", VID, vstate)

bld = get(f"/v1/appStoreVersions/{VID}/build")
build_id = (bld.get("data") or {}).get("id")
print("attached build:", build_id)
assert build_id, "no build attached to 1.2"

infos = get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", [])
# AccliMate has TWO appInfos: the READY_FOR_SALE one belongs to live 1.1 and
# must never be edited; the editable one tracks version 1.2. It is resolved
# AFTER the cancellation completes (see below), by state.
print("appInfos:", [(i["id"], i.get("attributes", {}).get("appStoreState")) for i in infos])
vloc = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
vloc = next(l for l in vloc if l.get("attributes", {}).get("locale") == "en-US")
VLOC = vloc["id"]
wn_now = vloc.get("attributes", {}).get("whatsNew")
assert wn_now == WHATS_NEW_EXPECTED, f"What's New drifted before we started: {wn_now!r}"
print("version localization:", VLOC, "| What's New intact")

# ---- 2. Cancel + poll until editable --------------------------------------
# After a cancellation, ASC leaves the version DEVELOPER_REJECTED (not
# PREPARE_FOR_SUBMISSION); both are editable, resubmittable states.
EDITABLE = ("PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED")
if sub_state == "WAITING_FOR_REVIEW":
    call("PATCH", f"/v1/reviewSubmissions/{OLD_SUBMISSION}",
         {"data": {"type": "reviewSubmissions", "id": OLD_SUBMISSION,
                   "attributes": {"canceled": True}}})
    print("cancellation requested")
elif sub_state == "COMPLETE" and vstate in EDITABLE:
    print("already cancelled and editable (resume)")
else:
    raise SystemExit(f"unexpected state: submission={sub_state} version={vstate}")

for i in range(30):
    s = get(f"/v1/reviewSubmissions/{OLD_SUBMISSION}")
    v = get(f"/v1/appStoreVersions/{VID}")
    ss = s.get("data", {}).get("attributes", {}).get("state")
    vs = v.get("data", {}).get("attributes", {}).get("appStoreState")
    print(f"poll {i}: submission={ss} version={vs}")
    if vs in EDITABLE and ss == "COMPLETE":
        break
    time.sleep(20)
else:
    raise SystemExit("cancellation did not complete in time - STOP, do not edit")

# ---- 2b. Resolve the editable appInfo (the one tracking version 1.2) -------
infos = get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", [])
editable = [i for i in infos
            if i.get("attributes", {}).get("appStoreState") == vs]
if len(editable) != 1:
    editable = [i for i in infos
                if i.get("attributes", {}).get("appStoreState") != "READY_FOR_SALE"]
assert len(editable) == 1, f"expected exactly 1 editable appInfo, got {len(editable)}: " \
    f"{[(i['id'], i.get('attributes', {}).get('appStoreState')) for i in infos]}"
INFO = editable[0]["id"]
iloc = get(f"/v1/appInfos/{INFO}/appInfoLocalizations?limit=50").get("data", [])
iloc = next(l for l in iloc if l.get("attributes", {}).get("locale") == "en-US")
ILOC = iloc["id"]
print("editable appInfo:", INFO, "en-US loc:", ILOC)

# ---- 3. Apply revamped metadata -------------------------------------------
call("PATCH", f"/v1/appInfoLocalizations/{ILOC}",
     {"data": {"type": "appInfoLocalizations", "id": ILOC,
               "attributes": {"name": NAME, "subtitle": SUBTITLE}}})
call("PATCH", f"/v1/appStoreVersionLocalizations/{VLOC}",
     {"data": {"type": "appStoreVersionLocalizations", "id": VLOC,
               "attributes": {"description": DESCRIPTION, "keywords": KEYWORDS,
                              "promotionalText": PROMO}}})
print("metadata PATCHed")

# ---- 4. Byte-exact read-back ----------------------------------------------
ri = get(f"/v1/appInfoLocalizations/{ILOC}").get("data", {}).get("attributes", {})
rv = get(f"/v1/appStoreVersionLocalizations/{VLOC}").get("data", {}).get("attributes", {})
checks = {
    "name": (ri.get("name"), NAME),
    "subtitle": (ri.get("subtitle"), SUBTITLE),
    "description": (rv.get("description"), DESCRIPTION),
    "keywords": (rv.get("keywords"), KEYWORDS),
    "promotionalText": (rv.get("promotionalText"), PROMO),
    "whatsNew(unchanged)": (rv.get("whatsNew"), WHATS_NEW_EXPECTED),
}
for k, (got, want) in checks.items():
    assert got == want, f"READ-BACK MISMATCH on {k}:\n got={got!r}\nwant={want!r}"
    print("read-back OK:", k)
bld2 = get(f"/v1/appStoreVersions/{VID}/build")
assert (bld2.get("data") or {}).get("id") == build_id, "build attachment changed!"
print("build still attached:", build_id)

# ---- 5. Fresh submission ----------------------------------------------------
st, r = call("POST", "/v1/reviewSubmissions",
             {"data": {"type": "reviewSubmissions",
                       "attributes": {"platform": "IOS"},
                       "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}},
             expect=(200, 201))
SID = r["data"]["id"]
call("POST", "/v1/reviewSubmissionItems",
     {"data": {"type": "reviewSubmissionItems",
               "relationships": {
                   "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": SID}},
                   "appStoreVersion": {"data": {"type": "appStoreVersions", "id": VID}}}}},
     expect=(200, 201))
call("PATCH", f"/v1/reviewSubmissions/{SID}",
     {"data": {"type": "reviewSubmissions", "id": SID,
               "attributes": {"submitted": True}}})
for i in range(15):
    s = get(f"/v1/reviewSubmissions/{SID}")
    v = get(f"/v1/appStoreVersions/{VID}")
    ss = s.get("data", {}).get("attributes", {}).get("state")
    vs = v.get("data", {}).get("attributes", {}).get("appStoreState")
    print(f"submit poll {i}: submission={ss} version={vs}")
    if ss == "WAITING_FOR_REVIEW" and vs == "WAITING_FOR_REVIEW":
        break
    time.sleep(15)
print(json.dumps({"newSubmissionId": SID, "submissionState": ss, "versionState": vs}))
assert ss == "WAITING_FOR_REVIEW" and vs == "WAITING_FOR_REVIEW"
print("AC-66 ASC RESUBMIT DONE")
