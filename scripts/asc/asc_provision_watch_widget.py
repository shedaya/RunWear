"""RW-2 (Dec 2026): portal provisioning for the watch complications.

The watch widget extension (RunWearWatchWidgets) needs portal
objects the GEN-5 pipeline never had:
  - a bundle ID for com.uptimeventures.runwear.watchkitapp.widgets
  - the EXISTING App Group group.com.uptimeventures.runwear
    assigned to BOTH the watch app bundle ID and the new watch
    widget bundle ID (both profiles must be re-issued after the
    assignment lands, or the archive fails entitlement
    validation — the GEN-5 lesson)
  - an App Store profile named "RunWear Watch Widget App Store",
    and a re-issued "RunWear Watch App Store" profile carrying
    the group

task=probe: read-only inventory.
task=apply: idempotent creation of the bundle ID + first watch
widget profile; ALSO attempts the APP_GROUPS capability +
assignment via API. GEN-5 established that app-group CREATION is
not API-manageable (the group here already exists — created for
GEN-5); if assignment refuses via API, apply stops with a named
message and the assignment becomes a portal step for a human,
exactly like GEN-5's phase split.
task=apply-profiles: re-issue BOTH watch profiles so their
entitlements include the App Group (run after the assignment
exists, however it was made).

Usage: python3 asc_provision_watch_widget.py [probe|apply|apply-profiles]
"""
import sys, urllib.parse
from asc_common import call

APP_BUNDLE = "com.uptimeventures.runwear"
WATCH_BUNDLE = "com.uptimeventures.runwear.watchkitapp"
WATCH_WIDGET_BUNDLE = "com.uptimeventures.runwear.watchkitapp.widgets"
APP_GROUP = "group.com.uptimeventures.runwear"
WATCH_PROFILE = "RunWear Watch App Store"
WATCH_WIDGET_PROFILE = "RunWear Watch Widget App Store"

def q(**kw):
    return "?" + urllib.parse.urlencode(kw)

def list_all(path):
    out, url = [], path
    while url:
        s, d = call("GET", url)
        out.extend(d.get("data", []))
        url = (d.get("links") or {}).get("next")
    return out

def bundle_ids():
    return {b["attributes"]["identifier"]: b
            for b in list_all("/v1/bundleIds" + q(limit=200))}

def find_profile(name):
    for p in list_all("/v1/profiles" + q(limit=200)):
        if p["attributes"].get("name") == name:
            return p
    return None

def distribution_cert():
    certs = list_all("/v1/certificates" + q(
        **{"filter[certificateType]": "DISTRIBUTION"}, limit=50))
    live = [c for c in certs
            if c["attributes"].get("expirationDate", "") > "2026-11-05"]
    if not live:
        raise SystemExit("NO_LIVE_DISTRIBUTION_CERTIFICATE")
    return live[0]

def group_assignments(bundle_id):
    s, d = call("GET", f"/v1/bundleIds/{bundle_id}/appGroups" + q(limit=50),
                expect=(200, 403, 404))
    if s != 200:
        return None
    return [g["attributes"].get("identifier") for g in d.get("data", [])]

def probe():
    bids = bundle_ids()
    for ident in (WATCH_BUNDLE, WATCH_WIDGET_BUNDLE):
        print(f"{ident}: {'PRESENT' if ident in bids else 'ABSENT'}")
    for ident in (WATCH_BUNDLE, WATCH_WIDGET_BUNDLE):
        if ident in bids:
            bid = bids[ident]["id"]
            caps = list_all(f"/v1/bundleIds/{bid}/bundleIdCapabilities")
            print(f"{ident} capabilities:",
                  [c["attributes"].get("capabilityType") for c in caps])
            print(f"{ident} group assignments:", group_assignments(bid))
    for name in (WATCH_PROFILE, WATCH_WIDGET_PROFILE):
        p = find_profile(name)
        print(f"profile '{name}':", "PRESENT " + p["id"] if p else "ABSENT")
    # CONTROL (2026-12-03 follow-on): the APP bundle ID has carried
    # this group since GEN-5. Reading its assignments with the same
    # call distinguishes "watch IDs genuinely unassigned" from
    # "this API key cannot read the relationship at all".
    if APP_BUNDLE in bids:
        print(f"CONTROL {APP_BUNDLE} group assignments:",
              group_assignments(bids[APP_BUNDLE]["id"]))

def ensure_bundle_id(identifier, name):
    bids = bundle_ids()
    if identifier in bids:
        print(f"bundle ID {identifier}: already present")
        return bids[identifier]
    s, d = call("POST", "/v1/bundleIds", body={
        "data": {"type": "bundleIds",
                 "attributes": {"identifier": identifier,
                                "name": name, "platform": "IOS"}}})
    print(f"bundle ID {identifier}: CREATED {d['data']['id']}")
    return d["data"]

def find_group():
    s, d = call("GET", "/v1/appGroups" + q(limit=200), expect=(200, 403, 404))
    if s != 200:
        return None
    for g in d.get("data", []):
        if g["attributes"].get("identifier") == APP_GROUP:
            return g
    return None

