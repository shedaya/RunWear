"""READ-ONLY status probe for the three Dec 2, 2026 iOS submissions.
GET only. Prints each version's appStoreState + releaseType and each
reviewSubmission's state. No asserts on state values — reports raw."""
import json, time
from asc_common import call

TARGETS = [
    ("RunWear",  "6827973343", "1.4", "1340de8e-1a42-48af-a28f-e8eff3e09cdf"),
    ("AccliMate", "6828337210", "1.2", "242a16ba-d2f5-48a7-bd8c-ee78b4cc0190"),
    ("JetGuide", "6826923693", "1.3", "62b0f034-ea95-42c7-a9f0-dd923c01cccf"),
]

print("probe UTC:", time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()))
for name, app, ver_str, sub_id in TARGETS:
    print(f"\n=== {name} (app {app}) version {ver_str} ===")
    st, r = call("GET", f"/v1/apps/{app}/appStoreVersions?limit=50")
    vers = r.get("data", [])
    ver = next((v for v in vers if v.get("attributes", {}).get("versionString") == ver_str), None)
    if ver is None:
        print("  !! version not found; versions seen:",
              [(v.get("attributes", {}).get("versionString"),
                v.get("attributes", {}).get("appStoreState")) for v in vers])
        continue
    a = ver.get("attributes", {})
    print("  version id:", ver["id"])
    print("  appStoreState:", a.get("appStoreState"))
    print("  platform:", a.get("platform"))
    print("  releaseType:", a.get("releaseType"))
    print("  createdDate:", a.get("createdDate"))
    st, rb = call("GET", f"/v1/appStoreVersions/{ver['id']}/build")
    b = rb.get("data") or {}
    print("  attached build:", b.get("id"), (b.get("attributes") or {}).get("version"),
          "processingState:", (b.get("attributes") or {}).get("processingState"))
    st, rs = call("GET", f"/v1/reviewSubmissions/{sub_id}")
    s = rs.get("data", {})
    sa = s.get("attributes", {})
    print("  submission id:", sub_id)
    print("  submission state:", sa.get("state"))
    print("  submission platform:", sa.get("platform"))
    print("  submittedDate:", sa.get("submittedDate"))
    # also list all submissions for the app to catch anything newer
    st, rall = call("GET", f"/v1/reviewSubmissions?filter[app]={app}&limit=10")
    for s2 in rall.get("data", []):
        print("  all-submissions:", s2["id"], s2.get("attributes", {}).get("state"),
              s2.get("attributes", {}).get("submittedDate"))
print("\nPROBE DONE")
