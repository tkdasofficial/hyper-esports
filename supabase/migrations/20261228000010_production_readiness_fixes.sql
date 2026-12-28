-- Migration: 20261228000010_production_readiness_fixes.sql
-- Purpose:
--   1. Unified Identity hardening: enforce case-insensitive unique email on public.profiles
--      and harden handle_new_auth_user() / handle_auth_user_updated() against email-case
--      drift and duplicate-profile creation (never merging unverified emails blindly).
--   2. Tournament & Match security: clear exposed room_id/room_password on existing
--      completed/cancelled matches and enforce automatic redaction via BEFORE trigger.
--   3. Least-privilege trigger hardening: revoke anon/public EXECUTE on internal trigger fns.
--   4. Google Play-compliant safe Account Deletion request workflow preserving all financial
--      and legally required ledger records (payment_orders, payment_transactions, transactions).

-- ---------------------------------------------------------------------------
-- 1. UNIFIED IDENTITY & PROFILE UNIQUENESS HARDENING
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    v_dups integer;
BEGIN
    SELECT count(*) INTO v_dups
    FROM (
        SELECT lower(email) AS em
        FROM public.profiles
        GROUP BY lower(email)
        HAVING count(*) > 1
    ) d;

    IF v_dups > 0 THEN
        RAISE EXCEPTION 'Cannot create unique lower(email) index: % duplicate email group(s) detected in public.profiles. Manual reconciliation required.', v_dups;
    END IF;
END $$;

DROP INDEX IF EXISTS public.idx_profiles_email_lower;
CREATE UNIQUE INDEX IF NOT EXISTS idx_profiles_email_lower_unique
    ON public.profiles (lower(email));

CREATE OR REPLACE FUNCTION public.handle_new_auth_user()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $function$
DECLARE
    v_provider text;
    v_name text;
    v_avatar text;
    v_email text;
    v_existing_id uuid;
BEGIN
    v_email := nullif(lower(btrim(coalesce(NEW.email, ''))), '');
    IF v_email IS NULL THEN
        RAISE EXCEPTION 'Authenticated user must have a non-empty email address' USING ERRCODE = '22023';
    END IF;

    -- Guard against creating a second profile row for an already-registered verified email.
    -- Never auto-merge accounts merely because email strings match; fail closed cleanly.
    SELECT id INTO v_existing_id
    FROM public.profiles
    WHERE lower(email) = v_email
      AND id <> NEW.id
    LIMIT 1;

    IF v_existing_id IS NOT NULL THEN
        RAISE EXCEPTION 'An account already exists for this email address under a different identity.'
            USING ERRCODE = '23505';
    END IF;

    v_provider := CASE
        WHEN lower(coalesce(NEW.raw_app_meta_data ->> 'provider', '')) = 'google' THEN 'google'
        ELSE 'email'
    END;
    v_name := btrim(coalesce(
        NEW.raw_user_meta_data ->> 'full_name',
        NEW.raw_user_meta_data ->> 'name',
        ''
    ));
    v_avatar := nullif(btrim(coalesce(
        NEW.raw_user_meta_data ->> 'avatar_url',
        NEW.raw_user_meta_data ->> 'picture',
        ''
    )), '');

    INSERT INTO public.profiles (
        id,
        email,
        auth_provider,
        legal_name,
        avatar_url,
        registration_step
    )
    VALUES (
        NEW.id,
        v_email,
        v_provider,
        v_name,
        v_avatar,
        1
    )
    ON CONFLICT (id) DO NOTHING;

    RETURN NEW;
END;
$function$;

CREATE OR REPLACE FUNCTION public.handle_auth_user_updated()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $function$
DECLARE
    v_name text;
    v_avatar text;
    v_email text;
    v_conflict_id uuid;
