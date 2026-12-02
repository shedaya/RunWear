"""PHASE 2 (RunWear submit): create a fresh review submission with the
1.4 version item ONLY (subscriptions already APPROVED; the $19.99/
$29.99 variants are NOT included), submit, read back.
"""
import json, sys, time, urllib.request, urllib.error
from asc_common import token, BASE

APP = "6827973343"
V14 = "3d3a3edb-ef1e-486f-b61b-e780f8bb4aed"
BUILD37 = "cbd5b2cb-c9f4-4aaf-87ce-563a71c8f8d2"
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

def save():
    print("LOG:", json.dumps(log), flush=True)

# 0. Preconditions
st, r = raw("GET", f"/v1/appStoreVersions/{V14}")
va = r.get("data", {}).get("attributes", {})
log["pre_version_state"] = va.get("appStoreState")
st, r = raw("GET", f"/v1/appStoreVersions/{V14}/build")
log["pre_attached_build"] = (r.get("data") or {}).get("id")
print("pre:", log, flush=True)
assert va.get("appStoreState") == "PREPARE_FOR_SUBMISSION", f"unexpected version state {va.get('appStoreState')}"
assert log["pre_attached_build"] == BUILD37, f"build not attached: {log['pre_attached_build']}"

# 1. Create submission
st, r = raw("POST", "/v1/reviewSubmissions",
            {"data": {"type": "reviewSubmissions", "attributes": {"platform": "IOS"},
                      "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}})
log["create"] = {"http": st, "response": r}
print("create submission ->", st, flush=True)
if st not in (200, 201):
    print("ABORT create:", json.dumps(r)[:2000]); save(); sys.exit(1)
NEW = r["data"]["id"]
log["new_submission_id"] = NEW
print("new submission:", NEW, flush=True)

# 2. Add the version item (only item)
body = {"data": {"type": "reviewSubmissionItems",
                 "relationships": {
                     "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": NEW}},
                     "appStoreVersion": {"data": {"type": "appStoreVersions", "id": V14}}}}}
st, r = raw("POST", "/v1/reviewSubmissionItems", body)
log["item_version"] = {"http": st, "response": r}
print("add version item ->", st, flush=True)
if st not in (200, 201):
    print("ABORT add item:", json.dumps(r)[:2000]); save(); sys.exit(1)

# 3. Submit
st, r = raw("PATCH", f"/v1/reviewSubmissions/{NEW}",
            {"data": {"type": "reviewSubmissions", "id": NEW, "attributes": {"submitted": True}}})
log["submit"] = {"http": st, "response": r,
                 "submitted_at_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
print("submit ->", st, json.dumps(r.get("data", {}).get("attributes", {})), flush=True)
if st != 200:
    print("ABORT submit"); save(); sys.exit(1)

# 4. Read back
time.sleep(5)
st, r = raw("GET", f"/v1/reviewSubmissions/{NEW}")
log["readback_submission"] = r.get("data", {}).get("attributes", {})
st, r = raw("GET", f"/v1/reviewSubmissions/{NEW}/items?limit=50")
log["readback_items"] = [{"id": i["id"], "state": i.get("attributes", {}).get("state")}
                         for i in r.get("data", [])]
st, r = raw("GET", f"/v1/appStoreVersions/{V14}")
log["readback_version_state"] = r.get("data", {}).get("attributes", {}).get("appStoreState")
print(json.dumps(log, indent=2))
print("RW SUBMIT DONE")
