-- ============================================================================
-- H-SPVRS Final Authoritative Rules Upgrade (Additive, Non-Destructive)
--
-- Residual Risk Disclosure:
--   Receipt text, OCR output, and client-reported source signals are untrusted
--   evidence without independent bank/UPI provider confirmation. When an
--   administrator enables `auto_verification_enabled = true`, automatic credit
--   carries residual receipt-forgery risk. Default is FALSE (safe manual review).
-- ============================================================================

BEGIN;

-- 1. Correct official UPI app registry (exactly 6 official packages; remove invented com.jiopay)
DELETE FROM public.payment_app_registry
WHERE package_name = 'com.jiopay';

UPDATE public.payment_app_registry
SET display_name = 'Airtel Thanks / Payments',
    registry_version = 2,
    updated_at = now()
WHERE package_name = 'com.myairtelapp';

UPDATE public.payment_app_registry
SET display_name = 'MyJio / JioPay',
    registry_version = 2,
    updated_at = now()
WHERE package_name = 'com.jio.myjio';

UPDATE public.payment_app_registry
SET registry_version = 2,
    updated_at = now()
WHERE package_name IN (
    'in.org.npci.upiapp',
    'com.google.android.apps.nbu.paisa.user',
    'com.phonepe.app',
    'net.one97.paytm'
);

-- 2. Admin-controlled automatic verification toggle & backend rule columns on payment_config
ALTER TABLE public.payment_config
    ADD COLUMN IF NOT EXISTS auto_verification_enabled boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS require_exact_amount boolean NOT NULL DEFAULT true,
    ADD COLUMN IF NOT EXISTS require_receiver_match boolean NOT NULL DEFAULT true,
    ADD COLUMN IF NOT EXISTS require_utr boolean NOT NULL DEFAULT true,
    ADD COLUMN IF NOT EXISTS allowed_settlement_grace_seconds integer NOT NULL DEFAULT 300
        CHECK (allowed_settlement_grace_seconds BETWEEN 60 AND 1800);

