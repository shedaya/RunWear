"""RELEASE AccliMate iOS 1.2 (Sol approved Dec 2, 2026: "Release AccliMate 1.2 now").

Version 1.2 (build 28) is APPROVED with releaseType MANUAL, sitting at
PENDING_DEVELOPER_RELEASE; submission 242a16ba COMPLETE. This job creates
the appStoreVersionReleaseRequest for that version ONLY, then polls the
version state and reports the final observed appStoreState.

Guard: aborts without POSTing if the version is not found or is not in
PENDING_DEVELOPER_RELEASE (idempotent: if already READY_FOR_SALE it just
reports). No other app, version, or metadata is touched."""
import time
from asc_common import call

APP = "6828337210"   # AccliMate
VER_STR = "1.2"

print("release job UTC:", time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()))

st, r = call("GET", f"/v1/apps/{APP}/appStoreVersions?limit=50")
vers = r.get("data", [])
ver = next((v for v in vers if v.get("attributes", {}).get("versionString") == VER_STR), None)
if ver is None:
    raise SystemExit(f"!! AccliMate version {VER_STR} not found; seen: "
                     f"{[(v.get('attributes', {}).get('versionString'), v.get('attributes', {}).get('appStoreState')) for v in vers]}")
vid = ver["id"]
state = ver.get("attributes", {}).get("appStoreState")
print("version id:", vid)
print("state before:", state)
print("releaseType:", ver.get("attributes", {}).get("releaseType"))

if state == "READY_FOR_SALE":
    print("already READY_FOR_SALE — nothing to do")
elif state != "PENDING_DEVELOPER_RELEASE":
    raise SystemExit(f"!! unexpected state {state} — NOT releasing")
else:
    body = {"data": {"type": "appStoreVersionReleaseRequests",
                     "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": vid}}}}}
    st, rr = call("POST", "/v1/appStoreVersionReleaseRequests", body)
    print("release request POST status:", st)
    print("release request id:", (rr.get("data") or {}).get("id"))

    # Poll the read-back for the final observed state.
    final = None
    for i in range(6):
        time.sleep(20)
        st, r2 = call("GET", f"/v1/appStoreVersions/{vid}")
        final = (r2.get("data") or {}).get("attributes", {}).get("appStoreState")
        print(f"poll {i+1}: appStoreState = {final}")
        if final == "READY_FOR_SALE":
            break
    print("FINAL appStoreState:", final)

print("RELEASE JOB DONE")
