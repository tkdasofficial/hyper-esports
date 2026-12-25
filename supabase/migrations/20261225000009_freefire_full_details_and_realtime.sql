-- Hyper eSports: Complete Garena Free Fire / Free Fire MAX Data Model,
-- Full Registration & Financial Audit Snapshots, Match Disputes, Activity Logs,
-- Auto-updated_at Triggers & Supabase Realtime Publication.

-- ---------------------------------------------------------------------------
-- 1. Universal updated_at trigger helper
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.touch_row_updated_at()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  NEW.updated_at := now();
  RETURN NEW;
END;
$$;

-- ---------------------------------------------------------------------------
-- 2. Extend public.tournaments for Garena Free Fire / Free Fire MAX metadata
-- ---------------------------------------------------------------------------
ALTER TABLE public.tournaments
  DROP CONSTRAINT IF EXISTS tournaments_game_code_check;

ALTER TABLE public.tournaments
  ADD CONSTRAINT tournaments_game_code_check
  CHECK (game_code IN ('free_fire', 'free_fire_max', 'both'));

ALTER TABLE public.tournaments
  ADD COLUMN IF NOT EXISTS game_version text NOT NULL DEFAULT 'free_fire_max',
  ADD COLUMN IF NOT EXISTS region text NOT NULL DEFAULT 'IND',
  ADD COLUMN IF NOT EXISTS perspective text NOT NULL DEFAULT 'TPP',
  ADD COLUMN IF NOT EXISTS device_policy text NOT NULL DEFAULT 'Mobile Only (No Emulators)',
  ADD COLUMN IF NOT EXISTS scoring_system jsonb NOT NULL DEFAULT '{}'::jsonb,
  ADD COLUMN IF NOT EXISTS room_settings jsonb NOT NULL DEFAULT '{}'::jsonb,
  ADD COLUMN IF NOT EXISTS min_players_required integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS max_team_size integer NOT NULL DEFAULT 4,
  ADD COLUMN IF NOT EXISTS check_in_opens_at timestamptz,
  ADD COLUMN IF NOT EXISTS organizer_name text NOT NULL DEFAULT 'Hyper eSports',
  ADD COLUMN IF NOT EXISTS host_contact text,
  ADD COLUMN IF NOT EXISTS total_matches integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS banner_url text;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'tournaments_game_version_chk') THEN
    ALTER TABLE public.tournaments
      ADD CONSTRAINT tournaments_game_version_chk
      CHECK (game_version IN ('free_fire', 'free_fire_max', 'both'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'tournaments_max_team_size_chk') THEN
    ALTER TABLE public.tournaments
      ADD CONSTRAINT tournaments_max_team_size_chk
      CHECK (max_team_size BETWEEN 1 AND 6);
  END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 3. Extend public.tournament_registrations with COMPLETE immutable snapshots
--    (which match, which user, exact slot, exact payment split, tx ref, roster)
-- ---------------------------------------------------------------------------
ALTER TABLE public.tournament_registrations
  ADD COLUMN IF NOT EXISTS player_username text,
  ADD COLUMN IF NOT EXISTS player_ign text,
  ADD COLUMN IF NOT EXISTS player_game_uid text,
  ADD COLUMN IF NOT EXISTS player_email text,
  ADD COLUMN IF NOT EXISTS team_name text,
  ADD COLUMN IF NOT EXISTS team_code text,
  ADD COLUMN IF NOT EXISTS tournament_title text,
  ADD COLUMN IF NOT EXISTS game_mode text,
  ADD COLUMN IF NOT EXISTS tournament_type text,
  ADD COLUMN IF NOT EXISTS team_format text,
  ADD COLUMN IF NOT EXISTS paid_from_deposit numeric(12, 2) NOT NULL DEFAULT 0.00 CHECK (paid_from_deposit >= 0),
  ADD COLUMN IF NOT EXISTS paid_from_winning numeric(12, 2) NOT NULL DEFAULT 0.00 CHECK (paid_from_winning >= 0),
  ADD COLUMN IF NOT EXISTS wallet_balance_before numeric(12, 2),
  ADD COLUMN IF NOT EXISTS wallet_balance_after numeric(12, 2),
  ADD COLUMN IF NOT EXISTS transaction_id uuid REFERENCES public.transactions(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS transaction_reference text,
  ADD COLUMN IF NOT EXISTS roster_snapshot jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS checked_in_at timestamptz,
  ADD COLUMN IF NOT EXISTS device_platform text NOT NULL DEFAULT 'android',
  ADD COLUMN IF NOT EXISTS registration_source text NOT NULL DEFAULT 'android_app',
  ADD COLUMN IF NOT EXISTS cancelled_at timestamptz,
  ADD COLUMN IF NOT EXISTS refund_amount numeric(12, 2) NOT NULL DEFAULT 0.00 CHECK (refund_amount >= 0),
  ADD COLUMN IF NOT EXISTS notes text;

-- ---------------------------------------------------------------------------
-- 4. Extend public.matches & public.match_participants for Free Fire esports
-- ---------------------------------------------------------------------------
ALTER TABLE public.matches
  ADD COLUMN IF NOT EXISTS game_version text DEFAULT 'free_fire_max',
  ADD COLUMN IF NOT EXISTS room_type text NOT NULL DEFAULT 'Custom Room',
  ADD COLUMN IF NOT EXISTS perspective text NOT NULL DEFAULT 'TPP',
  ADD COLUMN IF NOT EXISTS room_settings jsonb NOT NULL DEFAULT '{}'::jsonb,
  ADD COLUMN IF NOT EXISTS max_players integer,
  ADD COLUMN IF NOT EXISTS winner_registration_id uuid REFERENCES public.tournament_registrations(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS winner_team_name text,
  ADD COLUMN IF NOT EXISTS started_at timestamptz,
  ADD COLUMN IF NOT EXISTS completed_at timestamptz;

ALTER TABLE public.match_participants
  ADD COLUMN IF NOT EXISTS player_ign text,
  ADD COLUMN IF NOT EXISTS player_game_uid text,
  ADD COLUMN IF NOT EXISTS team_name text,
  ADD COLUMN IF NOT EXISTS slot_number integer,
  ADD COLUMN IF NOT EXISTS damage_dealt integer CHECK (damage_dealt IS NULL OR damage_dealt >= 0),
  ADD COLUMN IF NOT EXISTS headshots integer CHECK (headshots IS NULL OR headshots >= 0),
  ADD COLUMN IF NOT EXISTS assists integer CHECK (assists IS NULL OR assists >= 0),
  ADD COLUMN IF NOT EXISTS survival_seconds integer CHECK (survival_seconds IS NULL OR survival_seconds >= 0),
  ADD COLUMN IF NOT EXISTS is_mvp boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS is_booyah boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS screenshot_proof_url text,
  ADD COLUMN IF NOT EXISTS disqualification_reason text;

-- ---------------------------------------------------------------------------
-- 5. Immutable Tournament Activity Logs (tracks every join, slot, fee, refund,
--    room publish, match lifecycle & payout event)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.tournament_activity_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tournament_id uuid REFERENCES public.tournaments(id) ON DELETE SET NULL,
  match_id uuid REFERENCES public.matches(id) ON DELETE SET NULL,
  registration_id uuid REFERENCES public.tournament_registrations(id) ON DELETE SET NULL,
  user_id uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
  team_id uuid REFERENCES public.teams(id) ON DELETE SET NULL,
  event_type text NOT NULL CHECK (event_type IN (
    'user_joined', 'user_checked_in', 'user_cancelled', 'refund_issued',
    'room_published', 'match_started', 'match_completed', 'result_verified',
    'prize_credited', 'tournament_updated', 'dispute_filed', 'disqualification'
  )),
  slot_number integer,
  amount numeric(12, 2) NOT NULL DEFAULT 0.00,
  currency text NOT NULL DEFAULT 'INR',
  transaction_reference text,
  summary text NOT NULL,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_tal_tournament_created ON public.tournament_activity_logs (tournament_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_tal_user_created ON public.tournament_activity_logs (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_tal_event_type ON public.tournament_activity_logs (event_type);

ALTER TABLE public.tournament_activity_logs ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.tournament_activity_logs FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.tournament_activity_logs FROM authenticated;
GRANT SELECT ON TABLE public.tournament_activity_logs TO authenticated;

DROP POLICY IF EXISTS tal_select_policy ON public.tournament_activity_logs;
CREATE POLICY tal_select_policy ON public.tournament_activity_logs
  FOR SELECT TO authenticated
  USING (public.is_console_staff() OR user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- 6. Match Disputes Table (emulator/hack/result dispute reporting)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.match_disputes (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tournament_id uuid NOT NULL REFERENCES public.tournaments(id) ON DELETE CASCADE,
  match_id uuid REFERENCES public.matches(id) ON DELETE SET NULL,
  registration_id uuid REFERENCES public.tournament_registrations(id) ON DELETE SET NULL,
  reporter_user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  reason_category text NOT NULL CHECK (reason_category IN ('emulator', 'hacking', 'teaming', 'wrong_result', 'room_issue', 'other')),
  description text NOT NULL CHECK (char_length(btrim(description)) BETWEEN 10 AND 1500),
  evidence_url text,
  status text NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'investigating', 'resolved', 'rejected')),
  resolution_note text,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  resolved_at timestamptz
);

CREATE INDEX IF NOT EXISTS idx_match_disputes_user ON public.match_disputes (reporter_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_match_disputes_tournament ON public.match_disputes (tournament_id, status);

ALTER TABLE public.match_disputes ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.match_disputes FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.match_disputes FROM authenticated;
GRANT SELECT ON TABLE public.match_disputes TO authenticated;

DROP POLICY IF EXISTS match_disputes_select_policy ON public.match_disputes;
CREATE POLICY match_disputes_select_policy ON public.match_disputes
  FOR SELECT TO authenticated
  USING (public.is_console_staff() OR reporter_user_id = auth.uid());

-- ---------------------------------------------------------------------------
-- 7. Attach updated_at triggers on core tables
-- ---------------------------------------------------------------------------
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'tournaments', 'matches', 'tournament_registrations', 'match_participants',
    'teams', 'team_invitations', 'team_join_requests', 'wallets', 'transactions',
    'support_tickets', 'user_preferences', 'match_disputes'
  ] LOOP
    EXECUTE format('DROP TRIGGER IF EXISTS trg_%I_touch_updated_at ON public.%I;', tbl, tbl);
    EXECUTE format(
      'CREATE TRIGGER trg_%I_touch_updated_at BEFORE UPDATE ON public.%I FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();',
      tbl, tbl
    );
  END LOOP;
END $$;

-- ---------------------------------------------------------------------------
-- 8. Upgraded Transactional register_for_tournament RPC
--    Records COMPLETE immutable snapshot, wallet split, tx link, match_participants
--    rows for every match in the tournament, and immutable activity log!
-- ---------------------------------------------------------------------------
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
  v_balance_before numeric(12, 2);
  v_balance_after numeric(12, 2);
  v_from_deposit numeric(12, 2) := 0;
  v_from_winning numeric(12, 2) := 0;
  v_next_slot integer;
  v_reg public.tournament_registrations;
  v_resolved_team_id uuid := NULL;
  v_team_name text := NULL;
  v_team_code text := NULL;
  v_roster jsonb := '[]'::jsonb;
  v_tx_id uuid := NULL;
  v_tx_ref text := NULL;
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
      SELECT tm.team_id INTO v_resolved_team_id
      FROM public.team_members tm
      WHERE tm.team_id = p_team_id AND tm.user_id = v_uid;
      IF v_resolved_team_id IS NULL THEN
        RAISE EXCEPTION 'You are not a member of the selected team' USING ERRCODE = '42501';
      END IF;
    ELSE
      SELECT tm.team_id INTO v_resolved_team_id
      FROM public.team_members tm
      WHERE tm.user_id = v_uid
      LIMIT 1;
    END IF;
  END IF;

  IF v_resolved_team_id IS NOT NULL THEN
    SELECT t.name, t.code INTO v_team_name, v_team_code
    FROM public.teams t WHERE t.id = v_resolved_team_id;

    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'user_id', mp.id,
          'username', coalesce(mp.username, 'player'),
          'ign', coalesce(mp.ign, ''),
          'game_uid', coalesce(mp.game_uid, ''),
          'role', tm.role
        ) ORDER BY (tm.role = 'leader') DESC, tm.joined_at ASC
      ), '[]'::jsonb
    ) INTO v_roster
    FROM public.team_members tm
    JOIN public.profiles mp ON mp.id = tm.user_id
    WHERE tm.team_id = v_resolved_team_id;
  ELSE
    v_roster := jsonb_build_array(
      jsonb_build_object(
        'user_id', v_profile.id,
        'username', coalesce(v_profile.username, 'player'),
        'ign', coalesce(v_profile.ign, ''),
        'game_uid', coalesce(v_profile.game_uid, ''),
        'role', 'solo'
      )
    );
  END IF;

  INSERT INTO public.wallets (user_id) VALUES (v_uid) ON CONFLICT (user_id) DO NOTHING;
  SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid FOR UPDATE;

  v_fee := coalesce(v_tournament.entry_fee, 0);
  v_balance_before := v_wallet.deposit_balance + v_wallet.winning_balance;

  IF v_balance_before < v_fee THEN
    RAISE EXCEPTION 'Insufficient wallet balance. Required: ₹%, Available: ₹%',
      v_fee, v_balance_before
      USING ERRCODE = '22023';
  END IF;

  IF v_fee > 0 THEN
    v_from_deposit := least(v_fee, v_wallet.deposit_balance);
    v_from_winning := v_fee - v_from_deposit;
    v_tx_ref := 'ENT-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10));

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
      v_uid, 'entry_fee', 'success', v_fee, v_tournament.title || ' Entry', v_tx_ref, p_tournament_id
    )
    RETURNING id INTO v_tx_id;
  END IF;

  v_balance_after := v_balance_before - v_fee;

  SELECT coalesce(max(slot_number), 0) + 1 INTO v_next_slot
  FROM public.tournament_registrations
  WHERE tournament_id = p_tournament_id;

  INSERT INTO public.tournament_registrations (
    tournament_id, user_id, team_id, slot_number, status, entry_fee_paid,
    player_username, player_ign, player_game_uid, player_email,
    team_name, team_code,
    tournament_title, game_mode, tournament_type, team_format,
    paid_from_deposit, paid_from_winning, wallet_balance_before, wallet_balance_after,
    transaction_id, transaction_reference, roster_snapshot,
    device_platform, registration_source
  )
  VALUES (
    p_tournament_id, v_uid, v_resolved_team_id, v_next_slot, 'confirmed', v_fee,
    v_profile.username, v_profile.ign, v_profile.game_uid, v_profile.email,
    v_team_name, v_team_code,
    v_tournament.title, v_tournament.game_mode, v_tournament.tournament_type, v_tournament.team_format,
    v_from_deposit, v_from_winning, v_balance_before, v_balance_after,
    v_tx_id, v_tx_ref, v_roster,
    'android', 'android_app'
  )
  RETURNING * INTO v_reg;

  UPDATE public.tournaments
  SET filled_slots = filled_slots + 1, updated_at = now()
  WHERE id = p_tournament_id;

  -- Link user into every scheduled match row of this tournament with full snapshot
  INSERT INTO public.match_participants (
    match_id, registration_id, user_id, team_id,
    player_ign, player_game_uid, team_name, slot_number
  )
  SELECT
    m.id, v_reg.id, v_uid, v_resolved_team_id,
    v_profile.ign, v_profile.game_uid, v_team_name, v_next_slot
  FROM public.matches m
  WHERE m.tournament_id = p_tournament_id
  ON CONFLICT (match_id, registration_id) DO NOTHING;

  -- Immutable activity log tracking exact join, slot, fee split & player snapshot
  INSERT INTO public.tournament_activity_logs (
    tournament_id, registration_id, user_id, team_id,
    event_type, slot_number, amount, transaction_reference,
    summary, metadata
  )
  VALUES (
    p_tournament_id, v_reg.id, v_uid, v_resolved_team_id,
    'user_joined', v_next_slot, v_fee, v_tx_ref,
    coalesce(v_profile.ign, v_profile.username, 'Player') || ' joined ' || v_tournament.title || ' (Slot #' || v_next_slot || ', ₹' || v_fee || ')',
    jsonb_build_object(
      'username', v_profile.username,
      'ign', v_profile.ign,
      'game_uid', v_profile.game_uid,
      'team_name', v_team_name,
      'team_code', v_team_code,
      'paid_from_deposit', v_from_deposit,
      'paid_from_winning', v_from_winning,
      'wallet_balance_before', v_balance_before,
      'wallet_balance_after', v_balance_after,
      'roster_count', jsonb_array_length(v_roster)
    )
  );

  PERFORM public.internal_push_notification(
    v_uid,
    'matches',
    'Registered: ' || v_tournament.title,
    'Slot #' || v_next_slot || ' confirmed (Fee: ₹' || v_fee || '). Room credentials appear here once published.'
  );

  RETURN jsonb_build_object(
    'id', v_reg.id,
    'tournament_id', v_reg.tournament_id,
    'slot_number', v_reg.slot_number,
    'status', v_reg.status,
    'entry_fee_paid', v_reg.entry_fee_paid,
    'paid_from_deposit', v_reg.paid_from_deposit,
    'paid_from_winning', v_reg.paid_from_winning,
    'transaction_reference', v_reg.transaction_reference,
    'player_ign', v_reg.player_ign,
    'player_game_uid', v_reg.player_game_uid,
    'team_name', v_reg.team_name,
    'team_code', v_reg.team_code,
    'registered_at', v_reg.registered_at
  );
