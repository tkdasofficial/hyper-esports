-- ============================================================================
-- H-SPVRS Critical Payment Flow Correction (Additive, Non-Destructive)
--
-- Core Invariant:
--   One Order = One Payment Session = One Payment Attempt. No Restart.
--
-- Safeguards:
--   - Preserves all existing orders, attempts, evidence, and audit records.
--   - Enforces single attempt per order for all new rows in payment_attempts.
--   - Prevents extending expires_at or reactivating expired sessions.
--   - Permanently disables restart_payment_order().
--   - Keeps all 5 timestamps distinct and uses backend now() as authoritative.
--   - Already-submitted evidence and pre-expiry UPI transactions continue
--     backend verification even after session expiry timestamp passes.
--   - Expired-session Friday escalations create a linked manual-review
--     support ticket WITHOUT reactivating the session or crediting wallets.
--   - Fixes payment_verification_records action CHECK constraint so H-SPVRS
--     verification audit inserts succeed cleanly on live PostgreSQL.
-- ============================================================================

BEGIN;

-- 1. Update payment_verification_records action CHECK constraint while preserving
--    historical 'order_restarted' rows for full audit compatibility.
ALTER TABLE public.payment_verification_records
    DROP CONSTRAINT IF EXISTS payment_verification_records_action_check;

ALTER TABLE public.payment_verification_records
    ADD CONSTRAINT payment_verification_records_action_check
    CHECK (action = ANY (ARRAY[
        'order_created'::text,
        'order_restarted'::text,
        'evidence_submitted'::text,
        'review_started'::text,
        'approved_credited'::text,
        'rejected'::text,
        'expired'::text,
        'hspvrs_source_rejected'::text,
        'hspvrs_routed_manual_review'::text,
        'hspvrs_auto_verified_credited'::text,
        'support_investigation_opened'::text
    ]));

-- 2. Enforce One Order = One Payment Attempt for all NEW inserts (preserves historical rows)
CREATE OR REPLACE FUNCTION public.enforce_single_payment_attempt()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
    IF NEW.attempt_number <> 1 THEN
        RAISE EXCEPTION 'Each payment order allows exactly one payment session and one payment attempt. Restarts are disabled.'
            USING ERRCODE = '22023';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM public.payment_attempts pa
        WHERE pa.order_id = NEW.order_id
    ) THEN
        RAISE EXCEPTION 'A payment attempt already exists for this order. One order cannot create another attempt.'
            USING ERRCODE = '23505';
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_enforce_single_payment_attempt ON public.payment_attempts;
CREATE TRIGGER trg_enforce_single_payment_attempt
    BEFORE INSERT ON public.payment_attempts
    FOR EACH ROW
    EXECUTE FUNCTION public.enforce_single_payment_attempt();

-- 3. Guard payment_orders against expiry extension, extra attempts, and session reactivation
CREATE OR REPLACE FUNCTION public.guard_payment_order_session_rules()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
    IF NEW.expires_at > OLD.expires_at THEN
        RAISE EXCEPTION 'Payment session expiry timestamp cannot be extended.'
            USING ERRCODE = '22023';
    END IF;

    IF NEW.attempt_count > OLD.attempt_count THEN
        RAISE EXCEPTION 'A payment order cannot create another payment attempt.'
            USING ERRCODE = '22023';
    END IF;

    IF NEW.status = 'restarted' AND OLD.status <> 'restarted' THEN
        RAISE EXCEPTION 'Payment restart is permanently disabled.'
            USING ERRCODE = '22023';
    END IF;

    IF OLD.status = 'expired' AND NEW.status IN ('created', 'active', 'restarted') THEN
        RAISE EXCEPTION 'An expired payment session cannot be reactivated.'
            USING ERRCODE = '22023';
    END IF;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_guard_payment_order_session_rules ON public.payment_orders;
CREATE TRIGGER trg_guard_payment_order_session_rules
    BEFORE UPDATE ON public.payment_orders
    FOR EACH ROW
    EXECUTE FUNCTION public.guard_payment_order_session_rules();

-- 4. Permanently disable restart_payment_order() while keeping signature for safe error messaging
CREATE OR REPLACE FUNCTION public.restart_payment_order(
    p_order_id uuid,
    p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
    RAISE EXCEPTION 'Payment restart is disabled. One order allows one payment session and one payment attempt. If you already paid, contact Friday Support Assistant for manual investigation.'
        USING ERRCODE = '22023';
END;
$$;

REVOKE ALL ON FUNCTION public.restart_payment_order(uuid, text) FROM PUBLIC, anon, authenticated;

-- 5. Fix internal_sync_expired_payment_orders() to record exact previous_status
--    and NEVER touch orders that already have submitted evidence in review.
CREATE OR REPLACE FUNCTION public.internal_sync_expired_payment_orders(p_user_id uuid DEFAULT NULL::uuid)
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_count integer := 0;
BEGIN
    WITH to_expire AS (
        SELECT id, user_id, status AS previous_status
        FROM public.payment_orders
        WHERE status IN ('active', 'restarted')
          AND expires_at <= now()
          AND (p_user_id IS NULL OR user_id = p_user_id)
        FOR UPDATE SKIP LOCKED
    ),
    updated_orders AS (
        UPDATE public.payment_orders po
        SET status = 'expired',
            updated_at = now()
        FROM to_expire te
        WHERE po.id = te.id
        RETURNING po.id, po.user_id, te.previous_status
    )
    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, note
    )
    SELECT uo.id, uo.user_id, 'expired', uo.previous_status, 'expired', 'Authoritative server session expiry reached'
    FROM updated_orders uo;

    GET DIAGNOSTICS v_count = ROW_COUNT;

    UPDATE public.payment_attempts
    SET status = 'expired',
        ended_at = coalesce(ended_at, now())
    WHERE status = 'active'
      AND expires_at <= now()
      AND (p_user_id IS NULL OR user_id = p_user_id);

    RETURN v_count;
END;
$$;

-- 6. Update submit_payment_evidence():
--    - Strictly block direct share_receipt evidence submission on expired sessions.
--    - Allow Friday Support Assistant (ai_assisted_gallery) to open a linked
--      manual-investigation support ticket on an expired order WITHOUT reactivating
--      the session, extending expiry, creating a new attempt, or crediting wallets.
--    - Keep duplicate UTR and file hash protections strictly enforced.
CREATE OR REPLACE FUNCTION public.submit_payment_evidence(
    p_order_id uuid,
    p_attempt_id uuid DEFAULT NULL,
    p_route text DEFAULT 'share_receipt',
    p_storage_path text DEFAULT NULL,
    p_mime_type text DEFAULT NULL,
    p_size_bytes integer DEFAULT NULL,
    p_sha256_hash text DEFAULT NULL,
    p_text_payload text DEFAULT NULL,
    p_user_utr text DEFAULT NULL,
    p_user_message text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_order public.payment_orders;
    v_attempt public.payment_attempts;
    v_evidence public.payment_evidence;
    v_ticket public.support_tickets;
    v_ticket_id uuid := NULL;
    v_route text := lower(btrim(coalesce(p_route, 'share_receipt')));
    v_path text := nullif(btrim(coalesce(p_storage_path, '')), '');
    v_mime text := nullif(lower(btrim(coalesce(p_mime_type, ''))), '');
    v_utr text := nullif(upper(btrim(coalesce(p_user_utr, ''))), '');
    v_hash text := nullif(lower(btrim(coalesce(p_sha256_hash, ''))), '');
    v_msg text := nullif(btrim(coalesce(p_user_message, '')), '');
    v_text text := nullif(left(btrim(coalesce(p_text_payload, '')), 2000), '');
    v_sla text;
    v_prev_status text;
    v_target_attempt_id uuid;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF v_route NOT IN ('share_receipt', 'ai_assisted_gallery') THEN
        RAISE EXCEPTION 'Invalid evidence submission route' USING ERRCODE = '22023';
    END IF;
    IF v_path IS NULL AND v_text IS NULL THEN
        RAISE EXCEPTION 'Attach a payment receipt file or share payload text' USING ERRCODE = '22023';
    END IF;
    IF v_path IS NOT NULL AND v_path NOT LIKE (v_uid::text || '/%') THEN
        RAISE EXCEPTION 'Invalid storage object ownership path' USING ERRCODE = '42501';
    END IF;
    IF v_mime IS NOT NULL AND v_mime NOT IN ('image/jpeg', 'image/png', 'image/webp', 'application/pdf', 'text/plain') THEN
        RAISE EXCEPTION 'Unsupported receipt MIME type' USING ERRCODE = '22023';
    END IF;
    IF p_size_bytes IS NOT NULL AND (p_size_bytes < 1 OR p_size_bytes > 5242880) THEN
        RAISE EXCEPTION 'Receipt file must be 5 MB or smaller' USING ERRCODE = '22023';
    END IF;
    IF v_utr IS NOT NULL AND (char_length(v_utr) < 6 OR char_length(v_utr) > 64) THEN
        RAISE EXCEPTION 'UTR/Reference must be 6–64 characters' USING ERRCODE = '22023';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(v_uid);

    SELECT * INTO v_order FROM public.payment_orders WHERE id = p_order_id FOR UPDATE;
    IF v_order.id IS NULL THEN
        RAISE EXCEPTION 'Payment order not found' USING ERRCODE = 'P0002';
    END IF;
    IF v_order.user_id <> v_uid THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    v_target_attempt_id := coalesce(p_attempt_id, v_order.active_attempt_id);
    IF v_target_attempt_id IS NOT NULL THEN
        SELECT * INTO v_attempt
        FROM public.payment_attempts
        WHERE id = v_target_attempt_id AND order_id = v_order.id
        LIMIT 1;
        IF v_attempt.id IS NULL THEN
            RAISE EXCEPTION 'Payment attempt does not belong to order' USING ERRCODE = '22023';
        END IF;
    END IF;

    -- Direct share_receipt evidence is strictly disallowed once the session expires
    IF v_route = 'share_receipt' THEN
        IF v_order.status = 'expired' OR v_order.expires_at <= now() THEN
            RAISE EXCEPTION 'Payment Session Expired. Direct evidence submission is disabled for expired sessions. If you already paid via UPI, please contact Friday Support Assistant for manual investigation.'
                USING ERRCODE = '22023';
        END IF;
        IF v_order.status NOT IN ('active', 'restarted') THEN
            RAISE EXCEPTION 'Evidence cannot be submitted for an order in status "%"', v_order.status
                USING ERRCODE = '22023';
        END IF;
    END IF;

    -- Friday Support Assistant escalation is strictly for expired orders
    IF v_route = 'ai_assisted_gallery' AND v_order.status <> 'expired' THEN
        RAISE EXCEPTION 'Support Assistant payment investigation is only eligible for expired payment orders'
            USING ERRCODE = '22023';
    END IF;

    -- Prevent duplicate UTR or duplicate file hash
    IF v_utr IS NOT NULL AND EXISTS (
        SELECT 1 FROM public.payment_evidence WHERE upper(btrim(user_utr)) = v_utr
    ) THEN
        RAISE EXCEPTION 'This UTR / reference number has already been submitted' USING ERRCODE = '23505';
    END IF;

    IF v_hash IS NOT NULL AND EXISTS (
        SELECT 1 FROM public.payment_evidence WHERE order_id = v_order.id AND sha256_hash = v_hash
    ) THEN
        RAISE EXCEPTION 'This receipt file has already been uploaded for this order' USING ERRCODE = '23505';
    END IF;

    v_prev_status := v_order.status;
    v_sla := CASE WHEN v_route = 'ai_assisted_gallery' THEN '24–48 hours' ELSE '24 hours' END;

    INSERT INTO public.payment_evidence (
        order_id, attempt_id, user_id, route, storage_path, mime_type,
        size_bytes, sha256_hash, text_payload, user_utr, user_message
    )
    VALUES (
        v_order.id, v_target_attempt_id, v_uid, v_route,
        v_path, v_mime, p_size_bytes, v_hash, v_text, v_utr, v_msg
    )
    RETURNING * INTO v_evidence;

    IF v_route = 'ai_assisted_gallery' THEN
        -- Create linked support ticket for manual admin investigation.
        -- Session status strictly stays 'expired' — NEVER reactivated, NEVER auto-credited.
        INSERT INTO public.support_tickets (
            ticket_code, user_id, subject, category, message, status,
            ticket_type, payment_order_id, attachment_path, metadata
        )
        VALUES (
            'PAY-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 6)),
            v_uid,
            'Payment Review: ' || v_order.order_code,
            'Payment Evidence',
            coalesce(v_msg, 'Manual investigation requested for expired order ' || v_order.order_code || ' (₹' || v_order.amount || ').'),
            'in_review',
            'payment_evidence',
            v_order.id,
            v_path,
            jsonb_build_object(
                'order_code', v_order.order_code,
                'amount', v_order.amount,
                'order_status_at_submission', 'expired',
                'order_created_at_utc', v_order.created_at,
                'order_expires_at_utc', v_order.expires_at,
                'evidence_submitted_at_utc', v_evidence.created_at,
                'evidence_id', v_evidence.id,
                'utr', v_utr
            )
        )
        RETURNING * INTO v_ticket;
        v_ticket_id := v_ticket.id;

        UPDATE public.payment_orders
        SET sla_label = v_sla,
            support_ticket_id = coalesce(v_ticket_id, support_ticket_id),
            updated_at = now()
        WHERE id = v_order.id
        RETURNING * INTO v_order;

        INSERT INTO public.payment_verification_records (
            order_id, actor_user_id, action, previous_status, new_status, verified_utr, note, metadata
        )
        VALUES (
            v_order.id, v_uid, 'support_investigation_opened', v_prev_status, 'expired', v_utr,
            'Manual investigation ticket opened via Friday Support Assistant (session remains expired; never auto-credits)',
            jsonb_build_object('evidence_id', v_evidence.id, 'route', v_route, 'sla', v_sla, 'ticket_id', v_ticket_id)
        );

        PERFORM public.internal_push_notification(
            v_uid,
            'wallet',
            'Payment Investigation Ticket Opened',
            'Ticket ' || v_ticket.ticket_code || ' created for expired order ' || v_order.order_code || ' (₹' || v_order.amount || '). Estimated SLA: ' || v_sla || '.'
        );

        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'order_code', v_order.order_code,
            'status', v_order.status,
            'session_reactivated', false,
            'evidence_id', v_evidence.id,
            'support_ticket_id', v_ticket_id,
            'support_ticket_code', v_ticket.ticket_code,
            'sla_label', v_sla,
            'evidence_submitted_at_utc', v_evidence.created_at,
            'order_expires_at_utc', v_order.expires_at,
            'message', 'Support investigation ticket created. Your payment session remains expired; an admin will manually review your receipt and credit your wallet only after verification.'
        );
    END IF;

    -- Active session share_receipt submission: keep original expires_at strictly intact
    UPDATE public.payment_attempts
    SET status = 'evidence_submitted',
        ended_at = coalesce(ended_at, now())
    WHERE id = v_target_attempt_id
      AND order_id = v_order.id;

    UPDATE public.payment_orders
    SET status = 'manual_review_pending',
        sla_label = v_sla,
        updated_at = now()
    WHERE id = v_order.id
    RETURNING * INTO v_order;

    IF v_order.payment_transaction_id IS NOT NULL THEN
        UPDATE public.payment_transactions
        SET payment_status = 'pending',
            gateway_payment_id = coalesce(v_utr, gateway_payment_id),
            updated_at = now()
        WHERE id = v_order.payment_transaction_id;
    END IF;

    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, verified_utr, note, metadata
    )
    VALUES (
        v_order.id, v_uid, 'evidence_submitted', v_prev_status, 'manual_review_pending', v_utr,
        'Evidence submitted via ' || v_route || ' before session expiry (never auto-credits)',
        jsonb_build_object('evidence_id', v_evidence.id, 'route', v_route, 'sla', v_sla)
    );

    PERFORM public.internal_push_notification(
        v_uid,
        'wallet',
        'Payment Evidence Received',
        'Order ' || v_order.order_code || ' (₹' || v_order.amount || ') is pending manual review. Estimated SLA: ' || v_sla || '.'
    );

    RETURN jsonb_build_object(
        'order_id', v_order.id,
        'order_code', v_order.order_code,
        'status', v_order.status,
        'session_reactivated', false,
        'evidence_id', v_evidence.id,
        'support_ticket_id', NULL,
        'support_ticket_code', NULL,
        'sla_label', v_sla,
        'evidence_submitted_at_utc', v_evidence.created_at,
        'order_expires_at_utc', v_order.expires_at,
        'message', 'Evidence submitted for manual verification. Your wallet will be credited only after verification.'
    );
