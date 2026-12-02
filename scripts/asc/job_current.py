"""PHASE 0 (READ-ONLY probe) for the Dec 2, 2026 ASC submissions.

RunWear iOS 1.4 (app 6827973343): does a 1.4 version exist? state?
build 37 (cbd5b2cb-c9f4-4aaf-87ce-563a71c8f8d2) state? If 1.4 exists:
localizations + What's New + attached build. Open review submissions?

AccliMate iOS 1.2 (app 6828337210): find build "28" (id, processing
state, uploaded date). Does a 1.2 version exist? If so: localizations
+ attached build. Open review submissions?

GET requests only. Prints JSON to stdout.
"""
import json, sys, time, urllib.request, urllib.error
from asc_common import token, BASE

RW = "6827973343"
AC = "6828337210"
BUILD37 = "cbd5b2cb-c9f4-4aaf-87ce-563a71c8f8d2"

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

def versions(app):
    st, r = raw("GET", f"/v1/apps/{app}/appStoreVersions?limit=30")
    out = []
    for v in r.get("data", []):
        a = v.get("attributes", {})
        out.append({"id": v["id"], "versionString": a.get("versionString"),
                    "appStoreState": a.get("appStoreState"),
                    "platform": a.get("platform")})
    return st, out

def version_detail(vid):
    d = {}
    st, r = raw("GET", f"/v1/appStoreVersions/{vid}/build")
    d["attached_build"] = (r.get("data") or {}).get("id")
    st, r = raw("GET", f"/v1/appStoreVersions/{vid}/appStoreVersionLocalizations?limit=60")
    locs = []
    for l in r.get("data", []):
        a = l.get("attributes", {})
        locs.append({"id": l["id"], "locale": a.get("locale"),
                     "whatsNew_len": len(a.get("whatsNew") or "")})
    d["localizations"] = locs
    return d

def submissions(app):
    st, r = raw("GET", f"/v1/apps/{app}/reviewSubmissions?limit=30")
    out = []
    for s in r.get("data", []):
        a = s.get("attributes", {})
        out.append({"id": s["id"], "state": a.get("state"),
                    "submittedDate": a.get("submittedDate")})
    return out

out = {}

# ---- RunWear ----
rw = {}
st, vs = versions(RW)
rw["versions_http"] = st
rw["versions"] = vs
v14 = next((v for v in vs if v["versionString"] == "1.4"), None)
rw["version_1_4"] = v14
if v14:
    rw["version_1_4_detail"] = version_detail(v14["id"])
st, r = raw("GET", f"/v1/builds/{BUILD37}")
a = (r.get("data") or {}).get("attributes", {})
rw["build37"] = {"http": st, "version": a.get("version"),
                 "processingState": a.get("processingState"),
                 "expired": a.get("expired"),
                 "uploadedDate": a.get("uploadedDate")}
rw["submissions"] = submissions(RW)
out["runwear"] = rw

# ---- AccliMate ----
ac = {}
st, r = raw("GET", f"/v1/apps/{AC}/builds?limit=60")
builds = []
for b in r.get("data", []):
    ba = b.get("attributes", {})
    builds.append({"id": b["id"], "version": ba.get("version"),
                   "processingState": ba.get("processingState"),
                   "expired": ba.get("expired"),
                   "uploadedDate": ba.get("uploadedDate")})
ac["builds_http"] = st
ac["builds"] = builds
ac["build28"] = next((b for b in builds if b["version"] == "28"), None)
st, vs = versions(AC)
ac["versions_http"] = st
ac["versions"] = vs
v12 = next((v for v in vs if v["versionString"] == "1.2"), None)
ac["version_1_2"] = v12
if v12:
    ac["version_1_2_detail"] = version_detail(v12["id"])
ac["submissions"] = submissions(AC)
out["acclimate"] = ac

print(json.dumps(out, indent=2))
print("PROBE DONE")
