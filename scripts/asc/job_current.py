"""AC-15 iOS RELEASE (Dec 12, 2026): Sol approved ("acclimate: do it").

Version 1.5 (build 32) was approved by Apple Dec 10-11 and sits at
PENDING_DEVELOPER_RELEASE. This job creates the
appStoreVersionReleaseRequest for the version, then polls until the
version leaves PENDING_DEVELOPER_RELEASE (expect READY_FOR_SALE).

Idempotent: if the version is already READY_FOR_SALE the release POST
is skipped and the state is reported instead. Aborts BEFORE any change
if the version is in an unexpected state or the attached build is not
the VALID build 32 of record.
"""
import json, time
from asc_common import call

APP = "6828337210"  # AccliMate
VID = "14b2ac11-15e1-4226-b1f8-220b4fad04b7"  # appStoreVersion 1.5
BUILD32 = "7be6c22e-0589-449d-a780-a8a9088b9ef0"

def get(path):
    st, r = call("GET", path)
    return r

verdict = {}

# ---- 0. current version state + attached build ------------------------------
ver = get(f"/v1/appStoreVersions/{VID}").get("data", {})
state0 = ver.get("attributes", {}).get("appStoreState")
print("version 1.5 state (before):", state0)
verdict["state_before"] = state0

bld = get(f"/v1/appStoreVersions/{VID}/build").get("data")
if not bld or bld.get("id") != BUILD32:
    raise SystemExit("ABORT: attached build is not build 32 of record: " + json.dumps(bld, ensure_ascii=False)[:400])
print("attached build:", bld["id"], bld.get("attributes", {}).get("version"),
      bld.get("attributes", {}).get("processingState"))
verdict["build"] = "32 attached"

# ---- 1. release request ------------------------------------------------------
if state0 == "READY_FOR_SALE":
    verdict["release"] = "skipped — already READY_FOR_SALE"
    print("release skipped; version already live")
elif state0 != "PENDING_DEVELOPER_RELEASE":
    raise SystemExit(f"ABORT: unexpected version state {state0}; refusing to release.")
else:
    st, r = call("POST", "/v1/appStoreVersionReleaseRequests",
                 {"data": {"type": "appStoreVersionReleaseRequests",
                           "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": VID}}}}},
                 expect=(200, 201, 409, 422))
    if st not in (200, 201):
        raise SystemExit(f"release request failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
    verdict["release"] = f"release request created {r.get('data', {}).get('id')} -> {st}"
    print("release request:", verdict["release"])

# ---- 2. poll for the state change --------------------------------------------
state1 = state0
for i in range(18):
    ver = get(f"/v1/appStoreVersions/{VID}").get("data", {})
    state1 = ver.get("attributes", {}).get("appStoreState")
    print(f"poll {i}: version 1.5 state:", state1)
    if state1 not in ("PENDING_DEVELOPER_RELEASE", state0) or state1 == "READY_FOR_SALE":
        break
    time.sleep(10)
verdict["state_after"] = state1
print("version 1.5 state (after):", state1)

print("VERDICT", json.dumps(verdict, ensure_ascii=False))
print("AC-15 iOS RELEASE DONE")