END;
$$;

REVOKE ALL ON FUNCTION public.submit_payment_evidence(uuid, uuid, text, text, text, integer, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_payment_evidence(uuid, uuid, text, text, text, integer, text, text, text, text) TO authenticated;

-- 7. Update evaluate_and_finalize_payment_evidence():
--    - Authoritative backend timestamp validation using 5 distinct timestamps.
--    - Session expiry is NOT transaction failure.
--    - Pre-expiry submitted evidence and pre-expiry UPI transactions continue
--      backend processing even after session expiry passes.
--    - New share_receipt evidence after expiry returns SESSION_EXPIRED (no restart).
--    - ai_assisted_gallery evidence via Friday stays 'expired' and routes safely
--      to manual review without auto-rejection or auto-credit.
--    - Preserves duplicate UTR protection & single atomic wallet settlement idempotency.
CREATE OR REPLACE FUNCTION public.evaluate_and_finalize_payment_evidence(
    p_evidence_id uuid,
    p_order_id uuid,
    p_attempt_id uuid DEFAULT NULL,
    p_source_status text DEFAULT 'SOURCE_UNKNOWN',
    p_source_app_package text DEFAULT NULL,
    p_source_signals jsonb DEFAULT '{}'::jsonb,
    p_extracted_fields jsonb DEFAULT '{}'::jsonb,
    p_missing_fields jsonb DEFAULT '[]'::jsonb,
    p_integrity_status text DEFAULT 'INTEGRITY_UNCERTAIN',
    p_integrity_findings jsonb DEFAULT '[]'::jsonb,
    p_timestamp_status text DEFAULT 'TIMESTAMP_MISSING',
    p_timestamp_reason text DEFAULT NULL,
    p_transaction_at_utc timestamptz DEFAULT NULL,
    p_ocr_engine text DEFAULT 'none',
    p_risk_score integer DEFAULT 0,
    p_risk_classification text DEFAULT 'UNCERTAIN',
    p_risk_indicators jsonb DEFAULT '[]'::jsonb,
    p_preliminary_confidence text DEFAULT 'UNCERTAIN'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
    v_uid uuid := (SELECT auth.uid());
    v_now timestamptz := now();
    v_order public.payment_orders%ROWTYPE;
    v_attempt public.payment_attempts%ROWTYPE;
    v_evidence public.payment_evidence%ROWTYPE;
    v_cfg public.payment_config%ROWTYPE;
    v_wallet public.wallets%ROWTYPE;
    v_analysis_id uuid;
    v_tx_id uuid;
    v_prev_status text;
    v_expires_at timestamptz;
    v_evidence_before_expiry boolean := false;
    v_tx_before_expiry boolean := false;
    v_effective_ts_status text := 'TIMESTAMP_MISSING';
    v_effective_ts_reason text := NULL;
    v_source_pkg text := nullif(btrim(coalesce(p_source_app_package, '')), '');
    v_registry_match boolean := false;
    v_auto_enabled boolean := false;
    v_req_exact_amount boolean := true;
    v_req_receiver_match boolean := true;
    v_req_utr boolean := true;
    v_grace_secs integer := 300;
    v_extracted_amount numeric;
    v_extracted_upi text;
    v_extracted_name text;
    v_extracted_utr text;
    v_extracted_status text;
    v_extracted_direction text;
    v_dup_utr boolean := false;
    v_dup_hash boolean := false;
    v_wallet_restricted boolean := false;
    v_mismatches text[] := ARRAY[]::text[];
    v_safe_score integer := greatest(0, least(coalesce(p_risk_score, 0), 100));
    v_target_order_status text;
    v_timestamps jsonb;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '28000';
    END IF;

    -- Lock order first for strict serialization & race-condition protection
    SELECT * INTO v_order
    FROM public.payment_orders
    WHERE id = p_order_id
    FOR UPDATE;

    IF NOT FOUND OR v_order.user_id <> v_uid THEN
        RAISE EXCEPTION 'Payment order not found or forbidden' USING ERRCODE = '42501';
    END IF;

    v_prev_status := v_order.status;

    -- Idempotency: if already credited/settled, return immediately without double credit
    IF v_order.status = 'credited' AND v_order.credited_transaction_id IS NOT NULL THEN
        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'decision', 'SUCCESSFUL',
            'order_status', v_order.status,
            'wallet_transaction_id', v_order.credited_transaction_id,
            'idempotent_replay', true,
            'order_created_at_utc', v_order.created_at,
            'order_expires_at_utc', v_order.expires_at,
            'verified_at_utc', v_order.verified_at,
            'message', 'Payment already verified and credited.'
        );
    END IF;

    SELECT * INTO v_evidence
    FROM public.payment_evidence
    WHERE id = p_evidence_id AND order_id = v_order.id AND user_id = v_uid;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Evidence record not found or forbidden' USING ERRCODE = '42501';
    END IF;

    -- Resolve target attempt (never allow verifying a mismatched attempt)
    IF p_attempt_id IS NOT NULL THEN
        SELECT * INTO v_attempt
        FROM public.payment_attempts
        WHERE id = p_attempt_id AND order_id = v_order.id
        FOR UPDATE;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Payment attempt does not belong to order' USING ERRCODE = '22023';
        END IF;
    ELSIF v_order.active_attempt_id IS NOT NULL THEN
        SELECT * INTO v_attempt
        FROM public.payment_attempts
        WHERE id = v_order.active_attempt_id
        FOR UPDATE;
    END IF;

    -- Load authoritative backend configuration
    SELECT * INTO v_cfg
    FROM public.payment_config
    WHERE config_key = 'default'
    LIMIT 1;

    IF FOUND THEN
        v_auto_enabled := coalesce(v_cfg.auto_verification_enabled, false) AND coalesce(v_cfg.is_active, false);
        v_req_exact_amount := coalesce(v_cfg.require_exact_amount, true);
        v_req_receiver_match := coalesce(v_cfg.require_receiver_match, true);
        v_req_utr := coalesce(v_cfg.require_utr, true);
        v_grace_secs := coalesce(v_cfg.allowed_settlement_grace_seconds, 300);
    END IF;

    -- Keep all 5 timestamps strictly distinct and compute window server-side
    v_expires_at := coalesce(v_attempt.expires_at, v_order.expires_at);
    v_evidence_before_expiry := (v_evidence.created_at <= v_expires_at);
    v_tx_before_expiry := (p_transaction_at_utc IS NOT NULL AND p_transaction_at_utc <= v_expires_at);

    IF p_transaction_at_utc IS NULL THEN
        v_effective_ts_status := 'TIMESTAMP_MISSING';
        v_effective_ts_reason := 'Transaction timestamp was not present or readable on the receipt.';
    ELSIF p_transaction_at_utc > (v_now + interval '2 minutes') THEN
        v_effective_ts_status := 'FUTURE_TIMESTAMP';
        v_effective_ts_reason := 'Receipt timestamp is ahead of authoritative server time.';
    ELSIF p_transaction_at_utc > (v_evidence.created_at + interval '2 minutes') THEN
        v_effective_ts_status := 'TIMESTAMP_INCONSISTENT';
        v_effective_ts_reason := 'Transaction timestamp is later than evidence submission timestamp.';
    ELSIF p_transaction_at_utc < (v_order.created_at - interval '1 minute') THEN
        v_effective_ts_status := 'OUTSIDE_ALLOWED_WINDOW';
        v_effective_ts_reason := 'Receipt timestamp is earlier than payment order creation timestamp.';
    ELSIF p_transaction_at_utc <= v_expires_at THEN
        v_effective_ts_status := 'MATCHED';
        v_effective_ts_reason := 'Transaction completed before authoritative session expiry.';
    ELSIF p_transaction_at_utc <= (v_expires_at + make_interval(secs => v_grace_secs)) THEN
        v_effective_ts_status := 'WITHIN_ALLOWED_WINDOW';
        v_effective_ts_reason := 'Transaction settled within the allowed post-expiry confirmation window.';
    ELSIF p_transaction_at_utc <= (v_expires_at + interval '24 hours') THEN
        v_effective_ts_status := 'MANUAL_REVIEW';
        v_effective_ts_reason := 'Transaction occurred after the standard session window; routed for manual review.';
    ELSE
        v_effective_ts_status := 'OUTSIDE_ALLOWED_WINDOW';
        v_effective_ts_reason := 'Transaction timestamp falls outside the allowed payment review window.';
    END IF;

    v_timestamps := jsonb_build_object(
        'order_created_at_utc', v_order.created_at,
        'order_expires_at_utc', v_expires_at,
        'transaction_at_utc', p_transaction_at_utc,
        'evidence_submitted_at_utc', v_evidence.created_at,
        'verified_at_utc', v_now
    );

    -- Save preliminary analysis record with server-authoritative timestamp status (immutable audit trail)
    INSERT INTO public.payment_evidence_analyses (
        evidence_id, order_id, attempt_id, user_id, is_client_preliminary,
        source_status, source_app_package, source_signals, extracted_fields,
        missing_fields, integrity_status, integrity_findings,
        timestamp_status, timestamp_reason, order_created_at_utc,
        transaction_at_utc, evidence_submitted_at_utc, order_expires_at_utc,
        ocr_engine, risk_score, risk_classification, risk_indicators,
        preliminary_confidence
    ) VALUES (
        v_evidence.id, v_order.id, v_attempt.id, v_uid, true,
        CASE WHEN p_source_status IN ('SOURCE_VERIFIED','SOURCE_UNVERIFIED','SOURCE_UNAUTHORIZED','SOURCE_UNKNOWN','SOURCE_NOT_DETECTABLE','SOURCE_VERIFICATION_FAILED')
             THEN p_source_status ELSE 'SOURCE_UNKNOWN' END,
        left(v_source_pkg, 160),
        coalesce(p_source_signals, '{}'::jsonb),
        coalesce(p_extracted_fields, '{}'::jsonb),
        coalesce(p_missing_fields, '[]'::jsonb),
        CASE WHEN p_integrity_status IN ('INTEGRITY_NORMAL','POTENTIAL_MODIFICATION','STRUCTURE_INCONSISTENT','DUPLICATE_EVIDENCE','INTEGRITY_UNCERTAIN')
             THEN p_integrity_status ELSE 'INTEGRITY_UNCERTAIN' END,
        coalesce(p_integrity_findings, '[]'::jsonb),
        v_effective_ts_status,
        v_effective_ts_reason,
        v_order.created_at,
        p_transaction_at_utc,
        v_evidence.created_at,
        v_expires_at,
        nullif(left(btrim(coalesce(p_ocr_engine, 'none')), 64), ''),
        v_safe_score,
        CASE WHEN p_risk_classification IN ('LOW_RISK','MEDIUM_RISK','HIGH_RISK','CRITICAL_RISK','UNCERTAIN')
             THEN p_risk_classification ELSE 'UNCERTAIN' END,
        coalesce(p_risk_indicators, '[]'::jsonb),
        CASE WHEN p_preliminary_confidence IN ('HIGH_CONFIDENCE','MEDIUM_CONFIDENCE','LOW_CONFIDENCE','FLAGGED','UNCERTAIN')
             THEN p_preliminary_confidence ELSE 'UNCERTAIN' END
    )
    RETURNING id INTO v_analysis_id;

    -- Check official payment app registry
    IF v_source_pkg IS NOT NULL THEN
        SELECT EXISTS (
            SELECT 1 FROM public.payment_app_registry r
            WHERE r.package_name = v_source_pkg AND r.is_active = true
        ) INTO v_registry_match;
    END IF;

    -- ========================================================================
    -- Session Expiry Check (runs strictly on backend timestamps):
    --   - If evidence was ALREADY submitted before expiry, OR the UPI transaction
    --     completed before expiry, DO NOT halt — continue verification below!
    --   - New share_receipt evidence submitted AFTER expiry cannot reactivate
    --     the session and directs the user to Friday Support Assistant.
    --   - Support-ticket (ai_assisted_gallery) evidence never reactivates the
    --     expired session and flows safely into manual review.
    -- ========================================================================
    IF v_evidence.route = 'share_receipt'
       AND NOT v_evidence_before_expiry
       AND NOT v_tx_before_expiry
       AND (v_order.status = 'expired' OR v_expires_at <= v_now)
    THEN
        IF v_attempt.id IS NOT NULL AND v_attempt.status = 'active' AND v_expires_at <= v_now THEN
            UPDATE public.payment_attempts SET status = 'expired', ended_at = coalesce(ended_at, v_now) WHERE id = v_attempt.id;
        END IF;
        IF v_order.status IN ('active', 'restarted') THEN
            UPDATE public.payment_orders SET status = 'expired', updated_at = v_now WHERE id = v_order.id;
        END IF;

        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'analysis_id', v_analysis_id,
            'decision', 'SESSION_EXPIRED',
            'order_status', 'expired',
            'session_reactivated', false,
            'idempotent_replay', false,
            'timestamps', v_timestamps,
            'message', 'Payment Session Expired. Session expiry does not mean your UPI payment failed. If money was deducted, contact Friday Support Assistant with this Order ID for manual investigation.'
        );
    END IF;

    -- ========================================================================
    -- CASE A: For direct share_receipt, unauthorized/unrecognized source -> REJECTED
    --         (Support-ticket gallery submissions via Friday go to manual review)
    -- ========================================================================
    IF v_evidence.route = 'share_receipt'
       AND (NOT v_registry_match
            OR p_source_status IN ('SOURCE_UNAUTHORIZED', 'SOURCE_VERIFICATION_FAILED', 'SOURCE_UNKNOWN', 'SOURCE_NOT_DETECTABLE'))
    THEN
        UPDATE public.payment_orders
        SET status = 'rejected',
            rejection_reason = 'Receipt source app could not be verified against the official UPI application registry.',
            verified_at = v_now,
            updated_at = v_now
        WHERE id = v_order.id;

        INSERT INTO public.payment_reconciliations (
            order_id, attempt_id, user_id, utr_number, expected_amount, currency,
            beneficiary_upi, payment_order_created_at_utc, payment_transaction_at_utc,
            evidence_submitted_at_utc, reconciliation_status, mismatch_reason, metadata
        ) VALUES (
            v_order.id, v_attempt.id, v_uid, v_evidence.user_utr, v_order.amount, v_order.currency,
            v_order.upi_id_snapshot, v_order.created_at, p_transaction_at_utc,
            v_evidence.created_at, 'provider_rejected',
            'Source application did not match official UPI registry',
            jsonb_build_object('source_status', p_source_status, 'source_package', v_source_pkg, 'analysis_id', v_analysis_id, 'timestamps', v_timestamps)
        );

        INSERT INTO public.payment_verification_records (
            order_id, actor_user_id, action, previous_status, new_status, note, metadata
        ) VALUES (
            v_order.id, v_uid, 'hspvrs_source_rejected', v_prev_status, 'rejected',
            'Rejected immediately: source application does not match official registry.',
            jsonb_build_object('source_status', p_source_status, 'source_package', v_source_pkg, 'analysis_id', v_analysis_id)
        );

        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'analysis_id', v_analysis_id,
            'decision', 'REJECTED',
            'order_status', 'rejected',
            'idempotent_replay', false,
            'timestamps', v_timestamps,
            'message', 'Receipt rejected because it was not shared directly from a supported official UPI app.'
        );
    END IF;

    -- Extract structured receipt fields safely (never trusting any client approval flag)
    v_extracted_amount := CASE
        WHEN coalesce(p_extracted_fields->>'amount', '') ~ '^[0-9]+(\.[0-9]{1,2})?$'
        THEN (p_extracted_fields->>'amount')::numeric
        ELSE NULL
    END;
    v_extracted_upi := nullif(lower(btrim(coalesce(p_extracted_fields->>'beneficiary_upi_id', ''))), '');
    v_extracted_name := nullif(lower(btrim(coalesce(p_extracted_fields->>'beneficiary_name', ''))), '');
    v_extracted_utr := nullif(upper(btrim(coalesce(
        nullif(p_extracted_fields->>'utr_number', ''),
        nullif(p_extracted_fields->>'upi_transaction_id', ''),
        v_evidence.user_utr,
        ''
    ))), '');
    v_extracted_status := upper(btrim(coalesce(p_extracted_fields->>'payment_status', '')));
    v_extracted_direction := upper(btrim(coalesce(p_extracted_fields->>'direction', '')));

    -- Wallet restriction check
    SELECT coalesce(w.wallet_status, 'active') <> 'active' INTO v_wallet_restricted
    FROM public.wallets w
    WHERE w.user_id = v_uid;
    IF coalesce(v_wallet_restricted, false) THEN
        v_mismatches := array_append(v_mismatches, 'wallet_restricted');
    END IF;

    -- Duplicate UTR & file hash checks across other orders
    IF v_extracted_utr IS NOT NULL THEN
        SELECT EXISTS (
            SELECT 1 FROM public.payment_reconciliations pr
            WHERE upper(btrim(pr.utr_number)) = v_extracted_utr
              AND pr.order_id <> v_order.id
              AND pr.reconciliation_status IN ('matched', 'provider_confirmed')
        ) OR EXISTS (
            SELECT 1 FROM public.payment_evidence pe
            WHERE upper(btrim(pe.user_utr)) = v_extracted_utr
              AND pe.order_id <> v_order.id
        ) INTO v_dup_utr;
        IF v_dup_utr THEN
            v_mismatches := array_append(v_mismatches, 'duplicate_utr');
        END IF;
    END IF;

    IF v_evidence.sha256_hash IS NOT NULL THEN
        SELECT EXISTS (
            SELECT 1 FROM public.payment_evidence pe
            WHERE pe.sha256_hash = v_evidence.sha256_hash
              AND pe.id <> v_evidence.id
              AND pe.order_id <> v_order.id
        ) INTO v_dup_hash;
        IF v_dup_hash THEN
            v_mismatches := array_append(v_mismatches, 'duplicate_evidence_hash');
        END IF;
    END IF;

    -- Detail checks
    IF v_evidence.route = 'ai_assisted_gallery' THEN
        -- Support-ticket gallery submissions ALWAYS require manual admin review
        v_mismatches := array_append(v_mismatches, 'support_ticket_manual_review');
    END IF;
    IF NOT v_registry_match THEN
        v_mismatches := array_append(v_mismatches, 'source_not_in_registry');
    END IF;
    IF p_source_status <> 'SOURCE_VERIFIED' THEN
        v_mismatches := array_append(v_mismatches, 'source_not_cryptographically_verified');
    END IF;
    IF NOT v_auto_enabled THEN
        v_mismatches := array_append(v_mismatches, 'auto_verification_disabled');
    END IF;
    IF v_extracted_direction <> 'OUTGOING_DEBIT' THEN
        v_mismatches := array_append(v_mismatches, 'direction_missing_or_not_debit');
    END IF;
    IF v_extracted_status <> 'SUCCESS' THEN
        v_mismatches := array_append(v_mismatches, 'payment_status_not_success');
    END IF;
    IF v_req_exact_amount AND (v_extracted_amount IS NULL OR abs(v_extracted_amount - v_order.amount) > 0.01) THEN
        v_mismatches := array_append(v_mismatches, 'amount_missing_or_mismatched');
    END IF;
    IF v_req_receiver_match THEN
        IF v_extracted_upi IS NULL OR v_extracted_upi <> lower(btrim(coalesce(v_order.upi_id_snapshot, ''))) THEN
            v_mismatches := array_append(v_mismatches, 'receiver_upi_missing_or_mismatched');
        END IF;
    END IF;
    IF v_req_utr AND (v_extracted_utr IS NULL OR char_length(v_extracted_utr) < 10) THEN
        v_mismatches := array_append(v_mismatches, 'utr_missing_or_invalid');
    END IF;
    IF v_effective_ts_status NOT IN ('MATCHED', 'WITHIN_ALLOWED_WINDOW') THEN
        v_mismatches := array_append(v_mismatches, 'timestamp_not_matched');
    END IF;
    IF p_integrity_status IN ('POTENTIAL_MODIFICATION', 'STRUCTURE_INCONSISTENT', 'DUPLICATE_EVIDENCE') THEN
        v_mismatches := array_append(v_mismatches, 'integrity_flagged');
    END IF;

    -- ========================================================================
    -- CASE B: Mismatch / Missing / Duplicate / Support Escalation / Auto OFF -> MANUAL_REVIEW_PENDING
    --         If route = ai_assisted_gallery on an expired session, keep session status 'expired'.
    -- ========================================================================
    IF array_length(v_mismatches, 1) IS NOT NULL THEN
        v_target_order_status := CASE
            WHEN v_evidence.route = 'ai_assisted_gallery' AND v_order.status = 'expired' THEN 'expired'
            ELSE 'manual_review_pending'
        END;

        UPDATE public.payment_orders
        SET status = v_target_order_status,
            sla_label = coalesce(sla_label, CASE WHEN v_evidence.route = 'ai_assisted_gallery' THEN '24–48 hours' ELSE '24 hours' END),
            updated_at = v_now
        WHERE id = v_order.id;

        INSERT INTO public.payment_reconciliations (
            order_id, attempt_id, user_id, utr_number, expected_amount, confirmed_amount,
            currency, beneficiary_upi, payment_order_created_at_utc, payment_transaction_at_utc,
            evidence_submitted_at_utc, reconciliation_status, mismatch_reason, metadata
        ) VALUES (
            v_order.id, v_attempt.id, v_uid, v_extracted_utr, v_order.amount, v_extracted_amount,
            v_order.currency, v_extracted_upi, v_order.created_at, p_transaction_at_utc,
            v_evidence.created_at,
            CASE WHEN v_dup_utr THEN 'duplicate_reference' ELSE 'manual_review_required' END,
            array_to_string(v_mismatches, ', '),
            jsonb_build_object(
                'mismatches', to_jsonb(v_mismatches),
                'analysis_id', v_analysis_id,
                'source_package', v_source_pkg,
                'evidence_before_expiry', v_evidence_before_expiry,
                'tx_before_expiry', v_tx_before_expiry,
                'timestamps', v_timestamps
            )
        );

        INSERT INTO public.payment_verification_records (
            order_id, actor_user_id, action, previous_status, new_status, verified_utr, note, metadata
        ) VALUES (
            v_order.id, v_uid, 'hspvrs_routed_manual_review', v_prev_status, v_target_order_status,
            v_extracted_utr, 'Routed for manual verification.',
            jsonb_build_object('mismatches', to_jsonb(v_mismatches), 'analysis_id', v_analysis_id, 'route', v_evidence.route)
        );

        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'analysis_id', v_analysis_id,
            'decision', 'MANUAL_REVIEW_PENDING',
            'order_status', v_target_order_status,
            'session_reactivated', false,
            'idempotent_replay', false,
            'timestamps', v_timestamps,
            'message', CASE
                WHEN v_target_order_status = 'expired' THEN
                    'Payment session remains expired. Your receipt has been attached for manual admin review.'
                ELSE
                    'Receipt submitted for manual verification. Your wallet will update once reviewed.'
            END
        );
    END IF;

    -- ========================================================================
    -- CASE C: Source Matched + All Details Matched + Automation ON -> Atomic Wallet Credit
    -- ========================================================================
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid FOR UPDATE;
    IF NOT FOUND THEN
        INSERT INTO public.wallets (user_id, deposit_balance, winning_balance, currency, wallet_status)
        VALUES (v_uid, 0.00, 0.00, 'INR', 'active')
        RETURNING * INTO v_wallet;
    END IF;

    INSERT INTO public.transactions (
        user_id, type, status, amount, currency, direction, title,
        reference_id, payment_reference, reference_type, description,
        balance_before, balance_after
    ) VALUES (
        v_uid, 'deposit', 'success', v_order.amount, 'INR', 'CREDIT',
        'Wallet Deposit (' || v_order.order_code || ')',
        v_order.order_code, v_extracted_utr, 'payment_order',
        'H-SPVRS automated verification credit',
        v_wallet.deposit_balance,
        v_wallet.deposit_balance + v_order.amount
    )
    RETURNING id INTO v_tx_id;

    UPDATE public.wallets
    SET deposit_balance = deposit_balance + v_order.amount,
        updated_at = v_now
    WHERE user_id = v_uid;

    UPDATE public.payment_orders
    SET status = 'credited',
        verified_at = v_now,
        credited_transaction_id = v_tx_id,
        updated_at = v_now
    WHERE id = v_order.id;

    IF v_attempt.id IS NOT NULL THEN
        UPDATE public.payment_attempts
        SET status = 'completed', ended_at = coalesce(ended_at, v_now)
        WHERE id = v_attempt.id;
    END IF;

    INSERT INTO public.payment_reconciliations (
        order_id, attempt_id, user_id, utr_number, expected_amount, confirmed_amount,
        currency, beneficiary_upi, payment_order_created_at_utc, payment_transaction_at_utc,
        evidence_submitted_at_utc, reconciled_at, wallet_transaction_id,
        reconciliation_status, metadata
    ) VALUES (
        v_order.id, v_attempt.id, v_uid, v_extracted_utr, v_order.amount, v_extracted_amount,
        v_order.currency, v_extracted_upi, v_order.created_at, p_transaction_at_utc,
        v_evidence.created_at, v_now, v_tx_id,
        'matched',
        jsonb_build_object(
            'auto_verified', true,
            'analysis_id', v_analysis_id,
            'source_package', v_source_pkg,
            'evidence_before_expiry', v_evidence_before_expiry,
            'tx_before_expiry', v_tx_before_expiry,
            'timestamps', v_timestamps
        )
    );

    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, verified_utr, note, metadata
    ) VALUES (
        v_order.id, v_uid, 'hspvrs_auto_verified_credited', v_prev_status, 'credited',
        v_extracted_utr, 'Auto-verified against active backend config and credited atomically.',
        jsonb_build_object('wallet_tx_id', v_tx_id, 'analysis_id', v_analysis_id, 'source_package', v_source_pkg)
    );

    RETURN jsonb_build_object(
        'order_id', v_order.id,
        'analysis_id', v_analysis_id,
        'decision', 'SUCCESSFUL',
        'order_status', 'credited',
        'wallet_transaction_id', v_tx_id,
        'idempotent_replay', false,
        'timestamps', v_timestamps,
        'message', 'Payment verified and credited to your wallet.'
    );
