-- ============================================================================
-- H-SPVRS Ecosystem Upgrade (Additive, Non-Destructive)
-- Adds:
--   1. public.payment_app_registry (backend-driven authorized payment apps)
--   2. public.payment_evidence_analyses (preliminary client analysis; NEVER authoritative)
--   3. public.payment_reconciliations (independent order/UTR/provider/wallet reconciliation)
--   4. public.payment_recovery_records (fraud investigation, atomic recovery & restrictions)
--   5. User-scoped RPCs (get_authorized_payment_apps, record_payment_evidence_analysis,
--      get_my_payment_reconciliations, get_my_wallet_restrictions, extended get_payment_order_details)
--   6. Staff/service-role-only atomic RPCs (reconcile_payment_order, execute_fraud_recovery)
--
-- Security invariants:
--   - Zero direct client INSERT/UPDATE/DELETE on any financial or audit table.
--   - Preliminary client analysis NEVER credits wallets or marks orders confirmed.
--   - No fabricated merchant UPI credentials or signing certificate hashes.
--   - No internal fraud scoring formulas leaked to non-staff clients.
-- ============================================================================

BEGIN;

-- 1. Backend-driven Authorized Payment App Registry
CREATE TABLE IF NOT EXISTS public.payment_app_registry (
    package_name text PRIMARY KEY,
    app_key text NOT NULL,
    display_name text NOT NULL,
    -- Nullable until official release SHA-256 certificate fingerprints are pinned by ops.
    -- Never seed placeholder or fabricated hashes.
    signing_cert_sha256 text[] NULL,
    trust_tier text NOT NULL DEFAULT 'primary'
        CHECK (trust_tier IN ('primary', 'secondary')),
    supports_share_receipt boolean NOT NULL DEFAULT true,
    is_active boolean NOT NULL DEFAULT true,
    registry_version integer NOT NULL DEFAULT 1 CHECK (registry_version >= 1),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.payment_app_registry ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS payment_app_registry_select_active ON public.payment_app_registry;
CREATE POLICY payment_app_registry_select_active
    ON public.payment_app_registry
    FOR SELECT
    TO authenticated
    USING (is_active = true OR has_console_department(ARRAY['CSD'::text, 'UTM'::text]));

-- Seed official Indian UPI package identifiers only (signing_cert_sha256 stays NULL until pinned).
INSERT INTO public.payment_app_registry (package_name, app_key, display_name, signing_cert_sha256, trust_tier, supports_share_receipt, is_active, registry_version)
VALUES
    ('in.org.npci.upiapp', 'bhim', 'BHIM', NULL, 'primary', true, true, 1),
    ('com.google.android.apps.nbu.paisa.user', 'gpay', 'Google Pay', NULL, 'primary', true, true, 1),
    ('com.phonepe.app', 'phonepe', 'PhonePe', NULL, 'primary', true, true, 1),
    ('net.one97.paytm', 'paytm', 'Paytm', NULL, 'primary', true, true, 1),
    ('com.myairtelapp', 'airtel_payments', 'Airtel Payments', NULL, 'secondary', true, true, 1),
    ('com.jio.myjio', 'jiopay', 'JioPay (MyJio)', NULL, 'secondary', true, true, 1),
    ('com.jiopay', 'jiopay_app', 'JioPay', NULL, 'secondary', true, true, 1)
ON CONFLICT (package_name) DO NOTHING;

-- 2. Preliminary Payment Evidence Analyses (separate from authoritative verification)
CREATE TABLE IF NOT EXISTS public.payment_evidence_analyses (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    evidence_id uuid NOT NULL REFERENCES public.payment_evidence(id) ON DELETE CASCADE,
    order_id uuid NOT NULL REFERENCES public.payment_orders(id) ON DELETE CASCADE,
    attempt_id uuid NULL REFERENCES public.payment_attempts(id) ON DELETE SET NULL,
    user_id uuid NOT NULL,
    is_client_preliminary boolean NOT NULL DEFAULT true,
    source_status text NOT NULL
        CHECK (source_status IN (
            'SOURCE_VERIFIED',
            'SOURCE_UNVERIFIED',
            'SOURCE_UNAUTHORIZED',
            'SOURCE_UNKNOWN',
            'SOURCE_NOT_DETECTABLE',
            'SOURCE_VERIFICATION_FAILED'
        )),
    source_app_package text NULL,
    source_signals jsonb NOT NULL DEFAULT '{}'::jsonb,
    extracted_fields jsonb NOT NULL DEFAULT '{}'::jsonb,
    missing_fields jsonb NOT NULL DEFAULT '[]'::jsonb,
    integrity_status text NOT NULL DEFAULT 'INTEGRITY_UNCERTAIN'
        CHECK (integrity_status IN (
            'INTEGRITY_NORMAL',
            'POTENTIAL_MODIFICATION',
            'STRUCTURE_INCONSISTENT',
            'DUPLICATE_EVIDENCE',
            'INTEGRITY_UNCERTAIN'
        )),
    integrity_findings jsonb NOT NULL DEFAULT '[]'::jsonb,
    timestamp_status text NOT NULL DEFAULT 'TIMESTAMP_MISSING'
        CHECK (timestamp_status IN (
            'MATCHED',
            'WITHIN_ALLOWED_WINDOW',
            'OUTSIDE_ALLOWED_WINDOW',
            'TIMESTAMP_MISSING',
            'TIMESTAMP_INCONSISTENT',
            'FUTURE_TIMESTAMP',
            'MANUAL_REVIEW'
        )),
    timestamp_reason text NULL,
    order_created_at_utc timestamptz NULL,
    transaction_at_utc timestamptz NULL,
    evidence_submitted_at_utc timestamptz NOT NULL DEFAULT now(),
    order_expires_at_utc timestamptz NULL,
    ocr_engine text NOT NULL DEFAULT 'none',
    risk_score integer NOT NULL DEFAULT 0 CHECK (risk_score >= 0 AND risk_score <= 100),
    risk_classification text NOT NULL DEFAULT 'UNCERTAIN'
        CHECK (risk_classification IN ('LOW_RISK', 'MEDIUM_RISK', 'HIGH_RISK', 'CRITICAL_RISK', 'UNCERTAIN')),
    risk_indicators jsonb NOT NULL DEFAULT '[]'::jsonb,
    preliminary_confidence text NOT NULL DEFAULT 'UNCERTAIN'
        CHECK (preliminary_confidence IN ('HIGH_CONFIDENCE', 'MEDIUM_CONFIDENCE', 'LOW_CONFIDENCE', 'FLAGGED', 'UNCERTAIN')),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_pea_order_created
    ON public.payment_evidence_analyses (order_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pea_evidence
    ON public.payment_evidence_analyses (evidence_id);
CREATE INDEX IF NOT EXISTS idx_pea_user
    ON public.payment_evidence_analyses (user_id, created_at DESC);

ALTER TABLE public.payment_evidence_analyses ENABLE ROW LEVEL SECURITY;

-- Only CSD/UTM staff can directly read raw risk scores/indicators; users get redacted summaries via RPC.
DROP POLICY IF EXISTS pea_staff_select ON public.payment_evidence_analyses;
CREATE POLICY pea_staff_select
    ON public.payment_evidence_analyses
    FOR SELECT
    TO authenticated
    USING (has_console_department(ARRAY['CSD'::text, 'UTM'::text]));

-- 3. Independent Payment Reconciliations
CREATE TABLE IF NOT EXISTS public.payment_reconciliations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NOT NULL REFERENCES public.payment_orders(id) ON DELETE RESTRICT,
    attempt_id uuid NULL REFERENCES public.payment_attempts(id) ON DELETE SET NULL,
    user_id uuid NOT NULL,
    utr_number text NULL CHECK (utr_number IS NULL OR (char_length(btrim(utr_number)) BETWEEN 6 AND 64)),
    provider_transaction_id text NULL,
    expected_amount numeric(12,2) NOT NULL CHECK (expected_amount > 0),
    confirmed_amount numeric(12,2) NULL CHECK (confirmed_amount IS NULL OR confirmed_amount > 0),
    currency text NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    beneficiary_upi text NULL,
    payment_order_created_at_utc timestamptz NOT NULL,
    payment_transaction_at_utc timestamptz NULL,
    evidence_submitted_at_utc timestamptz NULL,
    reconciled_at timestamptz NULL,
    wallet_transaction_id uuid NULL REFERENCES public.transactions(id) ON DELETE SET NULL,
    reconciliation_status text NOT NULL DEFAULT 'reconciliation_pending'
        CHECK (reconciliation_status IN (
            'reconciliation_pending',
            'matched',
            'mismatch',
            'duplicate_reference',
            'unmatched',
            'provider_confirmed',
            'provider_rejected',
            'manual_review_required',
            'reversed'
        )),
    mismatch_reason text NULL,
    metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_pr_order ON public.payment_reconciliations (order_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_pr_user ON public.payment_reconciliations (user_id, updated_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uq_pr_confirmed_utr
    ON public.payment_reconciliations (upper(btrim(utr_number)))
    WHERE utr_number IS NOT NULL
      AND reconciliation_status IN ('matched', 'provider_confirmed');

ALTER TABLE public.payment_reconciliations ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS pr_select_own_or_staff ON public.payment_reconciliations;
CREATE POLICY pr_select_own_or_staff
    ON public.payment_reconciliations
    FOR SELECT
    TO authenticated
    USING (user_id = (SELECT auth.uid()) OR has_console_department(ARRAY['CSD'::text, 'UTM'::text]));

-- 4. Fraud Investigation, Recovery & Restriction Records
CREATE TABLE IF NOT EXISTS public.payment_recovery_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NULL REFERENCES public.payment_orders(id) ON DELETE SET NULL,
    user_id uuid NOT NULL,
    original_transaction_id uuid NULL REFERENCES public.transactions(id) ON DELETE SET NULL,
    recovery_transaction_id uuid NULL REFERENCES public.transactions(id) ON DELETE SET NULL,
    recovery_status text NOT NULL
        CHECK (recovery_status IN (
            'fraud_suspected',
            'fraud_under_review',
            'fraud_confirmed',
            'fraud_not_confirmed',
            'recovery_pending',
            'recovery_completed',
            'recovery_failed',
            'account_restricted'
        )),
    idempotency_key text NOT NULL UNIQUE,
    recovery_amount numeric(12,2) NULL CHECK (recovery_amount IS NULL OR recovery_amount >= 0),
    reason text NOT NULL,
    restrict_wallet boolean NOT NULL DEFAULT false,
    actor_user_id uuid NULL,
    metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_prec_user ON public.payment_recovery_records (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_prec_order ON public.payment_recovery_records (order_id) WHERE order_id IS NOT NULL;

ALTER TABLE public.payment_recovery_records ENABLE ROW LEVEL SECURITY;

-- Only staff can read raw recovery/fraud records; users receive safe restriction summaries via RPC.
DROP POLICY IF EXISTS prec_staff_select ON public.payment_recovery_records;
CREATE POLICY prec_staff_select
    ON public.payment_recovery_records
    FOR SELECT
    TO authenticated
    USING (has_console_department(ARRAY['CSD'::text, 'UTM'::text]));

-- 5. User-facing RPC: Authorized Payment App Registry
CREATE OR REPLACE FUNCTION public.get_authorized_payment_apps()
RETURNS jsonb
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT jsonb_build_object(
        'registry_version', coalesce((SELECT max(registry_version) FROM public.payment_app_registry WHERE is_active = true), 1),
        'server_time', now(),
        'apps', coalesce((
            SELECT jsonb_agg(jsonb_build_object(
                'package_name', r.package_name,
                'app_key', r.app_key,
                'display_name', r.display_name,
                'signing_cert_sha256', coalesce(to_jsonb(r.signing_cert_sha256), '[]'::jsonb),
                'trust_tier', r.trust_tier,
                'supports_share_receipt', r.supports_share_receipt,
                'registry_version', r.registry_version
            ) ORDER BY CASE r.trust_tier WHEN 'primary' THEN 0 ELSE 1 END, r.display_name)
            FROM public.payment_app_registry r
            WHERE r.is_active = true
        ), '[]'::jsonb)
    );
$$;

REVOKE ALL ON FUNCTION public.get_authorized_payment_apps() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_authorized_payment_apps() TO authenticated;

-- 6. User-facing RPC: Record Preliminary Evidence Analysis (NEVER modifies payment/wallet status)
CREATE OR REPLACE FUNCTION public.record_payment_evidence_analysis(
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
SET search_path = public
AS $$
DECLARE
    v_uid uuid := auth.uid();
    v_order public.payment_orders%ROWTYPE;
    v_evidence public.payment_evidence%ROWTYPE;
    v_id uuid;
    v_safe_score integer := greatest(0, least(coalesce(p_risk_score, 0), 100));
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '28000';
    END IF;

    SELECT * INTO v_order
    FROM public.payment_orders
    WHERE id = p_order_id;

    IF NOT FOUND OR v_order.user_id <> v_uid THEN
        RAISE EXCEPTION 'Order not found or forbidden' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_evidence
    FROM public.payment_evidence
    WHERE id = p_evidence_id AND order_id = p_order_id AND user_id = v_uid;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Evidence record not found or forbidden' USING ERRCODE = '42501';
    END IF;

    INSERT INTO public.payment_evidence_analyses (
        evidence_id,
        order_id,
        attempt_id,
        user_id,
        is_client_preliminary,
        source_status,
        source_app_package,
        source_signals,
        extracted_fields,
        missing_fields,
        integrity_status,
        integrity_findings,
        timestamp_status,
        timestamp_reason,
        order_created_at_utc,
        transaction_at_utc,
        evidence_submitted_at_utc,
        order_expires_at_utc,
        ocr_engine,
        risk_score,
        risk_classification,
        risk_indicators,
        preliminary_confidence
    ) VALUES (
        v_evidence.id,
        v_order.id,
        p_attempt_id,
        v_uid,
        true, -- Strictly preliminary; client can never record authoritative status.
        CASE WHEN p_source_status IN ('SOURCE_VERIFIED','SOURCE_UNVERIFIED','SOURCE_UNAUTHORIZED','SOURCE_UNKNOWN','SOURCE_NOT_DETECTABLE','SOURCE_VERIFICATION_FAILED')
             THEN p_source_status ELSE 'SOURCE_UNKNOWN' END,
        nullif(left(btrim(coalesce(p_source_app_package, '')), 160), ''),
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
        v_order.expires_at,
        nullif(left(btrim(coalesce(p_ocr_engine, 'none')), 64), ''),
        v_safe_score,
        CASE WHEN p_risk_classification IN ('LOW_RISK','MEDIUM_RISK','HIGH_RISK','CRITICAL_RISK','UNCERTAIN')
             THEN p_risk_classification ELSE 'UNCERTAIN' END,
        coalesce(p_risk_indicators, '[]'::jsonb),
        CASE WHEN p_preliminary_confidence IN ('HIGH_CONFIDENCE','MEDIUM_CONFIDENCE','LOW_CONFIDENCE','FLAGGED','UNCERTAIN')
             THEN p_preliminary_confidence ELSE 'UNCERTAIN' END
    )
    RETURNING id INTO v_id;

    -- Create initial pending reconciliation record if none exists for this order yet.
    INSERT INTO public.payment_reconciliations (
        order_id,
        attempt_id,
        user_id,
        utr_number,
        expected_amount,
        currency,
        beneficiary_upi,
        payment_order_created_at_utc,
        payment_transaction_at_utc,
        evidence_submitted_at_utc,
        reconciliation_status
    )
    SELECT
        v_order.id,
        p_attempt_id,
        v_uid,
        v_evidence.user_utr,
        v_order.amount,
        v_order.currency,
        v_order.upi_id_snapshot,
        v_order.created_at,
        p_transaction_at_utc,
        v_evidence.created_at,
        'reconciliation_pending'
    WHERE NOT EXISTS (
        SELECT 1 FROM public.payment_reconciliations pr
        WHERE pr.order_id = v_order.id
    );

    RETURN jsonb_build_object(
        'analysis_id', v_id,
        'is_client_preliminary', true,
        'status', 'recorded_for_review'
    );
END;
$$;

REVOKE ALL ON FUNCTION public.record_payment_evidence_analysis(
    uuid, uuid, uuid, text, text, jsonb, jsonb, jsonb, text, jsonb, text, text, timestamptz, text, integer, text, jsonb, text
) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.record_payment_evidence_analysis(
    uuid, uuid, uuid, text, text, jsonb, jsonb, jsonb, text, jsonb, text, text, timestamptz, text, integer, text, jsonb, text
) TO authenticated;

-- 7. User-facing RPC: Reconciliation Status Sync (user-safe, no internal provider secrets)
CREATE OR REPLACE FUNCTION public.get_my_payment_reconciliations(p_limit integer DEFAULT 50)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid uuid := auth.uid();
    v_cap integer := greatest(1, least(coalesce(p_limit, 50), 100));
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '28000';
    END IF;

    RETURN coalesce((
        SELECT jsonb_agg(row_obj ORDER BY row_obj->>'updated_at' DESC)
        FROM (
            SELECT jsonb_build_object(
                'id', pr.id,
                'order_id', pr.order_id,
                'attempt_id', pr.attempt_id,
                'utr_number', pr.utr_number,
                'expected_amount', pr.expected_amount,
                'confirmed_amount', pr.confirmed_amount,
                'currency', pr.currency,
                'payment_order_created_at_utc', pr.payment_order_created_at_utc,
                'payment_transaction_at_utc', pr.payment_transaction_at_utc,
                'evidence_submitted_at_utc', pr.evidence_submitted_at_utc,
                'reconciled_at', pr.reconciled_at,
                'wallet_transaction_id', pr.wallet_transaction_id,
                'reconciliation_status', pr.reconciliation_status,
                'updated_at', pr.updated_at
            ) AS row_obj
            FROM public.payment_reconciliations pr
            WHERE pr.user_id = v_uid
            ORDER BY pr.updated_at DESC
            LIMIT v_cap
        ) s
    ), '[]'::jsonb);
END;
$$;

REVOKE ALL ON FUNCTION public.get_my_payment_reconciliations(integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_my_payment_reconciliations(integer) TO authenticated;

-- 8. User-facing RPC: Wallet Restriction & Recovery Summary (hides internal fraud rules)
CREATE OR REPLACE FUNCTION public.get_my_wallet_restrictions()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid uuid := auth.uid();
    v_wallet_status text := 'active';
    v_pending_recovery integer := 0;
    v_is_restricted boolean := false;
    v_reason text := NULL;
    v_order_ids jsonb := '[]'::jsonb;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '28000';
    END IF;

    SELECT coalesce(w.wallet_status, 'active') INTO v_wallet_status
    FROM public.wallets w
    WHERE w.user_id = v_uid;

    SELECT
        count(*) FILTER (WHERE r.recovery_status IN ('recovery_pending', 'fraud_under_review', 'account_restricted')),
        coalesce(jsonb_agg(DISTINCT r.order_id) FILTER (WHERE r.order_id IS NOT NULL AND r.recovery_status IN ('fraud_confirmed', 'recovery_pending', 'recovery_completed', 'account_restricted')), '[]'::jsonb),
        bool_or(r.restrict_wallet = true OR r.recovery_status = 'account_restricted')
    INTO v_pending_recovery, v_order_ids, v_is_restricted
    FROM public.payment_recovery_records r
    WHERE r.user_id = v_uid;

    v_is_restricted := coalesce(v_is_restricted, false) OR (coalesce(v_wallet_status, 'active') <> 'active');
    IF v_is_restricted THEN
        v_reason := 'Some wallet actions are temporarily restricted while a payment verification review is completed. Please contact Support Assistant for help.';
    ELSIF coalesce(v_pending_recovery, 0) > 0 THEN
        v_reason := 'A past payment is currently under review. Contact Support Assistant if you have questions.';
    END IF;

    RETURN jsonb_build_object(
        'is_restricted', v_is_restricted,
        'wallet_status', coalesce(v_wallet_status, 'active'),
        'restriction_reason', v_reason,
        'recovery_pending_count', coalesce(v_pending_recovery, 0),
        'affected_order_ids', coalesce(v_order_ids, '[]'::jsonb),
        'server_time', now()
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_my_wallet_restrictions() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_my_wallet_restrictions() TO authenticated;

-- 9. Extend get_payment_order_details (preserves ALL existing keys, adds reconciliation + safe status summary)
CREATE OR REPLACE FUNCTION public.get_payment_order_details(p_order_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_uid uuid := auth.uid();
    v_is_staff boolean := has_console_department(ARRAY['CSD'::text, 'UTM'::text]);
    v_order public.payment_orders%ROWTYPE;
    v_active_attempt_code text;
    v_recon jsonb;
    v_latest_analysis jsonb;
    v_wallet_restricted boolean := false;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '28000';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(v_uid);

    SELECT * INTO v_order
    FROM public.payment_orders
    WHERE id = p_order_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Order not found' USING ERRCODE = 'P0002';
    END IF;

    IF v_order.user_id <> v_uid AND NOT v_is_staff THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    IF v_order.active_attempt_id IS NOT NULL THEN
        SELECT pa.attempt_code INTO v_active_attempt_code
        FROM public.payment_attempts pa
        WHERE pa.id = v_order.active_attempt_id
        LIMIT 1;
    END IF;

    SELECT jsonb_build_object(
        'id', pr.id,
        'reconciliation_status', pr.reconciliation_status,
        'expected_amount', pr.expected_amount,
        'confirmed_amount', pr.confirmed_amount,
        'utr_number', pr.utr_number,
        'reconciled_at', pr.reconciled_at,
        'wallet_transaction_id', pr.wallet_transaction_id,
        'updated_at', pr.updated_at
    ) INTO v_recon
    FROM public.payment_reconciliations pr
    WHERE pr.order_id = v_order.id
    ORDER BY pr.updated_at DESC
    LIMIT 1;

    -- User-safe summary (never returns internal risk score, indicators, or detection formulas to non-staff).
    SELECT jsonb_build_object(
        'id', pea.id,
        'source_status', pea.source_status,
        'timestamp_status', pea.timestamp_status,
        'integrity_status', CASE WHEN v_is_staff THEN pea.integrity_status ELSE NULL END,
        'is_client_preliminary', pea.is_client_preliminary,
        'ocr_engine', pea.ocr_engine,
        'created_at', pea.created_at
    ) INTO v_latest_analysis
    FROM public.payment_evidence_analyses pea
    WHERE pea.order_id = v_order.id
    ORDER BY pea.created_at DESC
    LIMIT 1;

    SELECT coalesce(w.wallet_status, 'active') <> 'active' INTO v_wallet_restricted
    FROM public.wallets w
    WHERE w.user_id = v_order.user_id;

    RETURN jsonb_build_object(
        'id', v_order.id,
        'order_code', v_order.order_code,
        'amount', v_order.amount,
        'currency', v_order.currency,
        'receiver_name', v_order.receiver_name_snapshot,
        'upi_id', CASE WHEN v_order.status IN ('active', 'restarted') OR v_is_staff THEN v_order.upi_id_snapshot ELSE NULL END,
        'status', v_order.status,
        'attempt_count', v_order.attempt_count,
        'active_attempt_id', v_order.active_attempt_id,
        'active_attempt_code', v_active_attempt_code,
        'timeout_seconds', v_order.timeout_seconds_snapshot,
        'expires_at', v_order.expires_at,
        'restarted_from_at', v_order.restarted_from_at,
        'sla_label', v_order.sla_label,
        'rejection_reason', v_order.rejection_reason,
        'verified_at', v_order.verified_at,
        'credited_transaction_id', v_order.credited_transaction_id,
        'support_ticket_id', v_order.support_ticket_id,
        'created_at', v_order.created_at,
        'updated_at', v_order.updated_at,
        'server_time', now(),
        'reconciliation', v_recon,
        'latest_analysis_summary', v_latest_analysis,
        'wallet_restricted', coalesce(v_wallet_restricted, false),
        'attempts', coalesce((
            SELECT jsonb_agg(jsonb_build_object(
                'id', pa.id,
                'attempt_number', pa.attempt_number,
                'attempt_code', pa.attempt_code,
                'selected_upi_package', pa.selected_upi_package,
                'status', pa.status,
                'started_at', pa.started_at,
                'expires_at', pa.expires_at,
                'ended_at', pa.ended_at
            ) ORDER BY pa.attempt_number DESC)
            FROM public.payment_attempts pa
            WHERE pa.order_id = v_order.id
        ), '[]'::jsonb),
        'evidence', coalesce((
            SELECT jsonb_agg(jsonb_build_object(
                'id', pe.id,
                'attempt_id', pe.attempt_id,
                'route', pe.route,
                'mime_type', pe.mime_type,
                'size_bytes', pe.size_bytes,
                'user_utr', pe.user_utr,
                'user_message', pe.user_message,
                'has_file', (pe.storage_path IS NOT NULL),
                'storage_path', CASE WHEN v_is_staff OR pe.user_id = v_uid THEN pe.storage_path ELSE NULL END,
                'created_at', pe.created_at
            ) ORDER BY pe.created_at DESC)
            FROM public.payment_evidence pe
            WHERE pe.order_id = v_order.id
        ), '[]'::jsonb)
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_payment_order_details(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_payment_order_details(uuid) TO authenticated;

-- 10. Staff/Service-role-only Atomic Reconciliation RPC (NEVER callable by regular users)
CREATE OR REPLACE FUNCTION public.reconcile_payment_order(
    p_order_id uuid,
    p_provider_transaction_id text,
    p_utr_number text,
    p_confirmed_amount numeric,
    p_beneficiary_upi text,
    p_provider_confirmed boolean,
    p_payment_transaction_at_utc timestamptz DEFAULT NULL,
    p_note text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_actor uuid := auth.uid();
    v_is_service boolean := (current_setting('role', true) = 'service_role');
    v_is_staff boolean := has_console_department(ARRAY['CSD'::text, 'UTM'::text]);
    v_order public.payment_orders%ROWTYPE;
    v_wallet public.wallets%ROWTYPE;
    v_clean_utr text := nullif(upper(btrim(coalesce(p_utr_number, ''))), '');
    v_dup_exists boolean := false;
    v_tx_id uuid;
    v_recon_status text;
BEGIN
    IF NOT v_is_service AND NOT v_is_staff THEN
        RAISE EXCEPTION 'Forbidden: server/finance authority required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_order
    FROM public.payment_orders
    WHERE id = p_order_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Order not found' USING ERRCODE = 'P0002';
    END IF;

    -- Idempotency: if already credited & reconciled, return existing result safely.
    IF v_order.status = 'credited' AND v_order.credited_transaction_id IS NOT NULL THEN
        RETURN jsonb_build_object(
            'order_id', v_order.id,
            'reconciliation_status', 'provider_confirmed',
            'wallet_transaction_id', v_order.credited_transaction_id,
            'idempotent_replay', true
        );
    END IF;

    IF NOT p_provider_confirmed THEN
        v_recon_status := 'provider_rejected';
        UPDATE public.payment_reconciliations
        SET reconciliation_status = v_recon_status,
            mismatch_reason = left(coalesce(p_note, 'Provider did not confirm payment'), 400),
            updated_at = now()
        WHERE order_id = v_order.id;

        IF NOT FOUND THEN
            INSERT INTO public.payment_reconciliations (
                order_id, user_id, utr_number, provider_transaction_id, expected_amount,
                currency, beneficiary_upi, payment_order_created_at_utc, payment_transaction_at_utc,
                reconciliation_status, mismatch_reason
            ) VALUES (
                v_order.id, v_order.user_id, v_clean_utr, nullif(btrim(p_provider_transaction_id), ''),
                v_order.amount, v_order.currency, p_beneficiary_upi, v_order.created_at,
                p_payment_transaction_at_utc, v_recon_status, left(coalesce(p_note, 'Provider did not confirm payment'), 400)
            );
        END IF;

        RETURN jsonb_build_object('order_id', v_order.id, 'reconciliation_status', v_recon_status);
    END IF;

    -- Strict amount & beneficiary checks
    IF p_confirmed_amount IS NULL OR abs(p_confirmed_amount - v_order.amount) > 0.01 THEN
        INSERT INTO public.payment_reconciliations (
            order_id, user_id, utr_number, provider_transaction_id, expected_amount, confirmed_amount,
            currency, beneficiary_upi, payment_order_created_at_utc, payment_transaction_at_utc,
            reconciliation_status, mismatch_reason
        ) VALUES (
            v_order.id, v_order.user_id, v_clean_utr, nullif(btrim(p_provider_transaction_id), ''),
            v_order.amount, p_confirmed_amount, v_order.currency, p_beneficiary_upi, v_order.created_at,
            p_payment_transaction_at_utc, 'mismatch', 'Confirmed amount does not match expected order amount'
        );
        RETURN jsonb_build_object('order_id', v_order.id, 'reconciliation_status', 'mismatch');
    END IF;

    IF v_clean_utr IS NOT NULL THEN
        SELECT EXISTS (
            SELECT 1 FROM public.payment_reconciliations pr
            WHERE upper(btrim(pr.utr_number)) = v_clean_utr
              AND pr.order_id <> v_order.id
              AND pr.reconciliation_status IN ('matched', 'provider_confirmed')
        ) INTO v_dup_exists;

        IF v_dup_exists THEN
            INSERT INTO public.payment_reconciliations (
                order_id, user_id, utr_number, provider_transaction_id, expected_amount, confirmed_amount,
                currency, beneficiary_upi, payment_order_created_at_utc, payment_transaction_at_utc,
                reconciliation_status, mismatch_reason
            ) VALUES (
                v_order.id, v_order.user_id, v_clean_utr, nullif(btrim(p_provider_transaction_id), ''),
                v_order.amount, p_confirmed_amount, v_order.currency, p_beneficiary_upi, v_order.created_at,
                p_payment_transaction_at_utc, 'duplicate_reference', 'UTR already reconciled with another order'
            );
            RETURN jsonb_build_object('order_id', v_order.id, 'reconciliation_status', 'duplicate_reference');
        END IF;
    END IF;

    -- Lock wallet & execute atomic credit once
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_order.user_id FOR UPDATE;
    IF NOT FOUND THEN
        INSERT INTO public.wallets (user_id, deposit_balance, winning_balance, currency, wallet_status)
        VALUES (v_order.user_id, 0.00, 0.00, 'INR', 'active')
        RETURNING * INTO v_wallet;
    END IF;

    INSERT INTO public.transactions (
        user_id, type, status, amount, currency, direction, title,
        reference_id, payment_reference, reference_type, description,
        balance_before, balance_after
    ) VALUES (
        v_order.user_id, 'deposit', 'success', v_order.amount, 'INR', 'CREDIT',
        'Wallet Deposit (' || v_order.order_code || ')',
        v_order.order_code, v_clean_utr, 'payment_order',
        'Reconciled via provider confirmation',
        v_wallet.deposit_balance,
        v_wallet.deposit_balance + v_order.amount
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

    UPDATE public.payment_reconciliations
    SET utr_number = coalesce(v_clean_utr, utr_number),
        provider_transaction_id = nullif(btrim(p_provider_transaction_id), ''),
        confirmed_amount = p_confirmed_amount,
        beneficiary_upi = coalesce(p_beneficiary_upi, beneficiary_upi),
        payment_transaction_at_utc = coalesce(p_payment_transaction_at_utc, payment_transaction_at_utc),
        reconciled_at = now(),
        wallet_transaction_id = v_tx_id,
        reconciliation_status = 'provider_confirmed',
        updated_at = now()
    WHERE order_id = v_order.id;

    IF NOT FOUND THEN
        INSERT INTO public.payment_reconciliations (
            order_id, user_id, utr_number, provider_transaction_id, expected_amount, confirmed_amount,
            currency, beneficiary_upi, payment_order_created_at_utc, payment_transaction_at_utc,
            reconciled_at, wallet_transaction_id, reconciliation_status
        ) VALUES (
            v_order.id, v_order.user_id, v_clean_utr, nullif(btrim(p_provider_transaction_id), ''),
            v_order.amount, p_confirmed_amount, v_order.currency, p_beneficiary_upi, v_order.created_at,
            p_payment_transaction_at_utc, now(), v_tx_id, 'provider_confirmed'
        );
    END IF;

    IF v_actor IS NOT NULL THEN
        INSERT INTO public.payment_verification_records (
            order_id, actor_user_id, action, previous_status, new_status, verified_utr, note, metadata
        ) VALUES (
            v_order.id, v_actor, 'reconcile_provider_confirmed', v_order.status, 'credited',
            v_clean_utr, p_note, jsonb_build_object('wallet_tx_id', v_tx_id, 'provider_tx_id', p_provider_transaction_id)
        );
    END IF;

    RETURN jsonb_build_object(
        'order_id', v_order.id,
        'reconciliation_status', 'provider_confirmed',
        'wallet_transaction_id', v_tx_id
    );
END;
$$;

REVOKE ALL ON FUNCTION public.reconcile_payment_order(uuid, text, text, numeric, text, boolean, timestamptz, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.reconcile_payment_order(uuid, text, text, numeric, text, boolean, timestamptz, text) TO service_role;

-- 11. Staff/Service-role-only Atomic Fraud Recovery & Restriction RPC
CREATE OR REPLACE FUNCTION public.execute_fraud_recovery(
    p_user_id uuid,
    p_order_id uuid,
    p_original_transaction_id uuid,
    p_idempotency_key text,
    p_recovery_amount numeric,
    p_reason text,
    p_restrict_wallet boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_actor uuid := auth.uid();
    v_is_service boolean := (current_setting('role', true) = 'service_role');
    v_is_staff boolean := has_console_department(ARRAY['CSD'::text, 'UTM'::text]);
    v_existing public.payment_recovery_records%ROWTYPE;
    v_wallet public.wallets%ROWTYPE;
    v_recovery_tx_id uuid := NULL;
    v_status text := 'recovery_pending';
    v_deduct numeric(12,2) := greatest(coalesce(p_recovery_amount, 0), 0);
BEGIN
    IF NOT v_is_service AND NOT v_is_staff THEN
        RAISE EXCEPTION 'Forbidden: server/finance authority required' USING ERRCODE = '42501';
    END IF;

    IF p_idempotency_key IS NULL OR char_length(btrim(p_idempotency_key)) < 6 THEN
        RAISE EXCEPTION 'Valid idempotency key required' USING ERRCODE = '22023';
    END IF;

    -- Idempotent replay protection
    SELECT * INTO v_existing
    FROM public.payment_recovery_records
    WHERE idempotency_key = btrim(p_idempotency_key);

    IF FOUND THEN
        RETURN jsonb_build_object(
            'recovery_id', v_existing.id,
            'recovery_status', v_existing.recovery_status,
            'recovery_transaction_id', v_existing.recovery_transaction_id,
            'idempotent_replay', true
        );
    END IF;

    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = p_user_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Wallet not found' USING ERRCODE = 'P0002';
    END IF;

    IF v_deduct > 0 THEN
        -- Never silently drive a balance negative.
        IF v_wallet.deposit_balance >= v_deduct THEN
            INSERT INTO public.transactions (
                user_id, type, status, amount, currency, direction, title,
                reference_id, reference_type, description,
                balance_before, balance_after
            ) VALUES (
                p_user_id, 'adjustment', 'success', v_deduct, 'INR', 'DEBIT',
                'Confirmed Payment Reversal',
                'REV-' || left(btrim(p_idempotency_key), 24),
                'fraud_recovery',
                left(btrim(coalesce(p_reason, 'Confirmed payment reversal')), 400),
                v_wallet.deposit_balance,
                v_wallet.deposit_balance - v_deduct
            )
            RETURNING id INTO v_recovery_tx_id;

            UPDATE public.wallets
            SET deposit_balance = deposit_balance - v_deduct,
                wallet_status = CASE WHEN p_restrict_wallet THEN 'frozen' ELSE wallet_status END,
                updated_at = now()
            WHERE user_id = p_user_id;

            v_status := 'recovery_completed';
        ELSE
            -- Insufficient balance: hold recovery pending and optionally restrict wallet for manual resolution.
            v_status := 'recovery_pending';
            IF p_restrict_wallet THEN
                UPDATE public.wallets
                SET wallet_status = 'frozen', updated_at = now()
                WHERE user_id = p_user_id;
            END IF;
        END IF;
    ELSIF p_restrict_wallet THEN
        UPDATE public.wallets
        SET wallet_status = 'frozen', updated_at = now()
        WHERE user_id = p_user_id;
        v_status := 'account_restricted';
    END IF;

    INSERT INTO public.payment_recovery_records (
        order_id, user_id, original_transaction_id, recovery_transaction_id,
        recovery_status, idempotency_key, recovery_amount, reason,
        restrict_wallet, actor_user_id
    ) VALUES (
        p_order_id, p_user_id, p_original_transaction_id, v_recovery_tx_id,
        v_status, btrim(p_idempotency_key), v_deduct,
        left(btrim(coalesce(p_reason, 'Confirmed fraud recovery')), 500),
        coalesce(p_restrict_wallet, false), v_actor
    )
    RETURNING * INTO v_existing;

    IF p_order_id IS NOT NULL THEN
        UPDATE public.payment_reconciliations
        SET reconciliation_status = 'reversed',
            mismatch_reason = left(coalesce(p_reason, 'Reversed after review'), 400),
            updated_at = now()
        WHERE order_id = p_order_id;
    END IF;

    RETURN jsonb_build_object(
        'recovery_id', v_existing.id,
        'recovery_status', v_existing.recovery_status,
        'recovery_transaction_id', v_existing.recovery_transaction_id,
        'idempotent_replay', false
    );
END;
$$;

REVOKE ALL ON FUNCTION public.execute_fraud_recovery(uuid, uuid, uuid, text, numeric, text, boolean) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.execute_fraud_recovery(uuid, uuid, uuid, text, numeric, text, boolean) TO service_role;

COMMIT;
