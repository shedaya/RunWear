"""READ-ONLY probe (AC-66 fix): list ALL appInfos for AccliMate with
states + en-US localizations, and the 1.2 version/submission state.
GET only — nothing is modified. Used to identify which appInfo record
is the editable one for version 1.2 (the app has 2 appInfos, not 1)."""
import json
from asc_common import call

APP = "6828337210"  # AccliMate

st, r = call("GET", f"/v1/apps/{APP}/appInfos?limit=10")
print("appInfo count:", len(r.get("data", [])))
for info in r.get("data", []):
    iid = info["id"]
    attrs = info.get("attributes", {})
    print("appInfo:", iid, "| appStoreState:", attrs.get("appStoreState"),
          "| state:", attrs.get("state"), "| created:", attrs.get("createdDate"))
    st2, locs = call("GET", f"/v1/appInfos/{iid}/appInfoLocalizations?limit=50")
    for l in locs.get("data", []):
        la = l.get("attributes", {})
        print("   loc:", l["id"], la.get("locale"), "| name:", repr(la.get("name")),
              "| subtitle:", repr(la.get("subtitle")))

st, r = call("GET", f"/v1/apps/{APP}/appStoreVersions?limit=20")
for v in r.get("data", []):
    va = v.get("attributes", {})
    print("version:", v["id"], va.get("versionString"), va.get("appStoreState"))

st, r = call("GET", f"/v1/apps/{APP}/reviewSubmissions?limit=50")
for s in r.get("data", []):
    print("submission:", s["id"], s.get("attributes", {}).get("state"))
print("AC66 PROBE DONE")
