-- =============================================================================
-- Hyper eSports: Production Schema Completion (Non-Destructive, Additive)
-- Project: mkestgzcyybofaxwcteh
-- Preserves all 22 existing public tables, IDs, FKs, and production data.
-- Adds ONLY 4 genuinely missing tables: games, user_game_profiles,
--   payment_transactions, legal_pages.
-- Enhances existing tables in place (no duplicate tables created).
-- Creates `team-logos` Storage bucket (100 KB limit, images only).
-- =============================================================================

BEGIN;

-- -----------------------------------------------------------------------------
-- 1. NEW TABLE: public.games (Central game catalogue)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.games (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name text NOT NULL,
    slug text NOT NULL UNIQUE,
    description text NOT NULL DEFAULT '',
    icon_url text,
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT games_name_chk CHECK (char_length(btrim(name)) >= 2),
    CONSTRAINT games_slug_chk CHECK (slug ~ '^[a-z0-9_]+$')
);

INSERT INTO public.games (name, slug, description, is_active)
VALUES (
    'Garena Free Fire',
    'free_fire',
    'Competitive battle royale, Clash Squad, and Lone Wolf tournaments.',
    true
)
ON CONFLICT (slug) DO NOTHING;

ALTER TABLE public.games ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS games_select_policy ON public.games;
CREATE POLICY games_select_policy ON public.games
    FOR SELECT TO anon, authenticated
    USING (is_active = true OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_games_touch_updated_at ON public.games;
CREATE TRIGGER trg_games_touch_updated_at
    BEFORE UPDATE ON public.games
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

GRANT SELECT ON public.games TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 2. NEW TABLE: public.user_game_profiles (Single active game per user)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.user_game_profiles (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL UNIQUE REFERENCES public.profiles(id) ON DELETE CASCADE,
    game_id uuid NOT NULL REFERENCES public.games(id) ON DELETE RESTRICT,
    in_game_name text NOT NULL,
    game_uid text NOT NULL,
    verification_status text NOT NULL DEFAULT 'unverified',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ugp_ign_chk CHECK (char_length(btrim(in_game_name)) BETWEEN 2 AND 32),
    CONSTRAINT ugp_uid_chk CHECK (btrim(game_uid) ~ '^[0-9]{5,15}$'),
    CONSTRAINT ugp_verification_status_chk CHECK (verification_status IN ('unverified', 'pending', 'verified', 'rejected'))
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_ugp_game_uid_unique
    ON public.user_game_profiles (game_id, game_uid);
CREATE INDEX IF NOT EXISTS idx_ugp_game_id
    ON public.user_game_profiles (game_id);

-- Safely backfill existing Free Fire IGN & UID from profiles
INSERT INTO public.user_game_profiles (user_id, game_id, in_game_name, game_uid, verification_status)
SELECT
    p.id,
    g.id,
    btrim(p.ign),
    btrim(p.game_uid),
    CASE WHEN p.is_verified THEN 'verified' ELSE 'unverified' END
FROM public.profiles p
CROSS JOIN (SELECT id FROM public.games WHERE slug = 'free_fire' LIMIT 1) g
WHERE p.ign IS NOT NULL AND char_length(btrim(p.ign)) >= 2
  AND p.game_uid IS NOT NULL AND btrim(p.game_uid) ~ '^[0-9]{5,15}$'
ON CONFLICT DO NOTHING;

ALTER TABLE public.user_game_profiles ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS ugp_select_own_or_staff ON public.user_game_profiles;
CREATE POLICY ugp_select_own_or_staff ON public.user_game_profiles
    FOR SELECT TO authenticated
    USING (user_id = (select auth.uid()) OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_ugp_touch_updated_at ON public.user_game_profiles;
CREATE TRIGGER trg_ugp_touch_updated_at
    BEFORE UPDATE ON public.user_game_profiles
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

GRANT SELECT ON public.user_game_profiles TO authenticated;

-- -----------------------------------------------------------------------------
-- 3. NEW TABLE: public.payment_transactions (External gateway & idempotency)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.payment_transactions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
    wallet_user_id uuid NOT NULL REFERENCES public.wallets(user_id) ON DELETE RESTRICT,
    wallet_transaction_id uuid REFERENCES public.transactions(id) ON DELETE SET NULL,
    gateway text NOT NULL DEFAULT 'manual_upi',
    gateway_order_id text,
    gateway_payment_id text,
    gateway_signature_reference text,
    idempotency_key text UNIQUE,
    payment_type text NOT NULL DEFAULT 'deposit',
    amount numeric(12,2) NOT NULL,
    currency text NOT NULL DEFAULT 'INR',
    payment_status text NOT NULL DEFAULT 'pending',
    failure_reason text,
    verified_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pt_amount_chk CHECK (amount > 0),
    CONSTRAINT pt_currency_chk CHECK (currency = 'INR'),
    CONSTRAINT pt_type_chk CHECK (payment_type IN ('deposit', 'entry_fee', 'refund', 'withdrawal')),
    CONSTRAINT pt_status_chk CHECK (payment_status IN ('created', 'pending', 'verified', 'failed', 'refunded', 'cancelled'))
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_pt_gateway_payment_unique
    ON public.payment_transactions (gateway, gateway_payment_id)
    WHERE gateway_payment_id IS NOT NULL AND gateway_payment_id <> '';
CREATE INDEX IF NOT EXISTS idx_pt_user_id ON public.payment_transactions (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pt_wallet_user_id ON public.payment_transactions (wallet_user_id);
CREATE INDEX IF NOT EXISTS idx_pt_wallet_txn_id ON public.payment_transactions (wallet_transaction_id);

ALTER TABLE public.payment_transactions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS pt_select_own_or_staff ON public.payment_transactions;
CREATE POLICY pt_select_own_or_staff ON public.payment_transactions
    FOR SELECT TO authenticated
    USING (user_id = (select auth.uid()) OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_pt_touch_updated_at ON public.payment_transactions;
CREATE TRIGGER trg_pt_touch_updated_at
    BEFORE UPDATE ON public.payment_transactions
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

GRANT SELECT ON public.payment_transactions TO authenticated;

-- -----------------------------------------------------------------------------
-- 4. NEW TABLE: public.legal_pages (Dynamic Privacy Policy & Terms)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.legal_pages (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    page_type text NOT NULL UNIQUE,
    title text NOT NULL,
    slug text NOT NULL UNIQUE,
    content text NOT NULL DEFAULT '',
    version text NOT NULL DEFAULT '1.0',
    is_published boolean NOT NULL DEFAULT false,
    published_at timestamptz,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT legal_pages_type_chk CHECK (page_type IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE')),
    CONSTRAINT legal_pages_title_chk CHECK (char_length(btrim(title)) >= 3)
);

CREATE INDEX IF NOT EXISTS idx_legal_pages_updated_by ON public.legal_pages (updated_by);

INSERT INTO public.legal_pages (page_type, title, slug, content, version, is_published)
VALUES
    ('TERMS_OF_SERVICE', 'Terms & Conditions', 'terms-of-service', '', '1.0', false),
    ('PRIVACY_POLICY', 'Privacy Policy', 'privacy-policy', '', '1.0', false)
ON CONFLICT (page_type) DO NOTHING;

ALTER TABLE public.legal_pages ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS legal_pages_select_policy ON public.legal_pages;
CREATE POLICY legal_pages_select_policy ON public.legal_pages
    FOR SELECT TO anon, authenticated
    USING (is_published = true OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_legal_pages_touch_updated_at ON public.legal_pages;
CREATE TRIGGER trg_legal_pages_touch_updated_at
    BEFORE UPDATE ON public.legal_pages
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

GRANT SELECT ON public.legal_pages TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 5. SAFE ENHANCEMENTS TO EXISTING TABLES
-- -----------------------------------------------------------------------------

-- 5a. profiles
ALTER TABLE public.profiles
    ADD COLUMN IF NOT EXISTS phone_number text;

-- 5b. tournaments
ALTER TABLE public.tournaments
    ADD COLUMN IF NOT EXISTS game_id uuid REFERENCES public.games(id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS currency text NOT NULL DEFAULT 'INR',
    ADD COLUMN IF NOT EXISTS registration_open boolean NOT NULL DEFAULT true,
    ADD COLUMN IF NOT EXISTS registration_start_at timestamptz;

UPDATE public.tournaments t
SET game_id = g.id
FROM public.games g
WHERE g.slug = 'free_fire' AND t.game_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_tournaments_game_id ON public.tournaments (game_id);

-- Close registration_open on already full/completed/cancelled tournaments safely
UPDATE public.tournaments
SET registration_open = false
WHERE status IN ('live', 'completed', 'cancelled')
   OR (max_slots IS NOT NULL AND filled_slots >= max_slots);

-- 5c. matches: align default stage_label & unpublish completed match rooms
ALTER TABLE public.matches
    ALTER COLUMN stage_label SET DEFAULT 'Match';

UPDATE public.matches
SET is_room_published = false,
    updated_at = now()
WHERE status = 'completed' AND is_room_published = true;

-- 5d. tournament_registrations
ALTER TABLE public.tournament_registrations
    ADD COLUMN IF NOT EXISTS registration_type text,
    ADD COLUMN IF NOT EXISTS payment_status text NOT NULL DEFAULT 'paid',
    ADD COLUMN IF NOT EXISTS currency text NOT NULL DEFAULT 'INR',
    ADD COLUMN IF NOT EXISTS registered_by uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS confirmed_at timestamptz;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'tr_payment_status_chk'
          AND conrelid = 'public.tournament_registrations'::regclass
    ) THEN
        ALTER TABLE public.tournament_registrations
            ADD CONSTRAINT tr_payment_status_chk
            CHECK (payment_status IN ('pending', 'paid', 'free', 'refunded', 'failed'));
    END IF;
END $$;

UPDATE public.tournament_registrations
SET
    registration_type = coalesce(registration_type, tournament_type),
    payment_status = CASE
        WHEN status = 'cancelled' AND refund_amount > 0 THEN 'refunded'
        WHEN entry_fee_paid <= 0 THEN 'free'
        ELSE 'paid'
    END,
    registered_by = coalesce(registered_by, user_id),
    confirmed_at = coalesce(confirmed_at, registered_at)
WHERE registration_type IS NULL OR registered_by IS NULL OR confirmed_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_tr_registered_by ON public.tournament_registrations (registered_by);

-- 5e. match_participants
ALTER TABLE public.match_participants
    ADD COLUMN IF NOT EXISTS currency text NOT NULL DEFAULT 'INR',
    ADD COLUMN IF NOT EXISTS payout_status text NOT NULL DEFAULT 'pending',
    ADD COLUMN IF NOT EXISTS payout_transaction_id uuid REFERENCES public.transactions(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS paid_at timestamptz;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'mp_payout_status_chk'
          AND conrelid = 'public.match_participants'::regclass
    ) THEN
        ALTER TABLE public.match_participants
            ADD CONSTRAINT mp_payout_status_chk
            CHECK (payout_status IN ('pending', 'processing', 'paid', 'not_applicable', 'failed'));
    END IF;
END $$;

UPDATE public.match_participants
SET payout_status = CASE
        WHEN is_result_verified = true AND prize_earned > 0 THEN 'paid'
        WHEN is_result_verified = true AND prize_earned = 0 THEN 'not_applicable'
        ELSE 'pending'
    END,
    paid_at = CASE
        WHEN is_result_verified = true AND prize_earned > 0 AND paid_at IS NULL THEN coalesce(verified_at, updated_at)
        ELSE paid_at
    END
WHERE payout_status = 'pending' AND is_result_verified = true;

CREATE INDEX IF NOT EXISTS idx_mp_payout_tx_id ON public.match_participants (payout_transaction_id);

-- 5f. teams & team_members & team_invitations
ALTER TABLE public.teams
    ADD COLUMN IF NOT EXISTS game_id uuid REFERENCES public.games(id) ON DELETE SET NULL;

UPDATE public.teams t
SET game_id = g.id
FROM public.games g
WHERE g.slug = 'free_fire' AND t.game_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_teams_game_id ON public.teams (game_id);

ALTER TABLE public.team_members
    ADD COLUMN IF NOT EXISTS membership_status text NOT NULL DEFAULT 'active',
    ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'tm_membership_status_chk'
          AND conrelid = 'public.team_members'::regclass
    ) THEN
        ALTER TABLE public.team_members
            ADD CONSTRAINT tm_membership_status_chk
            CHECK (membership_status IN ('active', 'left', 'removed'));
    END IF;
END $$;

DROP TRIGGER IF EXISTS trg_team_members_touch_updated_at ON public.team_members;
CREATE TRIGGER trg_team_members_touch_updated_at
    BEFORE UPDATE ON public.team_members
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

ALTER TABLE public.team_invitations
    ADD COLUMN IF NOT EXISTS message text,
    ADD COLUMN IF NOT EXISTS expires_at timestamptz,
    ADD COLUMN IF NOT EXISTS responded_at timestamptz;

-- 5g. wallets
ALTER TABLE public.wallets
    ADD COLUMN IF NOT EXISTS wallet_status text NOT NULL DEFAULT 'active',
    ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'wallets_status_chk'
          AND conrelid = 'public.wallets'::regclass
    ) THEN
        ALTER TABLE public.wallets
            ADD CONSTRAINT wallets_status_chk
            CHECK (wallet_status IN ('active', 'frozen', 'closed'));
    END IF;
END $$;

-- 5h. transactions (extend in place as authoritative wallet ledger)
ALTER TABLE public.transactions
    ADD COLUMN IF NOT EXISTS currency text NOT NULL DEFAULT 'INR',
    ADD COLUMN IF NOT EXISTS direction text,
    ADD COLUMN IF NOT EXISTS description text,
    ADD COLUMN IF NOT EXISTS reference_type text,
    ADD COLUMN IF NOT EXISTS balance_before numeric(12,2),
    ADD COLUMN IF NOT EXISTS balance_after numeric(12,2);

ALTER TABLE public.transactions DROP CONSTRAINT IF EXISTS transactions_type_check;
ALTER TABLE public.transactions
    ADD CONSTRAINT transactions_type_check
    CHECK (type IN ('deposit', 'withdrawal', 'entry_fee', 'winnings', 'refund', 'adjustment'));

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'transactions_direction_chk'
          AND conrelid = 'public.transactions'::regclass
    ) THEN
        ALTER TABLE public.transactions
            ADD CONSTRAINT transactions_direction_chk
            CHECK (direction IS NULL OR direction IN ('CREDIT', 'DEBIT'));
    END IF;
END $$;

UPDATE public.transactions
SET direction = CASE
    WHEN type IN ('deposit', 'winnings', 'refund') THEN 'CREDIT'
    ELSE 'DEBIT'
END
WHERE direction IS NULL;

-- 5i. notifications
ALTER TABLE public.notifications
    ADD COLUMN IF NOT EXISTS reference_type text,
    ADD COLUMN IF NOT EXISTS reference_id text,
    ADD COLUMN IF NOT EXISTS read_at timestamptz;

-- -----------------------------------------------------------------------------
-- 6. INDEXES FOR ALL 18 PREVIOUSLY UNINDEXED FOREIGN KEYS
-- -----------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_console_audit_logs_actor_user_id ON public.console_audit_logs (actor_user_id);
CREATE INDEX IF NOT EXISTS idx_console_staff_approved_by ON public.console_staff (approved_by);
CREATE INDEX IF NOT EXISTS idx_console_staff_reports_to ON public.console_staff (reports_to_staff_id);
CREATE INDEX IF NOT EXISTS idx_match_disputes_match_id ON public.match_disputes (match_id);
CREATE INDEX IF NOT EXISTS idx_match_disputes_registration_id ON public.match_disputes (registration_id);
CREATE INDEX IF NOT EXISTS idx_match_participants_registration_id ON public.match_participants (registration_id);
CREATE INDEX IF NOT EXISTS idx_match_participants_team_id ON public.match_participants (team_id);
CREATE INDEX IF NOT EXISTS idx_matches_winner_registration_id ON public.matches (winner_registration_id);
CREATE INDEX IF NOT EXISTS idx_support_ticket_messages_sender ON public.support_ticket_messages (sender_user_id);
CREATE INDEX IF NOT EXISTS idx_team_invitations_invited_by ON public.team_invitations (invited_by);
CREATE INDEX IF NOT EXISTS idx_team_join_requests_applicant ON public.team_join_requests (applicant_user_id);
CREATE INDEX IF NOT EXISTS idx_tal_match_id ON public.tournament_activity_logs (match_id);
CREATE INDEX IF NOT EXISTS idx_tal_registration_id ON public.tournament_activity_logs (registration_id);
CREATE INDEX IF NOT EXISTS idx_tal_team_id ON public.tournament_activity_logs (team_id);
CREATE INDEX IF NOT EXISTS idx_tr_team_id ON public.tournament_registrations (team_id);
CREATE INDEX IF NOT EXISTS idx_tr_transaction_id ON public.tournament_registrations (transaction_id);
CREATE INDEX IF NOT EXISTS idx_tournaments_created_by ON public.tournaments (created_by);
CREATE INDEX IF NOT EXISTS idx_transactions_tournament_id ON public.transactions (tournament_id);

-- -----------------------------------------------------------------------------
-- 7. STORAGE: team-logos bucket (100 KB limit, images only; NO avatars bucket)
-- -----------------------------------------------------------------------------
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'team-logos',
    'team-logos',
    true,
    102400,
    ARRAY['image/png', 'image/jpeg', 'image/webp']
)
ON CONFLICT (id) DO UPDATE
SET
    public = true,
    file_size_limit = 102400,
    allowed_mime_types = ARRAY['image/png', 'image/jpeg', 'image/webp'];

DROP POLICY IF EXISTS team_logos_public_read ON storage.objects;
CREATE POLICY team_logos_public_read ON storage.objects
    FOR SELECT TO anon, authenticated
    USING (bucket_id = 'team-logos');

DROP POLICY IF EXISTS team_logos_owner_insert ON storage.objects;
CREATE POLICY team_logos_owner_insert ON storage.objects
    FOR INSERT TO authenticated
    WITH CHECK (
        bucket_id = 'team-logos'
        AND (storage.foldername(name))[1] = (select auth.uid())::text
    );

DROP POLICY IF EXISTS team_logos_owner_update ON storage.objects;
CREATE POLICY team_logos_owner_update ON storage.objects
    FOR UPDATE TO authenticated
    USING (
        bucket_id = 'team-logos'
        AND (storage.foldername(name))[1] = (select auth.uid())::text
    )
    WITH CHECK (
        bucket_id = 'team-logos'
        AND (storage.foldername(name))[1] = (select auth.uid())::text
    );

DROP POLICY IF EXISTS team_logos_owner_delete ON storage.objects;
CREATE POLICY team_logos_owner_delete ON storage.objects
    FOR DELETE TO authenticated
    USING (
        bucket_id = 'team-logos'
        AND (storage.foldername(name))[1] = (select auth.uid())::text
    );

COMMIT;