BEGIN
    v_email := nullif(lower(btrim(coalesce(NEW.email, ''))), '');

    IF v_email IS NOT NULL THEN
        SELECT id INTO v_conflict_id
        FROM public.profiles
        WHERE lower(email) = v_email
          AND id <> NEW.id
        LIMIT 1;

        IF v_conflict_id IS NOT NULL THEN
            -- Never hijack or merge another canonical profile on email string update.
            v_email := NULL;
        END IF;
    END IF;

    v_name := nullif(btrim(coalesce(
        NEW.raw_user_meta_data ->> 'full_name',
        NEW.raw_user_meta_data ->> 'name',
        ''
    )), '');
    v_avatar := nullif(btrim(coalesce(
        NEW.raw_user_meta_data ->> 'avatar_url',
        NEW.raw_user_meta_data ->> 'picture',
        ''
    )), '');

    UPDATE public.profiles
    SET
        email = coalesce(v_email, email),
        legal_name = CASE
            WHEN (legal_name IS NULL OR legal_name = '') AND v_name IS NOT NULL THEN v_name
            ELSE legal_name
        END,
        avatar_url = CASE
            WHEN (avatar_url IS NULL OR avatar_url = '') AND v_avatar IS NOT NULL THEN v_avatar
            ELSE avatar_url
        END,
        updated_at = now()
    WHERE id = NEW.id;

    RETURN NEW;
END;
$function$;

-- ---------------------------------------------------------------------------
-- 2. COMPLETED / CANCELLED MATCH ROOM CREDENTIAL REDACTION
-- ---------------------------------------------------------------------------
UPDATE public.matches
SET room_id = NULL,
    room_password = NULL,
    is_room_published = false,
    updated_at = now()
WHERE status IN ('completed', 'cancelled')
  AND (
      room_id IS NOT NULL
      OR room_password IS NOT NULL
      OR is_room_published = true
  );

CREATE OR REPLACE FUNCTION public.clear_room_creds_on_match_finish()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $function$
BEGIN
    IF lower(coalesce(NEW.status, '')) IN ('completed', 'cancelled') THEN
        NEW.room_id := NULL;
        NEW.room_password := NULL;
        NEW.is_room_published := false;
    END IF;
    RETURN NEW;
END;
$function$;

REVOKE EXECUTE ON FUNCTION public.clear_room_creds_on_match_finish() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_clear_room_creds_on_match_finish ON public.matches;
CREATE TRIGGER trg_clear_room_creds_on_match_finish
    BEFORE INSERT OR UPDATE ON public.matches
    FOR EACH ROW
    EXECUTE FUNCTION public.clear_room_creds_on_match_finish();

-- ---------------------------------------------------------------------------
-- 3. REVOKE UNNECESSARY ANON / PUBLIC EXECUTE ON INTERNAL TRIGGER FUNCTIONS
-- ---------------------------------------------------------------------------
REVOKE EXECUTE ON FUNCTION public.sync_games_status_flags() FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.trg_sync_ai_kb_article_tsv() FROM PUBLIC, anon;

-- ---------------------------------------------------------------------------
-- 4. SAFE ACCOUNT DELETION REQUEST WORKFLOW (PRESERVES FINANCIAL RECORDS)
-- ---------------------------------------------------------------------------
ALTER TABLE public.profiles DROP CONSTRAINT IF EXISTS profiles_account_status_check;
ALTER TABLE public.profiles ADD CONSTRAINT profiles_account_status_check
    CHECK (account_status = ANY (ARRAY[
        'active'::text,
        'restricted'::text,
        'suspended'::text,
        'banned'::text,
        'terminated'::text,
        'pending_deletion'::text
    ]));

