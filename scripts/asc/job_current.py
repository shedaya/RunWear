"""PHASE 5 (READ-ONLY final read-back): both Dec 2 submissions +
their version states. GET only."""
import json, urllib.request, urllib.error
from asc_common import token, BASE

def raw(method, path, body=None):
    url = path if path.startswith("http") else BASE + path
    req = urllib.request.Request(url, method=method)
    req.add_header("Authorization", "Bearer " + token())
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

out = {}
for label, sub, ver in [
    ("runwear_1_4", "1340de8e-1a42-48af-a28f-e8eff3e09cdf", "3d3a3edb-ef1e-486f-b61b-e780f8bb4aed"),
    ("acclimate_1_2", "5f696010-4058-4b95-abdb-0fe506b0876c", "a7f7a456-8e5a-459d-98db-53fad38430f3"),
]:
    st, r = raw("GET", f"/v1/reviewSubmissions/{sub}")
    sa = r.get("data", {}).get("attributes", {})
    st, r = raw("GET", f"/v1/reviewSubmissions/{sub}/items?limit=50")
    items = [{"state": i.get("attributes", {}).get("state")} for i in r.get("data", [])]
    st, r = raw("GET", f"/v1/appStoreVersions/{ver}")
    va = r.get("data", {}).get("attributes", {})
    st, r = raw("GET", f"/v1/appStoreVersions/{ver}/build")
    out[label] = {"submission_state": sa.get("state"),
                  "submittedDate": sa.get("submittedDate"),
                  "items": items,
                  "versionString": va.get("versionString"),
                  "version_state": va.get("appStoreState"),
                  "attached_build": (r.get("data") or {}).get("id")}
print(json.dumps(out, indent=2))
print("FINAL READBACK DONE")
