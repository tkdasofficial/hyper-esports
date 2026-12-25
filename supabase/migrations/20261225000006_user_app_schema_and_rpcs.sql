-- Hyper eSports User App: Complete Relational Schema, Strict RLS & Transactional RPCs
-- Preserves all existing admin tables (console_staff, console_audit_logs), roles, triggers & console_* RPCs.

-- ---------------------------------------------------------------------------
-- 1. Extend public.tournaments for full discovery, formats, rules & test flag
-- ---------------------------------------------------------------------------
ALTER TABLE public.tournaments
  ADD COLUMN IF NOT EXISTS category text,
  ADD COLUMN IF NOT EXISTS special_format text NOT NULL DEFAULT 'standard',
  ADD COLUMN IF NOT EXISTS match_rule text NOT NULL DEFAULT 'normal',
  ADD COLUMN IF NOT EXISTS map_name text,
  ADD COLUMN IF NOT EXISTS description text,
  ADD COLUMN IF NOT EXISTS rules jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS prize_distribution jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS is_test_data boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS is_featured boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS is_recommended boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS image_key text,
  ADD COLUMN IF NOT EXISTS filled_slots integer NOT NULL DEFAULT 0;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'tournaments_special_format_chk'
  ) THEN
    ALTER TABLE public.tournaments
      ADD CONSTRAINT tournaments_special_format_chk
      CHECK (special_format IN ('standard', '6v6', '1v1', '2v2'));
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'tournaments_match_rule_chk'
  ) THEN
    ALTER TABLE public.tournaments
      ADD CONSTRAINT tournaments_match_rule_chk
      CHECK (match_rule IN ('normal', 'only_headshot'));
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'tournaments_filled_slots_chk'
  ) THEN
    ALTER TABLE public.tournaments
      ADD CONSTRAINT tournaments_filled_slots_chk
      CHECK (filled_slots >= 0);
  END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_tournaments_featured ON public.tournaments (is_featured) WHERE is_featured = true;
CREATE INDEX IF NOT EXISTS idx_tournaments_starts_at ON public.tournaments (starts_at);
CREATE INDEX IF NOT EXISTS idx_tournaments_is_test ON public.tournaments (is_test_data);

-- Ensure tournaments SELECT policy remains strict (drafts never exposed to normal users)
DROP POLICY IF EXISTS tournaments_select_policy ON public.tournaments;
CREATE POLICY tournaments_select_policy
  ON public.tournaments
  FOR SELECT
  TO authenticated
  USING (
    public.is_console_staff()
    OR status IN ('upcoming', 'live', 'completed')
  );

-- ---------------------------------------------------------------------------
-- 2. User Preferences (synced per user)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.user_preferences (
  user_id uuid PRIMARY KEY REFERENCES public.profiles(id) ON DELETE CASCADE,
  appearance_mode text NOT NULL DEFAULT 'system' CHECK (appearance_mode IN ('system', 'light', 'dark')),
  match_reminders boolean NOT NULL DEFAULT true,
  room_credentials boolean NOT NULL DEFAULT true,
  wallet_alerts boolean NOT NULL DEFAULT true,
  team_invites boolean NOT NULL DEFAULT true,
  login_alerts boolean NOT NULL DEFAULT true,
  confirm_withdrawals boolean NOT NULL DEFAULT true,
  updated_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.user_preferences ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.user_preferences FROM PUBLIC, anon;
GRANT SELECT, INSERT, UPDATE ON TABLE public.user_preferences TO authenticated;

DROP POLICY IF EXISTS user_preferences_select_own ON public.user_preferences;
CREATE POLICY user_preferences_select_own ON public.user_preferences
  FOR SELECT TO authenticated
  USING (auth.uid() = user_id);

DROP POLICY IF EXISTS user_preferences_insert_own ON public.user_preferences;
CREATE POLICY user_preferences_insert_own ON public.user_preferences
  FOR INSERT TO authenticated
  WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS user_preferences_update_own ON public.user_preferences;
CREATE POLICY user_preferences_update_own ON public.user_preferences
  FOR UPDATE TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);

-- ---------------------------------------------------------------------------
-- 3. Teams, Members, Invitations & Join Requests
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.teams (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name text NOT NULL CHECK (char_length(btrim(name)) BETWEEN 3 AND 24),
  code text NOT NULL UNIQUE CHECK (code ~ '^#[A-Z]{3}[0-9]{4}$'),
  description text NOT NULL DEFAULT '' CHECK (char_length(description) <= 120),
  logo_url text,
  visibility text NOT NULL DEFAULT 'public' CHECK (visibility IN ('public', 'private')),
  requires_approval boolean NOT NULL DEFAULT false,
  leader_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE RESTRICT,
  is_verified boolean NOT NULL DEFAULT false,
  status text NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'disbanded', 'suspended')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_teams_name_active_lower
  ON public.teams (lower(btrim(name)))
  WHERE status = 'active';
CREATE INDEX IF NOT EXISTS idx_teams_visibility_status ON public.teams (visibility, status);
CREATE INDEX IF NOT EXISTS idx_teams_leader_id ON public.teams (leader_id);

ALTER TABLE public.teams ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.teams FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.teams FROM authenticated;
GRANT SELECT ON TABLE public.teams TO authenticated;

CREATE TABLE IF NOT EXISTS public.team_members (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id uuid NOT NULL REFERENCES public.teams(id) ON DELETE CASCADE,
  user_id uuid NOT NULL UNIQUE REFERENCES public.profiles(id) ON DELETE CASCADE,
  role text NOT NULL DEFAULT 'member' CHECK (role IN ('leader', 'member')),
  joined_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_team_members_team_id ON public.team_members (team_id);

ALTER TABLE public.team_members ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.team_members FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.team_members FROM authenticated;
GRANT SELECT ON TABLE public.team_members TO authenticated;

CREATE TABLE IF NOT EXISTS public.team_invitations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id uuid NOT NULL REFERENCES public.teams(id) ON DELETE CASCADE,
  invitee_user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  invited_by uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'accepted', 'declined', 'cancelled')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_team_invitations_pending_unique
  ON public.team_invitations (team_id, invitee_user_id)
  WHERE status = 'pending';
CREATE INDEX IF NOT EXISTS idx_team_invitations_invitee ON public.team_invitations (invitee_user_id, status);

ALTER TABLE public.team_invitations ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.team_invitations FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.team_invitations FROM authenticated;
GRANT SELECT ON TABLE public.team_invitations TO authenticated;

CREATE TABLE IF NOT EXISTS public.team_join_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  team_id uuid NOT NULL REFERENCES public.teams(id) ON DELETE CASCADE,
  applicant_user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'accepted', 'rejected', 'cancelled')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_team_join_requests_pending_unique
  ON public.team_join_requests (team_id, applicant_user_id)
  WHERE status = 'pending';
CREATE INDEX IF NOT EXISTS idx_team_join_requests_team_status ON public.team_join_requests (team_id, status);

ALTER TABLE public.team_join_requests ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.team_join_requests FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.team_join_requests FROM authenticated;
GRANT SELECT ON TABLE public.team_join_requests TO authenticated;

DROP POLICY IF EXISTS teams_select_policy ON public.teams;
CREATE POLICY teams_select_policy ON public.teams
  FOR SELECT TO authenticated
  USING (
    public.is_console_staff()
    OR (status = 'active' AND (
      visibility = 'public'
      OR leader_id = auth.uid()
      OR EXISTS (
        SELECT 1 FROM public.team_members tm
        WHERE tm.team_id = teams.id AND tm.user_id = auth.uid()
      )
      OR EXISTS (
        SELECT 1 FROM public.team_invitations ti
        WHERE ti.team_id = teams.id AND ti.invitee_user_id = auth.uid() AND ti.status = 'pending'
      )
    ))
  );

DROP POLICY IF EXISTS team_members_select_policy ON public.team_members;
CREATE POLICY team_members_select_policy ON public.team_members
  FOR SELECT TO authenticated
  USING (
    public.is_console_staff()
    OR user_id = auth.uid()
    OR EXISTS (
      SELECT 1 FROM public.teams t
      WHERE t.id = team_members.team_id
        AND t.status = 'active'
        AND (t.visibility = 'public' OR t.leader_id = auth.uid())
    )
    OR EXISTS (
      SELECT 1 FROM public.team_members self_m
      WHERE self_m.team_id = team_members.team_id AND self_m.user_id = auth.uid()
    )
  );

DROP POLICY IF EXISTS team_invitations_select_policy ON public.team_invitations;
CREATE POLICY team_invitations_select_policy ON public.team_invitations
  FOR SELECT TO authenticated
  USING (
    public.is_console_staff()
    OR invitee_user_id = auth.uid()
    OR EXISTS (
      SELECT 1 FROM public.teams t
      WHERE t.id = team_invitations.team_id AND t.leader_id = auth.uid()
    )
  );

