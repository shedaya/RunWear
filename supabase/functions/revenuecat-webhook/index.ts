// Supabase Edge Function: revenuecat-webhook (RW-14 follow-up, 2026-10-31)
//
// The entitlement path. RevenueCat (RunWear project, entitlement
// `make_it_me`) POSTs subscription lifecycle events here; this function
// is the ONLY production caller of public.set_personal_entitlement —
// the service-role-only setter the backend build left as the billing
// lane's integration point. Clients never write `entitled`.
//
// Deployed with verify_jwt = false: RevenueCat sends no Supabase JWT.
// The caller is authenticated by RevenueCat's own webhook authorization
// header, whose value is the function secret REVENUECAT_WEBHOOK_AUTH_KEY
// (the same value must be pasted into the RC dashboard's webhook
// Authorization field; RC sends it verbatim in the Authorization header,
// with or without a "Bearer " prefix — both forms are accepted).
//
// Identity mapping (verified against the client code, 2026-10-31):
// - iOS configures Purchases with appUserID = the Supabase user id, so
//   app_user_id IS the auth.users id.
// - Android currently configures Purchases with NO app user id and never
//   calls logIn, so its purchases arrive under RC's anonymous id
//   ($RCAnonymousID:...). Such events are mapped when any of the event's
//   aliases / original_app_user_id is a known Supabase user id (the
//   state after a future logIn merge); otherwise they are accepted with
//   200 and logged as unmapped so RC does not retry-storm, and the gap
//   stays visible in personal_webhook_events. The permanent fix is one
//   client line (Android: Purchases.logIn(supabaseUid) once its
//   anonymous Supabase session exists) — out of this function's scope,
//   named in the follow-up report.
//
// GEN-5 REVIEW NOTE (RW-28 Addendum 8, Item 4b, Nov 5, 2026): the
// paragraph above is STALE about the client — the shipped Android
// client does call Purchases.logIn(supabaseUid) (BillingManager
// via PersonalHeroRepository.syncBillingIdentity, on session
// start and on entitlement changes), so Android events are
// mappable. The Nov 5 diagnosis found personal_webhook_events has
// had NO entries for any user since Nov 2: this handler records
// every authenticated event BEFORE processing, so total silence
// means deliveries are not reaching it (or are failing its auth
// check, which answers 401 before any insert). No code path in
// this function produces that silence; the remaining suspects
// are deployment-side — the RC dashboard webhook target and the
// REVENUECAT_WEBHOOK_AUTH_KEY secret matching it — which live
// outside this repository and are named as remaining work in the
// gen-5 report.
//
// Event mapping (entitlement make_it_me; products rw_makeitme_monthly /
// rw_makeitme_annual on both stores, Play ids carry the :monthly /
// :annual base-plan suffix in RC):
//   INITIAL_PURCHASE, RENEWAL, PRODUCT_CHANGE, UNCANCELLATION -> grant
//   EXPIRATION                                                -> clear
//   CANCELLATION  -> no-op (access runs to expiration; EXPIRATION clears)
//   BILLING_ISSUE -> no-op (RC keeps the entitlement during grace)
//   SUBSCRIPTION_PAUSED, SUBSCRIPTION_EXTENDED, TEST, anything else
//                 -> no-op (TEST is RC's dashboard probe)
// A grant/clear applies only when the event concerns make_it_me:
// entitlement_ids / entitlement_id naming it, or — when the payload
// carries no entitlement fields — the product being one of the four
// attached product ids.
//
// Idempotency: every event id is recorded in personal_webhook_events;
// a redelivery is answered {duplicate: true} without touching state.
// The setter is also called only when the stored flag actually changes,
// so the personal_entitlement_events audit trail holds one row per real
// transition, each with source 'revenuecat-webhook'.
//
// RW-137 subscription-as-identity (2026-11-25): this handler is also
// the EVIDENCE capture for bank resolution. RevenueCat's v1 subscriber
// GET — the only other server read — contains neither aliases nor
// original_transaction_id (verified live, Nov 25, 2026 restore
// exercise); the identifiers that survive a delete-and-reinstall
// exist ONLY in these webhook payloads: original_transaction_id on
// lifecycle events, transferred_from / transferred_to on TRANSFER.
// Every authenticated event's identity fields are therefore recorded
// verbatim in personal_subscription_links BEFORE the entitlement
// filter runs, and a TRANSFER additionally links the destination uid
// to every subscription key the source uid's evidence carries.
// reconcile-personal-entitlement derives bank ownership from that
// table. Capture is failure-isolated: an evidence-write error is
// logged and never fails the entitlement path.
//
// On a false->true grant transition the function best-effort kicks
// start-personal-fill (service role + user_id), matching the billing
// hookup the backend build specified; the clients call it too, and the
// fill itself is idempotent. A failed kick never fails the webhook.
import { serve } from "https://deno.land/std@0.168.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
const SUPABASE_URL = Deno.env.get('SUPABASE_URL');
const SUPABASE_SERVICE_ROLE_KEY = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY');
const WEBHOOK_AUTH_KEY = Deno.env.get('REVENUECAT_WEBHOOK_AUTH_KEY');
const ENTITLEMENT_ID = 'make_it_me';
const SOURCE = 'revenuecat-webhook';
// JG-214 (2026-12-04): this function is the webhook target for BOTH
// RevenueCat projects. RC webhook payloads carry event.app_id; the
// handler routes on it immediately after authentication (see the
// branch below). RunWear app ids take the original path, unchanged.
// JetGuide app ids are recorded, record-only, into the jetguide
// schema via public.jg_rc_event_record and never touch RunWear's
// tables. Any other app id is acknowledged with 200 and no writes.
const RUNWEAR_APP_IDS = new Set([
  'app2783721225',
  'app368a67439f'
]);
const JETGUIDE_APP_IDS = new Set([
  'app9cdb7e6467',
  'appd6b61bd171'
]);
const ATTACHED_PRODUCTS = new Set([
  'rw_makeitme_monthly',
  'rw_makeitme_annual',
  'rw_makeitme_monthly:monthly',
  'rw_makeitme_annual:annual'
]);
const GRANT_TYPES = new Set([
  'INITIAL_PURCHASE',
  'RENEWAL',
  'PRODUCT_CHANGE',
  'UNCANCELLATION'
]);
const CLEAR_TYPES = new Set([
  'EXPIRATION'
]);
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': 'application/json'
    }
  });
}
function authorized(req) {
  const header = req.headers.get('authorization');
  if (!header || !WEBHOOK_AUTH_KEY) return false;
  return header === WEBHOOK_AUTH_KEY || header === `Bearer ${WEBHOOK_AUTH_KEY}`;
}
// Mirrors public.derive_subscription_key (migration 20261126010000)
// and the identical helper in reconcile-personal-entitlement: Google
// Play order ids increment per renewal as GPA.<base>..N; the base
// identifies the subscription chain. Apple ids carry no suffix.
function deriveSubscriptionKey(store, otid) {
  if (typeof otid !== 'string' || otid.trim() === '') return null;
  const storePart = typeof store === 'string' && store.trim() !== '' ? store : 'unknown';
  return `store:${storePart}:${otid.split('..')[0]}`;
}
function strOrNull(v) {
  return typeof v === 'string' && v !== '' ? v : null;
}
function concernsEntitlement(event) {
  const ids = event.entitlement_ids;
  if (Array.isArray(ids)) return ids.includes(ENTITLEMENT_ID);
  if (typeof event.entitlement_id === 'string') return event.entitlement_id === ENTITLEMENT_ID;
  return typeof event.product_id === 'string' && ATTACHED_PRODUCTS.has(event.product_id);
}
serve(async (req)=>{
  if (req.method !== 'POST') return jsonResponse({
    error: 'method_not_allowed'
  }, 405);
  if (!authorized(req)) return jsonResponse({
    error: 'unauthorized'
  }, 401);
  let payload;
  try {
    payload = await req.json();
  } catch  {
    return jsonResponse({
      error: 'invalid_json'
    }, 400);
  }
  const event = payload.event ?? payload;
  const type = typeof event.type === 'string' ? event.type : '';
  const eventId = typeof event.id === 'string' ? event.id : null;
  if (!type) return jsonResponse({
    error: 'missing_event_type'
  }, 400);
  // JG-214 app_id routing (2026-12-04): immediately after
  // authentication, BEFORE the idempotency check, the RW-137
  // evidence capture and the entitlement path — none of which may
  // ever see a JetGuide event. A payload with no app_id falls
  // through to the original RunWear path, exactly as before this
  // branch existed.
  const appId = typeof event.app_id === 'string' ? event.app_id : null;
  if (appId !== null && !RUNWEAR_APP_IDS.has(appId)) {
    if (!JETGUIDE_APP_IDS.has(appId)) {
      return jsonResponse({
        ok: true,
        applied: false,
        reason: 'unknown_app',
        app_id: appId
      });
    }
    // JetGuide branch: record-only. The event is written verbatim
    // into jetguide.subscription_events by the SECURITY DEFINER RPC
    // public.jg_rc_event_record (migration
    // 20261204150000_jg214_jetguide_subscription_events) — the
    // jetguide schema is not PostgREST-exposed, so this mirrors the
    // JG-60 jg-backup access pattern. NO writes to
    // personal_webhook_events / personal_subscription_links, and no
    // entitlement mutation: JetGuide has no server-side entitled
    // flag; JG-60 verification consumes this recorded evidence.
    if (!eventId) {
      console.error('[revenuecat-webhook] jetguide event without id, not recorded:', type);
      return jsonResponse({
        ok: true,
        applied: false,
        reason: 'jetguide_missing_event_id',
        type
      });
    }
    const msToIso = (v)=>typeof v === 'number' && Number.isFinite(v) ? new Date(v).toISOString() : null;
    const entitlementIds = Array.isArray(event.entitlement_ids) ? event.entitlement_ids : typeof event.entitlement_id === 'string' ? [
      event.entitlement_id
    ] : null;
    try {
      const jgAdmin = createClient(SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, {
        auth: {
          persistSession: false,
          autoRefreshToken: false
        }
      });
      const { data: jgOutcome, error: jgError } = await jgAdmin.rpc('jg_rc_event_record', {
        p_event_id: eventId,
        p_event_type: type,
        p_app_id: appId,
        p_app_user_id: strOrNull(event.app_user_id),
        p_original_app_user_id: strOrNull(event.original_app_user_id),
        p_product_id: strOrNull(event.product_id),
        p_entitlement_ids: entitlementIds,
        p_store: strOrNull(event.store),
        p_environment: strOrNull(event.environment),
        p_original_transaction_id: strOrNull(event.original_transaction_id),
        p_transaction_id: strOrNull(event.transaction_id),
        p_purchased_at: msToIso(event.purchased_at_ms),
        p_expires_at: msToIso(event.expiration_at_ms),
        p_event: event
      });
      if (jgError) {
        // No row was written, so a 500 lets RevenueCat retry.
        console.error('[revenuecat-webhook] jetguide record failed:', jgError);
        return jsonResponse({
          error: 'jetguide_record_failed',
          detail: jgError.message
        }, 500);
      }
      return jsonResponse({
        ok: true,
        applied: false,
        reason: jgOutcome === 'duplicate' ? 'duplicate' : 'jetguide_recorded',
        event_id: eventId
      });
    } catch (e) {
      console.error('[revenuecat-webhook] jetguide record failed:', e);
      return jsonResponse({
        error: 'jetguide_record_failed',
        detail: String(e)
      }, 500);
    }
  }
  const admin = createClient(SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, {
    auth: {
      persistSession: false,
      autoRefreshToken: false
    }
  });
  // Idempotency: a redelivered event id is a duplicate, full stop.
  if (eventId) {
    const { data: seen } = await admin.from('personal_webhook_events').select('event_id').eq('event_id', eventId).maybeSingle();
    if (seen) return jsonResponse({
      ok: true,
      duplicate: true,
      event_id: eventId
    });
  }
  const record = async (userId, applied, detail)=>{
    if (!eventId) return;
    await admin.from('personal_webhook_events').insert({
      event_id: eventId,
      event_type: type,
      user_id: userId,
      applied,
      detail
    });
  };
  // RW-137 evidence capture (see header). Runs for EVERY
  // authenticated, non-duplicate event — including event types the
  // entitlement path treats as no-ops — and never throws.
  try {
    if (type === 'TRANSFER') {
      const froms = Array.isArray(event.transferred_from) ? event.transferred_from : [];
      const tos = Array.isArray(event.transferred_to) ? event.transferred_to : [];
      for (const fromRaw of froms){
        const from = strOrNull(fromRaw);
        if (!from) continue;
        const { data: sourceLinks } = await admin.from('personal_subscription_links').select('subscription_key').or(`app_user_id.eq.${from},original_app_user_id.eq.${from}`).not('subscription_key', 'is', null).limit(50);
        const keys = [
          ...new Set((sourceLinks ?? []).map((r)=>r.subscription_key).filter((k)=>!!k))
        ];
        for (const toRaw of tos){
          const to = strOrNull(toRaw);
          if (!to) continue;
          if (keys.length === 0) {
            // No key evidence for the source yet: still record the
            // from -> to edge; reconcile treats the source as an
            // original-owner candidate for the destination.
            await admin.from('personal_subscription_links').insert({
              event_id: eventId ? `${eventId}:${from}:${to}` : null,
              event_type: 'TRANSFER',
              app_user_id: to,
              transferred_from: from,
              transferred_to: to,
              store: strOrNull(event.store)
            });
          } else {
            for (const key of keys){
              await admin.from('personal_subscription_links').insert({
                event_id: eventId ? `${eventId}:${from}:${to}:${key}` : null,
                event_type: 'TRANSFER',
                app_user_id: to,
                transferred_from: from,
                transferred_to: to,
                subscription_key: key,
                store: strOrNull(event.store)
              });
            }
          }
        }
      }
    } else {
      const otid = strOrNull(event.original_transaction_id);
      const appUser = strOrNull(event.app_user_id);
      const originalUser = strOrNull(event.original_app_user_id);
      if (otid || appUser || originalUser) {
        await admin.from('personal_subscription_links').insert({
          event_id: eventId,
          event_type: type,
          app_user_id: appUser,
          original_app_user_id: originalUser,
          subscription_key: deriveSubscriptionKey(event.store, otid),
          original_transaction_id: otid,
          transaction_id: strOrNull(event.transaction_id),
          store: strOrNull(event.store)
        });
      }
    }
  } catch (e) {
    console.error('[revenuecat-webhook] subscription link capture failed:', e);
  }
  // RC's dashboard probe (and every non-entitlement event kind not in
  // the grant/clear sets): acknowledge, change nothing.
  const isGrant = GRANT_TYPES.has(type);
  const isClear = CLEAR_TYPES.has(type);
  if (!isGrant && !isClear) {
    // TRANSFER lands here too: no entitlement mutation (the
    // destination's own lifecycle events carry that), but its
    // identity evidence was captured above — say so in the audit row.
    const detail = type === 'TRANSFER' ? 'transfer_evidence_recorded' : 'no_op_event_type';
    await record(null, false, detail);
    return jsonResponse({
      ok: true,
      applied: false,
      reason: detail,
      type
    });
  }
  if (!concernsEntitlement(event)) {
    await record(null, false, 'other_entitlement_or_product');
    return jsonResponse({
      ok: true,
      applied: false,
      reason: 'other_entitlement_or_product'
    });
  }
  // Identity mapping: first candidate id that is a real Supabase user.
  const candidates = [];
  for (const raw of [
    event.app_user_id,
    event.original_app_user_id,
    ...Array.isArray(event.aliases) ? event.aliases : []
  ]){
    if (typeof raw === 'string' && UUID_RE.test(raw) && !candidates.includes(raw)) candidates.push(raw);
  }
  let userId = null;
  for (const candidate of candidates){
    const { data, error } = await admin.auth.admin.getUserById(candidate);
    if (!error && data?.user) {
      userId = candidate;
      break;
    }
  }
  if (!userId) {
    await record(null, false, 'unmapped_user');
    return jsonResponse({
      ok: true,
      applied: false,
      reason: 'unmapped_user'
    });
  }
  const target = isGrant;
  const { data: profile } = await admin.from('personal_profiles').select('entitled').eq('user_id', userId).maybeSingle();
  const current = profile?.entitled === true;
  if (current === target) {
    await record(userId, false, target ? 'already_entitled' : 'already_not_entitled');
    return jsonResponse({
      ok: true,
      applied: false,
      reason: 'state_unchanged',
      user_id: userId,
      entitled: current
    });
  }
  const { error: setError } = await admin.rpc('set_personal_entitlement', {
    p_user_id: userId,
    p_entitled: target,
    p_source: SOURCE
  });
  if (setError) {
    // No idempotency row is written, so RC's retry can apply cleanly.
    return jsonResponse({
      error: 'set_entitlement_failed',
      detail: setError.message
    }, 500);
  }
  await record(userId, true, target ? 'granted' : 'cleared');
  let fill = null;
  if (target) {
    // GEN-5 (RW-28 Addendum 8, Defect 1): as in the reconciliation
    // kick, this call names no forecast cells and enqueues
    // nothing under the deployed convergence contract — the
    // client's own priority_cells call is the fill trigger of
    // record. Kept, harmless, for the repo contract.
    try {
      const resp = await fetch(`${SUPABASE_URL}/functions/v1/start-personal-fill`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'Authorization': `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`,
          'apikey': SUPABASE_SERVICE_ROLE_KEY
        },
        body: JSON.stringify({
          user_id: userId
        })
      });
      fill = {
        status: resp.status,
        body: await resp.json().catch(()=>null)
      };
    } catch (e) {
      fill = {
        error: String(e)
      };
    }
  }
  return jsonResponse({
    ok: true,
    applied: true,
    user_id: userId,
    entitled: target,
    fill
  });
});
