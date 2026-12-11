"""RW-15 PROBE (Dec 11, 2026): read-only dump of RunWear ASC state ahead of
the 1.5 production submission (Sol answered YES to Ask A-002).
No writes of any kind."""
import json
from asc_common import call

APP = "6827973343"  # RunWear
BUILD38_ID = "279b6e2e-e058-4fef-94ae-7a7c04b2cd78"

def get(path):
    st, r = call("GET", path)
    return r

print("=== appStoreVersions ===")
vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=50").get("data", [])
by_str = {}
for v in vers:
    a = v.get("attributes", {})
    by_str[a.get("versionString")] = v
    print(v["id"], a.get("versionString"), a.get("platform"), a.get("appStoreState"))

for want in ("1.5", "1.4"):
    v = by_str.get(want)
    if not v:
        print(f"--- version {want}: NOT PRESENT")
        continue
    vid = v["id"]
    print(f"--- version {want} ({vid}) state={v.get('attributes', {}).get('appStoreState')}")
    bld = get(f"/v1/appStoreVersions/{vid}/build").get("data")
    if bld:
        ba = bld.get("attributes", {})
        print("    attached build:", bld["id"], ba.get("version"), ba.get("processingState"))
    else:
        print("    attached build: NONE")
    locs = get(f"/v1/appStoreVersions/{vid}/appStoreVersionLocalizations?limit=50").get("data", [])
    for l in locs:
        la = l.get("attributes", {})
        print(f"    loc {la.get('locale')} ({l['id']}): whatsNew={la.get('whatsNew')!r}")

print("=== builds (latest 10) ===")
builds = get(f"/v1/apps/{APP}/builds?limit=10&sort=-uploadedDate").get("data", [])
for b in builds:
    ba = b.get("attributes", {})
    print(b["id"], ba.get("version"), ba.get("processingState"), ba.get("uploadedDate"))

print("=== build 38 of record ===")
b38 = get(f"/v1/builds/{BUILD38_ID}").get("data", {})
print(BUILD38_ID, b38.get("attributes", {}).get("version"),
      b38.get("attributes", {}).get("processingState"))

print("=== reviewSubmissions ===")
subs = get(f"/v1/apps/{APP}/reviewSubmissions?limit=50").get("data", [])
for s in subs:
    sa = s.get("attributes", {})
    print(s["id"], sa.get("platform"), sa.get("state"), sa.get("submittedDate"))

print("RW-15 PROBE DONE")
