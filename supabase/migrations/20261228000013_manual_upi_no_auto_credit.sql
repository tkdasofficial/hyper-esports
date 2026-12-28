-- ============================================================================
-- Hyper eSports — 100% Manual QR + UPI Payment Verification Upgrade
-- Migration: 20261228000013_manual_upi_no_auto_credit.sql
--
-- Non-destructive, additive migration:
--   1. Disables payment_config.auto_verification_enabled globally (forced FALSE).
--   2. Adds raw_ocr_text & ocr_status columns on payment_evidence_analyses
--      so Management Console / auditors can inspect both raw ML Kit output and
--      structured extracted fields alongside the compressed receipt image.
--   3. Allows active-order Gallery uploads via existing 'ai_assisted_gallery'
--      route (100% compatible with existing CHECK constraints & Management
--      Console) while keeping expired-order Friday escalation intact.
--   4. COMPLETELY REMOVES automatic wallet credit (old CASE C) and automatic
--      source-based rejection (old CASE A) from
--      evaluate_and_finalize_payment_evidence(). Every valid submission routes
--      to 'manual_review_pending' (or remains 'expired' for late support
--      investigation tickets).
--   5. Keeps console_review_payment_order() (authorized CSD/UTM/Executive admin
--      review) as the SOLE atomic, idempotent wallet-credit pathway.
--   6. Preserves all historical payment orders, attempts, evidence, and audits.
-- ============================================================================

BEGIN;

-- 1. Disable automatic verification globally in configuration
UPDATE public.payment_config
SET auto_verification_enabled = false,
    updated_at = now()
WHERE auto_verification_enabled IS DISTINCT FROM false;

ALTER TABLE public.payment_config
    ALTER COLUMN auto_verification_enabled SET DEFAULT false;

-- Enforce that auto_verification_enabled can never be flipped to true accidentally
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'payment_config_manual_only_check'
          AND conrelid = 'public.payment_config'::regclass
    ) THEN
        ALTER TABLE public.payment_config
            ADD CONSTRAINT payment_config_manual_only_check
            CHECK (auto_verification_enabled = false);
    END IF;
END $$;

-- 2. Extend payment_evidence_analyses additively for raw ML Kit OCR text & status
ALTER TABLE public.payment_evidence_analyses
    ADD COLUMN IF NOT EXISTS raw_ocr_text text,
    ADD COLUMN IF NOT EXISTS ocr_status text NOT NULL DEFAULT 'NOT_RUN';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'payment_evidence_analyses_ocr_status_check'
          AND conrelid = 'public.payment_evidence_analyses'::regclass
    ) THEN
        ALTER TABLE public.payment_evidence_analyses
            ADD CONSTRAINT payment_evidence_analyses_ocr_status_check
            CHECK (ocr_status IN ('OCR_SUCCESS', 'PARTIAL', 'OCR_FAILED', 'NOT_RUN'));
    END IF;
END $$;

