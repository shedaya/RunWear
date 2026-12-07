"""AC-15 staging probe (Dec 6, 2026): READ-ONLY dump of AccliMate ASC
state ahead of creating the 1.5 version — all appStoreVersions, the
live 1.2 en-US version localization verbatim, all appInfos + their
localizations, and the latest builds. No writes."""
import json
from asc_common import call

APP = "6828337210"  # AccliMate

def get(path):
    st, r = call("GET", path)
    return r

vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=50").get("data", [])
print("== VERSIONS ==")
for v in vers:
    a = v.get("attributes", {})
    print(v["id"], a.get("versionString"), a.get("appStoreState"), a.get("platform"))

v12 = next((v for v in vers if v.get("attributes", {}).get("versionString") == "1.2"), None)
v15 = next((v for v in vers if v.get("attributes", {}).get("versionString") == "1.5"), None)
print("1.2 id:", v12["id"] if v12 else None)
print("1.5 exists:", bool(v15), v15["id"] if v15 else "")

if v12:
    locs = get(f"/v1/appStoreVersions/{v12['id']}/appStoreVersionLocalizations?limit=50").get("data", [])
    print("== 1.2 VERSION LOCALIZATIONS ==")
    for l in locs:
        print(json.dumps(l, ensure_ascii=False))
    b = get(f"/v1/appStoreVersions/{v12['id']}/build").get("data")
    print("1.2 attached build:", json.dumps(b, ensure_ascii=False) if b else None)

infos = get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", [])
print("== APPINFOS ==")
for info in infos:
    ia = info.get("attributes", {})
    print(info["id"], ia.get("appStoreState"))
    ilocs = get(f"/v1/appInfos/{info['id']}/appInfoLocalizations?limit=50").get("data", [])
    for l in ilocs:
        print("  ", json.dumps(l, ensure_ascii=False))

builds = get(f"/v1/apps/{APP}/builds?limit=15&sort=-uploadedDate").get("data", [])
print("== BUILDS (latest first) ==")
for b in builds:
    a = b.get("attributes", {})
    print(b["id"], a.get("version"), a.get("processingState"), a.get("uploadedDate"))

print("AC-15 PROBE DONE")