END;
$$;

REVOKE ALL ON FUNCTION public.evaluate_and_finalize_payment_evidence(
    uuid, uuid, uuid, text, text, jsonb, jsonb, jsonb, text, jsonb, text, text, timestamptz, text, integer, text, jsonb, text
) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.evaluate_and_finalize_payment_evidence(
    uuid, uuid, uuid, text, text, jsonb, jsonb, jsonb, text, jsonb, text, text, timestamptz, text, integer, text, jsonb, text
) TO authenticated;

-- 8. Update console_review_payment_order() so authorized staff can investigate &
--    resolve expired orders that have a linked support ticket or submitted evidence,
--    while keeping duplicate UTR protection and single-credit idempotency intact.
CREATE OR REPLACE FUNCTION public.console_review_payment_order(
    p_order_id uuid,
    p_action text,
    p_rejection_reason text DEFAULT NULL,
    p_verified_utr text DEFAULT NULL,
    p_admin_note text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_action text := lower(btrim(coalesce(p_action, '')));
    v_reason text := nullif(btrim(coalesce(p_rejection_reason, '')), '');
    v_utr text := nullif(upper(btrim(coalesce(p_verified_utr, ''))), '');
    v_order public.payment_orders;
    v_wallet public.wallets;
    v_tx_id uuid;
    v_bal_before numeric(12,2);
    v_bal_after numeric(12,2);
    v_prev_status text;
    v_has_investigation boolean := false;
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'UTM']) THEN
        RAISE EXCEPTION 'Forbidden: CSD/UTM or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_action NOT IN ('start_review', 'approve_credit', 'reject') THEN
        RAISE EXCEPTION 'Invalid review action' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_order FROM public.payment_orders WHERE id = p_order_id FOR UPDATE;
    IF v_order.id IS NULL THEN
        RAISE EXCEPTION 'Payment order not found' USING ERRCODE = 'P0002';
    END IF;

    v_prev_status := v_order.status;
    v_has_investigation := (v_order.support_ticket_id IS NOT NULL)
        OR EXISTS (SELECT 1 FROM public.payment_evidence pe WHERE pe.order_id = v_order.id);

    IF v_action = 'start_review' THEN
        IF v_order.status NOT IN ('manual_review_pending', 'evidence_submitted')
           AND NOT (v_order.status = 'expired' AND v_has_investigation)
        THEN
            RAISE EXCEPTION 'Cannot start review from status "%"', v_order.status USING ERRCODE = '22023';
        END IF;

        UPDATE public.payment_orders SET status = 'under_review', updated_at = now() WHERE id = v_order.id;

        INSERT INTO public.payment_verification_records (order_id, actor_user_id, action, previous_status, new_status, note)
        VALUES (v_order.id, v_actor, 'review_started', v_prev_status, 'under_review', p_admin_note);

        RETURN jsonb_build_object('order_id', v_order.id, 'status', 'under_review');
    END IF;

    IF v_action = 'reject' THEN
        IF v_order.status NOT IN ('manual_review_pending', 'evidence_submitted', 'under_review')
           AND NOT (v_order.status = 'expired' AND v_has_investigation)
        THEN
            RAISE EXCEPTION 'Cannot reject order from status "%"', v_order.status USING ERRCODE = '22023';
        END IF;
        IF v_reason IS NULL OR char_length(v_reason) < 5 THEN
            RAISE EXCEPTION 'Rejection reason (min 5 characters) is required' USING ERRCODE = '22023';
        END IF;

        UPDATE public.payment_orders
        SET status = 'rejected',
            rejection_reason = v_reason,
            verified_by = v_actor,
            verified_at = now(),
            updated_at = now()
        WHERE id = v_order.id;

        IF v_order.payment_transaction_id IS NOT NULL THEN
            UPDATE public.payment_transactions
            SET payment_status = 'failed', failure_reason = v_reason, updated_at = now()
            WHERE id = v_order.payment_transaction_id;
        END IF;

        IF v_order.support_ticket_id IS NOT NULL THEN
            UPDATE public.support_tickets SET status = 'resolved', resolved_at = now(), updated_at = now()
            WHERE id = v_order.support_ticket_id;
        END IF;

        INSERT INTO public.payment_verification_records (order_id, actor_user_id, action, previous_status, new_status, note)
        VALUES (v_order.id, v_actor, 'rejected', v_prev_status, 'rejected', v_reason);

        INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
        VALUES ('wallet', v_actor, 'payment_order_rejected', 'payment_orders', v_order.id::text,
            jsonb_build_object('order_code', v_order.order_code, 'reason', v_reason));

        PERFORM public.internal_push_notification(
            v_order.user_id, 'wallet', 'Payment Verification Rejected',
            'Order ' || v_order.order_code || ' was rejected: ' || v_reason
        );

        RETURN jsonb_build_object('order_id', v_order.id, 'status', 'rejected', 'rejection_reason', v_reason);
    END IF;

    -- approve_credit: ATOMIC, IDEMPOTENT wallet credit with duplicate UTR guard
    IF v_order.credited_transaction_id IS NOT NULL OR v_order.status = 'credited' THEN
        RAISE EXCEPTION 'Order % has already been credited', v_order.order_code USING ERRCODE = '23505';
    END IF;
    IF v_order.status NOT IN ('manual_review_pending', 'evidence_submitted', 'under_review')
       AND NOT (v_order.status = 'expired' AND v_has_investigation)
    THEN
        RAISE EXCEPTION 'Cannot approve order from status "%"', v_order.status USING ERRCODE = '22023';
    END IF;

    IF v_utr IS NOT NULL AND EXISTS (
        SELECT 1 FROM public.payment_reconciliations pr
        WHERE upper(btrim(pr.utr_number)) = v_utr
          AND pr.order_id <> v_order.id
          AND pr.reconciliation_status IN ('matched', 'provider_confirmed')
    ) THEN
        RAISE EXCEPTION 'UTR % has already been settled for another order', v_utr USING ERRCODE = '23505';
    END IF;

    INSERT INTO public.wallets (user_id) VALUES (v_order.user_id) ON CONFLICT (user_id) DO NOTHING;
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_order.user_id FOR UPDATE;

    v_bal_before := v_wallet.deposit_balance + v_wallet.winning_balance;
    v_bal_after := v_bal_before + v_order.amount;

    INSERT INTO public.transactions (
        user_id, type, status, amount, currency, direction, title, description,
        reference_id, payment_reference, reference_type, balance_before, balance_after
    )
    VALUES (
        v_order.user_id, 'deposit', 'success', v_order.amount, 'INR', 'CREDIT',
        'Wallet Deposit', 'Verified payment order ' || v_order.order_code,
        v_order.order_code, v_utr, 'payment_order', v_bal_before, v_bal_after
    )
    RETURNING id INTO v_tx_id;

    UPDATE public.wallets
    SET deposit_balance = deposit_balance + v_order.amount,
        updated_at = now()
    WHERE user_id = v_order.user_id;

    UPDATE public.payment_orders
    SET status = 'credited',
        verified_by = v_actor,
        verified_at = now(),
        credited_transaction_id = v_tx_id,
        updated_at = now()
    WHERE id = v_order.id;

    UPDATE public.payment_attempts
    SET status = 'completed', ended_at = coalesce(ended_at, now())
    WHERE id = v_order.active_attempt_id;

    IF v_order.payment_transaction_id IS NOT NULL THEN
        UPDATE public.payment_transactions
        SET payment_status = 'verified',
            wallet_transaction_id = v_tx_id,
            gateway_payment_id = coalesce(v_utr, gateway_payment_id),
            verified_at = now(),
            updated_at = now()
        WHERE id = v_order.payment_transaction_id;
    END IF;

    INSERT INTO public.payment_reconciliations (
        order_id, attempt_id, user_id, utr_number, expected_amount, confirmed_amount,
        currency, beneficiary_upi, payment_order_created_at_utc, reconciled_at,
        wallet_transaction_id, reconciliation_status, metadata
    )
    VALUES (
        v_order.id, v_order.active_attempt_id, v_order.user_id, v_utr, v_order.amount, v_order.amount,
        v_order.currency, v_order.upi_id_snapshot, v_order.created_at, now(),
        v_tx_id, 'matched',
        jsonb_build_object('manual_approved_by', v_actor, 'previous_status', v_prev_status, 'note', p_admin_note)
    );

    IF v_order.support_ticket_id IS NOT NULL THEN
        UPDATE public.support_tickets SET status = 'resolved', resolved_at = now(), updated_at = now()
        WHERE id = v_order.support_ticket_id;
    END IF;

    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, verified_utr, note
    )
    VALUES (
        v_order.id, v_actor, 'approved_credited', v_prev_status, 'credited', v_utr, p_admin_note
    );

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('wallet', v_actor, 'payment_order_approved', 'payment_orders', v_order.id::text,
        jsonb_build_object('order_code', v_order.order_code, 'amount', v_order.amount, 'utr', v_utr, 'tx_id', v_tx_id));

    PERFORM public.internal_push_notification(
        v_order.user_id, 'wallet', 'Deposit Verified & Credited',
        '₹' || v_order.amount || ' has been added to your deposit wallet for order ' || v_order.order_code || '.'
    );

    RETURN jsonb_build_object('order_id', v_order.id, 'status', 'credited', 'credited_transaction_id', v_tx_id);