def resolve_group():
    """The group object, resolved however the API allows: the
    appGroups list (404 for this key, GEN-5 finding) or — the
    path that works — the APP bundle ID's own appGroups
    relationship, which has carried the group since GEN-5."""
    group = find_group()
    if group:
        return group
    bids = bundle_ids()
    app = bids.get(APP_BUNDLE)
    if not app:
        return None
    s, d = call("GET", f"/v1/bundleIds/{app['id']}/appGroups" + q(limit=50),
                expect=(200, 403, 404))
    if s != 200:
        print(f"app bundle group relationship unreadable: HTTP {s}")
        return None
    for g in d.get("data", []):
        if g["attributes"].get("identifier") == APP_GROUP:
            print(f"group resolved via the app bundle: {g['id']}")
            return g
    return None

def ensure_capability(bundle, group):
    """Enable APP_GROUPS + assign the (existing) group. Returns
    True when the assignment is in place afterwards."""
    bid = bundle["id"]
    ident = bundle["attributes"]["identifier"]
    caps = list_all(f"/v1/bundleIds/{bid}/bundleIdCapabilities")
    if any(c["attributes"].get("capabilityType") == "APP_GROUPS"
           for c in caps):
        print(f"{ident}: APP_GROUPS already on")
    else:
        s, d = call("POST", "/v1/bundleIdCapabilities", body={
            "data": {"type": "bundleIdCapabilities",
                     "attributes": {"capabilityType": "APP_GROUPS"},
                     "relationships": {
                         "bundleId": {"data": {"type": "bundleIds",
                                               "id": bid}}}}},
            expect=(200, 201, 403, 404, 409, 422))
        if s not in (200, 201):
            print(f"{ident}: APP_GROUPS enable refused: HTTP {s}")
            return False
        print(f"{ident}: APP_GROUPS enabled")
    assigned = group_assignments(bid)
    if assigned is not None and APP_GROUP in assigned:
        print(f"{ident}: group already assigned")
        return True
    if group is None:
        print(f"{ident}: group object not resolvable via API")
        return False
    # The assignments LIST is unreadable for this key (GEN-5), so
    # the POST is attempted on the resolved group id and its own
    # status is the verdict: 204/200 = assigned (or already was —
    # the relationship POST is idempotent in effect).
    s, d = call("POST", f"/v1/bundleIds/{bid}/relationships/appGroups",
                body={"data": [{"type": "appGroups", "id": group["id"]}]},
                expect=(200, 204, 403, 404, 409, 422))
    if s not in (200, 204):
        print(f"{ident}: group assignment refused: HTTP {s}")
        return False
    print(f"{ident}: group assigned (POST {s})")
    return True

def ensure_profile(name, bundle, cert, recreate=False):
    existing = find_profile(name)
    if existing and not recreate:
        print(f"profile '{name}': already present")
        return existing
    if existing and recreate:
        call("DELETE", f"/v1/profiles/{existing['id']}", expect=(204,))
        print(f"profile '{name}': deleted for re-issue")
    s, d = call("POST", "/v1/profiles", body={
        "data": {"type": "profiles",
                 "attributes": {"name": name,
                                "profileType": "IOS_APP_STORE"},
                 "relationships": {
                     "bundleId": {"data": {"type": "bundleIds",
                                           "id": bundle["id"]}},
                     "certificates": {"data": [{"type": "certificates",
                                                "id": cert["id"]}]}}}})
    print(f"profile '{name}': CREATED {d['data']['id']}")
    return d["data"]

def apply():
    widget = ensure_bundle_id(WATCH_WIDGET_BUNDLE, "RunWear Watch Widgets")
    bids = bundle_ids()
    watch = bids[WATCH_BUNDLE]
    cert = distribution_cert()
    ensure_profile(WATCH_WIDGET_PROFILE, widget, cert)
    group = resolve_group()
    ok_watch = ensure_capability(watch, group)
    ok_widget = ensure_capability(widget, group)
    if ok_watch and ok_widget:
        print("ASSIGNMENTS_COMPLETE — run task=apply-profiles to "
              "re-issue both watch profiles with the group.")
    else:
        print("PORTAL STEPS STILL REQUIRED (developer.apple.com):")
        print("  Identifiers -> com.uptimeventures.runwear.watchkitapp"
              " -> App Groups capability ON -> assign " + APP_GROUP)
        print("  Identifiers -> " + WATCH_WIDGET_BUNDLE +
              " -> App Groups capability ON -> assign " + APP_GROUP)
        print("  Then run task=apply-profiles to re-issue both "
              "watch profiles so they carry the group.")
    print("PHASE_A_COMPLETE")

def apply_profiles():
    bids = bundle_ids()
    cert = distribution_cert()
    ensure_profile(WATCH_WIDGET_PROFILE, bids[WATCH_WIDGET_BUNDLE],
                   cert, recreate=True)
    ensure_profile(WATCH_PROFILE, bids[WATCH_BUNDLE], cert,
                   recreate=True)
    for ident in (WATCH_BUNDLE, WATCH_WIDGET_BUNDLE):
        caps = list_all(f"/v1/bundleIds/{bids[ident]['id']}"
                        "/bundleIdCapabilities")
        types = [c["attributes"].get("capabilityType") for c in caps]
        print(f"{ident} capabilities now:", types)
        if "APP_GROUPS" not in types:
            print(f"WARNING: APP_GROUPS not visible on {ident} — "
                  "the portal assignment may not have saved; the "
                  "re-issued profile may lack the group.")
    print("PROVISIONING_COMPLETE")

if __name__ == "__main__":
    task = sys.argv[1] if len(sys.argv) > 1 else "probe"
    {"probe": probe, "apply": apply,
     "apply-profiles": apply_profiles}[task]()
