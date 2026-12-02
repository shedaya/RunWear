"""PHASE 3 (AccliMate prep): create App Store version 1.2 if missing,
attach build 28 (Hill Score build, b2fb8819-6ef5-439c-8c76-5b2393cc028b,
VALID, uploaded 2026-11-29), set What's New on EVERY localization,
read back. Does NOT submit anything. AccliMate has no IAP.
"""
import json, sys, urllib.request, urllib.error
from asc_common import token, BASE

APP = "6828337210"
V11 = "131868e3-f98d-4b2d-9647-7f8d66b8c140"
BUILD28 = "b2fb8819-6ef5-439c-8c76-5b2393cc028b"
WHATSNEW = ("Introducing Hill Score \u2014 a new tab that scores the "
            "climbs in your runs, with a Hill Score widget and watch "
            "complications. Plus improvements and bug fixes.")
log = {}

def raw(method, path, body=None):
    url = path if path.startswith("http") else BASE + path
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", "Bearer " + token())
    if data:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=90) as resp:
            rawb = resp.read()
            return resp.status, (json.loads(rawb) if rawb else {})
    except urllib.error.HTTPError as e:
        rawb = e.read()
        try:
            parsed = json.loads(rawb) if rawb else {}
        except json.JSONDecodeError:
            parsed = {"raw": rawb[:600].decode("utf-8", "replace")}
        return e.code, parsed

def find_version(vs):
    st, r = raw("GET", f"/v1/apps/{APP}/appStoreVersions?limit=30")
    for v in r.get("data", []):
        if v.get("attributes", {}).get("versionString") == vs:
            return v["id"]
    return None

# Verify build 28 first
st, r = raw("GET", f"/v1/builds/{BUILD28}")
ba = r.get("data", {}).get("attributes", {})
log["build28"] = {"http": st, "version": ba.get("version"),
                  "processingState": ba.get("processingState"),
                  "expired": ba.get("expired"),
                  "uploadedDate": ba.get("uploadedDate")}
print("build28:", json.dumps(log["build28"]), flush=True)
assert ba.get("version") == "28" and ba.get("processingState") == "VALID" and not ba.get("expired"), \
    f"build 28 not submittable: {log['build28']}"

# Previous version's attributes (copyright / releaseType to mirror)
st, r = raw("GET", f"/v1/appStoreVersions/{V11}")
prev = r.get("data", {}).get("attributes", {})
log["prev_1_1"] = {"copyright": prev.get("copyright"),
                   "releaseType": prev.get("releaseType")}
print("prev 1.1:", json.dumps(log["prev_1_1"]), flush=True)

vid = find_version("1.2")
if vid:
    log["version_1_2"] = {"id": vid, "created": False}
    print("1.2 exists:", vid, flush=True)
else:
    st, r = raw("POST", "/v1/appStoreVersions",
                {"data": {"type": "appStoreVersions",
                          "attributes": {"platform": "IOS", "versionString": "1.2"},
                          "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}})
    log["create"] = {"http": st}
    print("create 1.2 ->", st, flush=True)
    if st not in (200, 201):
        log["create_response"] = r
        print("ABORT create:", json.dumps(r)[:2000]); print(json.dumps(log, indent=2)); sys.exit(1)
    vid = r["data"]["id"]
    log["version_1_2"] = {"id": vid, "created": True}
print("version 1.2 id:", vid, flush=True)

# Mirror copyright / releaseType from 1.1 if 1.2 lacks them
st, r = raw("GET", f"/v1/appStoreVersions/{vid}")
cur = r.get("data", {}).get("attributes", {})
patch = {}
if prev.get("copyright") and cur.get("copyright") != prev["copyright"]:
    patch["copyright"] = prev["copyright"]
if prev.get("releaseType") and cur.get("releaseType") != prev["releaseType"]:
    patch["releaseType"] = prev["releaseType"]
if patch:
    st, r = raw("PATCH", f"/v1/appStoreVersions/{vid}",
                {"data": {"type": "appStoreVersions", "id": vid, "attributes": patch}})
    log["mirror_patch"] = {"http": st, "patch": patch}
    print("mirror patch ->", st, patch, flush=True)

# Attach build 28
st, r = raw("PATCH", f"/v1/appStoreVersions/{vid}/relationships/build",
            {"data": {"type": "builds", "id": BUILD28}})
log["attach"] = {"http": st}
print("attach build 28 ->", st, flush=True)
if st not in (200, 204):
    print("ABORT attach:", json.dumps(r)[:2000]); print(json.dumps(log, indent=2)); sys.exit(1)

# What's New on every localization
st, r = raw("GET", f"/v1/appStoreVersions/{vid}/appStoreVersionLocalizations?limit=60")
locs = r.get("data", [])
log["localizations_found"] = len(locs)
print("localizations:", len(locs), flush=True)
results = []
for l in locs:
    a = l.get("attributes", {})
    loc_id, locale = l["id"], a.get("locale")
    if (a.get("whatsNew") or "") == WHATSNEW:
        results.append({"locale": locale, "action": "already-set"})
        continue
    st2, r2 = raw("PATCH", f"/v1/appStoreVersionLocalizations/{loc_id}",
                  {"data": {"type": "appStoreVersionLocalizations", "id": loc_id,
                            "attributes": {"whatsNew": WHATSNEW}}})
    results.append({"locale": locale, "action": "patched", "http": st2})
    print("whatsNew", locale, "->", st2, flush=True)
    if st2 not in (200, 201):
        log["localization_results"] = results
        print("ABORT whatsNew:", json.dumps(r2)[:2000]); print(json.dumps(log, indent=2)); sys.exit(1)
log["localization_results"] = results

# Read back
st, r = raw("GET", f"/v1/appStoreVersions/{vid}")
va = r.get("data", {}).get("attributes", {})
log["readback_version"] = {"versionString": va.get("versionString"),
                           "appStoreState": va.get("appStoreState"),
                           "copyright": va.get("copyright"),
                           "releaseType": va.get("releaseType")}
st, r = raw("GET", f"/v1/appStoreVersions/{vid}/build")
log["readback_build"] = (r.get("data") or {}).get("id")
st, r = raw("GET", f"/v1/appStoreVersions/{vid}/appStoreVersionLocalizations?limit=60")
rb = []
for l in r.get("data", []):
    a = l.get("attributes", {})
    rb.append({"locale": a.get("locale"),
               "whatsNew_match": (a.get("whatsNew") or "") == WHATSNEW,
               "whatsNew_len": len(a.get("whatsNew") or "")})
log["readback_localizations"] = rb
log["all_whatsnew_match"] = all(x["whatsNew_match"] for x in rb) and len(rb) > 0
print(json.dumps(log, indent=2))
print("AC PREP DONE")