-- 3. Update submit_payment_evidence():
--    - Supports BOTH direct Sharesheet ('share_receipt') AND Gallery Upload
--      ('ai_assisted_gallery') on active orders.
--    - Both active-order routes transition the order to 'manual_review_pending'
--      for authorized admin review. ZERO auto-credit.
--    - Expired orders remain strictly 'expired' (no reactivation, no restart,
--      no extension); 'ai_assisted_gallery' on an expired order opens a linked
--      manual investigation support ticket.
--    - Direct 'share_receipt' after session expiry still returns SESSION_EXPIRED
--      directing the user to Friday Support Assistant.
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
    v_is_expired_escalation boolean := false;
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

    -- Direct share_receipt is blocked once the order session expires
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

    -- Gallery upload ('ai_assisted_gallery') is accepted on:
    --   (a) active payment orders (normal manual verification flow), OR
    --   (b) expired orders (Friday Support Assistant manual investigation ticket).
    IF v_route = 'ai_assisted_gallery' THEN
        IF v_order.status = 'expired' THEN
            v_is_expired_escalation := true;
        ELSIF v_order.status NOT IN ('active', 'restarted') THEN
            RAISE EXCEPTION 'Evidence cannot be submitted for an order in status "%"', v_order.status
                USING ERRCODE = '22023';
        END IF;
    END IF;

    -- Prevent duplicate UTR across orders and duplicate file hash on same order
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
    v_sla := CASE WHEN v_is_expired_escalation THEN '24–48 hours' ELSE '24 hours' END;

    INSERT INTO public.payment_evidence (
        order_id, attempt_id, user_id, route, storage_path, mime_type,
        size_bytes, sha256_hash, text_payload, user_utr, user_message
    )
    VALUES (
        v_order.id, v_target_attempt_id, v_uid, v_route,
        v_path, v_mime, p_size_bytes, v_hash, v_text, v_utr, v_msg
    )
    RETURNING * INTO v_evidence;

    -- Expired-order escalation via Friday Support Assistant
    IF v_is_expired_escalation THEN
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
            'Manual investigation ticket opened via Friday Support Assistant (session remains expired; manual admin approval required)',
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
            'message', 'Support investigation ticket created. Your payment session remains expired; an authorized admin will manually review your receipt and credit your wallet only after verification.'
        );
    END IF;

    -- Active session evidence submission (Share OR Gallery Upload) -> MANUAL_REVIEW_PENDING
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
        'Evidence submitted via ' || v_route || ' for manual admin review (zero auto-credit)',
        jsonb_build_object('evidence_id', v_evidence.id, 'route', v_route, 'sla', v_sla)
    );

    PERFORM public.internal_push_notification(
        v_uid,
        'wallet',
        'Payment Evidence Submitted',
        'Order ' || v_order.order_code || ' (₹' || v_order.amount || ') is now under manual review. Estimated SLA: ' || v_sla || '.'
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
        'message', 'Payment evidence submitted for manual verification. Your wallet will be credited only after authorized admin approval.'
    );
END;
$$;