CREATE TABLE IF NOT EXISTS public.account_deletion_requests (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
    status text NOT NULL DEFAULT 'pending_review'
        CHECK (status = ANY (ARRAY['pending_review'::text, 'cancelled'::text, 'completed'::text])),
    reason text,
    requested_at timestamptz NOT NULL DEFAULT now(),
    scheduled_purge_after timestamptz NOT NULL DEFAULT (now() + interval '30 days'),
    processed_at timestamptz,
    processed_by uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
    notes text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_account_deletion_requests_active_user
    ON public.account_deletion_requests (user_id)
    WHERE status = 'pending_review';

ALTER TABLE public.account_deletion_requests ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS account_deletion_requests_select_own ON public.account_deletion_requests;
CREATE POLICY account_deletion_requests_select_own
    ON public.account_deletion_requests
    FOR SELECT
    TO authenticated
    USING (user_id = (SELECT auth.uid()) OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_account_deletion_requests_touch_updated_at ON public.account_deletion_requests;
CREATE TRIGGER trg_account_deletion_requests_touch_updated_at
    BEFORE UPDATE ON public.account_deletion_requests
    FOR EACH ROW
    EXECUTE FUNCTION public.touch_row_updated_at();

CREATE OR REPLACE FUNCTION public.request_account_deletion(p_reason text DEFAULT NULL)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $function$
DECLARE
    v_uid uuid := (SELECT auth.uid());
    v_existing public.account_deletion_requests;
    v_active_regs integer;
    v_pending_orders integer;
    v_pending_withdrawals integer;
    v_teams_with_members integer;
    v_created public.account_deletion_requests;
    v_clean_reason text := nullif(left(btrim(coalesce(p_reason, '')), 500), '');
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    -- Idempotent check: return existing pending request cleanly.
    SELECT * INTO v_existing
    FROM public.account_deletion_requests
    WHERE user_id = v_uid AND status = 'pending_review'
    LIMIT 1;

    IF v_existing.id IS NOT NULL THEN
        RETURN jsonb_build_object(
            'request_id', v_existing.id,
            'status', v_existing.status,
            'scheduled_purge_after', v_existing.scheduled_purge_after,
            'already_pending', true,
            'message', 'Your account deletion request is already pending review. Financial and legal ledger records remain securely retained.'
        );
    END IF;

    -- Block if user has active upcoming/live tournament registrations.
    SELECT count(*) INTO v_active_regs
    FROM public.tournament_registrations r
    JOIN public.tournaments t ON t.id = r.tournament_id
    WHERE r.user_id = v_uid
      AND r.status IN ('confirmed', 'checked_in', 'live')
      AND t.status IN ('upcoming', 'live');

    IF v_active_regs > 0 THEN
        RAISE EXCEPTION 'Cannot delete account while enrolled in % active or upcoming tournament(s). Please complete or cancel them first.', v_active_regs
            USING ERRCODE = '22023';
    END IF;

    -- Block if user has pending/under-review payment orders.
    SELECT count(*) INTO v_pending_orders
    FROM public.payment_orders
    WHERE user_id = v_uid
      AND status IN ('created', 'active', 'restarted', 'evidence_submitted', 'manual_review_pending', 'under_review');

    IF v_pending_orders > 0 THEN
        RAISE EXCEPTION 'Cannot delete account while % payment order(s) are active or under review.', v_pending_orders
            USING ERRCODE = '22023';
    END IF;

    -- Block if user has pending withdrawals.
    SELECT count(*) INTO v_pending_withdrawals
    FROM public.transactions
    WHERE user_id = v_uid
      AND type = 'withdrawal'
      AND status = 'pending';

    IF v_pending_withdrawals > 0 THEN
        RAISE EXCEPTION 'Cannot delete account while % withdrawal request(s) are still pending.', v_pending_withdrawals
            USING ERRCODE = '22023';
    END IF;

    -- Block if user leads any team that still has other members.
    SELECT count(*) INTO v_teams_with_members
    FROM public.teams tm
    WHERE tm.leader_id = v_uid
      AND EXISTS (
          SELECT 1 FROM public.team_members m
          WHERE m.team_id = tm.id AND m.user_id <> v_uid
      );

    IF v_teams_with_members > 0 THEN
        RAISE EXCEPTION 'Transfer leadership or disband your active team before requesting account deletion.'
            USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.account_deletion_requests (user_id, reason)
    VALUES (v_uid, v_clean_reason)
    RETURNING * INTO v_created;

    UPDATE public.profiles
    SET account_status = 'pending_deletion',
        updated_at = now()
    WHERE id = v_uid;

    -- Deactivate active push tokens without deleting historical ledger records.
    UPDATE public.user_push_tokens
    SET is_active = false,
        updated_at = now()
    WHERE user_id = v_uid AND is_active = true;

    INSERT INTO public.console_audit_logs (
        category, actor_user_id, action, target_type, target_id, details
    )
    VALUES (
        'account', v_uid, 'account_deletion_requested', 'profiles', v_uid::text,
        jsonb_build_object(
            'request_id', v_created.id,
            'scheduled_purge_after', v_created.scheduled_purge_after,
            'has_reason', v_clean_reason IS NOT NULL
        )
    );

    RETURN jsonb_build_object(
        'request_id', v_created.id,
        'status', v_created.status,
        'scheduled_purge_after', v_created.scheduled_purge_after,
        'already_pending', false,
        'message', 'Account deletion request submitted. Personal profile data is scheduled for anonymization/removal after 30 days. Financial and legal transaction records are retained as required by law.'
    );
END;
$function$;

REVOKE EXECUTE ON FUNCTION public.request_account_deletion(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.request_account_deletion(text) TO authenticated;
