"""AC-15 PRODUCTION SUBMISSION (Dec 10, 2026): Sol answered YES to Ask A-001.

1. Refresh the pt-BR What's New on AccliMate version 1.5 — it currently
   carries the stale 1.2-era text ("Chegou o Hill Score...") — with a
   translation of the en-US 1.5 What's New, so the two match in substance.
2. Submit version 1.5 (build 32) for App Review via the reviewSubmissions
   API (create submission, add the version as an item, submit).

Every step is read back. Idempotent: if the version has already left
PREPARE_FOR_SUBMISSION the submit steps are skipped and the state is
reported instead. Aborts BEFORE any change if the en-US What's New no
longer matches the text of record, or the attached build is not the
VALID build 32.
"""
import json, time
from asc_common import call

APP = "6828337210"  # AccliMate
VID = "14b2ac11-15e1-4226-b1f8-220b4fad04b7"  # appStoreVersion 1.5
BUILD32 = "7be6c22e-0589-449d-a780-a8a9088b9ef0"

EN_WHATS_NEW = "Your watch now opens on a Main Screen \u2014 Race Predictor, Heat, Hill and Altitude in one list, each with its latest result \u2014 with a short welcome guide the first time you open it. The watch Race page now mirrors the race you've set up on your phone, watch pages fit the round display properly, and the Heat tab once again shows your qualifying-session count correctly."

PT_WHATS_NEW_NEW = "Seu rel\u00f3gio agora abre em uma Tela Principal \u2014 Previs\u00e3o de Prova, Calor, Subida e Altitude em uma \u00fanica lista, cada um com seu resultado mais recente \u2014 com um breve guia de boas-vindas na primeira vez que voc\u00ea o abre. A p\u00e1gina de Prova do rel\u00f3gio agora espelha a prova que voc\u00ea configurou no seu telefone, as p\u00e1ginas do rel\u00f3gio se ajustam corretamente ao mostrador redondo, e a aba Calor voltou a mostrar corretamente a contagem das suas sess\u00f5es qualificadas."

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
assert bld.get("attributes", {}).get("processingState") == "VALID"
verdict["build"] = "32 VALID attached"

# ---- 1. localizations: verify en-US, refresh pt-BR --------------------------
locs = get(f"/v1/appStoreVersions/{VID}/appStoreVersionLocalizations?limit=50").get("data", [])
by_loc = {l.get("attributes", {}).get("locale"): l for l in locs}
en = by_loc.get("en-US")
assert en, "no en-US version localization"
en_wn = en.get("attributes", {}).get("whatsNew")
print("en-US whatsNew (live):", repr(en_wn))
if en_wn != EN_WHATS_NEW:
    raise SystemExit("ABORT: en-US whatsNew differs from the text of record; refusing to translate from an unverified source. Live text printed above.")
verdict["en_whatsNew"] = "matches text of record"

pt = by_loc.get("pt-BR")
assert pt, "no pt-BR version localization"
pt_id = pt["id"]
old_pt = pt.get("attributes", {}).get("whatsNew")
print("pt-BR whatsNew (before):", repr(old_pt))
verdict["pt_whatsNew_before"] = old_pt

if old_pt == PT_WHATS_NEW_NEW:
    verdict["pt_whatsNew"] = f"already refreshed {pt_id}"