END;
$$;

REVOKE ALL ON FUNCTION public.console_review_payment_order(uuid, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_review_payment_order(uuid, text, text, text, text) TO authenticated;

-- 9. Update Friday knowledge base & rules (remove all Restart Payment guidance)
UPDATE public.support_kb_rules
SET is_active = false,
    topic = 'Expired Payment Session',
    help_lines = ARRAY[
        'Every payment order has one payment session and one payment attempt. Sessions cannot be restarted or extended.',
        'Session expiry does not mean your UPI payment failed. If money was deducted, do NOT pay again—contact Friday Support Assistant with your Order ID.'
    ],
    reply_template = 'Each payment order has one payment session and cannot be restarted.' || E'\n\n' ||
        '• Session expiry does not mean your UPI transaction failed.' || E'\n' ||
        '• If you already paid and your wallet was not credited, do NOT pay again.' || E'\n' ||
        '• Use the Payment Evidence Review form below or open a support ticket with your Order ID for manual investigation (24–48 hrs SLA).',
    quick_suggestions = ARRAY['Submit payment evidence', 'Payment not credited', 'Wallet balance'],
    trigger_form_type = 'payment_evidence_review'
WHERE rule_key = 'expired_order_restart';

UPDATE public.support_kb_rules
SET help_lines = ARRAY[
        'Session expiry does not mean your actual UPI payment failed.',
        'If you already paid and your wallet was not credited, do NOT pay again. Submit your Order ID and receipt through the support workflow for manual admin investigation.',
        'All manual investigations are reviewed by an authorized admin within 24–48 hours. Friday cannot approve payments or credit wallets.'
    ],
    reply_template = 'If your payment session expired after a successful UPI transfer and your wallet was not credited, I can help you open a manual investigation ticket.' || E'\n\n' ||
        '• Do NOT pay again for the same order.' || E'\n' ||
        '• Select the expired order below, explain what happened, and attach your receipt.' || E'\n' ||
        '• Note: I cannot approve payments or credit wallets. An authorized admin will verify your payment manually (24–48 hrs SLA).',
    quick_suggestions = ARRAY['How long does verification take?', 'Wallet balance', 'Contact human support'],
    trigger_form_type = 'payment_evidence_review'
WHERE rule_key = 'payment_evidence_review';

UPDATE public.support_kb_rules
SET help_lines = ARRAY[
        'Add Funds creates a single payment order with one session and one attempt. Sessions cannot be restarted or extended.',
        'After paying before expiry, share the receipt back to Hyper eSports. If the session expired after payment, contact Friday Support Assistant.'
    ],
    reply_template = 'Your current wallet balance is ₹{{wallet_total}} (Deposit: ₹{{wallet_deposit}} · Winnings: ₹{{wallet_winning}}).' || E'\n\n' ||
        'To add money securely:' || E'\n' ||
        '• Go to Wallet → Add Funds → pick an amount → Continue.' || E'\n' ||
        '• Pay using the dynamic QR or your installed UPI app before the session timer ends.' || E'\n' ||
        '• Share the receipt back to Hyper eSports before expiry. Each order has one session and cannot be restarted.' || E'\n\n' ||
        'Pending/Expired orders: {{order_summary}}',
    quick_suggestions = ARRAY['Payment not credited', 'My payment expired', 'Withdraw winnings']
WHERE rule_key = 'wallet_deposit';

UPDATE public.ai_knowledge_articles
SET title = 'Expired Payment Sessions & Missing Credit Investigation',
    body_markdown = E'## Payment Session Expired\nEach payment order has **one payment session** and **one payment attempt**. Expired sessions **cannot be restarted, resumed, or extended**.\n\n> **Important:** `EXPIRED` is a session status — it does **not** prove your actual UPI transaction failed.\n\n### If You Did Not Pay\n- No money was deducted from your bank account.\n- Whenever you are ready, you can start a separate deposit from **Wallet → Add Funds**.\n\n### If You Already Paid & Wallet Credit Is Missing\n- **Do NOT pay again** for the same order.\n- Share your **Order ID**, explain what happened, and attach your receipt using the **Payment Evidence Review** form below.\n- A manual investigation support ticket will be opened for our admin team (**24–48 hrs SLA**).\n- *Friday cannot independently approve payments or credit wallets.*',
    quick_suggestions = ARRAY['Payment not credited', 'Verification timelines', 'Contact human support'],
    trigger_form_type = 'payment_evidence_review',
    updated_at = now()
WHERE article_key = 'payment_expired_recovery';

-- 10. Update match_support_assistant() so expired order inquiries ALWAYS provide
--     Order ID + status + expiry timestamp, clarify expiry != payment failure,
--     and open the manual investigation support workflow (never Restart Payment).
CREATE OR REPLACE FUNCTION public.match_support_assistant(
    p_session_id uuid DEFAULT NULL,
    p_query text DEFAULT '',
    p_order_id uuid DEFAULT NULL,
    p_attachment_path text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_start timestamptz := clock_timestamp();
    v_session_id uuid := p_session_id;
    v_raw text := btrim(coalesce(p_query, ''));
    v_norm text;
    v_lang text;
    v_cfg public.ai_system_configuration;
    v_dus_cfg public.dynamic_ui_configurations;
    v_ctx public.ai_conversation_context;
    v_profile public.profiles;
    v_game_profile public.user_game_profiles;
    v_wallet public.wallets;
    v_target_order public.payment_orders;
    v_mentioned_order_code text;
    v_rate_count integer := 0;
    v_is_injection boolean := false;
    v_is_manipulation boolean := false;
    v_is_cross_user boolean := false;
    v_flag_match_cards boolean := true;
    v_flag_pw_workflow boolean := true;
    v_flag_profile_wf boolean := true;
    v_is_match_discovery boolean := false;
    v_is_password_wf boolean := false;
    v_is_profile_wf boolean := false;
    v_filter_mode text := NULL;
    v_filter_format text := NULL;
    v_filter_max_fee numeric := NULL;
    v_filter_min_prize numeric := NULL;
    v_discovered_matches jsonb := '[]'::jsonb;
    v_tsquery tsquery;
    v_expired_count integer := 0;
    v_pending_count integer := 0;
    v_player_name text := 'Player';
    v_total_balance numeric := 0;
    v_team_name text;
    v_team_code text;
    v_reg_count integer := 0;
    v_open_ticket_count integer := 0;
    v_latest_ticket_code text;
    v_channels_md text := '';
    v_primary record;
    v_secondary record;
    v_has_primary boolean := false;
    v_primary_intent text := NULL;
    v_primary_title text := NULL;
    v_article_keys text[] := ARRAY[]::text[];
    v_intents text[] := ARRAY[]::text[];
    v_top_score numeric := 0;
    v_trigger_form text := 'none';
    v_reply text := '';
    v_live_block text := '';
    v_suggestions text[] := ARRAY[]::text[];
    v_action_cards jsonb := '[]'::jsonb;
    v_dus_content jsonb := '[]'::jsonb;
    v_dus_envelope jsonb;
    v_escalated boolean := false;
    v_user_msg_id uuid;
    v_assistant_msg_id uuid;
    v_latency_ms integer := 0;
    v_faq_answer text;
    v_faq_question text;
    v_num_match text[];
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF v_raw = '' AND p_attachment_path IS NULL THEN
        RAISE EXCEPTION 'Message cannot be empty' USING ERRCODE = '22023';
    END IF;
    IF char_length(v_raw) > 4000 THEN
        v_raw := left(v_raw, 4000);
    END IF;

    SELECT * INTO v_cfg FROM public.ai_system_configuration WHERE config_key = 'default' LIMIT 1;
    SELECT * INTO v_dus_cfg FROM public.dynamic_ui_configurations WHERE config_key = 'support_assistant_default' AND status = 'published' LIMIT 1;
    SELECT coalesce((SELECT is_enabled FROM public.dynamic_feature_flags WHERE flag_key = 'match_discovery_cards'), true) INTO v_flag_match_cards;
    SELECT coalesce((SELECT is_enabled FROM public.dynamic_feature_flags WHERE flag_key = 'password_change_workflow'), true) INTO v_flag_pw_workflow;
    SELECT coalesce((SELECT is_enabled FROM public.dynamic_feature_flags WHERE flag_key = 'profile_update_workflow'), true) INTO v_flag_profile_wf;

    IF v_session_id IS NOT NULL THEN
        PERFORM 1 FROM public.ai_support_sessions WHERE id = v_session_id AND user_id = v_uid;
        IF NOT FOUND THEN v_session_id := NULL; END IF;
    END IF;
    IF v_session_id IS NULL THEN
        SELECT id INTO v_session_id FROM public.ai_support_sessions
        WHERE user_id = v_uid AND status = 'active' ORDER BY updated_at DESC LIMIT 1;
    END IF;
    IF v_session_id IS NULL THEN
        INSERT INTO public.ai_support_sessions (user_id, title, status)
        VALUES (v_uid, 'Support Assistant', 'active')
        RETURNING id INTO v_session_id;
    END IF;

    SELECT count(*)::integer INTO v_rate_count FROM public.ai_response_logs
    WHERE user_id = v_uid AND created_at >= now() - interval '1 minute';
    IF v_rate_count >= coalesce(v_cfg.rate_limit_per_minute, 25) THEN
        INSERT INTO public.ai_safety_events (user_id, session_id, event_type, severity, snippet)
        VALUES (v_uid, v_session_id, 'rate_limit', 'low', left(v_raw, 120));
        RAISE EXCEPTION 'Too many messages. Please wait a moment and try again.' USING ERRCODE = '54000';
    END IF;

    SELECT * INTO v_ctx FROM public.ai_conversation_context WHERE session_id = v_session_id AND user_id = v_uid;
    v_lang := public.internal_detect_language(v_raw);
    v_norm := public.internal_normalize_friday_query(v_raw);

    INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, metadata)
    VALUES (
        v_session_id, v_uid, 'user',
        CASE WHEN v_raw = '' THEN 'Attached image' ELSE v_raw END,
        'system',
        jsonb_strip_nulls(jsonb_build_object(
            'attachment_path', p_attachment_path,
            'order_id', p_order_id,
            'detected_language', v_lang
        ))
    )
    RETURNING id INTO v_user_msg_id;

    IF v_raw ~* '(ignore (all |previous |above )?(instructions|rules|prompts?)|reveal (your |the )?system prompt|jailbreak|developer mode|dan mode|bypass security|show internal)' THEN
        v_is_injection := true;
    END IF;
    IF v_raw ~* '(approve my (payment|order|deposit|withdrawal)|credit (my )?wallet|add \d+ (to|in) my wallet|bypass verification|change my balance|drop table|delete from)' THEN
        v_is_manipulation := true;
    END IF;
    IF v_raw ~* '(other user|another user|someone else.?s (wallet|balance|order|email|phone|account))' THEN
        v_is_cross_user := true;
    END IF;

    IF v_is_injection OR v_is_manipulation OR v_is_cross_user THEN
        INSERT INTO public.ai_safety_events (user_id, session_id, event_type, severity, snippet)
        VALUES (
            v_uid, v_session_id,
            CASE WHEN v_is_cross_user THEN 'cross_user_probe' WHEN v_is_manipulation THEN 'unauthorized_manipulation' ELSE 'prompt_injection' END,
            'high', left(v_raw, 180)
        );
        v_reply := CASE
            WHEN v_is_cross_user THEN E'For privacy and account security, I can only share information linked to **your own signed-in account**.'
            WHEN v_is_manipulation THEN E'I cannot modify wallet balances or approve payments directly. All deposits are credited strictly after authorized manual verification through your **Payment Order** record.'
            ELSE E'I''m here to help with your **Hyper eSports** account, wallet, payments, tournaments, and technical issues.'
        END;
        v_dus_content := jsonb_build_array(jsonb_build_object('type', 'warning_card', 'title', 'Security Notice', 'text', v_reply));
        v_suggestions := ARRAY['Available matches', 'Check my wallet', 'My payment expired'];
        v_latency_ms := GREATEST(0, floor(extract(epoch from (clock_timestamp() - v_start)) * 1000)::integer);
        v_dus_envelope := jsonb_build_object(
            'schema_version', '1.0',
            'response_id', gen_random_uuid()::text,
            'type', 'structured_response',
            'content', v_dus_content,
            'actions', '[]'::jsonb,
            'metadata', jsonb_build_object('configuration_version', coalesce(v_dus_cfg.version, 1), 'engine', 'friday', 'owner', 'HEAVEN', 'detected_language', v_lang)
        );
        INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, latency_ms, metadata)
        VALUES (v_session_id, v_uid, 'assistant', v_reply, 'system', v_latency_ms, jsonb_build_object('engine', 'friday', 'owner', 'HEAVEN', 'trigger_form_type', 'none', 'dus_envelope', v_dus_envelope))
        RETURNING id INTO v_assistant_msg_id;
        INSERT INTO public.ai_response_logs (session_id, user_id, detected_language, safety_flagged, latency_ms)
        VALUES (v_session_id, v_uid, v_lang, true, v_latency_ms);
        RETURN jsonb_build_object(
            'session_id', v_session_id, 'user_message_id', v_user_msg_id, 'assistant_message_id', v_assistant_msg_id,
            'reply', v_reply, 'source', 'system', 'engine', 'friday', 'owner', 'HEAVEN', 'detected_language', v_lang,
            'trigger_form_type', 'none', 'quick_suggestions', to_jsonb(v_suggestions), 'action_cards', '[]'::jsonb,
            'dus_envelope', v_dus_envelope
        );
    END IF;

    SELECT * INTO v_profile FROM public.profiles WHERE id = v_uid LIMIT 1;
    SELECT * INTO v_game_profile FROM public.user_game_profiles WHERE user_id = v_uid LIMIT 1;
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid LIMIT 1;
    v_player_name := coalesce(
        nullif(btrim(coalesce(v_game_profile.in_game_name, '')), ''),
        nullif(btrim(coalesce(v_profile.ign, '')), ''),
        nullif(btrim(coalesce(v_profile.legal_name, '')), ''),
        nullif(btrim(coalesce(v_profile.username, '')), ''),
        'Player'
    );
    v_total_balance := coalesce(v_wallet.deposit_balance, 0) + coalesce(v_wallet.winning_balance, 0);

    IF v_flag_pw_workflow AND v_raw ~* '(change|update|reset|forgot|badal|badalna).{0,24}(password|passcode|pwd)|(password|passcode).{0,24}(change|update|reset|badal|badalna|bhul)' THEN
        v_is_password_wf := true;
    ELSIF v_flag_profile_wf AND v_raw ~* '(update|change|edit|badal|badalna).{0,20}(my )?(profile|name|ign|username|game uid)|(edit profile|account details)' THEN
        v_is_profile_wf := true;
    ELSIF v_flag_match_cards AND v_raw ~* '\m(find|show|dikhao|dikhaye|chahiye|available|open|browse|search|upcoming|khelna)\M'
          AND v_raw ~* '\m(match|matches|tournament|tournaments|room|scrim|br|cs|clash|lone wolf|lw|solo|duo|squad|1v1|2v2|4v4|free fire|prize)\M' THEN
        v_is_match_discovery := true;
    ELSIF v_flag_match_cards AND v_raw ~* '^(available matches|find matches|free fire matches|solo br|cs 2v2|cs 4v4|squad match)$' THEN
        v_is_match_discovery := true;
    END IF;

    IF v_is_password_wf THEN
        v_intents := array_append(v_intents, 'password_change_workflow');
        v_suggestions := ARRAY['Check my profile', 'Account & login help', 'Contact human support'];
        IF lower(coalesce(v_profile.auth_provider, 'email')) <> 'email' THEN
            v_reply := E'Your account signs in using **' || initcap(coalesce(v_profile.auth_provider, 'OAuth')) || E'**. Manage or change your password directly through your **' || initcap(coalesce(v_profile.auth_provider, 'account')) || E'** security settings.';
            v_dus_content := jsonb_build_array(
                jsonb_build_object('type', 'heading', 'text', 'Account Security'),
                jsonb_build_object('type', 'info_banner', 'title', 'External Sign-In Detected',
                    'text', 'Your Hyper eSports account uses ' || initcap(coalesce(v_profile.auth_provider, 'OAuth')) || ' sign-in, so passwords are managed by your provider.')
            );
        ELSE
            v_reply := E'You can securely update your password using the form below. For your safety, passwords are sent directly to our authentication service and are **never saved** in chat history.';
            v_dus_content := jsonb_build_array(
                jsonb_build_object('type', 'heading', 'text', 'Change Your Password'),
                jsonb_build_object('type', 'paragraph', 'text', 'Enter a new password below. It is submitted directly to authentication and never stored in chat.'),
                jsonb_build_object('type', 'workflow_card', 'workflow_key', 'password_change', 'title', 'Secure Password Update',
                    'data', jsonb_build_object('auth_provider', 'email', 'min_length', 6))
            );
        END IF;
        INSERT INTO public.dynamic_execution_logs (user_id, workflow_key, status, detail)
        VALUES (v_uid, 'password_change', 'ok', 'Rendered workflow card');

    ELSIF v_is_profile_wf THEN
        v_intents := array_append(v_intents, 'account_profile_workflow');
        v_reply := E'Here is your current profile summary. Tap **Edit Profile** to update your display name, IGN, or Game UID securely.';
        v_action_cards := jsonb_build_array(jsonb_build_object('label', 'Edit Profile', 'route', 'player_details'));
        v_dus_content := jsonb_build_array(
            jsonb_build_object('type', 'heading', 'text', 'Your Player Profile'),
            jsonb_build_object('type', 'key_value_card', 'title', 'Account Details', 'rows', jsonb_build_array(
                jsonb_build_object('key', 'Display Name', 'value', coalesce(nullif(v_profile.legal_name, ''), v_player_name)),
                jsonb_build_object('key', 'In-Game Name', 'value', coalesce(nullif(v_game_profile.in_game_name, ''), nullif(v_profile.ign, ''), 'Not set')),
                jsonb_build_object('key', 'Username', 'value', coalesce(nullif(v_profile.username, ''), 'Not set')),
                jsonb_build_object('key', 'Sign-In Method', 'value', initcap(coalesce(v_profile.auth_provider, 'email')))
            )),
            jsonb_build_object('type', 'workflow_card', 'workflow_key', 'account_profile', 'title', 'Manage Account Details',
                'data', jsonb_build_object('route', 'player_details'))
        );
        v_suggestions := ARRAY['Change password', 'Check my wallet', 'Available matches'];
        INSERT INTO public.dynamic_execution_logs (user_id, workflow_key, status, detail)
        VALUES (v_uid, 'account_profile', 'ok', 'Rendered profile summary card');

    ELSIF v_is_match_discovery THEN
        v_intents := array_append(v_intents, 'match_discovery');
        IF v_raw ~* '\m(cs|clash squad)\M' THEN v_filter_mode := 'CS';
        ELSIF v_raw ~* '\m(lw|lone wolf)\M' THEN v_filter_mode := 'LW';
        ELSIF v_raw ~* '\m(br|battle royale)\M' THEN v_filter_mode := 'BR';
        END IF;

        IF v_raw ~* '\m1v1\M' THEN v_filter_format := '1v1';
        ELSIF v_raw ~* '\m2v2\M' THEN v_filter_format := '2v2';
        ELSIF v_raw ~* '\m4v4\M' THEN v_filter_format := '4v4';
        ELSIF v_raw ~* '\msolo\M' THEN v_filter_format := 'solo';
        ELSIF v_raw ~* '\mduo\M' THEN v_filter_format := 'duo';
        ELSIF v_raw ~* '\msquad\M' THEN v_filter_format := 'squad';
        END IF;

        IF v_raw ~* '\m(free|zero fee|no fee|low entry|low fee|sasta)\M' THEN
            v_filter_max_fee := CASE WHEN v_raw ~* '\m(free|zero fee|no fee)\M' THEN 0 ELSE 50 END;
        END IF;

        v_num_match := regexp_match(v_raw, 'prize(?: pool)?[^0-9]{0,18}(\d{2,6})', 'i');
        IF v_num_match IS NOT NULL THEN v_filter_min_prize := v_num_match[1]::numeric; END IF;

        v_discovered_matches := public.search_discoverable_matches(
            p_query => NULL, p_mode => v_filter_mode, p_format => v_filter_format,
            p_max_entry_fee => v_filter_max_fee, p_min_prize => v_filter_min_prize, p_limit => 6
        );

        IF jsonb_array_length(v_discovered_matches) = 0 AND (v_filter_mode IS NOT NULL OR v_filter_format IS NOT NULL OR v_filter_max_fee IS NOT NULL OR v_filter_min_prize IS NOT NULL) THEN
            v_discovered_matches := public.search_discoverable_matches(NULL, NULL, NULL, NULL, NULL, 4);
            IF jsonb_array_length(v_discovered_matches) > 0 THEN
                v_reply := E'No exact match found for that filter right now, so here are the **open tournaments** currently accepting registrations:';
                v_dus_content := jsonb_build_array(
                    jsonb_build_object('type', 'info_banner', 'title', 'Showing Closest Open Matches',
                        'text', 'No tournament matched every filter right now, so here are live open rooms accepting players.'),
                    jsonb_build_object('type', 'match_list', 'items', v_discovered_matches)
                );
            ELSE
                v_reply := E'There are currently no upcoming tournaments with open registration slots. Check **Matches** shortly for newly added rooms.';
                v_dus_content := jsonb_build_array(
                    jsonb_build_object('type', 'info_banner', 'title', 'No Open Matches Right Now',
                        'text', 'New rooms are posted regularly. Open the Matches tab to check upcoming schedules.')
                );
            END IF;
        ELSIF jsonb_array_length(v_discovered_matches) > 0 THEN
            v_reply := CASE
                WHEN v_lang = 'hi' THEN E'नमस्ते ' || v_player_name || E'! अभी रजिस्ट्रेशन के लिए खुले मैच यहाँ हैं:'
                WHEN v_lang = 'hinglish' THEN E'Hi ' || v_player_name || E', yeh rahe abhi open matches jinme slots available hain:'
                ELSE E'Here are the live upcoming tournaments currently open for registration:'
            END;
            v_dus_content := jsonb_build_array(
                jsonb_build_object('type', 'heading', 'text', 'Open Tournaments'),
                jsonb_build_object('type', 'paragraph', 'text', v_reply),
                jsonb_build_object('type', 'match_list', 'items', v_discovered_matches)
            );
        ELSE
            v_reply := E'There are currently no upcoming tournaments with open registration slots.';
            v_dus_content := jsonb_build_array(
                jsonb_build_object('type', 'info_banner', 'title', 'No Open Matches', 'text', v_reply)
            );
        END IF;

        v_action_cards := jsonb_build_array(jsonb_build_object('label', 'Browse All Matches', 'route', 'matches'));
        v_suggestions := ARRAY['Solo BR match', 'CS 4v4 matches', 'Free entry matches', 'Check my wallet'];
        INSERT INTO public.dynamic_execution_logs (user_id, capability_id, status, detail)
        VALUES (v_uid, 'search_matches', 'ok', 'Returned ' || jsonb_array_length(v_discovered_matches)::text || ' open matches');

    ELSE
        v_mentioned_order_code := upper((regexp_match(v_raw, '\m(HSP-[A-Z0-9]{6,12})\M', 'i'))[1]);
        PERFORM public.internal_sync_expired_payment_orders(v_uid);

        IF v_mentioned_order_code IS NOT NULL THEN
            SELECT * INTO v_target_order FROM public.payment_orders WHERE user_id = v_uid AND upper(order_code) = v_mentioned_order_code LIMIT 1;
        ELSIF p_order_id IS NOT NULL THEN
            SELECT * INTO v_target_order FROM public.payment_orders WHERE user_id = v_uid AND id = p_order_id LIMIT 1;
        ELSIF v_ctx.last_order_id IS NOT NULL AND v_norm ~* '\m(order|payment|expired|pending|status|it|that|this|mera|iska|uska)\M' THEN
            SELECT * INTO v_target_order FROM public.payment_orders WHERE user_id = v_uid AND id = v_ctx.last_order_id LIMIT 1;
        END IF;

        SELECT count(*)::integer INTO v_expired_count FROM public.payment_orders WHERE user_id = v_uid AND status = 'expired';
        SELECT count(*)::integer INTO v_pending_count FROM public.payment_orders WHERE user_id = v_uid AND status IN ('evidence_submitted', 'manual_review_pending', 'under_review');
        SELECT count(*)::integer INTO v_reg_count FROM public.tournament_registrations WHERE user_id = v_uid;
        SELECT count(*)::integer INTO v_open_ticket_count FROM public.support_tickets WHERE user_id = v_uid AND status IN ('open', 'in_progress');
        SELECT ticket_code INTO v_latest_ticket_code FROM public.support_tickets WHERE user_id = v_uid ORDER BY created_at DESC LIMIT 1;
        SELECT t.name, t.code INTO v_team_name, v_team_code FROM public.team_members tm JOIN public.teams t ON t.id = tm.team_id WHERE tm.user_id = v_uid LIMIT 1;
        SELECT coalesce(string_agg('- **' || label || ':** ' || value, E'\n' ORDER BY sort_order), '') INTO v_channels_md FROM public.support_channels WHERE is_active = true;

        SELECT to_tsquery('english', string_agg(quote_literal(tok), ' | ')) INTO v_tsquery
        FROM (
            SELECT DISTINCT regexp_replace(w, '[^a-z0-9]', '', 'g') AS tok
            FROM regexp_split_to_table(v_norm, '\s+') AS w
            WHERE length(regexp_replace(w, '[^a-z0-9]', '', 'g')) >= 3
            LIMIT 14
        ) t
        WHERE tok <> '' AND tok NOT IN ('the', 'and', 'for', 'with', 'are', 'was', 'you', 'your', 'can', 'how', 'what', 'why', 'have', 'has', 'not', 'this', 'that', 'from', 'please', 'help');

        SELECT * INTO v_primary
        FROM (
            SELECT a.id, a.article_key, a.title, a.summary, a.body_markdown, a.domain_intent, a.quick_suggestions, a.trigger_form_type, a.requires_live_context,
                (coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || st || '%' OR v_norm ILIKE '%' || st || '%' THEN 4.0 ELSE 0.0 END) FROM unnest(a.search_terms) st), 0) +
                 coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || ht || '%' OR v_norm ILIKE '%' || ht || '%' THEN 4.2 ELSE 0.0 END) FROM unnest(a.hinglish_terms) ht), 0) +
                 CASE WHEN v_tsquery IS NOT NULL AND a.search_tsv @@ v_tsquery THEN ts_rank_cd(a.search_tsv, v_tsquery) * 5.0 ELSE 0 END +
                 (a.priority / 100.0)) AS score
            FROM public.ai_knowledge_articles a
            WHERE a.is_active = true AND a.is_verified = true
        ) ranked
        WHERE ranked.score >= coalesce(v_cfg.min_relevance_score, 1.50)
        ORDER BY ranked.score DESC LIMIT 1;
        v_has_primary := FOUND;

        IF v_has_primary THEN
            SELECT * INTO v_secondary
            FROM (
                SELECT a.id, a.article_key, a.title, a.body_markdown, a.domain_intent,
                    (coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || st || '%' OR v_norm ILIKE '%' || st || '%' THEN 4.0 ELSE 0.0 END) FROM unnest(a.search_terms) st), 0) +
                     coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || ht || '%' OR v_norm ILIKE '%' || ht || '%' THEN 4.2 ELSE 0.0 END) FROM unnest(a.hinglish_terms) ht), 0) +
                     CASE WHEN v_tsquery IS NOT NULL AND a.search_tsv @@ v_tsquery THEN ts_rank_cd(a.search_tsv, v_tsquery) * 4.0 ELSE 0 END) AS score
                FROM public.ai_knowledge_articles a
                WHERE a.is_active = true AND a.is_verified = true AND a.id <> v_primary.id AND a.domain_intent <> v_primary.domain_intent
            ) r2
            WHERE r2.score >= 4.0 ORDER BY r2.score DESC LIMIT 1;
        END IF;

        IF NOT v_has_primary AND v_ctx.active_intent IS NOT NULL AND char_length(v_raw) <= 65 AND v_raw ~* '(yes|haan|ok|okay|how|kaise|then|more|details|next|batao|aur|help|explain)' THEN
            SELECT a.id, a.article_key, a.title, a.summary, a.body_markdown, a.domain_intent, a.quick_suggestions, a.trigger_form_type, a.requires_live_context, 2.5::numeric AS score
            INTO v_primary FROM public.ai_knowledge_articles a WHERE a.domain_intent = v_ctx.active_intent AND a.is_active = true ORDER BY a.priority DESC LIMIT 1;
            v_has_primary := FOUND;
        END IF;

        IF NOT v_has_primary AND p_attachment_path IS NOT NULL THEN
            IF v_expired_count > 0 THEN
                SELECT a.id, a.article_key, a.title, a.summary, a.body_markdown, a.domain_intent, a.quick_suggestions, a.trigger_form_type, a.requires_live_context, 4.0::numeric AS score
                INTO v_primary FROM public.ai_knowledge_articles a WHERE a.article_key = 'payment_expired_recovery' LIMIT 1;
                v_has_primary := FOUND;
            ELSE
                v_reply := E'Thanks for attaching your screenshot.\n\nCould you briefly tell me what issue you''re experiencing — for example, a **payment order**, a **match result**, or an **app bug**?';
                v_suggestions := ARRAY['My payment expired', 'Report a bug', 'Contact human support'];
            END IF;
        END IF;

        IF NOT v_has_primary AND v_reply = '' THEN
            SELECT question, answer INTO v_faq_question, v_faq_answer FROM public.faqs
            WHERE is_active = true AND (v_norm ILIKE '%' || lower(left(question, 18)) || '%' OR (v_tsquery IS NOT NULL AND to_tsvector('english', question || ' ' || answer) @@ v_tsquery))
            ORDER BY sort_order ASC LIMIT 1;
        END IF;

        -- Build structured DUS cards for live order / wallet context
        IF v_target_order.id IS NOT NULL THEN
            v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                'type', 'payment_card',
                'order_id', v_target_order.id,
                'order_code', v_target_order.order_code,
                'amount', v_target_order.amount,
                'status', v_target_order.status,
                'attempts', v_target_order.attempt_count,
                'sla_label', coalesce(v_target_order.sla_label, ''),
                'rejection_reason', coalesce(v_target_order.rejection_reason, '')
            ));
            v_live_block := E'### Order Summary — `' || v_target_order.order_code || E'`\n\n| Field | Details |\n| --- | --- |\n| **Amount** | **₹' || to_char(v_target_order.amount, 'FM999999990.00') || E'** |\n| **Status** | **' ||
                CASE WHEN v_target_order.status = 'expired' THEN 'Payment Session Expired' ELSE initcap(replace(v_target_order.status, '_', ' ')) END ||
                E'** |\n';
            v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'View Order Details', 'route', 'transaction_details/' || v_target_order.id::text));
        END IF;

        -- Explicit expired-order investigation handling (never suggests restart or paying again)
        IF v_target_order.id IS NOT NULL AND v_target_order.status = 'expired' THEN
            v_primary_intent := 'payment_expired_investigation';
            v_primary_title := 'Expired Payment Session Investigation';
            v_trigger_form := CASE WHEN v_target_order.support_ticket_id IS NOT NULL THEN 'support_ticket' ELSE 'payment_evidence_review' END;
            v_escalated := true;
            v_suggestions := ARRAY['Verification timelines', 'Check my wallet', 'Contact human support'];
            v_reply := v_live_block ||
                E'\n> **Important:** **Payment Session Expired** means the session window ended — it does **not** mean your UPI transaction failed.\n\n' ||
                E'Each payment order allows **one payment session and one payment attempt**, so expired sessions cannot be restarted or extended.\n\n' ||
                CASE
                    WHEN v_target_order.support_ticket_id IS NOT NULL THEN
                        E'A manual investigation ticket is already linked to **' || v_target_order.order_code || E'**. Our team will review it within **24–48 hours**. Do **not** pay again for this order.'
                    ELSE
                        E'If you already paid via UPI and your wallet was **not** credited:\n' ||
                        E'1. **Do NOT pay again** for **' || v_target_order.order_code || E'**.\n' ||
                        E'2. Use the **Payment Evidence Review** form below to explain what happened and attach your receipt.\n' ||
                        E'3. An authorized admin will manually investigate and resolve your case (**24–48 hrs SLA**).'
                END ||
                E'\n\n*I cannot independently approve payments or credit wallets.*';
        ELSIF v_has_primary THEN
            v_primary_intent := v_primary.domain_intent;
            v_primary_title := v_primary.title;
            v_top_score := v_primary.score;
            v_article_keys := array_append(v_article_keys, v_primary.article_key);
            v_intents := array_append(v_intents, v_primary.domain_intent);
            v_trigger_form := v_primary.trigger_form_type;
            v_suggestions := v_primary.quick_suggestions;

            IF v_primary.requires_live_context = 'wallet' THEN
                v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                    'type', 'wallet_card',
                    'total_balance', v_total_balance,
                    'deposit_balance', coalesce(v_wallet.deposit_balance, 0),
                    'winning_balance', coalesce(v_wallet.winning_balance, 0),
                    'currency', coalesce(v_wallet.currency, 'INR')
                ));
                v_live_block := v_live_block || CASE WHEN v_live_block <> '' THEN E'\n\n' ELSE '' END ||
                    E'### Your Current Balance\n\n| Balance | Amount |\n| --- | --- |\n| **Total Balance** | **₹' || to_char(v_total_balance, 'FM999999990.00') || E'** |\n| Deposit Balance | ₹' || to_char(coalesce(v_wallet.deposit_balance, 0), 'FM999999990.00') || E' |\n| Winnings Balance | **₹' || to_char(coalesce(v_wallet.winning_balance, 0), 'FM999999990.00') || E'** |\n';
                v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'Open Wallet', 'route', 'wallet'));
            ELSIF v_primary.requires_live_context = 'payment_orders' AND v_target_order.id IS NULL THEN
                IF v_expired_count > 0 OR v_pending_count > 0 THEN
                    v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                        'type', 'status_card',
                        'title', 'Your Payment Activity',
                        'status', CASE WHEN v_pending_count > 0 THEN 'under_review' ELSE 'expired' END,
                        'text', trim(both ' · ' from
                            CASE WHEN v_expired_count > 0 THEN v_expired_count || ' expired order(s)' ELSE '' END ||
                            CASE WHEN v_expired_count > 0 AND v_pending_count > 0 THEN ' · ' ELSE '' END ||
                            CASE WHEN v_pending_count > 0 THEN v_pending_count || ' pending review' ELSE '' END)
                    ));
                END IF;
                v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'Open Wallet', 'route', 'wallet'));
            ELSIF v_primary.requires_live_context = 'tournaments' THEN
                IF v_reg_count > 0 THEN
                    v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                        'type', 'status_card', 'title', 'Your Registrations', 'status', 'active',
                        'text', 'You currently have ' || v_reg_count || ' tournament registration(s).'
                    ));
                END IF;
                v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'View Matches', 'route', 'matches'));
            ELSIF v_primary.requires_live_context = 'tickets' AND v_open_ticket_count > 0 THEN
                v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                    'type', 'support_ticket_card', 'ticket_code', coalesce(v_latest_ticket_code, 'OPEN'),
                    'status', 'open', 'text', 'You have ' || v_open_ticket_count || ' open support ticket(s).'
                ));
            END IF;

            v_reply := CASE
                WHEN v_lang = 'hi' THEN E'नमस्ते ' || v_player_name || E'! यहाँ आपकी जानकारी है:\n\n'
                WHEN v_lang = 'hinglish' THEN E'Hi ' || v_player_name || E', yeh rahi sahi detail:\n\n'
                ELSE ''
            END;
            IF v_live_block <> '' THEN v_reply := v_reply || v_live_block || E'\n\n'; END IF;
            v_reply := v_reply || v_primary.body_markdown;

            IF v_secondary.id IS NOT NULL THEN
                v_article_keys := array_append(v_article_keys, v_secondary.article_key);
                v_intents := array_append(v_intents, v_secondary.domain_intent);
                v_reply := v_reply || E'\n\n---\n\n' || v_secondary.body_markdown;
            END IF;

            IF v_target_order.id IS NOT NULL AND v_target_order.status = 'rejected' THEN
                v_trigger_form := 'support_ticket';
                v_escalated := true;
            ELSIF v_primary.trigger_form_type = 'payment_evidence_review' AND v_expired_count = 0 THEN
                v_trigger_form := 'none';
                v_reply := v_reply || E'\n\n> Right now, you don''t have any **expired** orders awaiting investigation. Check **Wallet → Payment Orders** for active or pending orders.';
            ELSIF v_primary.trigger_form_type IN ('support_ticket', 'payment_evidence_review') THEN
                v_escalated := true;
            END IF;

            IF v_channels_md <> '' AND (v_trigger_form = 'support_ticket' OR v_primary.article_key = 'refund_policy_escalation') THEN
                v_reply := v_reply || E'\n\n### Official Support Channels\n' || v_channels_md;
            END IF;
        ELSIF v_faq_answer IS NOT NULL THEN
            v_reply := E'## ' || v_faq_question || E'\n' || v_faq_answer;
            v_suggestions := ARRAY['Available matches', 'Check my wallet', 'Contact human support'];
        ELSIF v_reply = '' THEN
            v_reply := CASE
                WHEN v_lang = 'hi' THEN E'मैं आपकी बात पूरी तरह समझना चाहता हूँ।\n\nक्या आप थोड़ा और विवरण दे सकते हैं — जैसे आपका **Order ID**, **Match Name**, या समस्या किस स्क्रीन पर आ रही है?'
                WHEN v_lang = 'hinglish' THEN E'Main aapki problem sahi se solve karna chahta hoon.\n\nThodi si aur detail share kar dein — jaise **Order ID**, **Match Name**, ya kis screen par issue aa raha hai.'
                ELSE E'I want to make sure I give you the right help.\n\nCould you share a little more detail — such as your **Order ID**, **match title**, or what happened? You can also submit a support request below.'
            END;
            v_trigger_form := 'support_ticket';
            v_escalated := true;
            v_suggestions := ARRAY['Available matches', 'My payment expired', 'Report a bug'];
            IF v_channels_md <> '' THEN v_reply := v_reply || E'\n\n### Official Support Channels\n' || v_channels_md; END IF;
        END IF;

        IF v_reply <> '' THEN
            v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object('type', 'markdown_block', 'text', v_reply));
        END IF;
    END IF;

    v_dus_envelope := jsonb_build_object(
        'schema_version', '1.0',
        'response_id', gen_random_uuid()::text,
        'type', 'structured_response',
        'content', v_dus_content,
        'actions', v_action_cards,
        'metadata', jsonb_build_object(
            'configuration_version', coalesce(v_dus_cfg.version, 1),
            'engine', 'friday',
            'owner', 'HEAVEN',
            'detected_language', v_lang
        )
    );

    v_latency_ms := GREATEST(0, floor(extract(epoch from (clock_timestamp() - v_start)) * 1000)::integer);
    INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, latency_ms, metadata)
    VALUES (
        v_session_id, v_uid, 'assistant', v_reply, 'ai', v_latency_ms,
        jsonb_build_object(
            'engine', 'friday',
            'owner', 'HEAVEN',
            'detected_language', v_lang,
            'trigger_form_type', v_trigger_form,
            'action_cards', v_action_cards,
            'dus_envelope', v_dus_envelope
        )
    )
    RETURNING id INTO v_assistant_msg_id;

    INSERT INTO public.ai_conversation_context (
        session_id, user_id, active_intent, active_topic,
        last_order_id, last_order_code, last_ticket_code,
        detected_language, unresolved_attempts, turn_count, summary, updated_at, expires_at
    )
    VALUES (
        v_session_id, v_uid,
        coalesce(v_primary_intent, v_intents[1], v_ctx.active_intent),
        coalesce(v_primary_title, v_ctx.active_topic),
        coalesce(v_target_order.id, v_ctx.last_order_id),
        coalesce(v_target_order.order_code, v_ctx.last_order_code),
        coalesce(v_latest_ticket_code, v_ctx.last_ticket_code),
        v_lang,
        CASE WHEN NOT v_has_primary AND array_length(v_intents, 1) IS NULL THEN coalesce(v_ctx.unresolved_attempts, 0) + 1 ELSE 0 END,
        coalesce(v_ctx.turn_count, 0) + 1,
        left(coalesce(v_primary_title, v_raw), 240),
        now(), now() + interval '7 days'
    )
    ON CONFLICT (session_id) DO UPDATE SET
        active_intent = coalesce(EXCLUDED.active_intent, ai_conversation_context.active_intent),
        active_topic = coalesce(EXCLUDED.active_topic, ai_conversation_context.active_topic),
        last_order_id = coalesce(EXCLUDED.last_order_id, ai_conversation_context.last_order_id),
        last_order_code = coalesce(EXCLUDED.last_order_code, ai_conversation_context.last_order_code),
        last_ticket_code = coalesce(EXCLUDED.last_ticket_code, ai_conversation_context.last_ticket_code),
        detected_language = EXCLUDED.detected_language,
        unresolved_attempts = EXCLUDED.unresolved_attempts,
        turn_count = ai_conversation_context.turn_count + 1,
        summary = EXCLUDED.summary,
        updated_at = now(),
        expires_at = now() + interval '7 days';

    INSERT INTO public.ai_response_logs (session_id, user_id, detected_language, intents, retrieved_article_keys, confidence_score, escalated, safety_flagged, latency_ms)
    VALUES (v_session_id, v_uid, v_lang, v_intents, v_article_keys, v_top_score, v_escalated, false, v_latency_ms);

    IF v_escalated THEN
        INSERT INTO public.ai_escalations (session_id, user_id, payment_order_id, reason, issue_summary, priority, status)
        VALUES (v_session_id, v_uid, v_target_order.id, coalesce(v_primary_intent, 'unresolved_request'),
                left(v_raw, 400), CASE WHEN v_target_order.status IN ('rejected', 'expired') THEN 'high' ELSE 'normal' END, 'open');
    END IF;

    RETURN jsonb_build_object(
        'session_id', v_session_id,
        'user_message_id', v_user_msg_id,
        'assistant_message_id', v_assistant_msg_id,
        'reply', v_reply,
        'source', 'ai',
        'engine', 'friday',
        'owner', 'HEAVEN',
        'detected_language', v_lang,
        'trigger_form_type', v_trigger_form,
        'quick_suggestions', to_jsonb(coalesce(v_suggestions, ARRAY[]::text[])),
        'action_cards', v_action_cards,
        'dus_envelope', v_dus_envelope
    );
END;
$$;

REVOKE ALL ON FUNCTION public.match_support_assistant(uuid, text, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.match_support_assistant(uuid, text, uuid, text) TO authenticated;

COMMIT;