REVOKE ALL ON FUNCTION public.submit_payment_evidence(uuid, uuid, text, text, text, integer, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_payment_evidence(uuid, uuid, text, text, text, integer, text, text, text, text) TO authenticated;

-- 4. Upgrade evaluate_and_finalize_payment_evidence():
--    100% MANUAL VERIFICATION ONLY.
--    - ZERO automatic wallet credit (old CASE C permanently removed).
--    - ZERO automatic rejection for unrecognized source or OCR failure (old CASE A removed).
--    - Stores raw ML Kit OCR text & OCR status for Management Console inspection.
--    - Always routes valid evidence to 'manual_review_pending' (or keeps 'expired'
--      for Friday Support Assistant expired-order investigations).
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
    v_analysis_id uuid;
    v_prev_status text;
    v_expires_at timestamptz;
    v_evidence_before_expiry boolean := false;
    v_tx_before_expiry boolean := false;
    v_effective_ts_status text := 'TIMESTAMP_MISSING';
    v_effective_ts_reason text := NULL;
    v_source_pkg text := nullif(btrim(coalesce(p_source_app_package, '')), '');
    v_registry_match boolean := false;
    v_req_exact_amount boolean := true;
    v_req_receiver_match boolean := true;
    v_req_utr boolean := true;
    v_grace_secs integer := 300;
    v_extracted_amount numeric;
    v_extracted_upi text;
    v_extracted_utr text;
    v_extracted_status text;
    v_extracted_direction text;
    v_raw_ocr_text text;
    v_ocr_status text;
    v_dup_utr boolean := false;
    v_dup_hash boolean := false;
    v_wallet_restricted boolean := false;
    v_review_flags text[] := ARRAY['manual_verification_required']::text[];
    v_safe_score integer := greatest(0, least(coalesce(p_risk_score, 0), 100));
    v_target_order_status text;
    v_timestamps jsonb;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '28000';
    END IF;

    -- Lock order for strict serialization
    SELECT * INTO v_order
    FROM public.payment_orders
    WHERE id = p_order_id
    FOR UPDATE;

    IF NOT FOUND OR v_order.user_id <> v_uid THEN
        RAISE EXCEPTION 'Payment order not found or forbidden' USING ERRCODE = '42501';
    END IF;

    v_prev_status := v_order.status;

    -- Idempotency: if an authorized admin already credited this order, return safely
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
            'message', 'Payment was already verified and credited by an administrator.'
        );
    END IF;

    SELECT * INTO v_evidence
    FROM public.payment_evidence
    WHERE id = p_evidence_id AND order_id = v_order.id AND user_id = v_uid;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Evidence record not found or forbidden' USING ERRCODE = '42501';
    END IF;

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

    SELECT * INTO v_cfg
    FROM public.payment_config
    WHERE config_key = 'default'
    LIMIT 1;

    IF FOUND THEN
        v_req_exact_amount := coalesce(v_cfg.require_exact_amount, true);
        v_req_receiver_match := coalesce(v_cfg.require_receiver_match, true);
        v_req_utr := coalesce(v_cfg.require_utr, true);
        v_grace_secs := coalesce(v_cfg.allowed_settlement_grace_seconds, 300);
    END IF;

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

    v_raw_ocr_text := nullif(left(coalesce(p_extracted_fields->>'raw_ocr_text', ''), 16000), '');
    v_ocr_status := CASE
        WHEN upper(btrim(coalesce(p_extracted_fields->>'ocr_status', ''))) IN ('OCR_SUCCESS', 'PARTIAL', 'OCR_FAILED', 'NOT_RUN')
            THEN upper(btrim(p_extracted_fields->>'ocr_status'))
        WHEN v_raw_ocr_text IS NOT NULL THEN 'PARTIAL'
        ELSE 'NOT_RUN'
    END;

    v_timestamps := jsonb_build_object(
        'order_created_at_utc', v_order.created_at,
        'order_expires_at_utc', v_expires_at,
        'transaction_at_utc', p_transaction_at_utc,
        'evidence_submitted_at_utc', v_evidence.created_at,
        'verified_at_utc', v_now
    );

    -- Persist immutable preliminary analysis (raw OCR + structured fields for Admin)
    INSERT INTO public.payment_evidence_analyses (
        evidence_id, order_id, attempt_id, user_id, is_client_preliminary,
        source_status, source_app_package, source_signals, extracted_fields,
        missing_fields, integrity_status, integrity_findings,
        timestamp_status, timestamp_reason, order_created_at_utc,
        transaction_at_utc, evidence_submitted_at_utc, order_expires_at_utc,
        ocr_engine, risk_score, risk_classification, risk_indicators,
        preliminary_confidence, raw_ocr_text, ocr_status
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
             THEN p_preliminary_confidence ELSE 'UNCERTAIN' END,
        v_raw_ocr_text,
        v_ocr_status
    )
    RETURNING id INTO v_analysis_id;

    -- Late share_receipt after expiry without pre-expiry submission stays expired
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

    -- Compute informational review flags for Admin (NEVER auto-rejects, NEVER auto-credits)
    IF v_source_pkg IS NOT NULL THEN
        SELECT EXISTS (
            SELECT 1 FROM public.payment_app_registry r
            WHERE r.package_name = v_source_pkg AND r.is_active = true
        ) INTO v_registry_match;
    END IF;

    v_extracted_amount := CASE
        WHEN coalesce(p_extracted_fields->>'amount', '') ~ '^[0-9]+(\.[0-9]{1,2})?$'
        THEN (p_extracted_fields->>'amount')::numeric
        ELSE NULL
    END;
    v_extracted_upi := nullif(lower(btrim(coalesce(p_extracted_fields->>'beneficiary_upi_id', ''))), '');
    v_extracted_utr := nullif(upper(btrim(coalesce(
        nullif(p_extracted_fields->>'utr_number', ''),
        nullif(p_extracted_fields->>'upi_transaction_id', ''),
        v_evidence.user_utr,
        ''
    ))), '');
    v_extracted_status := upper(btrim(coalesce(p_extracted_fields->>'payment_status', '')));
    v_extracted_direction := upper(btrim(coalesce(p_extracted_fields->>'direction', '')));

    SELECT coalesce(w.wallet_status, 'active') <> 'active' INTO v_wallet_restricted
    FROM public.wallets w
    WHERE w.user_id = v_uid;
    IF coalesce(v_wallet_restricted, false) THEN
        v_review_flags := array_append(v_review_flags, 'wallet_restricted');
    END IF;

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
            v_review_flags := array_append(v_review_flags, 'duplicate_utr');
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
            v_review_flags := array_append(v_review_flags, 'duplicate_evidence_hash');
        END IF;
    END IF;

    IF v_evidence.route = 'ai_assisted_gallery' THEN
        v_review_flags := array_append(v_review_flags, 'gallery_upload');
    END IF;
    IF v_ocr_status <> 'OCR_SUCCESS' THEN
        v_review_flags := array_append(v_review_flags, 'ocr_' || lower(v_ocr_status));
    END IF;
    IF NOT v_registry_match THEN
        v_review_flags := array_append(v_review_flags, 'source_not_in_registry');
    END IF;
    IF p_source_status <> 'SOURCE_VERIFIED' THEN
        v_review_flags := array_append(v_review_flags, 'source_not_cryptographically_verified');
    END IF;
    IF v_extracted_direction <> 'OUTGOING_DEBIT' THEN
        v_review_flags := array_append(v_review_flags, 'direction_missing_or_not_debit');
    END IF;
    IF v_extracted_status <> 'SUCCESS' THEN
        v_review_flags := array_append(v_review_flags, 'payment_status_not_success');
    END IF;
    IF v_req_exact_amount AND (v_extracted_amount IS NULL OR abs(v_extracted_amount - v_order.amount) > 0.01) THEN
        v_review_flags := array_append(v_review_flags, 'amount_missing_or_mismatched');
    END IF;
    IF v_req_receiver_match THEN
        IF v_extracted_upi IS NULL OR v_extracted_upi <> lower(btrim(coalesce(v_order.upi_id_snapshot, ''))) THEN
            v_review_flags := array_append(v_review_flags, 'receiver_upi_missing_or_mismatched');
        END IF;
    END IF;
    IF v_req_utr AND (v_extracted_utr IS NULL OR char_length(v_extracted_utr) < 10) THEN
        v_review_flags := array_append(v_review_flags, 'utr_missing_or_invalid');
    END IF;
    IF v_effective_ts_status NOT IN ('MATCHED', 'WITHIN_ALLOWED_WINDOW') THEN
        v_review_flags := array_append(v_review_flags, 'timestamp_not_matched');
    END IF;
    IF p_integrity_status IN ('POTENTIAL_MODIFICATION', 'STRUCTURE_INCONSISTENT', 'DUPLICATE_EVIDENCE') THEN
        v_review_flags := array_append(v_review_flags, 'integrity_flagged');
    END IF;

    -- MANDATORY: ALWAYS route to manual review (never auto-approve, never auto-credit).
    -- Preserve 'expired' status for late Friday support investigation tickets.
    v_target_order_status := CASE
        WHEN v_evidence.route = 'ai_assisted_gallery' AND v_order.status = 'expired' THEN 'expired'
        ELSE 'manual_review_pending'
    END;

    UPDATE public.payment_orders
    SET status = v_target_order_status,
        sla_label = coalesce(sla_label, CASE WHEN v_evidence.route = 'ai_assisted_gallery' AND v_order.status = 'expired' THEN '24–48 hours' ELSE '24 hours' END),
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
        array_to_string(v_review_flags, ', '),
        jsonb_build_object(
            'review_flags', to_jsonb(v_review_flags),
            'analysis_id', v_analysis_id,
            'ocr_status', v_ocr_status,
            'source_package', v_source_pkg,
            'evidence_before_expiry', v_evidence_before_expiry,
            'tx_before_expiry', v_tx_before_expiry,
            'timestamps', v_timestamps,
            'manual_only_enforced', true
        )
    );

    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, verified_utr, note, metadata
    ) VALUES (
        v_order.id, v_uid, 'hspvrs_routed_manual_review', v_prev_status, v_target_order_status,
        v_extracted_utr, 'Queued for mandatory manual admin verification (zero auto-credit).',
        jsonb_build_object(
            'review_flags', to_jsonb(v_review_flags),
            'analysis_id', v_analysis_id,
            'ocr_status', v_ocr_status,
            'route', v_evidence.route
        )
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
                'Payment session remains expired. Your receipt and extracted text have been attached for manual admin review.'
            ELSE
                'Payment evidence submitted for manual verification. Your wallet will be credited only after authorized admin approval.'
        END
    );
END;
$$;

REVOKE ALL ON FUNCTION public.evaluate_and_finalize_payment_evidence(
    uuid, uuid, uuid, text, text, jsonb, jsonb, jsonb, text, jsonb, text, text, timestamptz, text, integer, text, jsonb, text
) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.evaluate_and_finalize_payment_evidence(
    uuid, uuid, uuid, text, text, jsonb, jsonb, jsonb, text, jsonb, text, text, timestamptz, text, integer, text, jsonb, text
) TO authenticated;

COMMIT;