else:
    st, r = call("PATCH", f"/v1/appStoreVersionLocalizations/{pt_id}",
                 {"data": {"type": "appStoreVersionLocalizations", "id": pt_id,
                           "attributes": {"whatsNew": PT_WHATS_NEW_NEW}}},
                 expect=(200, 409, 422))
    if st != 200:
        raise SystemExit(f"pt-BR whatsNew PATCH failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
    verdict["pt_whatsNew"] = f"patched {pt_id} -> {st}"
print("pt-BR whatsNew:", verdict["pt_whatsNew"])

# read back the pt-BR text byte-exactly
pt_rb = get(f"/v1/appStoreVersionLocalizations/{pt_id}").get("data", {})
rb = pt_rb.get("attributes", {}).get("whatsNew")
print("pt-BR whatsNew (read-back):", repr(rb))
assert rb == PT_WHATS_NEW_NEW, "pt-BR whatsNew read-back MISMATCH"
verdict["pt_whatsNew_readback"] = "byte-exact"

# ---- 2. submit for review ----------------------------------------------------
if state0 != "PREPARE_FOR_SUBMISSION":
    verdict["submit"] = f"skipped — version already in state {state0}"
    print("submit skipped; version state:", state0)
else:
    subs = get(f"/v1/apps/{APP}/reviewSubmissions?limit=50").get("data", [])
    existing = None
    for s in subs:
        items = get(f"/v1/reviewSubmissions/{s['id']}/items?limit=50").get("data", [])
        for it in items:
            rel = (it.get("relationships", {}).get("appStoreVersion", {}).get("data") or {})
            if rel.get("id") == VID and s.get("attributes", {}).get("state") not in ("COMPLETE", "CANCELING"):
                existing = s
    if existing:
        RS = existing["id"]
        verdict["reviewSubmission"] = f"existing {RS} state={existing.get('attributes', {}).get('state')}"
        print("reviewSubmission already exists:", verdict["reviewSubmission"])
    else:
        st, r = call("POST", "/v1/reviewSubmissions",
                     {"data": {"type": "reviewSubmissions",
                               "attributes": {"platform": "IOS"},
                               "relationships": {"app": {"data": {"type": "apps", "id": APP}}}}},
                     expect=(200, 201, 409, 422))
        if st not in (200, 201):
            raise SystemExit(f"reviewSubmission create failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
        RS = r["data"]["id"]
        print("reviewSubmission created:", RS)
        st, r = call("POST", "/v1/reviewSubmissionItems",
                     {"data": {"type": "reviewSubmissionItems",
                               "relationships": {
                                   "reviewSubmission": {"data": {"type": "reviewSubmissions", "id": RS}},
                                   "appStoreVersion": {"data": {"type": "appStoreVersions", "id": VID}}}}},
                     expect=(200, 201, 409, 422))
        if st not in (200, 201):
            raise SystemExit(f"reviewSubmissionItem create failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
        print("reviewSubmissionItem added:", r["data"]["id"])
        st, r = call("PATCH", f"/v1/reviewSubmissions/{RS}",
                     {"data": {"type": "reviewSubmissions", "id": RS,
                               "attributes": {"submitted": True}}},
                     expect=(200, 409, 422))
        if st != 200:
            raise SystemExit(f"reviewSubmission submit failed {st}: " + json.dumps(r.get("errors", r), ensure_ascii=False)[:800])
        verdict["reviewSubmission"] = f"created + submitted {RS}"
    print("reviewSubmission:", verdict["reviewSubmission"])

# ---- 3. final read-back -------------------------------------------------------
state1 = None
for i in range(6):
    ver = get(f"/v1/appStoreVersions/{VID}").get("data", {})
    state1 = ver.get("attributes", {}).get("appStoreState")
    if state1 != "PREPARE_FOR_SUBMISSION":
        break
    time.sleep(10)
print("version 1.5 state (after):", state1)
verdict["state_after"] = state1
bld = get(f"/v1/appStoreVersions/{VID}/build").get("data")
print("attached build (after):", bld.get("id") if bld else None,
      bld.get("attributes", {}).get("version") if bld else None)
if "reviewSubmission" in verdict and "created" in verdict["reviewSubmission"]:
    rs = get(f"/v1/reviewSubmissions/{RS}").get("data", {})
    print("reviewSubmission state (read-back):", rs.get("attributes", {}).get("state"))
    verdict["reviewSubmission_state"] = rs.get("attributes", {}).get("state")

print("VERDICT", json.dumps(verdict, ensure_ascii=False))
print("AC-15 PRODUCTION SUBMISSION DONE")