DROP POLICY IF EXISTS team_join_requests_select_policy ON public.team_join_requests;
CREATE POLICY team_join_requests_select_policy ON public.team_join_requests
  FOR SELECT TO authenticated
  USING (
    public.is_console_staff()
    OR applicant_user_id = auth.uid()
    OR EXISTS (
      SELECT 1 FROM public.teams t
      WHERE t.id = team_join_requests.team_id AND t.leader_id = auth.uid()
    )
  );

-- ---------------------------------------------------------------------------
-- 4. Tournament Registrations, Matches & Match Participants (Results)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.tournament_registrations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tournament_id uuid NOT NULL REFERENCES public.tournaments(id) ON DELETE CASCADE,
  user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  team_id uuid REFERENCES public.teams(id) ON DELETE SET NULL,
  slot_number integer NOT NULL CHECK (slot_number > 0),
  status text NOT NULL DEFAULT 'confirmed' CHECK (status IN ('confirmed', 'checked_in', 'live', 'completed', 'cancelled', 'disqualified')),
  entry_fee_paid numeric(12, 2) NOT NULL DEFAULT 0 CHECK (entry_fee_paid >= 0),
  registered_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tournament_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_tournament_registrations_user ON public.tournament_registrations (user_id);
CREATE INDEX IF NOT EXISTS idx_tournament_registrations_tournament ON public.tournament_registrations (tournament_id, slot_number);

ALTER TABLE public.tournament_registrations ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.tournament_registrations FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.tournament_registrations FROM authenticated;
GRANT SELECT ON TABLE public.tournament_registrations TO authenticated;

DROP POLICY IF EXISTS tournament_registrations_select_policy ON public.tournament_registrations;
CREATE POLICY tournament_registrations_select_policy ON public.tournament_registrations
  FOR SELECT TO authenticated
  USING (public.is_console_staff() OR user_id = auth.uid());

CREATE TABLE IF NOT EXISTS public.matches (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tournament_id uuid NOT NULL REFERENCES public.tournaments(id) ON DELETE CASCADE,
  round_number integer NOT NULL DEFAULT 1 CHECK (round_number > 0),
  match_number integer NOT NULL DEFAULT 1 CHECK (match_number > 0),
  stage_label text NOT NULL DEFAULT 'Qualifier',
  title text NOT NULL CHECK (char_length(btrim(title)) >= 3),
  map_name text,
  scheduled_at timestamptz,
  status text NOT NULL DEFAULT 'scheduled' CHECK (status IN ('scheduled', 'live', 'completed', 'cancelled')),
  room_id text,
  room_password text,
  is_room_published boolean NOT NULL DEFAULT false,
  room_published_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tournament_id, round_number, match_number)
);

CREATE INDEX IF NOT EXISTS idx_matches_tournament ON public.matches (tournament_id, round_number, match_number);
CREATE INDEX IF NOT EXISTS idx_matches_status ON public.matches (status);

ALTER TABLE public.matches ENABLE ROW LEVEL SECURITY;
-- Room credentials MUST NEVER be directly queried by clients; only console staff read table directly.
-- Players read published room creds & schedule via SECURITY DEFINER RPCs.
REVOKE ALL ON TABLE public.matches FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.matches TO authenticated;

DROP POLICY IF EXISTS matches_staff_select_policy ON public.matches;
CREATE POLICY matches_staff_select_policy ON public.matches
  FOR SELECT TO authenticated
  USING (public.is_console_staff());

CREATE TABLE IF NOT EXISTS public.match_participants (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  match_id uuid NOT NULL REFERENCES public.matches(id) ON DELETE CASCADE,
  registration_id uuid NOT NULL REFERENCES public.tournament_registrations(id) ON DELETE CASCADE,
  user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  team_id uuid REFERENCES public.teams(id) ON DELETE SET NULL,
  final_rank integer CHECK (final_rank IS NULL OR final_rank > 0),
  kills integer CHECK (kills IS NULL OR kills >= 0),
  placement_points integer CHECK (placement_points IS NULL OR placement_points >= 0),
  kill_points integer CHECK (kill_points IS NULL OR kill_points >= 0),
  total_points integer CHECK (total_points IS NULL OR total_points >= 0),
  prize_earned numeric(12, 2) NOT NULL DEFAULT 0 CHECK (prize_earned >= 0),
  final_score text,
  match_result_label text,
  is_result_verified boolean NOT NULL DEFAULT false,
  verified_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (match_id, registration_id)
);

CREATE INDEX IF NOT EXISTS idx_match_participants_user ON public.match_participants (user_id, is_result_verified);
CREATE INDEX IF NOT EXISTS idx_match_participants_match ON public.match_participants (match_id);

ALTER TABLE public.match_participants ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.match_participants FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.match_participants FROM authenticated;
GRANT SELECT ON TABLE public.match_participants TO authenticated;

DROP POLICY IF EXISTS match_participants_select_policy ON public.match_participants;
CREATE POLICY match_participants_select_policy ON public.match_participants
  FOR SELECT TO authenticated
  USING (
    public.is_console_staff()
    OR (user_id = auth.uid() AND is_result_verified = true)
  );

