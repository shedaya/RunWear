-- JG-214 (2026-12-04): JetGuide RevenueCat subscription-event evidence.
--
-- The revenuecat-webhook Edge Function is the webhook target for BOTH
-- RevenueCat projects (one shared function secret). Its app_id branch
-- records JetGuide events HERE — record-only — so JG-60 verification
-- has server-side evidence of identity + entitlement state per event.
-- JetGuide events must never land in RunWear's personal_webhook_events
-- / personal_subscription_links (RW-137 restore evidence).
--
-- Access mirrors the JG-60 pattern (jg60-backend/schema.sql): the
-- jetguide schema is service-role-only (RLS on, no policies, revoked
-- from client roles) and is NOT exposed through PostgREST, so the
-- write path is a SECURITY DEFINER RPC in public, granted to
-- service_role only, called by the revenuecat-webhook function.

create table if not exists jetguide.subscription_events (
    event_id                text primary key,
    event_type              text not null,
    app_id                  text not null,
    app_user_id             text,
    original_app_user_id    text,
    product_id              text,
    entitlement_ids         jsonb,
    store                   text,
    environment             text,
    original_transaction_id text,
    transaction_id          text,
    purchased_at            timestamptz,
    expires_at              timestamptz,
    event                   jsonb not null,
    received_at             timestamptz not null default now()
);

comment on table jetguide.subscription_events is
    'JG-214: RevenueCat webhook evidence for JetGuide (entitlement premium). One row per RC event id, written record-only by the revenuecat-webhook Edge Function via public.jg_rc_event_record. Consumed by JG-60 verification; never written by clients.';

create index if not exists jetguide_subscription_events_app_user_idx
    on jetguide.subscription_events (app_user_id);
create index if not exists jetguide_subscription_events_otid_idx
    on jetguide.subscription_events (original_transaction_id);

alter table jetguide.subscription_events enable row level security;
revoke all on table jetguide.subscription_events from anon, authenticated, public;
grant all on table jetguide.subscription_events to service_role;
grant usage on schema jetguide to service_role;

-- Insert one event; returns 'recorded', or 'duplicate' when the event
-- id was already recorded (RevenueCat redelivery) — the insert is the
-- idempotency check, so the webhook needs no separate read.
create or replace function public.jg_rc_event_record(
    p_event_id text,
    p_event_type text,
    p_app_id text,
    p_app_user_id text,
    p_original_app_user_id text,
    p_product_id text,
    p_entitlement_ids jsonb,
    p_store text,
    p_environment text,
    p_original_transaction_id text,
    p_transaction_id text,
    p_purchased_at timestamptz,
    p_expires_at timestamptz,
    p_event jsonb
)
returns text
language sql
security definer
set search_path = jetguide, public
as $$
    with ins as (
        insert into jetguide.subscription_events (
            event_id, event_type, app_id, app_user_id,
            original_app_user_id, product_id, entitlement_ids, store,
            environment, original_transaction_id, transaction_id,
            purchased_at, expires_at, event
        )
        values (
            p_event_id, p_event_type, p_app_id, p_app_user_id,
            p_original_app_user_id, p_product_id, p_entitlement_ids,
            p_store, p_environment, p_original_transaction_id,
            p_transaction_id, p_purchased_at, p_expires_at, p_event
        )
        on conflict (event_id) do nothing
        returning 1
    )
    select case when exists (select 1 from ins) then 'recorded' else 'duplicate' end;
$$;

revoke execute on function public.jg_rc_event_record(text, text, text, text, text, text, jsonb, text, text, text, text, timestamptz, timestamptz, jsonb) from anon, authenticated, public;
grant execute on function public.jg_rc_event_record(text, text, text, text, text, text, jsonb, text, text, text, text, timestamptz, timestamptz, jsonb) to service_role;
