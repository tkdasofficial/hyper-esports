-- Hyper eSports Admin Panel:
-- 1. Provision public.tournaments schema with strict RLS and validation.
-- 2. Seed EXACTLY two idempotent Garena Free Fire Draft records (no invented business terms).
-- 3. Add account_status column & protected column trigger guard to public.profiles.
-- 4. Add validated, audit-logged RPCs for tournaments and executive user management.
-- 5. Update get_owner_dashboard_metrics to return live counts from public.tournaments.

-- ---------------------------------------------------------------------------
-- 1. Tournaments Table & Strict RLS
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.tournaments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  slug text NOT NULL UNIQUE,
  title text NOT NULL CHECK (char_length(btrim(title)) >= 3),
  game_name text NOT NULL DEFAULT 'Garena Free Fire',
  game_code text NOT NULL DEFAULT 'free_fire' CHECK (game_code IN ('free_fire')),
  game_mode text NOT NULL CHECK (game_mode IN ('BR', 'CS', 'LW')),
  tournament_type text NOT NULL CHECK (tournament_type IN ('Solo', 'Duo', 'Squad')),
  team_format text CHECK (team_format IS NULL OR char_length(btrim(team_format)) BETWEEN 2 AND 16),
  status text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft', 'upcoming', 'live', 'completed', 'cancelled')),
  entry_fee numeric(12, 2) CHECK (entry_fee IS NULL OR entry_fee >= 0),
  prize_pool numeric(12, 2) CHECK (prize_pool IS NULL OR prize_pool >= 0),
  max_slots integer CHECK (max_slots IS NULL OR max_slots > 0),
  starts_at timestamptz,
  registration_deadline timestamptz,
  created_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT tournaments_publish_complete_chk CHECK (
    status IN ('draft', 'cancelled') OR (
      entry_fee IS NOT NULL
      AND prize_pool IS NOT NULL
      AND max_slots IS NOT NULL
      AND starts_at IS NOT NULL
      AND registration_deadline IS NOT NULL
    )
  )
);

CREATE INDEX IF NOT EXISTS idx_tournaments_status ON public.tournaments (status);
CREATE INDEX IF NOT EXISTS idx_tournaments_game_mode ON public.tournaments (game_mode);

ALTER TABLE public.tournaments ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.tournaments FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.tournaments FROM authenticated;
GRANT SELECT ON TABLE public.tournaments TO authenticated;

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
-- 2. Idempotent Seed: EXACTLY two Garena Free Fire Draft Tournaments
-- ---------------------------------------------------------------------------
WITH inserted_ff_br AS (
  INSERT INTO public.tournaments (
    slug, title, game_name, game_code, game_mode, tournament_type, team_format, status
  )
  VALUES (
    'ff-battle-royale-squad',
    'Free Fire Battle Royale',
    'Garena Free Fire',
    'free_fire',
    'BR',
    'Squad',
    NULL,
    'draft'
  )
  ON CONFLICT (slug) DO NOTHING
  RETURNING id, title, game_mode, tournament_type
)
INSERT INTO public.console_audit_logs (category, action, target_type, target_id, details)
SELECT
  'tournament',
  'tournament_draft_seeded',
  'tournaments',
  id::text,
  jsonb_build_object('title', title, 'game', 'Garena Free Fire', 'game_mode', game_mode, 'tournament_type', tournament_type, 'status', 'draft')
FROM inserted_ff_br;

WITH inserted_ff_cs AS (
  INSERT INTO public.tournaments (
    slug, title, game_name, game_code, game_mode, tournament_type, team_format, status
  )
  VALUES (
    'ff-classic-clash-squad-4v4',
    'Free Fire Classic Clash Squad',
    'Garena Free Fire',
    'free_fire',
    'CS',
    'Squad',
    '4v4',
    'draft'
  )
  ON CONFLICT (slug) DO NOTHING
  RETURNING id, title, game_mode, tournament_type, team_format
)
INSERT INTO public.console_audit_logs (category, action, target_type, target_id, details)
SELECT
  'tournament',
  'tournament_draft_seeded',
  'tournaments',
  id::text,
  jsonb_build_object('title', title, 'game', 'Garena Free Fire', 'game_mode', game_mode, 'tournament_type', tournament_type, 'team_format', team_format, 'status', 'draft')
