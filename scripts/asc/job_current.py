"""AC-68 probe (Dec 6, 2026): READ-ONLY dump of AccliMate's ASC listing
state - every appInfo + its localizations, every version, and the full
attributes of every localization on version 1.2. No writes of any kind.
Purpose: ground truth for producing + applying the pt-BR localization."""
import json
from asc_common import call

APP = "6828337210"  # AccliMate

def get(path):
    st, r = call("GET", path)
    return r

infos = get(f"/v1/apps/{APP}/appInfos?limit=10").get("data", [])
print("APPINFOS:", [(i["id"], i.get("attributes", {}).get("appStoreState")) for i in infos])
for i in infos:
    locs = get(f"/v1/appInfos/{i['id']}/appInfoLocalizations?limit=50").get("data", [])
    for l in locs:
        print("APPINFO_LOC", i["id"], json.dumps(l.get("attributes", {}), ensure_ascii=False))

vers = get(f"/v1/apps/{APP}/appStoreVersions?limit=20").get("data", [])
for v in vers:
    print("VERSION:", v["id"], v.get("attributes", {}).get("versionString"),
          v.get("attributes", {}).get("appStoreState"))
ver = next(v for v in vers if v.get("attributes", {}).get("versionString") == "1.2")
VID = ver["id"]
vlocs = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
for l in vlocs:
    print("VERSION_LOC", l["id"], json.dumps(l.get("attributes", {}), ensure_ascii=False))
print("PROBE DONE, version 1.2 id:", VID)
