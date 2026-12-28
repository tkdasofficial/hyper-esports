-- =============================================================================
-- Hyper eSports: H-SPVRS (Payment Verification & Recovery) & Support Assistant
-- Project: mkestgzcyybofaxwcteh
-- Additive, non-destructive migration. Reuses existing wallets, transactions,
-- payment_transactions, notifications, support_tickets, faqs, ai_support_*
-- and console_audit_logs tables.
-- =============================================================================

BEGIN;

-- -----------------------------------------------------------------------------
-- 1. Private Storage Buckets: payment-evidence & support-attachments
-- -----------------------------------------------------------------------------
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'payment-evidence',
    'payment-evidence',
    false,
    5242880,
    ARRAY['image/jpeg', 'image/png', 'image/webp', 'application/pdf']
)
ON CONFLICT (id) DO UPDATE
SET
    public = false,
    file_size_limit = 5242880,
    allowed_mime_types = ARRAY['image/jpeg', 'image/png', 'image/webp', 'application/pdf'];

INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'support-attachments',
    'support-attachments',
    false,
    1048576,
    ARRAY['image/jpeg', 'image/png']
)
ON CONFLICT (id) DO UPDATE
SET
    public = false,
    file_size_limit = 1048576,
    allowed_mime_types = ARRAY['image/jpeg', 'image/png'];

DROP POLICY IF EXISTS payment_evidence_owner_insert ON storage.objects;
CREATE POLICY payment_evidence_owner_insert ON storage.objects
    FOR INSERT TO authenticated
    WITH CHECK (
        bucket_id = 'payment-evidence'
        AND (storage.foldername(name))[1] = (select auth.uid())::text
    );

DROP POLICY IF EXISTS payment_evidence_owner_or_staff_select ON storage.objects;
CREATE POLICY payment_evidence_owner_or_staff_select ON storage.objects
    FOR SELECT TO authenticated
    USING (
        bucket_id = 'payment-evidence'
        AND (
            (storage.foldername(name))[1] = (select auth.uid())::text
            OR public.has_console_department(ARRAY['CSD', 'UTM'])
        )
    );

DROP POLICY IF EXISTS support_attachments_owner_insert ON storage.objects;
CREATE POLICY support_attachments_owner_insert ON storage.objects
    FOR INSERT TO authenticated
    WITH CHECK (
        bucket_id = 'support-attachments'
        AND (storage.foldername(name))[1] = (select auth.uid())::text
    );

DROP POLICY IF EXISTS support_attachments_owner_or_staff_select ON storage.objects;
CREATE POLICY support_attachments_owner_or_staff_select ON storage.objects
    FOR SELECT TO authenticated
    USING (
        bucket_id = 'support-attachments'
        AND (
            (storage.foldername(name))[1] = (select auth.uid())::text
            OR public.has_console_department(ARRAY['CSD', 'UTM'])
        )
    );