-- 3. Update get_payment_entry_config() to expose non-secret automation/rule flags cleanly
CREATE OR REPLACE FUNCTION public.get_payment_entry_config()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
    v_uid uuid := (SELECT auth.uid());
    v_cfg public.payment_config;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_cfg
    FROM public.payment_config
    WHERE config_key = 'default'
    LIMIT 1;

    IF v_cfg.id IS NULL OR NOT v_cfg.is_active OR btrim(v_cfg.upi_id) = '' OR btrim(v_cfg.receiver_name) = '' THEN
        RETURN jsonb_build_object(
            'is_configured', false,
            'min_amount', 10,
            'max_amount', 10000,
            'preset_amounts', '[20, 50, 100, 200, 500, 1000]'::jsonb,
            'order_timeout_seconds', 120,
            'allowed_methods', '["bhim", "gpay", "phonepe", "paytm", "more"]'::jsonb,
            'currency', 'INR',
            'auto_verification_enabled', false,
            'allowed_settlement_grace_seconds', 300,
            'server_time', now()
        );
    END IF;

    RETURN jsonb_build_object(
        'is_configured', true,
        'min_amount', v_cfg.min_amount,
        'max_amount', v_cfg.max_amount,
        'preset_amounts', v_cfg.preset_amounts,
        'order_timeout_seconds', v_cfg.order_timeout_seconds,
        'allowed_methods', v_cfg.allowed_methods,
        'currency', 'INR',
        'auto_verification_enabled', coalesce(v_cfg.auto_verification_enabled, false),
        'allowed_settlement_grace_seconds', coalesce(v_cfg.allowed_settlement_grace_seconds, 300),
        'server_time', now()
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_payment_entry_config() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_payment_entry_config() TO authenticated;

-- 4. Update restart_payment_order() to carry forward last_upi_package (restarting NEVER requires repaying)
CREATE OR REPLACE FUNCTION public.restart_payment_order(
    p_order_id uuid,
    p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
    v_uid uuid := (SELECT auth.uid());
    v_order public.payment_orders%ROWTYPE;
    v_attempt public.payment_attempts%ROWTYPE;
    v_last_upi_package text;
    v_next_num integer;
    v_attempt_code text;
    v_expires timestamptz;
    v_idem text := nullif(btrim(coalesce(p_idempotency_key, '')), '');
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '28000';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(v_uid);

    SELECT * INTO v_order
    FROM public.payment_orders
    WHERE id = p_order_id
    FOR UPDATE;

    IF NOT FOUND OR v_order.user_id <> v_uid THEN
        RAISE EXCEPTION 'Payment order not found' USING ERRCODE = 'P0002';
    END IF;

    -- Idempotent replay on transient network retries
    IF v_idem IS NOT NULL THEN
        SELECT * INTO v_attempt
        FROM public.payment_attempts
        WHERE order_id = v_order.id AND idempotency_key = v_idem
        LIMIT 1;
        IF FOUND THEN
            SELECT pa.selected_upi_package INTO v_last_upi_package
            FROM public.payment_attempts pa
            WHERE pa.order_id = v_order.id AND pa.selected_upi_package IS NOT NULL
            ORDER BY pa.attempt_number DESC
            LIMIT 1;

            RETURN jsonb_build_object(
                'id', v_order.id,
                'order_code', v_order.order_code,
                'amount', v_order.amount,
                'currency', v_order.currency,
                'receiver_name', v_order.receiver_name_snapshot,
                'upi_id', v_order.upi_id_snapshot,
                'status', v_order.status,
                'attempt_count', v_order.attempt_count,
                'active_attempt_id', v_attempt.id,
                'active_attempt_code', v_attempt.attempt_code,
                'last_upi_package', v_last_upi_package,
                'timeout_seconds', v_order.timeout_seconds_snapshot,
                'expires_at', v_order.expires_at,
                'restarted_from_at', v_order.restarted_from_at,
                'created_at', v_order.created_at,
                'server_time', now()
            );
        END IF;
    END IF;

    IF v_order.status <> 'expired' THEN
        RAISE EXCEPTION 'Only expired payment orders can be restarted (current status: %)', v_order.status
            USING ERRCODE = '22023';
    END IF;

    -- Preserve previously used UPI package so user can jump straight to transaction history to share receipt
    SELECT pa.selected_upi_package INTO v_last_upi_package
    FROM public.payment_attempts pa
    WHERE pa.order_id = v_order.id AND pa.selected_upi_package IS NOT NULL
    ORDER BY pa.attempt_number DESC
    LIMIT 1;

    v_next_num := v_order.attempt_count + 1;
    v_attempt_code := v_order.order_code || '-A' || v_next_num::text;
    v_expires := now() + make_interval(secs => v_order.timeout_seconds_snapshot);

    UPDATE public.payment_attempts
    SET status = CASE WHEN status = 'active' THEN 'superseded' ELSE status END,
        ended_at = coalesce(ended_at, now())
    WHERE order_id = v_order.id AND status = 'active';

    INSERT INTO public.payment_attempts (
        order_id, user_id, attempt_number, attempt_code, selected_upi_package,
        status, started_at, expires_at, idempotency_key
    ) VALUES (
        v_order.id, v_uid, v_next_num, v_attempt_code, v_last_upi_package,
        'active', now(), v_expires, v_idem
    )
    RETURNING * INTO v_attempt;

    UPDATE public.payment_orders
    SET status = 'restarted',
        attempt_count = v_next_num,
        active_attempt_id = v_attempt.id,
        expires_at = v_expires,
        restarted_from_at = now(),
        updated_at = now()
    WHERE id = v_order.id
    RETURNING * INTO v_order;

    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, note, metadata
    ) VALUES (
        v_order.id, v_uid, 'order_restarted', 'expired', 'restarted',
        'User restarted expired payment submission window with preserved Order ID',
        jsonb_build_object(
            'attempt_number', v_next_num,
            'attempt_code', v_attempt_code,
            'last_upi_package', v_last_upi_package
        )
    );

    RETURN jsonb_build_object(
        'id', v_order.id,
        'order_code', v_order.order_code,
        'amount', v_order.amount,
        'currency', v_order.currency,
        'receiver_name', v_order.receiver_name_snapshot,
        'upi_id', v_order.upi_id_snapshot,
        'status', v_order.status,
        'attempt_count', v_order.attempt_count,
        'active_attempt_id', v_attempt.id,
        'active_attempt_code', v_attempt.attempt_code,
        'last_upi_package', v_last_upi_package,
        'timeout_seconds', v_order.timeout_seconds_snapshot,
        'expires_at', v_order.expires_at,
        'restarted_from_at', v_order.restarted_from_at,
        'created_at', v_order.created_at,
        'server_time', now()
    );
END;
$$;

REVOKE ALL ON FUNCTION public.restart_payment_order(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.restart_payment_order(uuid, text) TO authenticated;

-- 5. Authoritative Backend Decision & Atomic Settlement RPC
--    Implements EXACT Section 7 decision matrix:
--      - Attempt/Order EXPIRED  -> stop auto-approval, stay expired (restart required)
--      - Case A (Source mismatch / not in active registry) -> REJECTED immediately, no credit
--      - Case B (Source matched + mismatch/missing/restricted/duplicate/auto_off) -> MANUAL_REVIEW_PENDING
--      - Case C (Source matched + all rules matched + auto_on) -> atomic SUCCESSFUL wallet credit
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
    v_order public.payment_orders%ROWTYPE;
    v_attempt public.payment_attempts%ROWTYPE;
    v_evidence public.payment_evidence%ROWTYPE;
    v_cfg public.payment_config%ROWTYPE;
    v_wallet public.wallets%ROWTYPE;
    v_analysis_id uuid;
    v_tx_id uuid;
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

    -- Idempotency: if already credited/settled, return immediately without double credit
    IF v_order.status = 'credited' AND v_order.credited_transaction_id IS NOT NULL THEN
        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'decision', 'SUCCESSFUL',
            'order_status', v_order.status,
            'wallet_transaction_id', v_order.credited_transaction_id,
            'idempotent_replay', true,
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

    -- Save preliminary client analysis record (immutable audit trail)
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
        CASE WHEN p_timestamp_status IN ('MATCHED','WITHIN_ALLOWED_WINDOW','OUTSIDE_ALLOWED_WINDOW','TIMESTAMP_MISSING','TIMESTAMP_INCONSISTENT','FUTURE_TIMESTAMP','MANUAL_REVIEW')
             THEN p_timestamp_status ELSE 'TIMESTAMP_MISSING' END,
        nullif(left(btrim(coalesce(p_timestamp_reason, '')), 400), ''),
        v_order.created_at,
        p_transaction_at_utc,
        v_evidence.created_at,
        coalesce(v_attempt.expires_at, v_order.expires_at),
        nullif(left(btrim(coalesce(p_ocr_engine, 'none')), 64), ''),
        v_safe_score,
        CASE WHEN p_risk_classification IN ('LOW_RISK','MEDIUM_RISK','HIGH_RISK','CRITICAL_RISK','UNCERTAIN')
             THEN p_risk_classification ELSE 'UNCERTAIN' END,
        coalesce(p_risk_indicators, '[]'::jsonb),
        CASE WHEN p_preliminary_confidence IN ('HIGH_CONFIDENCE','MEDIUM_CONFIDENCE','LOW_CONFIDENCE','FLAGGED','UNCERTAIN')
             THEN p_preliminary_confidence ELSE 'UNCERTAIN' END
    )
    RETURNING id INTO v_analysis_id;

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

    -- Check official payment app registry
    IF v_source_pkg IS NOT NULL THEN
        SELECT EXISTS (
            SELECT 1 FROM public.payment_app_registry r
            WHERE r.package_name = v_source_pkg AND r.is_active = true
        ) INTO v_registry_match;
    END IF;

    -- ========================================================================
    -- CASE A: Source Not Matched -> Immediate REJECTED (stop detail checks)
    -- ========================================================================
    IF NOT v_registry_match
       OR p_source_status IN ('SOURCE_UNAUTHORIZED', 'SOURCE_VERIFICATION_FAILED', 'SOURCE_UNKNOWN', 'SOURCE_NOT_DETECTABLE')
    THEN
        UPDATE public.payment_orders
        SET status = 'rejected',
            rejection_reason = 'Receipt source app could not be verified against the official UPI application registry.',
            updated_at = now()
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
            jsonb_build_object('source_status', p_source_status, 'source_package', v_source_pkg, 'analysis_id', v_analysis_id)
        );

        INSERT INTO public.payment_verification_records (
            order_id, actor_user_id, action, previous_status, new_status, note, metadata
        ) VALUES (
            v_order.id, v_uid, 'hspvrs_source_rejected', v_order.status, 'rejected',
            'Rejected immediately: source application does not match official registry.',
            jsonb_build_object('source_status', p_source_status, 'source_package', v_source_pkg, 'analysis_id', v_analysis_id)
        );

        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'analysis_id', v_analysis_id,
            'decision', 'REJECTED',
            'order_status', 'rejected',
            'idempotent_replay', false,
            'message', 'Receipt rejected because it was not shared directly from a supported official UPI app.'
        );
    END IF;

    -- Expiry guard (strictly do NOT auto-route expired attempt to manual review; require Restart)
    IF v_order.status = 'expired'
       OR (v_attempt.id IS NOT NULL AND (v_attempt.status = 'expired' OR (v_attempt.status = 'active' AND v_attempt.expires_at < now())))
    THEN
        IF v_attempt.id IS NOT NULL AND v_attempt.status = 'active' AND v_attempt.expires_at < now() THEN
            UPDATE public.payment_attempts SET status = 'expired', ended_at = coalesce(ended_at, now()) WHERE id = v_attempt.id;
        END IF;
        UPDATE public.payment_orders SET status = 'expired', updated_at = now() WHERE id = v_order.id;

        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'analysis_id', v_analysis_id,
            'decision', 'EXPIRED_RESTART_REQUIRED',
            'order_status', 'expired',
            'idempotent_replay', false,
            'message', 'This payment attempt has expired. Tap Restart Payment to submit your already-completed receipt.'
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
    IF p_timestamp_status NOT IN ('MATCHED', 'WITHIN_ALLOWED_WINDOW') THEN
        v_mismatches := array_append(v_mismatches, 'timestamp_not_matched');
    END IF;
    IF p_integrity_status IN ('POTENTIAL_MODIFICATION', 'STRUCTURE_INCONSISTENT', 'DUPLICATE_EVIDENCE') THEN
        v_mismatches := array_append(v_mismatches, 'integrity_flagged');
    END IF;

    -- ========================================================================
    -- CASE B: Source Matched + Mismatch / Missing / Duplicate / Auto OFF -> MANUAL_REVIEW_PENDING
    -- ========================================================================
    IF array_length(v_mismatches, 1) IS NOT NULL THEN
        UPDATE public.payment_orders
        SET status = 'manual_review_pending',
            sla_label = coalesce(sla_label, '24 hours'),
            updated_at = now()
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
            jsonb_build_object('mismatches', to_jsonb(v_mismatches), 'analysis_id', v_analysis_id, 'source_package', v_source_pkg)
        );

        INSERT INTO public.payment_verification_records (
            order_id, actor_user_id, action, previous_status, new_status, verified_utr, note, metadata
        ) VALUES (
            v_order.id, v_uid, 'hspvrs_routed_manual_review', v_order.status, 'manual_review_pending',
            v_extracted_utr, 'Source matched; routed to manual review.',
            jsonb_build_object('mismatches', to_jsonb(v_mismatches), 'analysis_id', v_analysis_id)
        );

        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'analysis_id', v_analysis_id,
            'decision', 'MANUAL_REVIEW_PENDING',
            'order_status', 'manual_review_pending',
            'idempotent_replay', false,
            'message', 'Receipt submitted for manual verification. Your wallet will update once reviewed.'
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
        updated_at = now()
    WHERE user_id = v_uid;

    UPDATE public.payment_orders
    SET status = 'credited',
        verified_at = now(),
        credited_transaction_id = v_tx_id,
        updated_at = now()
    WHERE id = v_order.id;

    IF v_attempt.id IS NOT NULL THEN
        UPDATE public.payment_attempts
        SET status = 'completed', ended_at = coalesce(ended_at, now())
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
        v_evidence.created_at, now(), v_tx_id,
        'matched',
        jsonb_build_object('auto_verified', true, 'analysis_id', v_analysis_id, 'source_package', v_source_pkg)
    );

    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, verified_utr, note, metadata
    ) VALUES (
        v_order.id, v_uid, 'hspvrs_auto_verified_credited', v_order.status, 'credited',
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

COMMIT;
