"""RW-15 PRODUCTION SUBMISSION (Dec 11, 2026): Sol answered YES to Ask A-002.

1. Find or create the RunWear iOS appStoreVersion 1.5 (editable).
2. Attach TestFlight build 38 (VALID, id of record) to it.
3. Create the 1.5 version localizations by carrying the live 1.4
   localizations forward verbatim (all 21 locales), with the 1.5
   What's New below. (On 1.4 every locale carries the same English
   What's New text; 1.5 follows that established pattern.)
4. Submit for App Review via the reviewSubmissions API.
Every step is read back. Idempotent: if the version has already left
PREPARE_FOR_SUBMISSION the submit steps are skipped and the state is
reported instead. Aborts BEFORE any change if build 38 is not VALID.
"""
import json, time
from asc_common import call

APP = "6827973343"  # RunWear
LIVE14 = "3d3a3edb-ef1e-486f-b61b-e780f8bb4aed"  # appStoreVersion 1.4
BUILD38 = "279b6e2e-e058-4fef-94ae-7a7c04b2cd78"

WHATS_NEW = ("Your outfit is now on your watch face: new RunWear complications "
             "show the feels-like temperature and the first item to put on. "
             "On the watch, changing your comfort setting now updates your "
             "outfit right away, and a pinned day in Wear I've Run no longer "
             "repeats in its chapter. Plus bug fixes.")

COPY_FIELDS = ("description", "keywords", "marketingUrl", "promotionalText", "supportUrl")

def get(path):
    st, r = call("GET", path)
    return r

verdict = {}

# ---- 0. build 38 must be VALID ----------------------------------------------
b38 = get(f"/v1/builds/{BUILD38}").get("data", {})
b38a = b38.get("attributes", {})
print("build 38:", b38a.get("version"), b38a.get("processingState"))
if b38a.get("version") != "38" or b38a.get("processingState") != "VALID":
    raise SystemExit("ABORT: build 38 of record is not VALID build 38: " + json.dumps(b38a)[:300])
verdict["build"] = "38 VALID"

# ---- 1. find or create version 1.5 -------------------------------------------
vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=50").get("data", [])
v15 = next((v for v in vers if v.get("attributes", {}).get("versionString") == "1.5"), None)
if v15:
    VID = v15["id"]
    verdict["version"] = f"existing {VID}"