-- -----------------------------------------------------------------------------
-- 2. Dynamic Payment Config (Console-managed; zero hardcoded receiver details)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.payment_config (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    config_key text NOT NULL UNIQUE DEFAULT 'default',
    receiver_name text NOT NULL DEFAULT '',
    upi_id text NOT NULL DEFAULT '',
    receiver_number text,
    min_amount numeric(12,2) NOT NULL DEFAULT 10.00 CHECK (min_amount >= 1),
    max_amount numeric(12,2) NOT NULL DEFAULT 10000.00 CHECK (max_amount >= min_amount),
    preset_amounts jsonb NOT NULL DEFAULT '[20, 50, 100, 200, 500, 1000]'::jsonb,
    order_timeout_seconds integer NOT NULL DEFAULT 120 CHECK (order_timeout_seconds BETWEEN 60 AND 900),
    allowed_methods jsonb NOT NULL DEFAULT '["bhim", "gpay", "phonepe", "paytm", "more"]'::jsonb,
    is_active boolean NOT NULL DEFAULT false,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.payment_config ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.payment_config FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.payment_config TO authenticated;

DROP POLICY IF EXISTS payment_config_staff_select ON public.payment_config;
CREATE POLICY payment_config_staff_select ON public.payment_config
    FOR SELECT TO authenticated
    USING (public.has_console_department(ARRAY['CSD', 'UTM']));

DROP TRIGGER IF EXISTS trg_payment_config_touch_updated_at ON public.payment_config;
CREATE TRIGGER trg_payment_config_touch_updated_at
    BEFORE UPDATE ON public.payment_config
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

-- -----------------------------------------------------------------------------
-- 3. Payment Orders (Immutable Receiver Snapshot + Strict State Machine)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.payment_orders (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_code text NOT NULL UNIQUE,
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
    amount numeric(12,2) NOT NULL CHECK (amount > 0),
    currency text NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    receiver_name_snapshot text NOT NULL,
    upi_id_snapshot text NOT NULL,
    receiver_number_snapshot text,
    timeout_seconds_snapshot integer NOT NULL DEFAULT 120 CHECK (timeout_seconds_snapshot BETWEEN 60 AND 900),
    status text NOT NULL DEFAULT 'active' CHECK (status IN (
        'created',
        'active',
        'expired',
        'restarted',
        'evidence_submitted',
        'manual_review_pending',
        'under_review',
        'verified',
        'rejected',
        'cancelled',
        'credited'
    )),
    attempt_count integer NOT NULL DEFAULT 1 CHECK (attempt_count >= 1),
    active_attempt_id uuid,
    expires_at timestamptz NOT NULL,
    restarted_from_at timestamptz,
    idempotency_key text UNIQUE,
    sla_label text,
    rejection_reason text,
    verified_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    verified_at timestamptz,
    credited_transaction_id uuid REFERENCES public.transactions(id) ON DELETE SET NULL,
    payment_transaction_id uuid REFERENCES public.payment_transactions(id) ON DELETE SET NULL,
    support_ticket_id uuid REFERENCES public.support_tickets(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_payment_orders_user_created ON public.payment_orders (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_orders_status ON public.payment_orders (status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_orders_expires ON public.payment_orders (expires_at) WHERE status IN ('active', 'restarted');

ALTER TABLE public.payment_orders ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.payment_orders FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.payment_orders FROM authenticated;
GRANT SELECT ON TABLE public.payment_orders TO authenticated;

DROP POLICY IF EXISTS payment_orders_select_own_or_staff ON public.payment_orders;
CREATE POLICY payment_orders_select_own_or_staff ON public.payment_orders
    FOR SELECT TO authenticated
    USING (
        user_id = (select auth.uid())
        OR public.has_console_department(ARRAY['CSD', 'UTM'])
    );

DROP TRIGGER IF EXISTS trg_payment_orders_touch_updated_at ON public.payment_orders;
CREATE TRIGGER trg_payment_orders_touch_updated_at
    BEFORE UPDATE ON public.payment_orders
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

-- -----------------------------------------------------------------------------
-- 4. Payment Attempts (Preserves every payment launch & restart history)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.payment_attempts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NOT NULL REFERENCES public.payment_orders(id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    attempt_number integer NOT NULL CHECK (attempt_number >= 1),
    attempt_code text NOT NULL UNIQUE,
    selected_upi_package text,
    status text NOT NULL DEFAULT 'active' CHECK (status IN (
        'active', 'expired', 'superseded', 'evidence_submitted', 'completed', 'cancelled'
    )),
    started_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL,
    ended_at timestamptz,
    idempotency_key text UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_payment_attempts_order_num
    ON public.payment_attempts (order_id, attempt_number);
CREATE INDEX IF NOT EXISTS idx_payment_attempts_user ON public.payment_attempts (user_id, created_at DESC);

ALTER TABLE public.payment_attempts ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.payment_attempts FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.payment_attempts FROM authenticated;
GRANT SELECT ON TABLE public.payment_attempts TO authenticated;

DROP POLICY IF EXISTS payment_attempts_select_own_or_staff ON public.payment_attempts;
CREATE POLICY payment_attempts_select_own_or_staff ON public.payment_attempts
    FOR SELECT TO authenticated
    USING (
        user_id = (select auth.uid())
        OR public.has_console_department(ARRAY['CSD', 'UTM'])
    );

-- -----------------------------------------------------------------------------
-- 5. Payment Evidence (Share Receiver & AI-Assisted Gallery Uploads)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.payment_evidence (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NOT NULL REFERENCES public.payment_orders(id) ON DELETE CASCADE,
    attempt_id uuid REFERENCES public.payment_attempts(id) ON DELETE SET NULL,
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    route text NOT NULL CHECK (route IN ('share_receipt', 'ai_assisted_gallery')),
    storage_path text,
    mime_type text,
    size_bytes integer CHECK (size_bytes IS NULL OR size_bytes BETWEEN 1 AND 5242880),
    sha256_hash text,
    text_payload text CHECK (text_payload IS NULL OR char_length(text_payload) <= 2000),
    user_utr text CHECK (user_utr IS NULL OR char_length(btrim(user_utr)) BETWEEN 6 AND 64),
    user_message text CHECK (user_message IS NULL OR char_length(user_message) <= 1000),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_payment_evidence_order ON public.payment_evidence (order_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_evidence_user ON public.payment_evidence (user_id, created_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS idx_payment_evidence_unique_utr
    ON public.payment_evidence (upper(btrim(user_utr)))
    WHERE user_utr IS NOT NULL AND btrim(user_utr) <> '';
CREATE UNIQUE INDEX IF NOT EXISTS idx_payment_evidence_order_hash
    ON public.payment_evidence (order_id, sha256_hash)
    WHERE sha256_hash IS NOT NULL AND btrim(sha256_hash) <> '';

ALTER TABLE public.payment_evidence ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.payment_evidence FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.payment_evidence FROM authenticated;
GRANT SELECT ON TABLE public.payment_evidence TO authenticated;

DROP POLICY IF EXISTS payment_evidence_select_own_or_staff ON public.payment_evidence;
CREATE POLICY payment_evidence_select_own_or_staff ON public.payment_evidence
    FOR SELECT TO authenticated
    USING (
        user_id = (select auth.uid())
        OR public.has_console_department(ARRAY['CSD', 'UTM'])
    );

-- -----------------------------------------------------------------------------
-- 6. Payment Verification Records (Append-only Audit Trail)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.payment_verification_records (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id uuid NOT NULL REFERENCES public.payment_orders(id) ON DELETE RESTRICT,
    actor_user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE RESTRICT,
    action text NOT NULL CHECK (action IN ('order_created', 'order_restarted', 'evidence_submitted', 'review_started', 'approved_credited', 'rejected', 'expired')),
    previous_status text,
    new_status text NOT NULL,
    verified_utr text,
    note text,
    metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_pvr_order ON public.payment_verification_records (order_id, created_at DESC);

ALTER TABLE public.payment_verification_records ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.payment_verification_records FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.payment_verification_records TO authenticated;

DROP POLICY IF EXISTS pvr_staff_select ON public.payment_verification_records;
CREATE POLICY pvr_staff_select ON public.payment_verification_records
    FOR SELECT TO authenticated
    USING (public.has_console_department(ARRAY['CSD', 'UTM']));

-- -----------------------------------------------------------------------------
-- 7. Support Channels (Dynamic — Zero Hardcoded Contacts)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.support_channels (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    channel_key text NOT NULL UNIQUE,
    label text NOT NULL,
    channel_type text NOT NULL CHECK (channel_type IN ('email', 'whatsapp', 'url', 'phone', 'instructions')),
    value text NOT NULL,
    is_active boolean NOT NULL DEFAULT true,
    sort_order integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.support_channels ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.support_channels FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.support_channels FROM authenticated;
GRANT SELECT ON TABLE public.support_channels TO authenticated;

DROP POLICY IF EXISTS support_channels_select ON public.support_channels;
CREATE POLICY support_channels_select ON public.support_channels
    FOR SELECT TO authenticated
    USING (is_active = true OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_support_channels_touch_updated_at ON public.support_channels;
CREATE TRIGGER trg_support_channels_touch_updated_at
    BEFORE UPDATE ON public.support_channels
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

-- -----------------------------------------------------------------------------
-- 8. Backend Support Assistant Knowledge Rules (Keyword & Help-Text-Line Engine)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.support_kb_rules (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    rule_key text NOT NULL UNIQUE,
    topic text NOT NULL,
    keywords text[] NOT NULL DEFAULT '{}'::text[],
    help_lines text[] NOT NULL DEFAULT '{}'::text[],
    reply_template text NOT NULL,
    quick_suggestions text[] NOT NULL DEFAULT '{}'::text[],
    trigger_form_type text NOT NULL DEFAULT 'none' CHECK (
        trigger_form_type IN ('none', 'support_ticket', 'bug_report', 'payment_evidence_review')
    ),
    priority integer NOT NULL DEFAULT 10,
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.support_kb_rules ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.support_kb_rules FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.support_kb_rules FROM authenticated;
GRANT SELECT ON TABLE public.support_kb_rules TO authenticated;

DROP POLICY IF EXISTS support_kb_rules_select ON public.support_kb_rules;
CREATE POLICY support_kb_rules_select ON public.support_kb_rules
    FOR SELECT TO authenticated
    USING (is_active = true OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_support_kb_rules_touch_updated_at ON public.support_kb_rules;
CREATE TRIGGER trg_support_kb_rules_touch_updated_at
    BEFORE UPDATE ON public.support_kb_rules
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

-- Seed backend keyword & help-text-line rules (no real AI API, no fake contacts)
INSERT INTO public.support_kb_rules (rule_key, topic, keywords, help_lines, reply_template, quick_suggestions, trigger_form_type, priority)
VALUES
(
    'payment_evidence_review',
    'Payment Proof & Manual Review',
    ARRAY['proof', 'receipt', 'screenshot', 'evidence', 'cannot share', 'cant share', 'expired payment', 'paid but expired', 'money deducted', 'amount deducted', 'not credited', 'deposit missing', 'submit proof', 'upload receipt'],
    ARRAY[
        'If your UPI app supports sharing receipts, open your expired order in Wallet → Transaction History → Submit Payment Evidence and share directly into Hyper eSports.',
        'If your UPI app does not allow sharing receipts, use the Payment Evidence form below to pick your eligible expired order and attach your receipt image.',
        'All manual reviews are verified by an authorized admin within 24–48 hours before any wallet credit is issued.'
    ],
    'If you paid on an order that has expired and money was deducted, I can help you submit it for manual admin verification.' || E'\n\n' ||
    '• Preferred method: Share the payment receipt directly from your UPI app to Hyper eSports.' || E'\n' ||
    '• Assisted method: Use the form below to select your eligible expired order and attach proof.' || E'\n' ||
    '• Note: Wallet balance is credited only after authorized manual verification (24–48 hrs SLA).',
    ARRAY['Restart expired payment', 'How long does verification take?', 'Contact human support'],
    'payment_evidence_review',
    100
),
(
    'expired_order_restart',
    'Restart Expired Payment',
    ARRAY['restart', 'retry payment', 'timer expired', '2 min', 'two minutes', 'expired', 'timeout'],
    ARRAY[
        'Open Wallet → tap the expired transaction → select Restart Payment to start a fresh 2-minute attempt on the same Order ID.',
        'If you already paid on that expired order, do NOT pay again—submit payment evidence instead.'
    ],
    'When a payment order timer expires before you pay:' || E'\n\n' ||
    '1. If you have NOT paid: Open Wallet → Transaction Details → tap "Restart Payment" to generate a fresh 2-minute window on the same Order ID.' || E'\n' ||
    '2. If you ALREADY paid: Do NOT pay again. Submit your payment receipt for manual verification so our team can verify and credit your wallet.',
    ARRAY['Submit payment evidence', 'Payment not credited', 'Wallet balance'],
    'none',
    85
),
(
    'wallet_deposit',
    'Wallet & Deposits',
    ARRAY['wallet', 'deposit', 'add money', 'add funds', 'upi', 'qr', 'balance', 'bhim', 'gpay', 'google pay', 'phonepe', 'paytm'],
    ARRAY[
        'Add Funds lets you pick an amount, create a locked payment order with a dynamic QR and 2-minute timer, and pay using BHIM, Google Pay, PhonePe, Paytm, or another UPI app.',
        'After paying, share the receipt back to Hyper eSports from your UPI app. Credits occur only after manual verification.'
    ],
    'Your current wallet balance is ₹{{wallet_total}} (Deposit: ₹{{wallet_deposit}} · Winnings: ₹{{wallet_winning}}).' || E'\n\n' ||
    'To add money securely:' || E'\n' ||
    '• Go to Wallet → Add Funds → pick an amount → Continue.' || E'\n' ||
    '• Pay using the dynamic QR or your installed UPI app before the 2-minute timer ends.' || E'\n' ||
    '• Share the receipt back to Hyper eSports for manual verification.' || E'\n\n' ||
    'Pending/Expired orders: {{order_summary}}',
    ARRAY['Payment not credited', 'Restart expired payment', 'Withdraw winnings'],
    'none',
    80
),
(
    'withdrawal',
    'Withdrawals',
    ARRAY['withdraw', 'withdrawal', 'payout', 'cashout', 'winning balance', 'bank', 'redeem'],
    ARRAY[
        'Only your Winnings balance is eligible for withdrawal.',
        'Submit a withdrawal request from Wallet → Withdraw with your payout note/UPI handle for manual review.'
    ],
    'Your current Winnings balance available for withdrawal is ₹{{wallet_winning}}.' || E'\n\n' ||
    '• Deposit balance can only be used for tournament entry fees.' || E'\n' ||
    '• Winnings can be withdrawn from Wallet → Withdraw with your UPI details.' || E'\n' ||
    '• Payouts are reviewed manually before transfer.',
    ARRAY['Wallet balance', 'Contact human support'],
    'none',
    75
),
(
    'bug_report',
    'Report a Bug',
    ARRAY['bug', 'crash', 'freeze', 'glitch', 'broken', 'not working', 'error', 'black screen', 'lag', 'stuck', 'issue report'],
    ARRAY[
        'Use the Bug icon in the top bar or the Bug Report form below to report app glitches, crashes, or UI issues.'
    ],
    'Sorry you ran into an issue! Please fill out the Bug Report form below with what happened and optional screenshot details so our engineering team can investigate.',
    ARRAY['Wallet balance', 'Contact human support'],
    'bug_report',
    90
),
(
    'human_support_ticket',
    'Support Ticket',
    ARRAY['ticket', 'human', 'agent', 'admin', 'staff', 'contact', 'help desk', 'raise request', 'complaint', 'escalate', 'support form', 'submit form'],
    ARRAY[
        'Fill out the Support Request form provided below when you need account-specific review from staff.'
    ],
    'I have opened a Support Request form for you below. Fill in the details and submit it directly to our support team.{{channels_block}}',
    ARRAY['Submit payment evidence', 'Report a bug'],
    'support_ticket',
    88
),
(
    'slots_joining',
    'Tournaments & Joining',
    ARRAY['slot', 'join', 'register', 'registration', 'tournament', 'match', 'room id', 'room password', 'check in', 'entry fee'],
    ARRAY[
        'Browse tournaments on Home, review entry fee and rules, and tap Join to reserve your slot atomically.',
        'Room ID and password appear inside your joined match once published by the organizer before match start.'
    ],
    'You currently have {{joined_matches}} registered match(es).' || E'\n\n' ||
    '• Open Home → tap a tournament card → review Format, Prize, Players, and Rules → tap Join.' || E'\n' ||
    '• Room ID & Password unlock securely in Matches once published by staff.',
    ARRAY['Match format', 'Team setup', 'Wallet balance'],
    'none',
    70
),
(
    'team_setup',
    'Teams & Squads',
    ARRAY['team', 'squad', 'duo', 'invite', 'roster', 'code', 'captain', 'leader', 'member'],
    ARRAY[
        'Open Profile → Teams to create a squad, share your team code, or accept invitations.'
    ],
    'Your active team: {{team_name}}.' || E'\n\n' ||
    '• Go to Profile → Teams to create a team, join by code, or manage invites and join requests.',
    ARRAY['Slots & joining', 'Contact human support'],
    'none',
    65
),
(
    'fair_play_dispute',
    'Fair Play & Disputes',
    ARRAY['hack', 'hacker', 'cheat', 'emulator', 'dispute', 'unfair', 'ban', 'report player', 'scam'],
    ARRAY[
        'All tournaments enforce fair play and device policy. Submit a ticket with match ID, player IGN, and details for staff investigation.'
    ],
    'We take fair play seriously. Use the Support Request form below with the match title, offending player IGN/UID, and details so our staff can review it.',
    ARRAY['Report a bug', 'Slots & joining'],
    'support_ticket',
    72
),
(
    'account_profile',
    'Account, Login & Profile',
    ARRAY['login', 'otp', 'email', 'google', 'ign', 'uid', 'profile', 'username', 'account', 'logout', 'verify'],
    ARRAY[
        'Update your IGN and Free Fire UID under Profile → Player Details. Changes reflect across new registrations.'
    ],
    'Hi {{player_name}} (IGN: {{ign}}).' || E'\n\n' ||
    '• Edit your name, IGN, or Game UID under Profile → Player Details.' || E'\n' ||
    '• You can sign in using Email OTP or Google Sign-In.' || E'\n' ||
    '• If you need account assistance, ask me to open a support ticket.',
    ARRAY['Contact human support', 'Wallet balance'],
    'none',
    60
),
(
    'verification_sla',
    'Verification Time & SLA',
    ARRAY['how long', 'sla', '24 hour', '48 hour', 'pending', 'under review', 'status', 'verify time', 'waiting'],
    ARRAY[
        'Normal receipt shares are reviewed within 24 hours; AI-assisted gallery submissions within 24–48 hours.'
    ],
    'Manual payment verification timelines:' || E'\n\n' ||
    '• Shared receipt from UPI app: Typically reviewed within 24 hours.' || E'\n' ||
    '• Support Assistant assisted review: Typically reviewed within 24–48 hours.' || E'\n' ||
    '• You can track live status under Wallet → Transaction History.' || E'\n' ||
    '• If an order is rejected, the rejection reason appears in Transaction Details.',
    ARRAY['Submit payment evidence', 'Contact human support'],
    'none',
    78
)
ON CONFLICT (rule_key) DO NOTHING;

-- -----------------------------------------------------------------------------
-- 9. Bug Reports Table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.bug_reports (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    report_code text NOT NULL UNIQUE,
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    title text NOT NULL CHECK (char_length(btrim(title)) BETWEEN 3 AND 120),
    description text NOT NULL CHECK (char_length(btrim(description)) BETWEEN 10 AND 2000),
    steps_to_reproduce text CHECK (steps_to_reproduce IS NULL OR char_length(steps_to_reproduce) <= 1500),
    device_info text CHECK (device_info IS NULL OR char_length(device_info) <= 300),
    app_version text CHECK (app_version IS NULL OR char_length(app_version) <= 40),
    attachment_path text,
    status text NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'triaged', 'resolved', 'closed')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_bug_reports_user_created ON public.bug_reports (user_id, created_at DESC);

ALTER TABLE public.bug_reports ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.bug_reports FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.bug_reports FROM authenticated;
GRANT SELECT ON TABLE public.bug_reports TO authenticated;

DROP POLICY IF EXISTS bug_reports_select_own_or_staff ON public.bug_reports;
CREATE POLICY bug_reports_select_own_or_staff ON public.bug_reports
    FOR SELECT TO authenticated
    USING (
        user_id = (select auth.uid())
        OR public.has_console_department(ARRAY['CSD'])
    );

DROP TRIGGER IF EXISTS trg_bug_reports_touch_updated_at ON public.bug_reports;
CREATE TRIGGER trg_bug_reports_touch_updated_at
    BEFORE UPDATE ON public.bug_reports
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

-- -----------------------------------------------------------------------------
-- 10. Extend support_tickets non-destructively for typed Support Assistant forms
-- -----------------------------------------------------------------------------
ALTER TABLE public.support_tickets
    ADD COLUMN IF NOT EXISTS ticket_type text NOT NULL DEFAULT 'general',
    ADD COLUMN IF NOT EXISTS payment_order_id uuid REFERENCES public.payment_orders(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS attachment_path text,
    ADD COLUMN IF NOT EXISTS metadata jsonb NOT NULL DEFAULT '{}'::jsonb;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'support_tickets_type_chk'
          AND conrelid = 'public.support_tickets'::regclass
    ) THEN
        ALTER TABLE public.support_tickets
            ADD CONSTRAINT support_tickets_type_chk
            CHECK (ticket_type IN ('general', 'payment_evidence', 'bug_report', 'dispute'));
    END IF;
END $$;

-- -----------------------------------------------------------------------------
-- 11. Internal Helper: Expire overdue active/restarted payment orders
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.internal_sync_expired_payment_orders(p_user_id uuid DEFAULT NULL)
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_count integer := 0;
BEGIN
    WITH expired_orders AS (
        UPDATE public.payment_orders
        SET status = 'expired',
            updated_at = now()
        WHERE status IN ('active', 'restarted')
          AND expires_at <= now()
          AND (p_user_id IS NULL OR user_id = p_user_id)
        RETURNING id, active_attempt_id, user_id
    )
    INSERT INTO public.payment_verification_records (order_id, actor_user_id, action, previous_status, new_status, note)
    SELECT eo.id, eo.user_id, 'expired', 'active', 'expired', 'Server timer elapsed'
    FROM expired_orders eo;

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

REVOKE ALL ON FUNCTION public.internal_sync_expired_payment_orders(uuid) FROM PUBLIC, anon, authenticated;

-- -----------------------------------------------------------------------------
-- 12. User RPCs: H-SPVRS Payment Lifecycle
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_payment_entry_config()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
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
        'server_time', now()
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_payment_entry_config() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_payment_entry_config() TO authenticated;

CREATE OR REPLACE FUNCTION public.create_payment_order(
    p_amount numeric,
    p_idempotency_key text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_cfg public.payment_config;
    v_existing public.payment_orders;
    v_order public.payment_orders;
    v_attempt public.payment_attempts;
    v_pt_id uuid;
    v_order_code text;
    v_attempt_code text;
    v_idem text := nullif(btrim(coalesce(p_idempotency_key, '')), '');
    v_amount numeric(12,2) := round(coalesce(p_amount, 0), 2);
    v_expires timestamptz;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    IF v_idem IS NULL OR char_length(v_idem) < 8 THEN
        RAISE EXCEPTION 'Valid idempotency key is required' USING ERRCODE = '22023';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(v_uid);

    -- Idempotency check
    SELECT * INTO v_existing
    FROM public.payment_orders
    WHERE idempotency_key = v_idem AND user_id = v_uid
    LIMIT 1;

    IF v_existing.id IS NOT NULL THEN
        SELECT * INTO v_attempt FROM public.payment_attempts WHERE id = v_existing.active_attempt_id LIMIT 1;
        RETURN jsonb_build_object(
            'id', v_existing.id,
            'order_code', v_existing.order_code,
            'amount', v_existing.amount,
            'currency', v_existing.currency,
            'receiver_name', v_existing.receiver_name_snapshot,
            'upi_id', CASE WHEN v_existing.status IN ('active', 'restarted') THEN v_existing.upi_id_snapshot ELSE NULL END,
            'status', v_existing.status,
            'attempt_count', v_existing.attempt_count,
            'active_attempt_id', v_existing.active_attempt_id,
            'active_attempt_code', v_attempt.attempt_code,
            'timeout_seconds', v_existing.timeout_seconds_snapshot,
            'expires_at', v_existing.expires_at,
            'created_at', v_existing.created_at,
            'server_time', now()
        );
    END IF;

    SELECT * INTO v_cfg
    FROM public.payment_config
    WHERE config_key = 'default'
    LIMIT 1;

    IF v_cfg.id IS NULL OR NOT v_cfg.is_active OR btrim(v_cfg.upi_id) = '' OR btrim(v_cfg.receiver_name) = '' THEN
        RAISE EXCEPTION 'Payments are currently unavailable. Please ask support when deposits open.' USING ERRCODE = '22023';
    END IF;

    IF v_amount < v_cfg.min_amount OR v_amount > v_cfg.max_amount THEN
        RAISE EXCEPTION 'Amount must be between ₹% and ₹%', v_cfg.min_amount, v_cfg.max_amount USING ERRCODE = '22023';
    END IF;

    v_order_code := 'HSP-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 8));
    v_attempt_code := v_order_code || '-A1';
    v_expires := now() + make_interval(secs => v_cfg.order_timeout_seconds);

    INSERT INTO public.wallets (user_id) VALUES (v_uid) ON CONFLICT (user_id) DO NOTHING;

    INSERT INTO public.payment_transactions (
        user_id, wallet_user_id, gateway, gateway_order_id, idempotency_key,
        payment_type, amount, currency, payment_status
    )
    VALUES (
        v_uid, v_uid, 'hspvrs_upi', v_order_code, v_idem,
        'deposit', v_amount, 'INR', 'created'
    )
    RETURNING id INTO v_pt_id;

    INSERT INTO public.payment_orders (
        order_code, user_id, amount, currency,
        receiver_name_snapshot, upi_id_snapshot, receiver_number_snapshot,
        timeout_seconds_snapshot, status, attempt_count,
        expires_at, idempotency_key, payment_transaction_id
    )
    VALUES (
        v_order_code, v_uid, v_amount, 'INR',
        btrim(v_cfg.receiver_name), btrim(v_cfg.upi_id), v_cfg.receiver_number,
        v_cfg.order_timeout_seconds, 'active', 1,
        v_expires, v_idem, v_pt_id
    )
    RETURNING * INTO v_order;

    INSERT INTO public.payment_attempts (
        order_id, user_id, attempt_number, attempt_code, status, started_at, expires_at, idempotency_key
    )
    VALUES (
        v_order.id, v_uid, 1, v_attempt_code, 'active', now(), v_expires, v_idem || '-a1'
    )
    RETURNING * INTO v_attempt;

    UPDATE public.payment_orders
    SET active_attempt_id = v_attempt.id
    WHERE id = v_order.id
    RETURNING * INTO v_order;

    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, note, metadata
    )
    VALUES (
        v_order.id, v_uid, 'order_created', NULL, 'active', 'Payment order created with immutable receiver snapshot',
        jsonb_build_object('amount', v_amount, 'attempt_code', v_attempt_code, 'timeout_seconds', v_cfg.order_timeout_seconds)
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
        'timeout_seconds', v_order.timeout_seconds_snapshot,
        'expires_at', v_order.expires_at,
        'created_at', v_order.created_at,
        'server_time', now()
    );
END;
$$;

REVOKE ALL ON FUNCTION public.create_payment_order(numeric, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.create_payment_order(numeric, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.get_my_payment_orders()
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(v_uid);

    RETURN coalesce(
        (
            SELECT jsonb_agg(
                jsonb_build_object(
                    'id', o.id,
                    'order_code', o.order_code,
                    'amount', o.amount,
                    'currency', o.currency,
                    'receiver_name', o.receiver_name_snapshot,
                    'upi_id', CASE WHEN o.status IN ('active', 'restarted') THEN o.upi_id_snapshot ELSE NULL END,
                    'status', o.status,
                    'attempt_count', o.attempt_count,
                    'active_attempt_id', o.active_attempt_id,
                    'active_attempt_code', a.attempt_code,
                    'timeout_seconds', o.timeout_seconds_snapshot,
                    'expires_at', o.expires_at,
                    'restarted_from_at', o.restarted_from_at,
                    'sla_label', o.sla_label,
                    'rejection_reason', o.rejection_reason,
                    'verified_at', o.verified_at,
                    'credited_transaction_id', o.credited_transaction_id,
                    'support_ticket_id', o.support_ticket_id,
                    'evidence_count', (SELECT count(*)::integer FROM public.payment_evidence pe WHERE pe.order_id = o.id),
                    'created_at', o.created_at,
                    'updated_at', o.updated_at,
                    'server_time', now()
                ) ORDER BY o.created_at DESC
            )
            FROM public.payment_orders o
            LEFT JOIN public.payment_attempts a ON a.id = o.active_attempt_id
            WHERE o.user_id = v_uid
        ),
        '[]'::jsonb
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_my_payment_orders() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_my_payment_orders() TO authenticated;

CREATE OR REPLACE FUNCTION public.get_payment_order_details(p_order_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_order public.payment_orders;
    v_is_staff boolean := public.has_console_department(ARRAY['CSD', 'UTM']);
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(NULL);

    SELECT * INTO v_order FROM public.payment_orders WHERE id = p_order_id;
    IF v_order.id IS NULL THEN
        RAISE EXCEPTION 'Payment order not found' USING ERRCODE = 'P0002';
    END IF;

    IF v_order.user_id <> v_uid AND NOT v_is_staff THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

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

CREATE OR REPLACE FUNCTION public.restart_payment_order(
    p_order_id uuid,
    p_idempotency_key text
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
    v_next_num integer;
    v_attempt_code text;
    v_expires timestamptz;
    v_idem text := nullif(btrim(coalesce(p_idempotency_key, '')), '');
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF v_idem IS NULL OR char_length(v_idem) < 8 THEN
        RAISE EXCEPTION 'Valid idempotency key is required' USING ERRCODE = '22023';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(v_uid);

    SELECT * INTO v_order FROM public.payment_orders WHERE id = p_order_id FOR UPDATE;
    IF v_order.id IS NULL THEN
        RAISE EXCEPTION 'Payment order not found' USING ERRCODE = 'P0002';
    END IF;
    IF v_order.user_id <> v_uid THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    -- Idempotency: return existing restarted attempt
    SELECT * INTO v_attempt FROM public.payment_attempts WHERE idempotency_key = v_idem AND order_id = v_order.id LIMIT 1;
    IF v_attempt.id IS NOT NULL THEN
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
            'timeout_seconds', v_order.timeout_seconds_snapshot,
            'expires_at', v_attempt.expires_at,
            'restarted_from_at', v_order.restarted_from_at,
            'server_time', now()
        );
    END IF;

    IF v_order.status <> 'expired' THEN
        RAISE EXCEPTION 'Only expired payment orders can be restarted (current status: %)', v_order.status USING ERRCODE = '22023';
    END IF;

    v_next_num := v_order.attempt_count + 1;
    v_attempt_code := v_order.order_code || '-A' || v_next_num::text;
    v_expires := now() + make_interval(secs => v_order.timeout_seconds_snapshot);

    UPDATE public.payment_attempts
    SET status = CASE WHEN status = 'active' THEN 'superseded' ELSE status END,
        ended_at = coalesce(ended_at, now())
    WHERE order_id = v_order.id AND status = 'active';

    INSERT INTO public.payment_attempts (
        order_id, user_id, attempt_number, attempt_code, status, started_at, expires_at, idempotency_key
    )
    VALUES (
        v_order.id, v_uid, v_next_num, v_attempt_code, 'active', now(), v_expires, v_idem
    )
    RETURNING * INTO v_attempt;

    UPDATE public.payment_orders
    SET status = 'active',
        attempt_count = v_next_num,
        active_attempt_id = v_attempt.id,
        expires_at = v_expires,
        restarted_from_at = now(),
        updated_at = now()
    WHERE id = v_order.id
    RETURNING * INTO v_order;

    INSERT INTO public.payment_verification_records (
        order_id, actor_user_id, action, previous_status, new_status, note, metadata
    )
    VALUES (
        v_order.id, v_uid, 'order_restarted', 'expired', 'active', 'User restarted expired payment order with fresh timer',
        jsonb_build_object('attempt_number', v_next_num, 'attempt_code', v_attempt_code)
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
        'timeout_seconds', v_order.timeout_seconds_snapshot,
        'expires_at', v_order.expires_at,
        'restarted_from_at', v_order.restarted_from_at,
        'server_time', now()
    );
END;
$$;

REVOKE ALL ON FUNCTION public.restart_payment_order(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.restart_payment_order(uuid, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.record_payment_attempt_upi_app(
    p_attempt_id uuid,
    p_upi_package text
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_pkg text := nullif(left(btrim(coalesce(p_upi_package, '')), 120), '');
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    UPDATE public.payment_attempts
    SET selected_upi_package = v_pkg
    WHERE id = p_attempt_id AND user_id = v_uid;
END;
$$;

REVOKE ALL ON FUNCTION public.record_payment_attempt_upi_app(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.record_payment_attempt_upi_app(uuid, text) TO authenticated;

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

    IF v_order.status NOT IN ('active', 'restarted', 'expired') THEN
        RAISE EXCEPTION 'Evidence cannot be submitted for an order in status "%"', v_order.status USING ERRCODE = '22023';
    END IF;

    IF v_route = 'ai_assisted_gallery' AND v_order.status <> 'expired' THEN
        RAISE EXCEPTION 'Support Assistant gallery submission is only eligible for expired payment orders' USING ERRCODE = '22023';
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
        v_order.id, coalesce(p_attempt_id, v_order.active_attempt_id), v_uid, v_route,
        v_path, v_mime, p_size_bytes, v_hash, v_text, v_utr, v_msg
    )
    RETURNING * INTO v_evidence;

    -- Create linked support ticket for AI-assisted gallery manual review
    IF v_route = 'ai_assisted_gallery' THEN
        INSERT INTO public.support_tickets (
            ticket_code, user_id, subject, category, message, status,
            ticket_type, payment_order_id, attachment_path, metadata
        )
        VALUES (
            'PAY-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 6)),
            v_uid,
            'Payment Review: ' || v_order.order_code,
            'Payment Evidence',
            coalesce(v_msg, 'Manual review requested for expired order ' || v_order.order_code || ' (₹' || v_order.amount || ').'),
            'in_review',
            'payment_evidence',
            v_order.id,
            v_path,
            jsonb_build_object('order_code', v_order.order_code, 'amount', v_order.amount, 'evidence_id', v_evidence.id, 'utr', v_utr)
        )
        RETURNING * INTO v_ticket;
        v_ticket_id := v_ticket.id;
    END IF;

    UPDATE public.payment_attempts
    SET status = 'evidence_submitted',
        ended_at = coalesce(ended_at, now())
    WHERE id = coalesce(p_attempt_id, v_order.active_attempt_id)
      AND order_id = v_order.id;

    UPDATE public.payment_orders
    SET status = 'manual_review_pending',
        sla_label = v_sla,
        support_ticket_id = coalesce(v_ticket_id, support_ticket_id),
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
        'Evidence submitted via ' || v_route || ' (never auto-credits)',
        jsonb_build_object('evidence_id', v_evidence.id, 'route', v_route, 'sla', v_sla, 'ticket_id', v_ticket_id)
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
        'evidence_id', v_evidence.id,
        'support_ticket_id', v_ticket_id,
        'support_ticket_code', v_ticket.ticket_code,
        'sla_label', v_sla,
        'message', 'Evidence submitted for manual verification. Your wallet will be credited only after admin approval.'
    );
END;
$$;

REVOKE ALL ON FUNCTION public.submit_payment_evidence(uuid, uuid, text, text, text, integer, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_payment_evidence(uuid, uuid, text, text, text, integer, text, text, text, text) TO authenticated;

-- -----------------------------------------------------------------------------
-- 13. User RPCs: Bug Reports & Backend-Driven Support Assistant Engine
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.submit_bug_report(
    p_title text,
    p_description text,
    p_steps text DEFAULT NULL,
    p_device_info text DEFAULT NULL,
    p_app_version text DEFAULT NULL,
    p_attachment_path text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_title text := btrim(coalesce(p_title, ''));
    v_desc text := btrim(coalesce(p_description, ''));
    v_path text := nullif(btrim(coalesce(p_attachment_path, '')), '');
    v_row public.bug_reports;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF char_length(v_title) < 3 OR char_length(v_title) > 120 THEN
        RAISE EXCEPTION 'Bug title must be 3–120 characters' USING ERRCODE = '22023';
    END IF;
    IF char_length(v_desc) < 10 OR char_length(v_desc) > 2000 THEN
        RAISE EXCEPTION 'Description must be 10–2000 characters' USING ERRCODE = '22023';
    END IF;
    IF v_path IS NOT NULL AND v_path NOT LIKE (v_uid::text || '/%') THEN
        RAISE EXCEPTION 'Invalid attachment path' USING ERRCODE = '42501';
    END IF;

    INSERT INTO public.bug_reports (
        report_code, user_id, title, description, steps_to_reproduce,
        device_info, app_version, attachment_path
    )
    VALUES (
        'BUG-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 6)),
        v_uid, v_title, v_desc, nullif(left(btrim(coalesce(p_steps, '')), 1500), ''),
        nullif(left(btrim(coalesce(p_device_info, '')), 300), ''),
        nullif(left(btrim(coalesce(p_app_version, '')), 40), ''),
        v_path
    )
    RETURNING * INTO v_row;

    PERFORM public.internal_push_notification(
        v_uid,
        'system',
        'Bug Report Submitted',
        'Thanks! Report ' || v_row.report_code || ' ("' || v_row.title || '") has been logged for review.'
    );

    RETURN jsonb_build_object(
        'id', v_row.id,
        'report_code', v_row.report_code,
        'title', v_row.title,
        'status', v_row.status,
        'created_at', v_row.created_at
    );
END;
$$;

REVOKE ALL ON FUNCTION public.submit_bug_report(text, text, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_bug_report(text, text, text, text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.get_support_bootstrap()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    RETURN jsonb_build_object(
        'channels', coalesce((
            SELECT jsonb_agg(jsonb_build_object(
                'id', c.id,
                'channel_key', c.channel_key,
                'label', c.label,
                'channel_type', c.channel_type,
                'value', c.value
            ) ORDER BY c.sort_order ASC, c.label ASC)
            FROM public.support_channels c
            WHERE c.is_active = true
        ), '[]'::jsonb),
        'starter_prompts', jsonb_build_array(
            'Submit payment evidence',
            'Restart expired payment',
            'Wallet & deposits',
            'Withdraw winnings',
            'Report a bug',
            'Contact human support'
        ),
        'faq_count', (SELECT count(*)::integer FROM public.faqs WHERE is_active = true)
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_support_bootstrap() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_support_bootstrap() TO authenticated;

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
    v_query text := left(btrim(coalesce(p_query, '')), 1000);
    v_lower text := lower(v_query);
    v_session_id uuid := p_session_id;
    v_attach text := nullif(btrim(coalesce(p_attachment_path, '')), '');
    v_profile public.profiles;
    v_wallet public.wallets;
    v_team_name text;
    v_match_count integer := 0;
    v_order_summary text := 'None';
    v_channels_block text := '';
    v_rule RECORD;
    v_best_rule RECORD;
    v_best_score integer := 0;
    v_best_keywords text[] := '{}'::text[];
    v_score integer;
    v_hits text[];
    v_kw text;
    v_faq RECORD;
    v_best_faq RECORD;
    v_best_faq_score integer := 0;
    v_reply text;
    v_topic text := 'General Help';
    v_trigger_form text := 'none';
    v_suggestions jsonb := jsonb_build_array(
        'Submit payment evidence',
        'Restart expired payment',
        'Wallet & deposits',
        'Report a bug',
        'Contact human support'
    );
    v_user_msg_id uuid;
    v_assistant_msg_id uuid;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF v_attach IS NOT NULL AND v_attach NOT LIKE (v_uid::text || '/%') THEN
        RAISE EXCEPTION 'Invalid attachment path' USING ERRCODE = '42501';
    END IF;
    IF v_query = '' AND v_attach IS NULL THEN
        RAISE EXCEPTION 'Message cannot be empty' USING ERRCODE = '22023';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(v_uid);

    -- Verify or create session owned by caller
    IF v_session_id IS NOT NULL THEN
        IF NOT EXISTS (
            SELECT 1 FROM public.ai_support_sessions s
            WHERE s.id = v_session_id AND s.user_id = v_uid
        ) THEN
            v_session_id := NULL;
        END IF;
    END IF;
    IF v_session_id IS NULL THEN
        SELECT s.id INTO v_session_id
        FROM public.ai_support_sessions s
        WHERE s.user_id = v_uid AND s.status = 'active'
        ORDER BY s.updated_at DESC
        LIMIT 1;
    END IF;
    IF v_session_id IS NULL THEN
        INSERT INTO public.ai_support_sessions (user_id, title, status)
        VALUES (v_uid, 'Support Assistant', 'active')
        RETURNING id INTO v_session_id;
    END IF;

    -- Save user message in backend history
    INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, metadata)
    VALUES (
        v_session_id, v_uid, 'user',
        coalesce(nullif(v_query, ''), '[Image attached]'),
        'system',
        jsonb_build_object(
            'attachment_path', v_attach,
            'order_id', p_order_id
        )
    )
    RETURNING id INTO v_user_msg_id;

    -- Load live caller context
    SELECT * INTO v_profile FROM public.profiles WHERE id = v_uid;
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid;
    SELECT count(*)::integer INTO v_match_count FROM public.tournament_registrations WHERE user_id = v_uid;
    SELECT t.name INTO v_team_name
    FROM public.team_members tm
    JOIN public.teams t ON t.id = tm.team_id
    WHERE tm.user_id = v_uid
    LIMIT 1;

    SELECT coalesce(string_agg(o.order_code || ' (' || upper(o.status) || ' ₹' || o.amount::integer || ')', ', '), 'None')
    INTO v_order_summary
    FROM (
        SELECT order_code, status, amount
        FROM public.payment_orders
        WHERE user_id = v_uid AND status IN ('active', 'expired', 'manual_review_pending', 'under_review')
        ORDER BY created_at DESC
        LIMIT 3
    ) o;

    SELECT coalesce(
        E'\n\nOfficial support channels:\n' || string_agg('• ' || label || ': ' || value, E'\n' ORDER BY sort_order ASC),
        ''
    )
    INTO v_channels_block
    FROM public.support_channels
    WHERE is_active = true;

    -- 1. Score backend keyword & help-text-line rules
    FOR v_rule IN
        SELECT * FROM public.support_kb_rules WHERE is_active = true ORDER BY priority DESC
    LOOP
        v_score := 0;
        v_hits := '{}'::text[];
        FOREACH v_kw IN ARRAY v_rule.keywords LOOP
            IF v_lower <> '' AND position(lower(v_kw) IN v_lower) > 0 THEN
                v_score := v_score + CASE WHEN position(' ' IN v_kw) > 0 THEN 6 ELSE 3 END;
                v_hits := array_append(v_hits, v_kw);
            END IF;
        END LOOP;
        -- Boost payment_evidence_review if user attached an image mentioning payment/proof/expired
        IF v_attach IS NOT NULL AND v_rule.rule_key = 'payment_evidence_review' THEN
            IF v_lower ~ '(pay|paid|upi|utr|order|deposit|money|deduct|expire|receipt|proof|screenshot|rs|inr)' OR v_lower = '' THEN
                v_score := v_score + 10;
                v_hits := array_append(v_hits, 'attached_image');
            END IF;
        END IF;
        IF v_score > 0 THEN
            v_score := v_score + least(v_rule.priority / 20, 4);
        END IF;
        IF v_score > v_best_score THEN
            v_best_score := v_score;
            v_best_rule := v_rule;
            v_best_keywords := v_hits;
        END IF;
    END LOOP;

    -- 2. Score backend FAQs as additional offline knowledge base
    IF v_lower <> '' THEN
        FOR v_faq IN SELECT * FROM public.faqs WHERE is_active = true LOOP
            v_score := 0;
            IF position(lower(v_faq.question) IN v_lower) > 0 THEN
                v_score := 12;
            ELSE
                SELECT count(*)::integer * 2 INTO v_score
                FROM unnest(regexp_split_to_array(regexp_replace(lower(v_faq.question), '[^a-z0-9 ]', ' ', 'g'), '\s+')) w
                WHERE char_length(w) >= 4 AND position(w IN v_lower) > 0;
            END IF;
            IF v_score > v_best_faq_score THEN
                v_best_faq_score := v_score;
                v_best_faq := v_faq;
            END IF;
        END LOOP;
    END IF;

    IF v_best_score > 0 AND v_best_score >= v_best_faq_score THEN
        v_topic := v_best_rule.topic;
        v_trigger_form := v_best_rule.trigger_form_type;
        v_suggestions := to_jsonb(v_best_rule.quick_suggestions);
        v_reply := v_best_rule.reply_template;
        v_reply := replace(v_reply, '{{player_name}}', coalesce(nullif(v_profile.legal_name, ''), nullif(v_profile.username, ''), 'Player'));
        v_reply := replace(v_reply, '{{ign}}', coalesce(nullif(v_profile.ign, ''), 'Not set'));
        v_reply := replace(v_reply, '{{wallet_total}}', (coalesce(v_wallet.deposit_balance, 0) + coalesce(v_wallet.winning_balance, 0))::integer::text);
        v_reply := replace(v_reply, '{{wallet_deposit}}', coalesce(v_wallet.deposit_balance, 0)::integer::text);
        v_reply := replace(v_reply, '{{wallet_winning}}', coalesce(v_wallet.winning_balance, 0)::integer::text);
        v_reply := replace(v_reply, '{{joined_matches}}', v_match_count::text);
        v_reply := replace(v_reply, '{{team_name}}', coalesce(v_team_name, 'No active team'));
        v_reply := replace(v_reply, '{{order_summary}}', coalesce(v_order_summary, 'None'));
        v_reply := replace(v_reply, '{{channels_block}}', coalesce(v_channels_block, ''));
    ELSIF v_best_faq_score >= 4 THEN
        v_topic := coalesce(v_best_faq.category, 'FAQ');
        v_reply := v_best_faq.question || E'\n\n' || v_best_faq.answer;
        v_best_keywords := ARRAY[v_best_faq.category];
    ELSE
        v_topic := 'Help Guide';
        v_reply := 'I am an offline keyword & help-line Support Assistant. I could not find an exact match for that message.' || E'\n\n' ||
            'Try asking about:' || E'\n' ||
            '• "Submit payment evidence" (for expired orders paid via UPI)' || E'\n' ||
            '• "Restart expired payment" (fresh 2-min window)' || E'\n' ||
            '• "Wallet & deposits" or "Withdraw winnings"' || E'\n' ||
            '• "Slots & joining" or "Team setup"' || E'\n' ||
            '• "Report a bug" (opens Bug Report form)' || E'\n' ||
            '• "Contact human support" (opens Support Ticket form)' ||
            coalesce(v_channels_block, '');
    END IF;

    -- Save assistant message with triggered form metadata
    INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, metadata)
    VALUES (
        v_session_id, v_uid, 'assistant', left(v_reply, 4000), 'template',
        jsonb_build_object(
            'matched_topic', v_topic,
            'matched_keywords', to_jsonb(v_best_keywords),
            'trigger_form_type', v_trigger_form,
            'quick_suggestions', v_suggestions
        )
    )
    RETURNING id INTO v_assistant_msg_id;

    RETURN jsonb_build_object(
        'session_id', v_session_id,
        'user_message_id', v_user_msg_id,
        'assistant_message_id', v_assistant_msg_id,
        'reply', v_reply,
        'source', 'template',
        'matched_topic', v_topic,
        'matched_keywords', to_jsonb(v_best_keywords),
        'trigger_form_type', v_trigger_form,
        'quick_suggestions', v_suggestions,
        'order_id', p_order_id
    );
END;
$$;

REVOKE ALL ON FUNCTION public.match_support_assistant(uuid, text, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.match_support_assistant(uuid, text, uuid, text) TO authenticated;

-- -----------------------------------------------------------------------------
-- 14. Admin Management Console RPC Contract (Strict RBAC + Audit Logs)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.console_upsert_payment_config(
    p_receiver_name text,
    p_upi_id text,
    p_receiver_number text DEFAULT NULL,
    p_min_amount numeric DEFAULT 10,
    p_max_amount numeric DEFAULT 10000,
    p_preset_amounts jsonb DEFAULT '[20, 50, 100, 200, 500, 1000]'::jsonb,
    p_order_timeout_seconds integer DEFAULT 120,
    p_is_active boolean DEFAULT true
)
RETURNS public.payment_config
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_row public.payment_config;
BEGIN
    IF NOT public.has_console_department(ARRAY['UTM']) THEN
        RAISE EXCEPTION 'Forbidden: Finance/UTM or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF p_is_active AND (btrim(coalesce(p_receiver_name, '')) = '' OR btrim(coalesce(p_upi_id, '')) = '' OR p_upi_id NOT LIKE '%@%') THEN
        RAISE EXCEPTION 'Valid receiver name and UPI ID are required when activating payments' USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.payment_config (
        config_key, receiver_name, upi_id, receiver_number, min_amount, max_amount,
        preset_amounts, order_timeout_seconds, is_active, updated_by
    )
    VALUES (
        'default', btrim(p_receiver_name), btrim(p_upi_id), nullif(btrim(coalesce(p_receiver_number, '')), ''),
        p_min_amount, p_max_amount, p_preset_amounts, p_order_timeout_seconds, p_is_active, v_actor
    )
    ON CONFLICT (config_key) DO UPDATE
    SET receiver_name = EXCLUDED.receiver_name,
        upi_id = EXCLUDED.upi_id,
        receiver_number = EXCLUDED.receiver_number,
        min_amount = EXCLUDED.min_amount,
        max_amount = EXCLUDED.max_amount,
        preset_amounts = EXCLUDED.preset_amounts,
        order_timeout_seconds = EXCLUDED.order_timeout_seconds,
        is_active = EXCLUDED.is_active,
        updated_by = v_actor,
        updated_at = now()
    RETURNING * INTO v_row;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('wallet', v_actor, 'payment_config_updated', 'payment_config', v_row.id::text,
        jsonb_build_object('receiver_name', v_row.receiver_name, 'is_active', v_row.is_active, 'timeout_s', v_row.order_timeout_seconds));

    RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.console_upsert_payment_config(text, text, text, numeric, numeric, jsonb, integer, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_upsert_payment_config(text, text, text, numeric, numeric, jsonb, integer, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_upsert_support_channel(
    p_channel_key text,
    p_label text,
    p_channel_type text,
    p_value text,
    p_is_active boolean DEFAULT true,
    p_sort_order integer DEFAULT 0
)
RETURNS public.support_channels
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_row public.support_channels;
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD']) THEN
        RAISE EXCEPTION 'Forbidden: CSD or Executive permission required' USING ERRCODE = '42501';
    END IF;

    INSERT INTO public.support_channels (channel_key, label, channel_type, value, is_active, sort_order)
    VALUES (lower(btrim(p_channel_key)), btrim(p_label), lower(btrim(p_channel_type)), btrim(p_value), p_is_active, p_sort_order)
    ON CONFLICT (channel_key) DO UPDATE
    SET label = EXCLUDED.label,
        channel_type = EXCLUDED.channel_type,
        value = EXCLUDED.value,
        is_active = EXCLUDED.is_active,
        sort_order = EXCLUDED.sort_order,
        updated_at = now()
    RETURNING * INTO v_row;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('support', v_actor, 'support_channel_upserted', 'support_channels', v_row.id::text,
        jsonb_build_object('channel_key', v_row.channel_key, 'is_active', v_row.is_active));

    RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.console_upsert_support_channel(text, text, text, text, boolean, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_upsert_support_channel(text, text, text, text, boolean, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_upsert_support_kb_rule(
    p_rule_key text,
    p_topic text,
    p_keywords text[],
    p_help_lines text[],
    p_reply_template text,
    p_quick_suggestions text[] DEFAULT '{}'::text[],
    p_trigger_form_type text DEFAULT 'none',
    p_priority integer DEFAULT 50,
    p_is_active boolean DEFAULT true
)
RETURNS public.support_kb_rules
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_row public.support_kb_rules;
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD']) THEN
        RAISE EXCEPTION 'Forbidden: CSD or Executive permission required' USING ERRCODE = '42501';
    END IF;

    INSERT INTO public.support_kb_rules (
        rule_key, topic, keywords, help_lines, reply_template,
        quick_suggestions, trigger_form_type, priority, is_active
    )
    VALUES (
        lower(btrim(p_rule_key)), btrim(p_topic), p_keywords, p_help_lines,
        p_reply_template, p_quick_suggestions, lower(btrim(p_trigger_form_type)), p_priority, p_is_active
    )
    ON CONFLICT (rule_key) DO UPDATE
    SET topic = EXCLUDED.topic,
        keywords = EXCLUDED.keywords,
        help_lines = EXCLUDED.help_lines,
        reply_template = EXCLUDED.reply_template,
        quick_suggestions = EXCLUDED.quick_suggestions,
        trigger_form_type = EXCLUDED.trigger_form_type,
        priority = EXCLUDED.priority,
        is_active = EXCLUDED.is_active,
        updated_at = now()
    RETURNING * INTO v_row;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('support', v_actor, 'support_kb_rule_upserted', 'support_kb_rules', v_row.id::text,
        jsonb_build_object('rule_key', v_row.rule_key, 'trigger_form_type', v_row.trigger_form_type));

    RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.console_upsert_support_kb_rule(text, text, text[], text[], text, text[], text, integer, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_upsert_support_kb_rule(text, text, text[], text[], text, text[], text, integer, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_list_payment_orders(
    p_status text DEFAULT NULL,
    p_limit integer DEFAULT 100
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'UTM']) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(NULL);

    RETURN coalesce((
        SELECT jsonb_agg(jsonb_build_object(
            'id', o.id,
            'order_code', o.order_code,
            'user_id', o.user_id,
            'player_username', p.username,
            'player_ign', p.ign,
            'amount', o.amount,
            'currency', o.currency,
            'receiver_name', o.receiver_name_snapshot,
            'status', o.status,
            'attempt_count', o.attempt_count,
            'sla_label', o.sla_label,
            'rejection_reason', o.rejection_reason,
            'evidence_count', (SELECT count(*)::integer FROM public.payment_evidence pe WHERE pe.order_id = o.id),
            'created_at', o.created_at,
            'updated_at', o.updated_at
        ) ORDER BY o.updated_at DESC)
        FROM (
            SELECT * FROM public.payment_orders
            WHERE (p_status IS NULL OR status = lower(btrim(p_status)))
            ORDER BY updated_at DESC
            LIMIT greatest(1, least(coalesce(p_limit, 100), 250))
        ) o
        LEFT JOIN public.profiles p ON p.id = o.user_id
    ), '[]'::jsonb);
END;
$$;

REVOKE ALL ON FUNCTION public.console_list_payment_orders(text, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_list_payment_orders(text, integer) TO authenticated;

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

    IF v_action = 'start_review' THEN
        IF v_order.status NOT IN ('manual_review_pending', 'evidence_submitted') THEN
            RAISE EXCEPTION 'Cannot start review from status "%"', v_order.status USING ERRCODE = '22023';
        END IF;

        UPDATE public.payment_orders SET status = 'under_review', updated_at = now() WHERE id = v_order.id;

        INSERT INTO public.payment_verification_records (order_id, actor_user_id, action, previous_status, new_status, note)
        VALUES (v_order.id, v_actor, 'review_started', v_prev_status, 'under_review', p_admin_note);

        RETURN jsonb_build_object('order_id', v_order.id, 'status', 'under_review');
    END IF;

    IF v_action = 'reject' THEN
        IF v_order.status NOT IN ('manual_review_pending', 'evidence_submitted', 'under_review') THEN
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

    -- approve_credit: ATOMIC, IDEMPOTENT wallet credit
    IF v_order.credited_transaction_id IS NOT NULL OR v_order.status = 'credited' THEN
        RAISE EXCEPTION 'Order % has already been credited', v_order.order_code USING ERRCODE = '23505';
    END IF;
    IF v_order.status NOT IN ('manual_review_pending', 'evidence_submitted', 'under_review') THEN
        RAISE EXCEPTION 'Cannot approve order from status "%"', v_order.status USING ERRCODE = '22023';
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

    IF v_order.support_ticket_id IS NOT NULL THEN
        UPDATE public.support_tickets SET status = 'resolved', resolved_at = now(), updated_at = now()
        WHERE id = v_order.support_ticket_id;
    END IF;

    INSERT INTO public.payment_verification_records (order_id, actor_user_id, action, previous_status, new_status, verified_utr, note)
    VALUES (v_order.id, v_actor, 'approved_credited', v_prev_status, 'credited', v_utr, coalesce(p_admin_note, 'Verified & credited atomically'));

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('wallet', v_actor, 'payment_order_credited', 'payment_orders', v_order.id::text,
        jsonb_build_object('order_code', v_order.order_code, 'amount', v_order.amount, 'tx_id', v_tx_id, 'utr', v_utr));

    PERFORM public.internal_push_notification(
        v_order.user_id, 'wallet', 'Wallet Credited',
        '₹' || v_order.amount::integer || ' from order ' || v_order.order_code || ' has been added to your Deposit balance.'
    );

    RETURN jsonb_build_object('order_id', v_order.id, 'status', 'credited', 'transaction_id', v_tx_id, 'amount', v_order.amount);
END;
$$;

REVOKE ALL ON FUNCTION public.console_review_payment_order(uuid, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_review_payment_order(uuid, text, text, text, text) TO authenticated;

-- -----------------------------------------------------------------------------
-- 15. Realtime Publication Registration
-- -----------------------------------------------------------------------------
DO $$
DECLARE
    v_tbl text;
BEGIN
    FOREACH v_tbl IN ARRAY ARRAY['payment_orders', 'support_channels', 'support_kb_rules', 'bug_reports'] LOOP
        IF NOT EXISTS (
            SELECT 1 FROM pg_publication_tables
            WHERE pubname = 'supabase_realtime' AND tablename = v_tbl
        ) THEN
            EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', v_tbl);
        END IF;
    END LOOP;
END $$;

COMMIT;