-- ---------------------------------------------------------------------------
-- 5. Economy: Wallets & Transactions (server-only mutations via RPC)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.wallets (
  user_id uuid PRIMARY KEY REFERENCES public.profiles(id) ON DELETE CASCADE,
  deposit_balance numeric(12, 2) NOT NULL DEFAULT 0.00 CHECK (deposit_balance >= 0),
  winning_balance numeric(12, 2) NOT NULL DEFAULT 0.00 CHECK (winning_balance >= 0),
  currency text NOT NULL DEFAULT 'INR',
  updated_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.wallets ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.wallets FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.wallets FROM authenticated;
GRANT SELECT ON TABLE public.wallets TO authenticated;

DROP POLICY IF EXISTS wallets_select_own ON public.wallets;
CREATE POLICY wallets_select_own ON public.wallets
  FOR SELECT TO authenticated
  USING (public.is_console_staff() OR user_id = auth.uid());

CREATE OR REPLACE FUNCTION public.ensure_wallet_for_profile()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  INSERT INTO public.wallets (user_id)
  VALUES (NEW.id)
  ON CONFLICT (user_id) DO NOTHING;
  INSERT INTO public.user_preferences (user_id)
  VALUES (NEW.id)
  ON CONFLICT (user_id) DO NOTHING;
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_profiles_init_wallet_and_prefs ON public.profiles;
CREATE TRIGGER trg_profiles_init_wallet_and_prefs
  AFTER INSERT ON public.profiles
  FOR EACH ROW
  EXECUTE FUNCTION public.ensure_wallet_for_profile();

-- Backfill wallets & preferences for any existing profiles without touching existing profile rows
INSERT INTO public.wallets (user_id)
SELECT id FROM public.profiles
ON CONFLICT (user_id) DO NOTHING;

INSERT INTO public.user_preferences (user_id)
SELECT id FROM public.profiles
ON CONFLICT (user_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS public.transactions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  type text NOT NULL CHECK (type IN ('deposit', 'withdrawal', 'entry_fee', 'winnings', 'refund')),
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'success', 'failed', 'cancelled')),
  amount numeric(12, 2) NOT NULL CHECK (amount > 0),
  title text NOT NULL CHECK (char_length(btrim(title)) >= 2),
  reference_id text NOT NULL UNIQUE,
  payment_reference text,
  tournament_id uuid REFERENCES public.tournaments(id) ON DELETE SET NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_transactions_user_created ON public.transactions (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_transactions_status ON public.transactions (status);

ALTER TABLE public.transactions ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.transactions FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.transactions FROM authenticated;
GRANT SELECT ON TABLE public.transactions TO authenticated;

DROP POLICY IF EXISTS transactions_select_own ON public.transactions;
CREATE POLICY transactions_select_own ON public.transactions
  FOR SELECT TO authenticated
  USING (public.is_console_staff() OR user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- 6. Notifications
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.notifications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  category text NOT NULL DEFAULT 'system' CHECK (category IN ('matches', 'team', 'wallet', 'system')),
  title text NOT NULL CHECK (char_length(btrim(title)) >= 2),
  description text NOT NULL DEFAULT '',
  is_read boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_notifications_user_created ON public.notifications (user_id, created_at DESC);

ALTER TABLE public.notifications ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.notifications FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.notifications FROM authenticated;
GRANT SELECT ON TABLE public.notifications TO authenticated;

DROP POLICY IF EXISTS notifications_select_own ON public.notifications;
CREATE POLICY notifications_select_own ON public.notifications
  FOR SELECT TO authenticated
  USING (public.is_console_staff() OR user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- 7. Support Tickets, Messages & FAQs
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.support_tickets (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  ticket_code text NOT NULL UNIQUE,
  user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  subject text NOT NULL CHECK (char_length(btrim(subject)) BETWEEN 3 AND 120),
  category text NOT NULL CHECK (char_length(btrim(category)) BETWEEN 2 AND 60),
  message text NOT NULL CHECK (char_length(btrim(message)) BETWEEN 5 AND 2000),
  status text NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'in_review', 'resolved', 'closed')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  resolved_at timestamptz
);

CREATE INDEX IF NOT EXISTS idx_support_tickets_user_created ON public.support_tickets (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_support_tickets_status ON public.support_tickets (status);

ALTER TABLE public.support_tickets ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.support_tickets FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.support_tickets FROM authenticated;
GRANT SELECT ON TABLE public.support_tickets TO authenticated;

DROP POLICY IF EXISTS support_tickets_select_own ON public.support_tickets;
CREATE POLICY support_tickets_select_own ON public.support_tickets
  FOR SELECT TO authenticated
  USING (public.is_console_staff() OR user_id = auth.uid());

CREATE TABLE IF NOT EXISTS public.support_ticket_messages (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  ticket_id uuid NOT NULL REFERENCES public.support_tickets(id) ON DELETE CASCADE,
  sender_user_id uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
  body text NOT NULL CHECK (char_length(btrim(body)) BETWEEN 1 AND 2000),
  is_staff_reply boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_support_ticket_messages_ticket ON public.support_ticket_messages (ticket_id, created_at ASC);

ALTER TABLE public.support_ticket_messages ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.support_ticket_messages FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.support_ticket_messages FROM authenticated;
GRANT SELECT ON TABLE public.support_ticket_messages TO authenticated;

DROP POLICY IF EXISTS support_ticket_messages_select ON public.support_ticket_messages;
CREATE POLICY support_ticket_messages_select ON public.support_ticket_messages
  FOR SELECT TO authenticated
  USING (
    public.is_console_staff()
    OR EXISTS (
      SELECT 1 FROM public.support_tickets st
      WHERE st.id = support_ticket_messages.ticket_id AND st.user_id = auth.uid()
    )
  );

CREATE TABLE IF NOT EXISTS public.faqs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  slug text NOT NULL UNIQUE,
  category text NOT NULL,
  question text NOT NULL,
  answer text NOT NULL,
  sort_order integer NOT NULL DEFAULT 0,
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE public.faqs ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.faqs FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.faqs FROM authenticated;
GRANT SELECT ON TABLE public.faqs TO authenticated;

DROP POLICY IF EXISTS faqs_select_active ON public.faqs;
CREATE POLICY faqs_select_active ON public.faqs
  FOR SELECT TO authenticated
  USING (is_active = true OR public.is_console_staff());

-- ---------------------------------------------------------------------------
-- 8. Helper Function: Push Notification internally
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.internal_push_notification(
  p_user_id uuid,
  p_category text,
  p_title text,
  p_description text
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  INSERT INTO public.notifications (user_id, category, title, description)
  VALUES (
    p_user_id,
    CASE WHEN p_category IN ('matches', 'team', 'wallet', 'system') THEN p_category ELSE 'system' END,
    btrim(p_title),
    btrim(coalesce(p_description, ''))
  );
END;
$$;

REVOKE ALL ON FUNCTION public.internal_push_notification(uuid, text, text, text) FROM PUBLIC, anon, authenticated;

-- ---------------------------------------------------------------------------
-- 9. Tournament Read & Registration RPCs
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_tournament_slots(p_tournament_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_tournament public.tournaments;
  v_result jsonb;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_tournament FROM public.tournaments WHERE id = p_tournament_id;
  IF v_tournament.id IS NULL THEN
    RETURN '[]'::jsonb;
  END IF;

  IF NOT public.is_console_staff() AND v_tournament.status NOT IN ('upcoming', 'live', 'completed') THEN
    RETURN '[]'::jsonb;
  END IF;

  SELECT coalesce(
    jsonb_agg(
      jsonb_build_object(
        'slot_number', r.slot_number,
        'team_name', t.name,
        'username', coalesce(p.username, 'player'),
        'ign', coalesce(nullif(p.ign, ''), coalesce(p.username, 'Player')),
        'is_current_user', (r.user_id = v_uid),
        'status', r.status
      ) ORDER BY r.slot_number ASC, r.registered_at ASC
    ), '[]'::jsonb
  ) INTO v_result
  FROM public.tournament_registrations r
  JOIN public.profiles p ON p.id = r.user_id
  LEFT JOIN public.teams t ON t.id = r.team_id
  WHERE r.tournament_id = p_tournament_id
    AND r.status IN ('confirmed', 'checked_in', 'live', 'completed');

  RETURN v_result;
END;
$$;

REVOKE ALL ON FUNCTION public.get_tournament_slots(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_tournament_slots(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.get_tournament_matches(p_tournament_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_tournament public.tournaments;
  v_is_registered boolean := false;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_tournament FROM public.tournaments WHERE id = p_tournament_id;
  IF v_tournament.id IS NULL THEN
    RETURN '[]'::jsonb;
  END IF;

  IF NOT public.is_console_staff() AND v_tournament.status NOT IN ('upcoming', 'live', 'completed') THEN
    RETURN '[]'::jsonb;
  END IF;

  SELECT EXISTS (
    SELECT 1 FROM public.tournament_registrations r
    WHERE r.tournament_id = p_tournament_id
      AND r.user_id = v_uid
      AND r.status IN ('confirmed', 'checked_in', 'live', 'completed')
  ) INTO v_is_registered;

  RETURN coalesce(
    (
      SELECT jsonb_agg(
        jsonb_build_object(
          'id', m.id,
          'round_number', m.round_number,
          'match_number', m.match_number,
          'stage_label', m.stage_label,
          'title', m.title,
          'map_name', m.map_name,
          'scheduled_at', m.scheduled_at,
          'status', m.status,
          'is_room_published', (m.is_room_published AND (v_is_registered OR public.is_console_staff())),
          'room_id', CASE WHEN m.is_room_published AND (v_is_registered OR public.is_console_staff()) THEN m.room_id ELSE NULL END,
          'room_password', CASE WHEN m.is_room_published AND (v_is_registered OR public.is_console_staff()) THEN m.room_password ELSE NULL END,
          'room_published_at', m.room_published_at
        ) ORDER BY m.round_number ASC, m.match_number ASC
      )
      FROM public.matches m
      WHERE m.tournament_id = p_tournament_id
    ), '[]'::jsonb
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_tournament_matches(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_tournament_matches(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.get_my_registrations()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  RETURN coalesce(
    (
      SELECT jsonb_agg(
        jsonb_build_object(
          'id', r.id,
          'tournament_id', r.tournament_id,
          'slot_number', r.slot_number,
          'status', r.status,
          'entry_fee_paid', r.entry_fee_paid,
          'registered_at', r.registered_at,
          'is_room_published', coalesce(m.is_room_published, false),
          'room_id', CASE WHEN coalesce(m.is_room_published, false) THEN m.room_id ELSE NULL END,
          'room_password', CASE WHEN coalesce(m.is_room_published, false) THEN m.room_password ELSE NULL END,
          'room_published_at', m.room_published_at,
          'final_rank', mp.final_rank,
          'prize_earned', coalesce(mp.prize_earned, 0),
          'kills', mp.kills,
          'placement_points', mp.placement_points,
          'kill_points', mp.kill_points,
          'total_points', mp.total_points,
          'match_result_label', mp.match_result_label,
          'final_score', mp.final_score,
          'is_result_published', coalesce(mp.is_result_verified, false)
        ) ORDER BY r.registered_at DESC
      )
      FROM public.tournament_registrations r
      LEFT JOIN LATERAL (
        SELECT mm.*
        FROM public.matches mm
        WHERE mm.tournament_id = r.tournament_id
        ORDER BY (mm.status = 'live') DESC, (mm.is_room_published = true) DESC, mm.round_number ASC, mm.match_number ASC
        LIMIT 1
      ) m ON true
      LEFT JOIN LATERAL (
        SELECT p.*
        FROM public.match_participants p
        WHERE p.registration_id = r.id AND p.is_result_verified = true
        ORDER BY p.verified_at DESC NULLS LAST, p.updated_at DESC
        LIMIT 1
      ) mp ON true
      WHERE r.user_id = v_uid
    ), '[]'::jsonb
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_my_registrations() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_my_registrations() TO authenticated;

CREATE OR REPLACE FUNCTION public.register_for_tournament(
  p_tournament_id uuid,
  p_team_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_profile public.profiles;
  v_tournament public.tournaments;
  v_wallet public.wallets;
  v_existing uuid;
  v_fee numeric(12, 2);
  v_from_deposit numeric(12, 2);
  v_from_winning numeric(12, 2);
  v_next_slot integer;
  v_reg public.tournament_registrations;
  v_resolved_team_id uuid := NULL;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_profile FROM public.profiles WHERE id = v_uid;
  IF v_profile.id IS NULL THEN
    RAISE EXCEPTION 'Complete your player profile before registering' USING ERRCODE = '22023';
  END IF;

  IF v_profile.account_status <> 'active' THEN
    RAISE EXCEPTION 'Your account is currently % and cannot register for tournaments', v_profile.account_status USING ERRCODE = '42501';
  END IF;

  IF v_profile.registration_step < 3 OR coalesce(btrim(v_profile.ign), '') = '' OR coalesce(btrim(v_profile.game_uid), '') = '' THEN
    RAISE EXCEPTION 'Complete your Free Fire IGN and UID in your profile before registering' USING ERRCODE = '22023';
  END IF;

  SELECT * INTO v_tournament FROM public.tournaments WHERE id = p_tournament_id FOR UPDATE;
  IF v_tournament.id IS NULL THEN
    RAISE EXCEPTION 'Tournament not found' USING ERRCODE = 'P0002';
  END IF;

  IF v_tournament.status <> 'upcoming' THEN
    RAISE EXCEPTION 'Registration is closed for % tournaments', v_tournament.status USING ERRCODE = '22023';
  END IF;

  IF v_tournament.registration_deadline IS NOT NULL AND now() > v_tournament.registration_deadline THEN
    RAISE EXCEPTION 'Registration deadline has passed' USING ERRCODE = '22023';
  END IF;

  SELECT id INTO v_existing
  FROM public.tournament_registrations
  WHERE tournament_id = p_tournament_id AND user_id = v_uid;
  IF v_existing IS NOT NULL THEN
    RAISE EXCEPTION 'You are already registered for this tournament' USING ERRCODE = '23505';
  END IF;

  IF v_tournament.max_slots IS NULL OR v_tournament.filled_slots >= v_tournament.max_slots THEN
    RAISE EXCEPTION 'All tournament slots are currently filled' USING ERRCODE = '22023';
  END IF;

  IF v_tournament.tournament_type IN ('Duo', 'Squad') THEN
    IF p_team_id IS NOT NULL THEN
      IF NOT EXISTS (
        SELECT 1 FROM public.team_members tm
        WHERE tm.team_id = p_team_id AND tm.user_id = v_uid
      ) THEN
        RAISE EXCEPTION 'You are not a member of the selected team' USING ERRCODE = '42501';
      END IF;
      v_resolved_team_id := p_team_id;
    ELSE
      SELECT tm.team_id INTO v_resolved_team_id
      FROM public.team_members tm
      WHERE tm.user_id = v_uid
      LIMIT 1;
    END IF;
  END IF;

  INSERT INTO public.wallets (user_id) VALUES (v_uid) ON CONFLICT (user_id) DO NOTHING;
  SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid FOR UPDATE;

  v_fee := coalesce(v_tournament.entry_fee, 0);
  IF (v_wallet.deposit_balance + v_wallet.winning_balance) < v_fee THEN
    RAISE EXCEPTION 'Insufficient wallet balance. Required: ₹%, Available: ₹%',
      v_fee, (v_wallet.deposit_balance + v_wallet.winning_balance)
      USING ERRCODE = '22023';
  END IF;

  IF v_fee > 0 THEN
    v_from_deposit := least(v_fee, v_wallet.deposit_balance);
    v_from_winning := v_fee - v_from_deposit;

    UPDATE public.wallets
    SET
      deposit_balance = deposit_balance - v_from_deposit,
      winning_balance = winning_balance - v_from_winning,
      updated_at = now()
    WHERE user_id = v_uid;

    INSERT INTO public.transactions (
      user_id, type, status, amount, title, reference_id, tournament_id
    )
    VALUES (
      v_uid,
      'entry_fee',
      'success',
      v_fee,
      v_tournament.title || ' Entry',
      'ENT-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
      p_tournament_id
    );
  END IF;

  SELECT coalesce(max(slot_number), 0) + 1 INTO v_next_slot
  FROM public.tournament_registrations
  WHERE tournament_id = p_tournament_id;

  INSERT INTO public.tournament_registrations (
    tournament_id, user_id, team_id, slot_number, status, entry_fee_paid
  )
  VALUES (
    p_tournament_id, v_uid, v_resolved_team_id, v_next_slot, 'confirmed', v_fee
  )
  RETURNING * INTO v_reg;

  UPDATE public.tournaments
  SET filled_slots = filled_slots + 1, updated_at = now()
  WHERE id = p_tournament_id;

  PERFORM public.internal_push_notification(
    v_uid,
    'matches',
    'Registered: ' || v_tournament.title,
    'Slot #' || v_next_slot || ' confirmed. Room credentials will appear once published by organizers.'
  );

  RETURN jsonb_build_object(
    'id', v_reg.id,
    'tournament_id', v_reg.tournament_id,
    'slot_number', v_reg.slot_number,
    'status', v_reg.status,
    'entry_fee_paid', v_reg.entry_fee_paid,
    'registered_at', v_reg.registered_at
  );
END;
$$;

REVOKE ALL ON FUNCTION public.register_for_tournament(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.register_for_tournament(uuid, uuid) TO authenticated;

-- ---------------------------------------------------------------------------
-- 10. Wallet Request RPCs (NO fake instant money!)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.request_wallet_deposit(
  p_amount numeric,
  p_payment_reference text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_ref text := btrim(coalesce(p_payment_reference, ''));
  v_tx public.transactions;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF p_amount IS NULL OR p_amount < 10 OR p_amount > 50000 THEN
    RAISE EXCEPTION 'Deposit amount must be between ₹10 and ₹50,000' USING ERRCODE = '22023';
  END IF;

  IF char_length(v_ref) < 6 OR char_length(v_ref) > 64 THEN
    RAISE EXCEPTION 'Provide a valid payment reference (6-64 characters)' USING ERRCODE = '22023';
  END IF;

  INSERT INTO public.wallets (user_id) VALUES (v_uid) ON CONFLICT (user_id) DO NOTHING;

  INSERT INTO public.transactions (
    user_id, type, status, amount, title, reference_id, payment_reference
  )
  VALUES (
    v_uid,
    'deposit',
    'pending',
    round(p_amount, 2),
    'Deposit Request (Pending Verification)',
    'DEP-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
    v_ref
  )
  RETURNING * INTO v_tx;

  PERFORM public.internal_push_notification(
    v_uid,
    'wallet',
    'Deposit Request Submitted',
    '₹' || v_tx.amount || ' deposit request (' || v_tx.reference_id || ') is pending payment verification.'
  );

  RETURN jsonb_build_object(
    'id', v_tx.id,
    'type', v_tx.type,
    'status', v_tx.status,
    'amount', v_tx.amount,
    'title', v_tx.title,
    'reference_id', v_tx.reference_id,
    'created_at', v_tx.created_at
  );
END;
$$;

REVOKE ALL ON FUNCTION public.request_wallet_deposit(numeric, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.request_wallet_deposit(numeric, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.request_wallet_withdrawal(
  p_amount numeric,
  p_payout_note text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_note text := btrim(coalesce(p_payout_note, ''));
  v_wallet public.wallets;
  v_tx public.transactions;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF p_amount IS NULL OR p_amount < 50 OR p_amount > 50000 THEN
    RAISE EXCEPTION 'Withdrawal amount must be between ₹50 and ₹50,000' USING ERRCODE = '22023';
  END IF;

  IF char_length(v_note) < 5 OR char_length(v_note) > 80 THEN
    RAISE EXCEPTION 'Provide a valid UPI ID or payout reference' USING ERRCODE = '22023';
  END IF;

  INSERT INTO public.wallets (user_id) VALUES (v_uid) ON CONFLICT (user_id) DO NOTHING;
  SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid FOR UPDATE;

  IF v_wallet.winning_balance < round(p_amount, 2) THEN
    RAISE EXCEPTION 'Only Winning Balance (₹%) can be withdrawn', v_wallet.winning_balance USING ERRCODE = '22023';
  END IF;

  UPDATE public.wallets
  SET winning_balance = winning_balance - round(p_amount, 2), updated_at = now()
  WHERE user_id = v_uid;

  INSERT INTO public.transactions (
    user_id, type, status, amount, title, reference_id, payment_reference
  )
  VALUES (
    v_uid,
    'withdrawal',
    'pending',
    round(p_amount, 2),
    'Withdrawal Request (Pending Payout)',
    'WDR-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
    v_note
  )
  RETURNING * INTO v_tx;

  PERFORM public.internal_push_notification(
    v_uid,
    'wallet',
    'Withdrawal Request Queued',
    '₹' || v_tx.amount || ' withdrawal (' || v_tx.reference_id || ') is pending admin payout review.'
  );

  RETURN jsonb_build_object(
    'id', v_tx.id,
    'type', v_tx.type,
    'status', v_tx.status,
    'amount', v_tx.amount,
    'title', v_tx.title,
    'reference_id', v_tx.reference_id,
    'created_at', v_tx.created_at
  );
END;
$$;

REVOKE ALL ON FUNCTION public.request_wallet_withdrawal(numeric, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.request_wallet_withdrawal(numeric, text) TO authenticated;

-- ---------------------------------------------------------------------------
-- 11. Leaderboard & Player Stats RPC (aggregated strictly from verified results)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_leaderboard(p_category text DEFAULT 'overall')
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_cat text := initcap(lower(btrim(coalesce(p_category, 'overall'))));
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF v_cat NOT IN ('Overall', 'Solo', 'Duo', 'Squad') THEN
    v_cat := 'Overall';
  END IF;

  RETURN coalesce(
    (
      WITH stats AS (
        SELECT
          mp.user_id,
          coalesce(nullif(p.ign, ''), coalesce(p.username, 'Player')) AS player_name,
          coalesce(p.username, 'player') AS username,
          coalesce(sum(coalesce(mp.total_points, 0)), 0)::int AS points,
          count(*) FILTER (WHERE mp.final_rank = 1)::int AS wins,
          count(*)::int AS matches,
          coalesce(sum(mp.prize_earned), 0)::numeric(12, 2) AS earnings
        FROM public.match_participants mp
        JOIN public.matches m ON m.id = mp.match_id
        JOIN public.tournaments t ON t.id = m.tournament_id
        JOIN public.profiles p ON p.id = mp.user_id
        WHERE mp.is_result_verified = true
          AND (v_cat = 'Overall' OR t.tournament_type = v_cat)
        GROUP BY mp.user_id, p.ign, p.username
      ),
      ranked AS (
        SELECT
          row_number() OVER (ORDER BY points DESC, wins DESC, earnings DESC, username ASC)::int AS rank,
          user_id, player_name, username, points, wins, matches, earnings
        FROM stats
        LIMIT 50
      )
      SELECT jsonb_agg(
        jsonb_build_object(
          'rank', rank,
          'player_name', player_name,
          'username', username,
          'points', points,
          'wins', wins,
          'matches', matches,
          'earnings', earnings,
          'is_current_user', (user_id = v_uid)
        ) ORDER BY rank ASC
      )
      FROM ranked
    ), '[]'::jsonb
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_leaderboard(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_leaderboard(text) TO authenticated;

CREATE OR REPLACE FUNCTION public.get_my_player_stats()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_matches integer := 0;
  v_wins integer := 0;
  v_earnings numeric(12, 2) := 0;
  v_rank integer := 0;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT
    count(*)::int,
    count(*) FILTER (WHERE mp.final_rank = 1)::int,
    coalesce(sum(mp.prize_earned), 0)
  INTO v_matches, v_wins, v_earnings
  FROM public.match_participants mp
  WHERE mp.user_id = v_uid AND mp.is_result_verified = true;

  SELECT r.rank INTO v_rank
  FROM (
    SELECT
      mp.user_id,
      row_number() OVER (
        ORDER BY coalesce(sum(coalesce(mp.total_points, 0)), 0) DESC,
                 count(*) FILTER (WHERE mp.final_rank = 1) DESC,
                 coalesce(sum(mp.prize_earned), 0) DESC
      )::int AS rank
    FROM public.match_participants mp
    WHERE mp.is_result_verified = true
    GROUP BY mp.user_id
  ) r
  WHERE r.user_id = v_uid;

  RETURN jsonb_build_object(
    'matches_played', v_matches,
    'tournaments_won', v_wins,
    'total_earnings', v_earnings,
    'current_rank', coalesce(v_rank, 0)
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_my_player_stats() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_my_player_stats() TO authenticated;

-- ---------------------------------------------------------------------------
-- 12. Team Management Transactional RPCs (safe public snapshots + full RBAC)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_teams_snapshot()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_current_team_id uuid;
  v_teams jsonb;
  v_invitations jsonb;
  v_requests jsonb;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT tm.team_id INTO v_current_team_id
  FROM public.team_members tm
  JOIN public.teams t ON t.id = tm.team_id
  WHERE tm.user_id = v_uid AND t.status = 'active'
  LIMIT 1;

  SELECT coalesce(
    jsonb_agg(
      jsonb_build_object(
        'id', t.id,
        'name', t.name,
        'code', t.code,
        'description', t.description,
        'logo_url', t.logo_url,
        'visibility', t.visibility,
        'requires_approval', t.requires_approval,
        'leader_username', coalesce(lp.username, 'leader'),
        'created_at', t.created_at,
        'members', coalesce(
          (
            SELECT jsonb_agg(
              jsonb_build_object(
                'username', coalesce(mp.username, 'player'),
                'display_name', coalesce(nullif(mp.ign, ''), coalesce(mp.username, 'Player')),
                'ign', coalesce(nullif(mp.ign, ''), coalesce(mp.username, 'Player')),
                'uid', CASE WHEN tm.user_id = v_uid OR t.id = v_current_team_id THEN coalesce(mp.game_uid, '') ELSE '' END,
                'role', tm.role,
                'joined_at', tm.joined_at,
                'is_current_user', (tm.user_id = v_uid)
              ) ORDER BY (tm.role = 'leader') DESC, tm.joined_at ASC
            )
            FROM public.team_members tm
            JOIN public.profiles mp ON mp.id = tm.user_id
            WHERE tm.team_id = t.id
          ), '[]'::jsonb
        )
      ) ORDER BY t.created_at DESC
    ), '[]'::jsonb
  ) INTO v_teams
  FROM public.teams t
  JOIN public.profiles lp ON lp.id = t.leader_id
  WHERE t.status = 'active'
    AND (
      t.visibility = 'public'
      OR t.id = v_current_team_id
      OR EXISTS (
        SELECT 1 FROM public.team_invitations ti
        WHERE ti.team_id = t.id AND ti.invitee_user_id = v_uid AND ti.status = 'pending'
      )
    );

  SELECT coalesce(
    jsonb_agg(
      jsonb_build_object(
        'id', ti.id,
        'team_id', ti.team_id,
        'team_name', t.name,
        'team_logo_url', t.logo_url,
        'team_leader_username', coalesce(lp.username, 'leader'),
        'member_count', (SELECT count(*)::int FROM public.team_members tm WHERE tm.team_id = t.id),
        'invitee_username', coalesce(ip.username, 'player'),
        'status', ti.status,
        'created_at', ti.created_at
      ) ORDER BY ti.created_at DESC
    ), '[]'::jsonb
  ) INTO v_invitations
  FROM public.team_invitations ti
  JOIN public.teams t ON t.id = ti.team_id
  JOIN public.profiles lp ON lp.id = t.leader_id
  JOIN public.profiles ip ON ip.id = ti.invitee_user_id
  WHERE t.status = 'active'
    AND (ti.invitee_user_id = v_uid OR t.leader_id = v_uid);

  SELECT coalesce(
    jsonb_agg(
      jsonb_build_object(
        'id', jr.id,
        'team_id', jr.team_id,
        'applicant_username', coalesce(ap.username, 'player'),
        'applicant_display_name', coalesce(nullif(ap.ign, ''), coalesce(ap.username, 'Player')),
        'applicant_ign', coalesce(nullif(ap.ign, ''), coalesce(ap.username, 'Player')),
        'applicant_uid', CASE WHEN t.leader_id = v_uid OR jr.applicant_user_id = v_uid THEN coalesce(ap.game_uid, '') ELSE '' END,
        'status', jr.status,
        'created_at', jr.created_at
      ) ORDER BY jr.created_at DESC
    ), '[]'::jsonb
  ) INTO v_requests
  FROM public.team_join_requests jr
  JOIN public.teams t ON t.id = jr.team_id
  JOIN public.profiles ap ON ap.id = jr.applicant_user_id
  WHERE t.status = 'active'
    AND (jr.applicant_user_id = v_uid OR t.leader_id = v_uid);

  RETURN jsonb_build_object(
    'current_team_id', v_current_team_id,
    'teams', v_teams,
    'invitations', v_invitations,
    'join_requests', v_requests
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_teams_snapshot() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_teams_snapshot() TO authenticated;

CREATE OR REPLACE FUNCTION public.search_public_players(p_query text DEFAULT '')
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_q text := lower(btrim(coalesce(p_query, '')));
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  RETURN coalesce(
    (
      SELECT jsonb_agg(
        jsonb_build_object(
          'username', p.username,
          'display_name', coalesce(nullif(p.ign, ''), p.username),
          'ign', coalesce(nullif(p.ign, ''), p.username),
          'uid', '',
          'current_team_id', tm.team_id
        ) ORDER BY p.username ASC
      )
      FROM public.profiles p
      LEFT JOIN public.team_members tm ON tm.user_id = p.id
      WHERE p.id <> v_uid
        AND p.account_status = 'active'
        AND p.username IS NOT NULL
        AND btrim(p.username) <> ''
        AND (
          v_q = ''
          OR lower(p.username) LIKE '%' || v_q || '%'
          OR lower(coalesce(p.ign, '')) LIKE '%' || v_q || '%'
        )
      LIMIT 30
    ), '[]'::jsonb
  );
END;
$$;

REVOKE ALL ON FUNCTION public.search_public_players(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.search_public_players(text) TO authenticated;

CREATE OR REPLACE FUNCTION public.find_team_by_code(p_code text)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_clean text := upper(replace(btrim(coalesce(p_code, '')), ' ', ''));
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF left(v_clean, 1) <> '#' THEN
    v_clean := '#' || v_clean;
  END IF;

  RETURN (
    SELECT jsonb_build_object(
      'id', t.id,
      'name', t.name,
      'code', t.code,
      'description', t.description,
      'logo_url', t.logo_url,
      'visibility', t.visibility,
      'requires_approval', t.requires_approval,
      'leader_username', coalesce(lp.username, 'leader'),
      'created_at', t.created_at,
      'members', coalesce(
        (
          SELECT jsonb_agg(
            jsonb_build_object(
              'username', coalesce(mp.username, 'player'),
              'display_name', coalesce(nullif(mp.ign, ''), coalesce(mp.username, 'Player')),
              'ign', coalesce(nullif(mp.ign, ''), coalesce(mp.username, 'Player')),
              'uid', '',
              'role', tm.role,
              'joined_at', tm.joined_at,
              'is_current_user', (tm.user_id = v_uid)
            ) ORDER BY (tm.role = 'leader') DESC, tm.joined_at ASC
          )
          FROM public.team_members tm
          JOIN public.profiles mp ON mp.id = tm.user_id
          WHERE tm.team_id = t.id
        ), '[]'::jsonb
      )
    )
    FROM public.teams t
    JOIN public.profiles lp ON lp.id = t.leader_id
    WHERE t.code = v_clean AND t.status = 'active'
    LIMIT 1
  );
END;
$$;

REVOKE ALL ON FUNCTION public.find_team_by_code(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.find_team_by_code(text) TO authenticated;

CREATE OR REPLACE FUNCTION public.create_team(
  p_name text,
  p_description text DEFAULT '',
  p_logo_url text DEFAULT NULL,
  p_visibility text DEFAULT 'public',
  p_requires_approval boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_name text := btrim(coalesce(p_name, ''));
  v_desc text := btrim(coalesce(p_description, ''));
  v_vis text := lower(btrim(coalesce(p_visibility, 'public')));
  v_code text;
  v_letters text := 'ABCDEFGHJKLMNPQRSTUVWXYZ';
  v_team public.teams;
  v_try int;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF EXISTS (SELECT 1 FROM public.team_members WHERE user_id = v_uid) THEN
    RAISE EXCEPTION 'You already belong to a team. Leave or disband it first.' USING ERRCODE = '22023';
  END IF;

  IF char_length(v_name) < 3 OR char_length(v_name) > 24 THEN
    RAISE EXCEPTION 'Team name must be between 3 and 24 characters' USING ERRCODE = '22023';
  END IF;

  IF lower(v_name) ~ '(admin|official|hyper|moderator|staff)' THEN
    RAISE EXCEPTION 'That team name is reserved or inappropriate' USING ERRCODE = '22023';
  END IF;

  IF char_length(v_desc) > 120 THEN
    RAISE EXCEPTION 'Description must be 120 characters or less' USING ERRCODE = '22023';
  END IF;

  IF v_vis NOT IN ('public', 'private') THEN
    v_vis := 'public';
  END IF;

  IF EXISTS (SELECT 1 FROM public.teams WHERE status = 'active' AND lower(btrim(name)) = lower(v_name)) THEN
    RAISE EXCEPTION 'A team with this name already exists' USING ERRCODE = '23505';
  END IF;

  FOR v_try IN 1..30 LOOP
    v_code := '#'
      || substr(v_letters, 1 + floor(random() * length(v_letters))::int, 1)
      || substr(v_letters, 1 + floor(random() * length(v_letters))::int, 1)
      || substr(v_letters, 1 + floor(random() * length(v_letters))::int, 1)
      || lpad(floor(1000 + random() * 9000)::int::text, 4, '0');
    EXIT WHEN NOT EXISTS (SELECT 1 FROM public.teams WHERE code = v_code);
  END LOOP;

  INSERT INTO public.teams (name, code, description, logo_url, visibility, requires_approval, leader_id)
  VALUES (v_name, v_code, v_desc, nullif(btrim(coalesce(p_logo_url, '')), ''), v_vis, coalesce(p_requires_approval, false), v_uid)
  RETURNING * INTO v_team;

  INSERT INTO public.team_members (team_id, user_id, role)
  VALUES (v_team.id, v_uid, 'leader');

  UPDATE public.team_invitations
  SET status = 'cancelled', updated_at = now()
  WHERE invitee_user_id = v_uid AND status = 'pending';

  PERFORM public.internal_push_notification(
    v_uid, 'team', 'Team Created', v_team.name || ' (' || v_team.code || ') is ready.'
  );

  RETURN jsonb_build_object('team_id', v_team.id, 'message', 'Team created successfully.');
END;
$$;

REVOKE ALL ON FUNCTION public.create_team(text, text, text, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.create_team(text, text, text, text, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.join_or_request_team(p_team_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_team public.teams;
  v_count int;
  v_username text;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF EXISTS (SELECT 1 FROM public.team_members WHERE user_id = v_uid) THEN
    RAISE EXCEPTION 'You already belong to a team.' USING ERRCODE = '22023';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = p_team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL THEN
    RAISE EXCEPTION 'Team not found.' USING ERRCODE = 'P0002';
  END IF;

  SELECT count(*)::int INTO v_count FROM public.team_members WHERE team_id = p_team_id;
  IF v_count >= 5 THEN
    RAISE EXCEPTION 'This team is full (5/5).' USING ERRCODE = '22023';
  END IF;

  SELECT coalesce(username, 'player') INTO v_username FROM public.profiles WHERE id = v_uid;

  IF v_team.requires_approval THEN
    IF EXISTS (
      SELECT 1 FROM public.team_join_requests
      WHERE team_id = p_team_id AND applicant_user_id = v_uid AND status = 'pending'
    ) THEN
      RAISE EXCEPTION 'You already have a pending join request for this team.' USING ERRCODE = '23505';
    END IF;

    INSERT INTO public.team_join_requests (team_id, applicant_user_id, status)
    VALUES (p_team_id, v_uid, 'pending');

    PERFORM public.internal_push_notification(
      v_uid, 'team', 'Join Request Sent', 'Requested to join ' || v_team.name || '.'
    );
    PERFORM public.internal_push_notification(
      v_team.leader_id, 'team', 'New Join Request', '@' || v_username || ' requested to join ' || v_team.name || '.'
    );
    RETURN jsonb_build_object('team_id', p_team_id, 'message', 'Join request sent to ' || v_team.name || '.');
  END IF;

  INSERT INTO public.team_members (team_id, user_id, role)
  VALUES (p_team_id, v_uid, 'member');

  UPDATE public.team_invitations
  SET status = 'cancelled', updated_at = now()
  WHERE invitee_user_id = v_uid AND status = 'pending';

  UPDATE public.team_join_requests
  SET status = 'cancelled', updated_at = now()
  WHERE applicant_user_id = v_uid AND status = 'pending';

  PERFORM public.internal_push_notification(
    v_uid, 'team', 'Joined Team', 'You joined ' || v_team.name || ' (' || v_team.code || ').'
  );
  PERFORM public.internal_push_notification(
    v_team.leader_id, 'team', 'Member Joined', '@' || v_username || ' joined ' || v_team.name || '.'
  );
  RETURN jsonb_build_object('team_id', p_team_id, 'message', 'You joined ' || v_team.name || '!');
END;
$$;

REVOKE ALL ON FUNCTION public.join_or_request_team(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.join_or_request_team(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.invite_team_member(p_team_id uuid, p_username text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_clean text := ltrim(btrim(coalesce(p_username, '')), '@');
  v_team public.teams;
  v_target public.profiles;
  v_count int;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = p_team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL THEN
    RAISE EXCEPTION 'Team not found.' USING ERRCODE = 'P0002';
  END IF;

  IF v_team.leader_id <> v_uid THEN
    RAISE EXCEPTION 'Only the Team Leader can invite members.' USING ERRCODE = '42501';
  END IF;

  SELECT count(*)::int INTO v_count FROM public.team_members WHERE team_id = p_team_id;
  IF v_count >= 5 THEN
    RAISE EXCEPTION 'Team is full (5/5).' USING ERRCODE = '22023';
  END IF;

  SELECT * INTO v_target FROM public.profiles WHERE lower(username) = lower(v_clean) AND account_status = 'active';
  IF v_target.id IS NULL THEN
    RAISE EXCEPTION 'No player found with username @%', v_clean USING ERRCODE = 'P0002';
  END IF;

  IF EXISTS (SELECT 1 FROM public.team_members WHERE team_id = p_team_id AND user_id = v_target.id) THEN
    RAISE EXCEPTION '@% is already in your team.', v_target.username USING ERRCODE = '23505';
  END IF;

  IF EXISTS (SELECT 1 FROM public.team_members WHERE user_id = v_target.id) THEN
    RAISE EXCEPTION '@% already belongs to another team.', v_target.username USING ERRCODE = '22023';
  END IF;

  IF EXISTS (
    SELECT 1 FROM public.team_invitations
    WHERE team_id = p_team_id AND invitee_user_id = v_target.id AND status = 'pending'
  ) THEN
    RAISE EXCEPTION 'An active invitation already exists for @%.', v_target.username USING ERRCODE = '23505';
  END IF;

  INSERT INTO public.team_invitations (team_id, invitee_user_id, invited_by, status)
  VALUES (p_team_id, v_target.id, v_uid, 'pending');

  PERFORM public.internal_push_notification(
    v_target.id, 'team', 'Team Invitation', 'You were invited to join ' || v_team.name || '.'
  );
  PERFORM public.internal_push_notification(
    v_uid, 'team', 'Invitation Sent', 'Invited @' || v_target.username || ' to ' || v_team.name || '.'
  );

  RETURN jsonb_build_object('team_id', p_team_id, 'message', 'Invitation sent to @' || v_target.username || '.');
END;
$$;

REVOKE ALL ON FUNCTION public.invite_team_member(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.invite_team_member(uuid, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.respond_team_invitation(p_invitation_id uuid, p_accept boolean)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_inv public.team_invitations;
  v_team public.teams;
  v_count int;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_inv FROM public.team_invitations WHERE id = p_invitation_id FOR UPDATE;
  IF v_inv.id IS NULL OR v_inv.invitee_user_id <> v_uid THEN
    RAISE EXCEPTION 'Invitation not found.' USING ERRCODE = 'P0002';
  END IF;

  IF v_inv.status <> 'pending' THEN
    RAISE EXCEPTION 'This invitation is no longer active.' USING ERRCODE = '22023';
  END IF;

  IF NOT coalesce(p_accept, false) THEN
    UPDATE public.team_invitations SET status = 'declined', updated_at = now() WHERE id = p_invitation_id;
    RETURN jsonb_build_object('message', 'Invitation declined.');
  END IF;

  IF EXISTS (SELECT 1 FROM public.team_members WHERE user_id = v_uid) THEN
    RAISE EXCEPTION 'Leave your current team before accepting another invitation.' USING ERRCODE = '22023';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = v_inv.team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL THEN
    RAISE EXCEPTION 'Team no longer exists.' USING ERRCODE = 'P0002';
  END IF;

  SELECT count(*)::int INTO v_count FROM public.team_members WHERE team_id = v_team.id;
  IF v_count >= 5 THEN
    RAISE EXCEPTION '% is already full (5/5).', v_team.name USING ERRCODE = '22023';
  END IF;

  INSERT INTO public.team_members (team_id, user_id, role)
  VALUES (v_team.id, v_uid, 'member');

  UPDATE public.team_invitations
  SET status = CASE WHEN id = p_invitation_id THEN 'accepted' ELSE 'cancelled' END, updated_at = now()
  WHERE invitee_user_id = v_uid AND status = 'pending';

  UPDATE public.team_join_requests
  SET status = 'cancelled', updated_at = now()
  WHERE applicant_user_id = v_uid AND status = 'pending';

  PERFORM public.internal_push_notification(
    v_uid, 'team', 'Joined Team', 'You accepted the invitation to ' || v_team.name || '.'
  );

  RETURN jsonb_build_object('team_id', v_team.id, 'message', 'Welcome to ' || v_team.name || '!');
END;
$$;

REVOKE ALL ON FUNCTION public.respond_team_invitation(uuid, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.respond_team_invitation(uuid, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.respond_team_join_request(p_request_id uuid, p_accept boolean)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req public.team_join_requests;
  v_team public.teams;
  v_applicant text;
  v_count int;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_req FROM public.team_join_requests WHERE id = p_request_id FOR UPDATE;
  IF v_req.id IS NULL THEN
    RAISE EXCEPTION 'Join request not found.' USING ERRCODE = 'P0002';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = v_req.team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL OR v_team.leader_id <> v_uid THEN
    RAISE EXCEPTION 'Only the Team Leader can manage join requests.' USING ERRCODE = '42501';
  END IF;

  IF v_req.status <> 'pending' THEN
    RAISE EXCEPTION 'This request is already processed.' USING ERRCODE = '22023';
  END IF;

  SELECT coalesce(username, 'player') INTO v_applicant FROM public.profiles WHERE id = v_req.applicant_user_id;

  IF NOT coalesce(p_accept, false) THEN
    UPDATE public.team_join_requests SET status = 'rejected', updated_at = now() WHERE id = p_request_id;
    PERFORM public.internal_push_notification(
      v_req.applicant_user_id, 'team', 'Request Declined', 'Your request to join ' || v_team.name || ' was declined.'
    );
    RETURN jsonb_build_object('message', 'Join request rejected.');
  END IF;

  IF EXISTS (SELECT 1 FROM public.team_members WHERE user_id = v_req.applicant_user_id) THEN
    UPDATE public.team_join_requests SET status = 'cancelled', updated_at = now() WHERE id = p_request_id;
    RAISE EXCEPTION '@% already belongs to a team.', v_applicant USING ERRCODE = '22023';
  END IF;

  SELECT count(*)::int INTO v_count FROM public.team_members WHERE team_id = v_team.id;
  IF v_count >= 5 THEN
    RAISE EXCEPTION 'Team is full (5/5). Remove a member first.' USING ERRCODE = '22023';
  END IF;

  INSERT INTO public.team_members (team_id, user_id, role)
  VALUES (v_team.id, v_req.applicant_user_id, 'member');

  UPDATE public.team_join_requests SET status = 'accepted', updated_at = now() WHERE id = p_request_id;

  UPDATE public.team_invitations
  SET status = 'cancelled', updated_at = now()
  WHERE invitee_user_id = v_req.applicant_user_id AND status = 'pending';

  PERFORM public.internal_push_notification(
    v_req.applicant_user_id, 'team', 'Request Accepted', 'Welcome to ' || v_team.name || '!'
  );
  PERFORM public.internal_push_notification(
    v_uid, 'team', 'Member Joined', '@' || v_applicant || ' joined ' || v_team.name || '.'
  );

  RETURN jsonb_build_object('team_id', v_team.id, 'message', '@' || v_applicant || ' added to ' || v_team.name || '.');
END;
$$;

REVOKE ALL ON FUNCTION public.respond_team_join_request(uuid, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.respond_team_join_request(uuid, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.remove_team_member(p_team_id uuid, p_username text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_team public.teams;
  v_target public.profiles;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = p_team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL OR v_team.leader_id <> v_uid THEN
    RAISE EXCEPTION 'Only the Team Leader can remove members.' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_target FROM public.profiles WHERE lower(username) = lower(btrim(coalesce(p_username, '')));
  IF v_target.id IS NULL THEN
    RAISE EXCEPTION 'Member not found.' USING ERRCODE = 'P0002';
  END IF;

  IF v_target.id = v_uid THEN
    RAISE EXCEPTION 'Leaders cannot remove themselves. Transfer leadership or disband the team.' USING ERRCODE = '22023';
  END IF;

  DELETE FROM public.team_members WHERE team_id = p_team_id AND user_id = v_target.id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Member not found in this team.' USING ERRCODE = 'P0002';
  END IF;

  PERFORM public.internal_push_notification(
    v_target.id, 'team', 'Removed from Team', 'You were removed from ' || v_team.name || '.'
  );
  RETURN jsonb_build_object('message', '@' || v_target.username || ' was removed from the team.');
END;
$$;

REVOKE ALL ON FUNCTION public.remove_team_member(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.remove_team_member(uuid, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.transfer_team_leadership(p_team_id uuid, p_new_leader_username text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_team public.teams;
  v_target public.profiles;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = p_team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL OR v_team.leader_id <> v_uid THEN
    RAISE EXCEPTION 'Only the Team Leader can transfer leadership.' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_target FROM public.profiles WHERE lower(username) = lower(btrim(coalesce(p_new_leader_username, '')));
  IF v_target.id IS NULL OR v_target.id = v_uid THEN
    RAISE EXCEPTION 'Select another existing member as the new leader.' USING ERRCODE = '22023';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM public.team_members WHERE team_id = p_team_id AND user_id = v_target.id) THEN
    RAISE EXCEPTION 'Selected player is not in this team.' USING ERRCODE = 'P0002';
  END IF;

  UPDATE public.teams SET leader_id = v_target.id, updated_at = now() WHERE id = p_team_id;
  UPDATE public.team_members SET role = 'member' WHERE team_id = p_team_id AND user_id = v_uid;
  UPDATE public.team_members SET role = 'leader' WHERE team_id = p_team_id AND user_id = v_target.id;

  PERFORM public.internal_push_notification(
    v_target.id, 'team', 'Leadership Transferred', 'You are now the leader of ' || v_team.name || '.'
  );
  RETURN jsonb_build_object('message', 'Leadership transferred to @' || v_target.username || '.');
END;
$$;

REVOKE ALL ON FUNCTION public.transfer_team_leadership(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.transfer_team_leadership(uuid, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.leave_team(p_team_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_team public.teams;
  v_count int;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = p_team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL THEN
    RAISE EXCEPTION 'Team not found.' USING ERRCODE = 'P0002';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM public.team_members WHERE team_id = p_team_id AND user_id = v_uid) THEN
    RAISE EXCEPTION 'You are not a member of this team.' USING ERRCODE = '22023';
  END IF;

  IF v_team.leader_id = v_uid THEN
    SELECT count(*)::int INTO v_count FROM public.team_members WHERE team_id = p_team_id;
    IF v_count <= 1 THEN
      RAISE EXCEPTION 'You are the only member. Disband the team instead of leaving.' USING ERRCODE = '22023';
    ELSE
      RAISE EXCEPTION 'Transfer leadership to another member before leaving.' USING ERRCODE = '22023';
    END IF;
  END IF;

  DELETE FROM public.team_members WHERE team_id = p_team_id AND user_id = v_uid;
  PERFORM public.internal_push_notification(v_uid, 'team', 'Left Team', 'You left ' || v_team.name || '.');
  RETURN jsonb_build_object('message', 'You left ' || v_team.name || '.');
END;
$$;

REVOKE ALL ON FUNCTION public.leave_team(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.leave_team(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.disband_team(p_team_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_team public.teams;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = p_team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL OR v_team.leader_id <> v_uid THEN
    RAISE EXCEPTION 'Only the Team Leader can disband the team.' USING ERRCODE = '42501';
  END IF;

  DELETE FROM public.team_members WHERE team_id = p_team_id;
  UPDATE public.team_invitations SET status = 'cancelled', updated_at = now() WHERE team_id = p_team_id AND status = 'pending';
  UPDATE public.team_join_requests SET status = 'cancelled', updated_at = now() WHERE team_id = p_team_id AND status = 'pending';
  UPDATE public.teams SET status = 'disbanded', updated_at = now() WHERE id = p_team_id;

  PERFORM public.internal_push_notification(v_uid, 'team', 'Team Disbanded', v_team.name || ' has been disbanded.');
  RETURN jsonb_build_object('message', v_team.name || ' has been disbanded.');
END;
$$;

REVOKE ALL ON FUNCTION public.disband_team(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.disband_team(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.update_team_info(
  p_team_id uuid,
  p_name text,
  p_description text,
  p_logo_url text,
  p_visibility text,
  p_requires_approval boolean
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_name text := btrim(coalesce(p_name, ''));
  v_desc text := btrim(coalesce(p_description, ''));
  v_vis text := lower(btrim(coalesce(p_visibility, 'public')));
  v_team public.teams;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_team FROM public.teams WHERE id = p_team_id AND status = 'active' FOR UPDATE;
  IF v_team.id IS NULL OR v_team.leader_id <> v_uid THEN
    RAISE EXCEPTION 'Only the Team Leader can edit team details.' USING ERRCODE = '42501';
  END IF;

  IF char_length(v_name) < 3 OR char_length(v_name) > 24 THEN
    RAISE EXCEPTION 'Team name must be between 3 and 24 characters.' USING ERRCODE = '22023';
  END IF;

  IF lower(v_name) ~ '(admin|official|hyper|moderator|staff)' THEN
    RAISE EXCEPTION 'That team name is reserved or inappropriate.' USING ERRCODE = '22023';
  END IF;

  IF char_length(v_desc) > 120 THEN
    RAISE EXCEPTION 'Description must be 120 characters or less.' USING ERRCODE = '22023';
  END IF;

  IF v_vis NOT IN ('public', 'private') THEN
    v_vis := 'public';
  END IF;

  IF EXISTS (
    SELECT 1 FROM public.teams
    WHERE id <> p_team_id AND status = 'active' AND lower(btrim(name)) = lower(v_name)
  ) THEN
    RAISE EXCEPTION 'A team with this name already exists.' USING ERRCODE = '23505';
  END IF;

  UPDATE public.teams
  SET
    name = v_name,
    description = v_desc,
    logo_url = nullif(btrim(coalesce(p_logo_url, '')), ''),
    visibility = v_vis,
    requires_approval = coalesce(p_requires_approval, false),
    updated_at = now()
  WHERE id = p_team_id;

  RETURN jsonb_build_object('team_id', p_team_id, 'message', 'Team information updated.');
END;
$$;

REVOKE ALL ON FUNCTION public.update_team_info(uuid, text, text, text, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.update_team_info(uuid, text, text, text, text, boolean) TO authenticated;

-- ---------------------------------------------------------------------------
-- 13. Support & Notification RPCs
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.submit_support_ticket(
  p_subject text,
  p_category text,
  p_message text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_subject text := btrim(coalesce(p_subject, ''));
  v_category text := btrim(coalesce(p_category, ''));
  v_message text := btrim(coalesce(p_message, ''));
  v_ticket public.support_tickets;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF char_length(v_subject) < 3 OR char_length(v_subject) > 120 THEN
    RAISE EXCEPTION 'Subject must be between 3 and 120 characters.' USING ERRCODE = '22023';
  END IF;

  IF char_length(v_category) < 2 OR char_length(v_category) > 60 THEN
    RAISE EXCEPTION 'Select a valid support category.' USING ERRCODE = '22023';
  END IF;

  IF char_length(v_message) < 5 OR char_length(v_message) > 2000 THEN
    RAISE EXCEPTION 'Message must be between 5 and 2000 characters.' USING ERRCODE = '22023';
  END IF;

  INSERT INTO public.support_tickets (ticket_code, user_id, subject, category, message, status)
  VALUES (
    'TK-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 6)),
    v_uid,
    v_subject,
    v_category,
    v_message,
    'open'
  )
  RETURNING * INTO v_ticket;

  INSERT INTO public.support_ticket_messages (ticket_id, sender_user_id, body, is_staff_reply)
  VALUES (v_ticket.id, v_uid, v_message, false);

  RETURN jsonb_build_object(
    'id', v_ticket.id,
    'ticket_code', v_ticket.ticket_code,
    'subject', v_ticket.subject,
    'category', v_ticket.category,
    'message', v_ticket.message,
    'status', v_ticket.status,
    'created_at', v_ticket.created_at
  );
END;
$$;

REVOKE ALL ON FUNCTION public.submit_support_ticket(text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_support_ticket(text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.mark_notification_read(p_notification_id uuid)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;
  UPDATE public.notifications
  SET is_read = true
  WHERE id = p_notification_id AND user_id = auth.uid();
END;
$$;

REVOKE ALL ON FUNCTION public.mark_notification_read(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.mark_notification_read(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.mark_all_notifications_read()
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;
  UPDATE public.notifications
  SET is_read = true
  WHERE user_id = auth.uid() AND is_read = false;
END;
$$;

REVOKE ALL ON FUNCTION public.mark_all_notifications_read() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.mark_all_notifications_read() TO authenticated;