END;
$$;

REVOKE ALL ON FUNCTION public.register_for_tournament(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.register_for_tournament(uuid, uuid) TO authenticated;

-- ---------------------------------------------------------------------------
-- 9. Upgrade Read RPCs (get_my_registrations, get_tournament_slots,
--    get_tournament_matches, submit_match_dispute)
-- ---------------------------------------------------------------------------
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
          'paid_from_deposit', r.paid_from_deposit,
          'paid_from_winning', r.paid_from_winning,
          'transaction_reference', r.transaction_reference,
          'player_ign', coalesce(r.player_ign, ''),
          'player_game_uid', coalesce(r.player_game_uid, ''),
          'team_name', r.team_name,
          'team_code', r.team_code,
          'registered_at', r.registered_at,
          'is_room_published', coalesce(m.is_room_published, false),
          'room_id', CASE WHEN coalesce(m.is_room_published, false) THEN m.room_id ELSE NULL END,
          'room_password', CASE WHEN coalesce(m.is_room_published, false) THEN m.room_password ELSE NULL END,
          'room_published_at', m.room_published_at,
          'final_rank', mp.final_rank,
          'prize_earned', coalesce(mp.prize_earned, 0),
          'kills', mp.kills,
          'damage_dealt', mp.damage_dealt,
          'headshots', mp.headshots,
          'placement_points', mp.placement_points,
          'kill_points', mp.kill_points,
          'total_points', mp.total_points,
          'is_mvp', coalesce(mp.is_mvp, false),
          'is_booyah', coalesce(mp.is_booyah, false),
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
          'game_version', m.game_version,
          'room_type', m.room_type,
          'perspective', m.perspective,
          'room_settings', m.room_settings,
          'max_players', m.max_players,
          'winner_team_name', m.winner_team_name,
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
        'team_name', coalesce(r.team_name, t.name),
        'team_code', coalesce(r.team_code, t.code),
        'username', coalesce(r.player_username, p.username, 'player'),
        'ign', coalesce(nullif(r.player_ign, ''), nullif(p.ign, ''), coalesce(p.username, 'Player')),
        'is_current_user', (r.user_id = v_uid),
        'status', r.status,
        'registered_at', r.registered_at,
        'entry_fee_paid', CASE WHEN r.user_id = v_uid OR public.is_console_staff() THEN r.entry_fee_paid ELSE NULL END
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

CREATE OR REPLACE FUNCTION public.submit_match_dispute(
  p_tournament_id uuid,
  p_match_id uuid,
  p_reason_category text,
  p_description text,
  p_evidence_url text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_reg_id uuid;
  v_cat text := lower(btrim(coalesce(p_reason_category, 'other')));
  v_desc text := btrim(coalesce(p_description, ''));
  v_dispute public.match_disputes;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF v_cat NOT IN ('emulator', 'hacking', 'teaming', 'wrong_result', 'room_issue', 'other') THEN
    v_cat := 'other';
  END IF;

  IF char_length(v_desc) < 10 OR char_length(v_desc) > 1500 THEN
    RAISE EXCEPTION 'Describe the issue in 10 to 1500 characters.' USING ERRCODE = '22023';
  END IF;

  SELECT id INTO v_reg_id
  FROM public.tournament_registrations
  WHERE tournament_id = p_tournament_id AND user_id = v_uid
  LIMIT 1;

  INSERT INTO public.match_disputes (
    tournament_id, match_id, registration_id, reporter_user_id,
    reason_category, description, evidence_url, status
  )
  VALUES (
    p_tournament_id, p_match_id, v_reg_id, v_uid,
    v_cat, v_desc, nullif(btrim(coalesce(p_evidence_url, '')), ''), 'open'
  )
  RETURNING * INTO v_dispute;

  INSERT INTO public.tournament_activity_logs (
    tournament_id, match_id, registration_id, user_id,
    event_type, summary, metadata
  )
  VALUES (
    p_tournament_id, p_match_id, v_reg_id, v_uid,
    'dispute_filed', 'Dispute filed (' || v_cat || ')',
    jsonb_build_object('dispute_id', v_dispute.id, 'category', v_cat)
  );

  RETURN jsonb_build_object('id', v_dispute.id, 'status', v_dispute.status, 'created_at', v_dispute.created_at);
END;
$$;

REVOKE ALL ON FUNCTION public.submit_match_dispute(uuid, uuid, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.submit_match_dispute(uuid, uuid, text, text, text) TO authenticated;

-- ---------------------------------------------------------------------------
-- 10. Populate full Free Fire / Free Fire MAX metadata on the 2 live test tournaments
-- ---------------------------------------------------------------------------
UPDATE public.tournaments
SET
  game_code = 'free_fire_max',
  game_name = 'Garena Free Fire MAX',
  game_version = 'free_fire_max',
  region = 'IND',
  perspective = 'TPP',
  device_policy = 'Mobile Only (No Emulators / Triggers)',
  min_players_required = 4,
  max_team_size = 4,
  total_matches = 3,
  check_in_opens_at = '2027-01-15T14:00:00Z'::timestamptz,
  scoring_system = jsonb_build_object(
    'format', 'BR Points Table',
    'kill_point', 1,
    'placement_points', jsonb_build_object(
      '1', 12, '2', 9, '3', 8, '4', 7, '5', 6, '6', 5,
      '7', 4, '8', 3, '9', 2, '10', 1, '11', 0, '12', 0
    )
  ),
  room_settings = jsonb_build_object(
    'mode', 'Battle Royale (Squad)',
    'maps', 'Bermuda / Purgatory',
    'limited_ammo', 'Yes',
    'character_skills', 'Yes',
    'gun_attributes', 'No (Balanced)',
    'loadout', 'Yes',
    'airdrop', 'Yes',
    'revival_system', 'Yes',
    'fall_damage', 'Yes'
  ),
  updated_at = now()
WHERE slug = 'ff-battle-royale-squad';

UPDATE public.tournaments
SET
  game_code = 'free_fire_max',
  game_name = 'Garena Free Fire MAX',
  game_version = 'free_fire_max',
  region = 'IND',
  perspective = 'TPP',
  device_policy = 'Mobile Only (No Emulators / Triggers)',
  min_players_required = 4,
  max_team_size = 4,
  total_matches = 7,
  check_in_opens_at = '2027-01-16T14:00:00Z'::timestamptz,
  scoring_system = jsonb_build_object(
    'format', 'Single Elimination (Best of 13 Rounds)',
    'rounds_to_win', 7,
    'tiebreaker', 'Kill Differential / Round Time'
  ),
  room_settings = jsonb_build_object(
    'mode', 'Clash Squad 4v4',
    'maps', 'Bermuda',
    'rounds', '13',
    'default_coin', '1500',
    'limited_ammo', 'No (Unlimited Gloo)',
    'character_skills', 'Yes',
    'gun_attributes', 'No (Competitive)',
    'fall_damage', 'No'
  ),
  updated_at = now()
WHERE slug = 'ff-classic-clash-squad-4v4';

-- Keep matches max_players populated cleanly
UPDATE public.matches m
SET
  game_version = t.game_version,
  perspective = t.perspective,
  room_settings = t.room_settings,
  max_players = CASE WHEN t.game_mode = 'BR' THEN t.max_slots * t.max_team_size ELSE 8 END
FROM public.tournaments t
WHERE m.tournament_id = t.id;

-- ---------------------------------------------------------------------------
-- 11. Enable Supabase Realtime on live tables (idempotent)
-- ---------------------------------------------------------------------------
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'tournaments',
    'tournament_registrations',
    'match_participants',
    'wallets',
    'transactions',
    'notifications',
    'teams',
    'team_members',
    'team_invitations',
    'team_join_requests',
    'support_tickets',
    'faqs',
    'tournament_activity_logs'
  ] LOOP
    IF NOT EXISTS (
      SELECT 1 FROM pg_publication_tables
      WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = tbl
    ) THEN
      EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I;', tbl);
    END IF;
  END LOOP;
END $$;