FROM inserted_ff_cs;

-- ---------------------------------------------------------------------------
-- 3. Tournament Admin RPCs (validated & audit-logged)
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.console_create_tournament(
  p_title text,
  p_game_mode text,
  p_tournament_type text,
  p_team_format text DEFAULT NULL
)
RETURNS public.tournaments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_title text := btrim(coalesce(p_title, ''));
  v_mode text := upper(btrim(coalesce(p_game_mode, '')));
  v_type text := initcap(lower(btrim(coalesce(p_tournament_type, ''))));
  v_format text := nullif(btrim(coalesce(p_team_format, '')), '');
  v_slug text;
  v_row public.tournaments;
BEGIN
  IF NOT public.is_console_staff() THEN
    RAISE EXCEPTION 'Forbidden: active console staff access required' USING ERRCODE = '42501';
  END IF;

  IF char_length(v_title) < 3 THEN
    RAISE EXCEPTION 'Tournament title must be at least 3 characters' USING ERRCODE = '22023';
  END IF;

  IF v_mode NOT IN ('BR', 'CS', 'LW') THEN
    RAISE EXCEPTION 'Game mode must be BR, CS, or LW' USING ERRCODE = '22023';
  END IF;

  IF v_type NOT IN ('Solo', 'Duo', 'Squad') THEN
    RAISE EXCEPTION 'Tournament type must be Solo, Duo, or Squad' USING ERRCODE = '22023';
  END IF;

  v_slug := regexp_replace(lower(v_title), '[^a-z0-9]+', '-', 'g') || '-' || substr(gen_random_uuid()::text, 1, 6);

  INSERT INTO public.tournaments (
    slug, title, game_name, game_code, game_mode, tournament_type, team_format, status, created_by
  )
  VALUES (
    v_slug, v_title, 'Garena Free Fire', 'free_fire', v_mode, v_type, v_format, 'draft', v_actor
  )
  RETURNING * INTO v_row;

  INSERT INTO public.console_audit_logs (
    category, actor_user_id, action, target_type, target_id, details
  )
  VALUES (
    'tournament', v_actor, 'tournament_created', 'tournaments', v_row.id::text,
    jsonb_build_object('title', v_title, 'game_mode', v_mode, 'tournament_type', v_type, 'team_format', v_format, 'status', 'draft')
  );

  RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.console_create_tournament(text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_create_tournament(text, text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_update_tournament_status(
  p_tournament_id uuid,
  p_status text
)
RETURNS public.tournaments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_status text := lower(btrim(coalesce(p_status, '')));
  v_existing public.tournaments;
  v_updated public.tournaments;
BEGIN
  IF NOT public.is_console_staff() THEN
    RAISE EXCEPTION 'Forbidden: active console staff access required' USING ERRCODE = '42501';
  END IF;

  IF v_status NOT IN ('draft', 'upcoming', 'live', 'completed', 'cancelled') THEN
    RAISE EXCEPTION 'Invalid tournament status' USING ERRCODE = '22023';
  END IF;

  SELECT * INTO v_existing FROM public.tournaments WHERE id = p_tournament_id;
  IF v_existing.id IS NULL THEN
    RAISE EXCEPTION 'Tournament not found' USING ERRCODE = 'P0002';
  END IF;

  IF v_status IN ('upcoming', 'live', 'completed') AND (
    v_existing.entry_fee IS NULL
    OR v_existing.prize_pool IS NULL
    OR v_existing.max_slots IS NULL
    OR v_existing.starts_at IS NULL
    OR v_existing.registration_deadline IS NULL
  ) THEN
    RAISE EXCEPTION 'Complete entry fee, prize pool, slots, and schedule before publishing' USING ERRCODE = '22023';
  END IF;

  UPDATE public.tournaments
  SET status = v_status, updated_at = now()
  WHERE id = p_tournament_id
  RETURNING * INTO v_updated;

  INSERT INTO public.console_audit_logs (
    category, actor_user_id, action, target_type, target_id, details
  )
  VALUES (
    'tournament', v_actor, 'tournament_status_updated', 'tournaments', v_updated.id::text,
    jsonb_build_object('title', v_updated.title, 'old_status', v_existing.status, 'new_status', v_status)
  );

  RETURN v_updated;
END;
$$;

REVOKE ALL ON FUNCTION public.console_update_tournament_status(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_update_tournament_status(uuid, text) TO authenticated;

-- ---------------------------------------------------------------------------
-- 4. User Account Status Column + Protect Trigger + Executive RPCs
-- ---------------------------------------------------------------------------
ALTER TABLE public.profiles
  ADD COLUMN IF NOT EXISTS account_status text NOT NULL DEFAULT 'active'
  CHECK (account_status IN ('active', 'restricted', 'suspended', 'banned', 'terminated'));

CREATE OR REPLACE FUNCTION public.protect_profile_columns()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  IF current_user IN ('authenticated', 'anon') THEN
    NEW.id := OLD.id;
    NEW.email := OLD.email;
    NEW.auth_provider := OLD.auth_provider;
    NEW.is_verified := OLD.is_verified;
    NEW.account_status := OLD.account_status;
    NEW.created_at := OLD.created_at;
  END IF;
  IF NEW.username IS NOT NULL THEN
    NEW.username := btrim(NEW.username);
    IF NEW.username = '' THEN NEW.username := NULL; END IF;
  END IF;
  IF NEW.legal_name IS NOT NULL THEN
    NEW.legal_name := btrim(NEW.legal_name);
  END IF;
  IF NEW.ign IS NOT NULL THEN
    NEW.ign := btrim(NEW.ign);
    IF NEW.ign = '' THEN NEW.ign := NULL; END IF;
  END IF;
  IF NEW.game_uid IS NOT NULL THEN
    NEW.game_uid := btrim(NEW.game_uid);
    IF NEW.game_uid = '' THEN NEW.game_uid := NULL; END IF;
  END IF;
  IF NEW.date_of_birth IS NOT NULL THEN
    NEW.date_of_birth := btrim(NEW.date_of_birth);
    IF NEW.date_of_birth = '' THEN NEW.date_of_birth := NULL; END IF;
  END IF;
  NEW.updated_at := now();
  RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.console_update_user_status(
  p_user_id uuid,
  p_status text,
  p_reason text DEFAULT NULL
)
RETURNS public.profiles
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_status text := lower(btrim(coalesce(p_status, '')));
  v_existing public.profiles;
  v_updated public.profiles;
BEGIN
  IF NOT public.is_console_executive() THEN
    RAISE EXCEPTION 'Forbidden: Owner or CEO permission required' USING ERRCODE = '42501';
  END IF;

  IF v_status NOT IN ('active', 'restricted', 'suspended', 'banned', 'terminated') THEN
    RAISE EXCEPTION 'Invalid account status' USING ERRCODE = '22023';
  END IF;

  SELECT * INTO v_existing FROM public.profiles WHERE id = p_user_id;
  IF v_existing.id IS NULL THEN
    RAISE EXCEPTION 'User profile not found' USING ERRCODE = 'P0002';
  END IF;

  IF EXISTS (SELECT 1 FROM public.console_staff WHERE user_id = p_user_id AND power_level = 'owner') THEN
    RAISE EXCEPTION 'Owner account status cannot be modified' USING ERRCODE = '42501';
  END IF;

  UPDATE public.profiles
  SET account_status = v_status, updated_at = now()
  WHERE id = p_user_id
  RETURNING * INTO v_updated;

  INSERT INTO public.console_audit_logs (
    category, actor_user_id, action, target_type, target_id, details
  )
  VALUES (
    'user_team', v_actor, 'user_status_updated', 'profiles', v_updated.id::text,
    jsonb_build_object(
      'email', v_updated.email,
      'old_status', v_existing.account_status,
      'new_status', v_status,
      'reason', nullif(btrim(coalesce(p_reason, '')), '')
    )
  );

  RETURN v_updated;
END;
$$;

REVOKE ALL ON FUNCTION public.console_update_user_status(uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_update_user_status(uuid, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_update_user_details(
  p_user_id uuid,
  p_legal_name text,
  p_username text,
  p_ign text,
  p_game_uid text
)
RETURNS public.profiles
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_updated public.profiles;
BEGIN
  IF NOT public.is_console_executive() THEN
    RAISE EXCEPTION 'Forbidden: Owner or CEO permission required' USING ERRCODE = '42501';
  END IF;

  UPDATE public.profiles
  SET
    legal_name = btrim(coalesce(p_legal_name, legal_name)),
    username = nullif(btrim(coalesce(p_username, '')), ''),
    ign = nullif(btrim(coalesce(p_ign, '')), ''),
    game_uid = nullif(btrim(coalesce(p_game_uid, '')), ''),
    updated_at = now()
  WHERE id = p_user_id
  RETURNING * INTO v_updated;

  IF v_updated.id IS NULL THEN
    RAISE EXCEPTION 'User profile not found' USING ERRCODE = 'P0002';
  END IF;

  INSERT INTO public.console_audit_logs (
    category, actor_user_id, action, target_type, target_id, details
  )
  VALUES (
    'user_team', v_actor, 'user_details_updated', 'profiles', v_updated.id::text,
    jsonb_build_object('email', v_updated.email, 'username', v_updated.username, 'ign', v_updated.ign)
  );

  RETURN v_updated;
END;
$$;

REVOKE ALL ON FUNCTION public.console_update_user_details(uuid, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_update_user_details(uuid, text, text, text, text) TO authenticated;

-- ---------------------------------------------------------------------------
-- 5. Update Owner Dashboard RPC to read live counts from public.tournaments
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_owner_dashboard_metrics(
  p_range text DEFAULT 'daily',
  p_timezone text DEFAULT 'UTC'
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_range text := lower(btrim(coalesce(p_range, 'daily')));
  v_tz text := 'UTC';
  v_now_local timestamp;
  v_day_start timestamptz;
  v_day_end timestamptz;
  v_today_new_users bigint := 0;
  v_total_users bigint := 0;
  v_active_staff bigint := 0;
  v_all_tournaments bigint := 0;
  v_ongoing_tournaments bigint := 0;
  v_buckets jsonb := '[]'::jsonb;
  v_month_days int;
  v_recent_activity jsonb := '[]'::jsonb;
  v_has_teams boolean := to_regclass('public.teams') IS NOT NULL;
  v_has_transactions boolean := to_regclass('public.transactions') IS NOT NULL;
  v_has_tickets boolean := to_regclass('public.support_tickets') IS NOT NULL;
  v_has_sessions boolean := to_regclass('public.active_sessions') IS NOT NULL;
BEGIN
  IF NOT public.is_console_executive() THEN
    RAISE EXCEPTION 'Forbidden: Owner or CEO permission required' USING ERRCODE = '42501';
  END IF;

  IF v_range NOT IN ('daily', 'weekly', 'monthly', 'yearly') THEN
    v_range := 'daily';
  END IF;

  IF EXISTS (SELECT 1 FROM pg_timezone_names WHERE name = btrim(coalesce(p_timezone, ''))) THEN
    v_tz := btrim(p_timezone);
  END IF;

  v_now_local := now() AT TIME ZONE v_tz;
  v_day_start := date_trunc('day', v_now_local) AT TIME ZONE v_tz;
  v_day_end := (date_trunc('day', v_now_local) + interval '1 day') AT TIME ZONE v_tz;

  SELECT count(*) INTO v_total_users FROM public.profiles;
  SELECT count(*) INTO v_today_new_users
  FROM public.profiles
  WHERE created_at >= v_day_start AND created_at < v_day_end;
  SELECT count(*) INTO v_active_staff
  FROM public.console_staff
  WHERE status = 'active';
  SELECT count(*) INTO v_all_tournaments FROM public.tournaments;
  SELECT count(*) INTO v_ongoing_tournaments FROM public.tournaments WHERE status = 'live';

  IF v_range = 'daily' THEN
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'label', lpad(h::text, 2, '0') || ':00',
          'transaction_volume', 0,
          'platform_revenue', 0,
          'tournament_participation', 0
        ) ORDER BY h
      ), '[]'::jsonb
    ) INTO v_buckets FROM generate_series(0, 23) AS h;
  ELSIF v_range = 'weekly' THEN
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'label', to_char(d, 'Dy DD'),
          'transaction_volume', 0,
          'platform_revenue', 0,
          'tournament_participation', 0
        ) ORDER BY d
      ), '[]'::jsonb
    ) INTO v_buckets
    FROM generate_series(date_trunc('day', v_now_local) - interval '6 days', date_trunc('day', v_now_local), interval '1 day') AS d;
  ELSIF v_range = 'monthly' THEN
    v_month_days := EXTRACT(DAY FROM (date_trunc('month', v_now_local) + interval '1 month - 1 day'))::int;
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'label', lpad(day_num::text, 2, '0'),
          'transaction_volume', 0,
          'platform_revenue', 0,
          'tournament_participation', 0
        ) ORDER BY day_num
      ), '[]'::jsonb
    ) INTO v_buckets FROM generate_series(1, v_month_days) AS day_num;
  ELSE
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'label', to_char(date_trunc('year', v_now_local) + ((m - 1) || ' months')::interval, 'Mon'),
          'transaction_volume', 0,
          'platform_revenue', 0,
          'tournament_participation', 0
        ) ORDER BY m
      ), '[]'::jsonb
    ) INTO v_buckets FROM generate_series(1, 12) AS m;
  END IF;

  SELECT coalesce(
    jsonb_agg(
      jsonb_build_object(
        'id', l.id,
        'category', l.category,
        'action', l.action,
        'target_type', l.target_type,
        'target_id', l.target_id,
        'details', coalesce(l.details, '{}'::jsonb),
        'created_at', l.created_at
      ) ORDER BY l.created_at DESC
    ), '[]'::jsonb
  ) INTO v_recent_activity
  FROM (
    SELECT id, category, action, target_type, target_id, details, created_at
    FROM public.console_audit_logs
    WHERE category IN ('admin', 'employee', 'tournament', 'economy', 'user_team', 'support')
    ORDER BY created_at DESC
    LIMIT 8
  ) AS l;

  RETURN jsonb_build_object(
    'timezone', v_tz,
    'generated_at', now(),
    'primary_metrics', jsonb_build_object(
      'today_transaction_volume', jsonb_build_object('value', 0, 'available', v_has_transactions),
      'today_platform_revenue', jsonb_build_object('value', 0, 'available', v_has_transactions),
      'open_support_tickets', jsonb_build_object('value', 0, 'available', v_has_tickets),
      'pending_withdrawals', jsonb_build_object('amount', 0, 'count', 0, 'available', v_has_transactions)
    ),
    'quick_insights', jsonb_build_object(
      'all_tournaments', jsonb_build_object('value', v_all_tournaments, 'available', true),
      'players_playing_now', jsonb_build_object('value', 0, 'available', v_has_sessions),
      'today_new_users', jsonb_build_object('value', v_today_new_users, 'available', true),
      'ongoing_tournaments', jsonb_build_object('value', v_ongoing_tournaments, 'available', true),
      'total_teams', jsonb_build_object('value', 0, 'available', v_has_teams),
      'today_new_teams', jsonb_build_object('value', 0, 'available', v_has_teams),
      'today_deposits', jsonb_build_object('value', 0, 'available', v_has_transactions),
      'unresolved_tickets', jsonb_build_object('value', 0, 'available', v_has_tickets)
    ),
    'meta', jsonb_build_object(
      'total_users', v_total_users,
      'active_staff', v_active_staff
    ),
    'analytics', jsonb_build_object(
      'range', v_range,
      'has_transaction_data', v_has_transactions,
      'has_revenue_data', v_has_transactions,
      'has_participation_data', false,
      'buckets', v_buckets
    ),
    'recent_activity', v_recent_activity
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_owner_dashboard_metrics(text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_owner_dashboard_metrics(text, text) TO authenticated;
