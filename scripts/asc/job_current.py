"""READ-ONLY: capture AccliMate's current ASC listing fields for the
listing-revamp draft (Dec 2, 2026). GET only — nothing is modified.
Pulls appInfo localizations (name/subtitle) and every recent version's
localizations (description, keywords, promo text, what's new)."""
import json
from asc_common import call

APP = "6828337210"  # AccliMate

out = {}

# App info (name / subtitle live here)
st, r = call("GET", f"/v1/apps/{APP}/appInfos?limit=10")
infos = []
for info in r.get("data", []):
    iid = info["id"]
    st2, locs = call("GET", f"/v1/appInfos/{iid}/appInfoLocalizations?limit=50")
    infos.append({
        "appInfoId": iid,
        "appStoreState": info.get("attributes", {}).get("appStoreState"),
        "state": info.get("attributes", {}).get("state"),
        "localizations": [
            {"locale": l.get("attributes", {}).get("locale"),
             "name": l.get("attributes", {}).get("name"),
             "subtitle": l.get("attributes", {}).get("subtitle")}
            for l in locs.get("data", [])
        ],
    })
out["appInfos"] = infos

# Versions + their localizations
st, r = call("GET", f"/v1/apps/{APP}/appStoreVersions?limit=20")
versions = []
for v in r.get("data", []):
    vid = v["id"]
    va = v.get("attributes", {})
    st2, locs = call("GET", f"/v1/appStoreVersions/{vid}/appStoreVersionLocalizations?limit=50")
    versions.append({
        "versionId": vid,
        "versionString": va.get("versionString"),
        "appStoreState": va.get("appStoreState"),
        "platform": va.get("platform"),
        "createdDate": va.get("createdDate"),
        "localizations": [
            {"locale": l.get("attributes", {}).get("locale"),
             "description": l.get("attributes", {}).get("description"),
             "keywords": l.get("attributes", {}).get("keywords"),
             "promotionalText": l.get("attributes", {}).get("promotionalText"),
             "whatsNew": l.get("attributes", {}).get("whatsNew"),
             "supportUrl": l.get("attributes", {}).get("supportUrl"),
             "marketingUrl": l.get("attributes", {}).get("marketingUrl")}
            for l in locs.get("data", [])
        ],
    })
out["versions"] = versions

print(json.dumps(out, indent=2, ensure_ascii=False))
print("AC LISTING CAPTURE DONE")
