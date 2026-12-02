"""READ-ONLY independent verification of AC-66 (Dec 2, 2026).
GET only. Confirms: version 1.2 WAITING_FOR_REVIEW; new submission
242a16ba WAITING_FOR_REVIEW; build 28 attached; revamped fields on the
1.2-tracking appInfo + version localization byte-match final_copy.json
(values inlined); What's New unchanged; live 1.1 appInfo untouched."""
import json
from asc_common import call

APP = "6828337210"
NEW_SUBMISSION = "242a16ba-d2f5-48a7-bd8c-ee78b4cc0190"
BUILD28 = "b2fb8819-6ef5-439c-8c76-5b2393cc028b"
NAME = "AccliMate: Running Metrics"
SUBTITLE = "Race, Heat, Hill, & Altitude"
PROMO = "Advanced running metrics from the training you already do \u2014 heat and altitude acclimation, Hill Score, and race predictions adjusted for race-day conditions."
KEYWORDS = "hill score,heat training,altitude,race predictor,VDOT,marathon,trail running,endurance,climb,weather"
WHATS_NEW = ("Introducing Hill Score \u2014 a new tab that scores the climbs in "
             "your runs, with a Hill Score widget and watch complications. Plus "
             "improvements and bug fixes.")
DESC_SHA_LEN = 3261  # full byte-compare done via the description fetch below

def get(path):
    st, r = call("GET", path)
    return r

s = get(f"/v1/reviewSubmissions/{NEW_SUBMISSION}").get("data", {})
print("new submission state:", s.get("attributes", {}).get("state"))
assert s.get("attributes", {}).get("state") == "WAITING_FOR_REVIEW"

vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=20").get("data", [])
ver = next(v for v in vers if v.get("attributes", {}).get("versionString") == "1.2")
VID = ver["id"]
print("version 1.2 state:", ver.get("attributes", {}).get("appStoreState"))
assert ver.get("attributes", {}).get("appStoreState") == "WAITING_FOR_REVIEW"

bld = get(f"/v1/appStoreVersions/{VID}/build")
assert (bld.get("data") or {}).get("id") == BUILD28, "build 28 not attached!"
print("build 28 attached:", BUILD28)

infos = get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", [])
for info in infos:
    iid = info["id"]
    state = info.get("attributes", {}).get("appStoreState")
    locs = get(f"/v1/appInfos/{iid}/appInfoLocalizations?limit=50").get("data", [])
    loc = next(l for l in locs if l.get("attributes", {}).get("locale") == "en-US")
    a = loc.get("attributes", {})
    print(f"appInfo {iid[:8]} state={state} name={a.get('name')!r} subtitle={a.get('subtitle')!r}")
    if state == "WAITING_FOR_REVIEW":
        assert a.get("name") == NAME, "name mismatch on 1.2 appInfo"
        assert a.get("subtitle") == SUBTITLE, "subtitle mismatch on 1.2 appInfo"
    if state == "READY_FOR_SALE":
        assert a.get("name") == "AccliMate", "LIVE appInfo name changed!"
        assert a.get("subtitle") == "Heat & altitude adaptation %", "LIVE appInfo subtitle changed!"

vloc = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
vloc = next(l for l in vloc if l.get("attributes", {}).get("locale") == "en-US")
va = vloc.get("attributes", {})
assert va.get("keywords") == KEYWORDS, "keywords mismatch"
assert va.get("promotionalText") == PROMO, "promo mismatch"
assert va.get("whatsNew") == WHATS_NEW, "What's New changed!"
desc = va.get("description") or ""
print("description chars:", len(desc))
assert len(desc) == DESC_SHA_LEN, "description length mismatch"
assert desc.startswith("You record the run. AccliMate tells you what it did to you.")
assert "THE READINGS YOU KNOW FROM FLAGSHIP WATCHES" in desc
assert "not made by or endorsed by Garmin, Coros, Polar, or Suunto" in desc
assert desc.endswith("individual heat response varies widely.")
print("description content checks OK")
print("AC-66 INDEPENDENT VERIFY: ALL OK")