else:
    st, r = call("POST", "/v1/appStoreVersions",
                 {"data": {"type": "appStoreVersions",
                           "attributes": {"platform": "IOS", "versionString": "1.5"},
                           "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}},
                 expect=(200, 201, 409, 422))
    if st not in (200, 201):
        raise SystemExit(f"version create failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
    VID = r["data"]["id"]
    verdict["version"] = f"created {VID}"
print("version 1.5:", verdict["version"])
state0 = get(f"/v1/appStoreVersions/{VID}").get("data", {}).get("attributes", {}).get("appStoreState")
print("version 1.5 state (before):", state0)
verdict["state_before"] = state0

# ---- 2. attach build 38 -------------------------------------------------------
bld = get(f"/v1/appStoreVersions/{VID}/build").get("data")
if not bld or bld.get("id") != BUILD38:
    st, r = call("PATCH", f"/v1/appStoreVersions/{VID}/relationships/build",
                 {"data": {"type": "builds", "id": BUILD38}},
                 expect=(200, 204, 409, 422))
    print("attach build 38 ->", st)
    bld = get(f"/v1/appStoreVersions/{VID}/build").get("data")
if not bld or bld.get("id") != BUILD38:
    raise SystemExit("ABORT: build 38 not attached after attach step: " + json.dumps(bld)[:300])
verdict["build_attached"] = BUILD38
print("attached build:", bld["id"], bld.get("attributes", {}).get("version"))

# ---- 3. localizations: carry 1.4 forward + 1.5 What's New --------------------
src = get(f"/v1/appStoreVersions/{LIVE14}/appStoreVersionLocalizations?limit=50").get("data", [])
dst = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
dst_by_loc = {l.get("attributes", {}).get("locale"): l for l in dst}
done = []
for l in src:
    la = l.get("attributes", {})
    loc = la.get("locale")
    attrs = {k: la.get(k) for k in COPY_FIELDS if la.get(k) is not None}
    attrs["whatsNew"] = WHATS_NEW
    if loc in dst_by_loc:
        lid = dst_by_loc[loc]["id"]
        if dst_by_loc[loc].get("attributes", {}).get("whatsNew") != WHATS_NEW:
            st, r = call("PATCH", f"/v1/appStoreVersionLocalizations/{lid}",
                         {"data": {"type": "appStoreVersionLocalizations", "id": lid,
                                   "attributes": {"whatsNew": WHATS_NEW}}},
                         expect=(200, 409, 422))
            if st != 200:
                raise SystemExit(f"whatsNew PATCH {loc} failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:500])
        done.append(loc + ":patched")
    else:
        body = {"data": {"type": "appStoreVersionLocalizations",
                         "attributes": dict(attrs, locale=loc),
                         "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": VID}}}}}
        st, r = call("POST", "/v1/appStoreVersionLocalizations", body, expect=(200, 201, 409, 422))
        if st not in (200, 201):
            raise SystemExit(f"localization create {loc} failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:500])
        done.append(loc + ":created")
print("localizations:", len(done), "handled")
verdict["localizations"] = f"{len(done)} locales carried forward"

# read back en-US byte-exactly
dst = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
en = next((l for l in dst if l.get("attributes", {}).get("locale") == "en-US"), None)
assert en, "no en-US localization on 1.5 after carry-forward"
rb = en.get("attributes", {}).get("whatsNew")
print("en-US whatsNew (read-back):", repr(rb))
assert rb == WHATS_NEW, "en-US whatsNew read-back MISMATCH"
verdict["en_whatsNew_readback"] = "byte-exact"
verdict["locales_on_1.5"] = len(dst)

# ---- 4. submit for review ------------------------------------------------------
if state0 != "PREPARE_FOR_SUBMISSION":
    verdict["submit"] = f"skipped — version already in state {state0}"
    print("submit skipped; version state:", state0)
else:
    subs = get(f"/v1/apps/{APP}/reviewSubmissions?limit=50").get("data", [])
    existing = None
    for s in subs:
        if s.get("attributes", {}).get("state") in ("COMPLETE", "CANCELING"):
            continue
        items = get(f"/v1/reviewSubmissions/{s['id']}/items?limit=50").get("data", [])
        for it in items:
            rel = (it.get("relationships", {}).get("appStoreVersion", {}).get("data") or {})
            if rel.get("id") == VID:
                existing = s
    if existing:
        RS = existing["id"]
        verdict["reviewSubmission"] = f"existing {RS} state={existing.get('attributes', {}).get('state')}"
    else:
        st, r = call("POST", "/v1/reviewSubmissions",
                     {"data": {"type": "reviewSubmissions",
                               "attributes": {"platform": "IOS"},
                               "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}},
                     expect=(200, 201, 409, 422))
        if st not in (200, 201):
            raise SystemExit(f"reviewSubmission create failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
        RS = r["data"]["id"]
        print("reviewSubmission created:", RS)
        st, r = call("POST", "/v1/reviewSubmissionItems",
                     {"data": {"type": "reviewSubmissionItems",
                               "relationships": {
                                   "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": RS}},
                                   "appStoreVersion": {"data": {"type": "appStoreVersions", "id": VID}}}}},
                     expect=(200, 201, 409, 422))
        if st not in (200, 201):
            raise SystemExit(f"reviewSubmissionItem create failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
        print("reviewSubmissionItem added:", r["data"]["id"])
        st, r = call("PATCH", f"/v1/reviewSubmissions/{RS}",
                     {"data": {"type": "reviewSubmissions", "id": RS,
                               "attributes": {"submitted": True}}},
                     expect=(200, 409, 422))
        if st != 200:
            raise SystemExit(f"reviewSubmission submit failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
        verdict["reviewSubmission"] = f"created + submitted {RS}"
    print("reviewSubmission:", verdict["reviewSubmission"])

# ---- 5. final read-back ---------------------------------------------------------
state1 = None
for i in range(6):
    ver = get(f"/v1/appStoreVersions/{VID}").get("data", {})
    state1 = ver.get("attributes", {}).get("appStoreState")
    if state1 != "PREPARE_FOR_SUBMISSION":
        break
    time.sleep(10)
print("version 1.5 state (after):", state1)
verdict["state_after"] = state1
if "reviewSubmission" in verdict and "created" in verdict["reviewSubmission"]:
    rs = get(f"/v1/reviewSubmissions/{RS}").get("data", {})
    print("reviewSubmission state (read-back):", rs.get("attributes", {}).get("state"))
    verdict["reviewSubmission_state"] = rs.get("attributes", {}).get("state")

print("VERDICT", json.dumps(verdict, ensure_ascii=False))
print("RW-15 PRODUCTION SUBMISSION DONE")
