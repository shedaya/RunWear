"""PHASE 1 (RunWear prep): create App Store version 1.4 if missing,
attach build 37, set What's New on EVERY localization, read back.
Does NOT submit anything.
"""
import json, sys, urllib.request, urllib.error
from asc_common import token, BASE

APP = "6827973343"
BUILD37 = "cbd5b2cb-c9f4-4aaf-87ce-563a71c8f8d2"
WHATSNEW = ("Premium keeps your looks. New phone or reinstall \u2014 restore "
            "your purchase and they're back. Plus restore improvements "
            "and bug fixes.")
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

# Previous version's attributes (copyright / releaseType to mirror)
st, r = raw("GET", "/v1/appStoreVersions/564a9017-c07f-4eb6-ad47-7d0aa7afd0a5")
prev = r.get("data", {}).get("attributes", {})
log["prev_1_3"] = {"copyright": prev.get("copyright"),
                   "releaseType": prev.get("releaseType")}
print("prev 1.3:", json.dumps(log["prev_1_3"]), flush=True)

vid = find_version("1.4")
if vid:
    log["version_1_4"] = {"id": vid, "created": False}
    print("1.4 exists:", vid, flush=True)
else:
    st, r = raw("POST", "/v1/appStoreVersions",
                {"data": {"type": "appStoreVersions",
                          "attributes": {"platform": "IOS", "versionString": "1.4"},
                          "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}})
    log["create"] = {"http": st, "response": r}
    print("create 1.4 ->", st, flush=True)
    if st not in (200, 201):
        print("ABORT create:", json.dumps(r)[:2000]); print(json.dumps(log, indent=2)); sys.exit(1)
    vid = r["data"]["id"]
    log["version_1_4"] = {"id": vid, "created": True}
print("version 1.4 id:", vid, flush=True)

# Mirror copyright / releaseType from 1.3 if 1.4 lacks them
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

# Attach build 37
st, r = raw("PATCH", f"/v1/appStoreVersions/{vid}/relationships/build",
            {"data": {"type": "builds", "id": BUILD37}})
log["attach"] = {"http": st}
print("attach build 37 ->", st, flush=True)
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
print("RW PREP DONE")
