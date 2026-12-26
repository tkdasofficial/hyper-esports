-- Hyper eSports: Remove Free Fire Room Details (room_settings) section and
-- enforce single-match tournament model (1 tournament = 1 match = 1 prize).
-- Preserves room_id / room_password / is_room_published so registered players
-- still receive private match credentials once published.

-- ---------------------------------------------------------------------------
-- 1. Drop room_settings columns (Free Fire Custom Room Details section)
-- ---------------------------------------------------------------------------
ALTER TABLE public.tournaments
  DROP COLUMN IF EXISTS room_settings;

ALTER TABLE public.matches
  DROP COLUMN IF EXISTS room_settings;

-- ---------------------------------------------------------------------------
-- 2. Deduplicate public.matches to exactly 1 match per tournament
--    Keeps the canonical match (preferring published room, live status, or
--    existing participants) and normalizes it to round 1 / match 1.
-- ---------------------------------------------------------------------------
WITH ranked_matches AS (
  SELECT
    m.id,
    m.tournament_id,
    ROW_NUMBER() OVER (
      PARTITION BY m.tournament_id
      ORDER BY
        (coalesce(m.is_room_published, false)) DESC,
        (m.status = 'live') DESC,
        EXISTS (SELECT 1 FROM public.match_participants mp WHERE mp.match_id = m.id) DESC,
        m.round_number ASC,
        m.match_number ASC,
        m.created_at ASC
    ) AS rn
  FROM public.matches m
)
DELETE FROM public.matches m
USING ranked_matches rm
WHERE m.id = rm.id
  AND rm.rn > 1;

UPDATE public.matches m
SET
  round_number = 1,
  match_number = 1,
  stage_label = 'Match',
  title = t.title,
  scheduled_at = coalesce(t.starts_at, m.scheduled_at),
  updated_at = now()
FROM public.tournaments t
WHERE m.tournament_id = t.id;

-- Guarantee every tournament has exactly 1 match row in public.matches
CREATE UNIQUE INDEX IF NOT EXISTS idx_matches_single_per_tournament
  ON public.matches (tournament_id);

-- ---------------------------------------------------------------------------
-- 3. Enforce single-match count on public.tournaments (1 tournament = 1 match)
-- ---------------------------------------------------------------------------
UPDATE public.tournaments
SET
  total_matches = 1,
  updated_at = now()
WHERE total_matches IS DISTINCT FROM 1;

ALTER TABLE public.tournaments
  DROP CONSTRAINT IF EXISTS tournaments_single_match_chk;

ALTER TABLE public.tournaments
  ADD CONSTRAINT tournaments_single_match_chk CHECK (total_matches = 1);

-- Update existing test tournaments copy to reflect 1 tournament = 1 match = 1 prize
UPDATE public.tournaments
SET
  description = '[TEST VIEW] Single-match Free Fire Battle Royale Squad tournament with one prize pool. Sample configuration only — no real money payments.',
  rules = jsonb_build_array(
    'Single-match tournament: 1 tournament = 1 match = 1 prize pool.',
    'All registered players must enter with their exact profile Free Fire UID and IGN.',
    'Emulators, scripts, third-party tools, and account sharing are prohibited.',
    'Winners are determined from the single match result and awarded from the listed prize pool.',
    'Match Room ID and Password are revealed strictly to registered participants once published.'
  ),
  updated_at = now()
WHERE slug = 'ff-battle-royale-squad';

UPDATE public.tournaments
SET
  description = '[TEST VIEW] Single-match Free Fire Clash Squad (4v4) tournament with one prize pool. Sample configuration only — no real money payments.',
  rules = jsonb_build_array(
    'Single-match tournament: 1 tournament = 1 match = 1 prize pool.',
    'All squad members must match the Free Fire UID saved in their Hyper eSports profile.',
    'Emulators, hacks, exploits, and unsportsmanlike conduct result in disqualification.',
    'Winners are determined from the single match result and awarded from the listed prize pool.',
    'Match Room ID and Password remain hidden until published by organizers for registered participants.'
  ),
  updated_at = now()
WHERE slug = 'ff-classic-clash-squad-4v4';

-- ---------------------------------------------------------------------------
-- 4. Update get_tournament_matches RPC (drops room_settings, returns 1 match)
-- ---------------------------------------------------------------------------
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
          'max_players', m.max_players,
          'winner_team_name', m.winner_team_name,
          'scheduled_at', m.scheduled_at,
          'status', m.status,
          'is_room_published', (m.is_room_published AND (v_is_registered OR public.is_console_staff())),
          'room_id', CASE WHEN m.is_room_published AND (v_is_registered OR public.is_console_staff()) THEN m.room_id ELSE NULL END,
          'room_password', CASE WHEN m.is_room_published AND (v_is_registered OR public.is_console_staff()) THEN m.room_password ELSE NULL END,
          'room_published_at', m.room_published_at
        )
      )
      FROM (
        SELECT *
        FROM public.matches
        WHERE tournament_id = p_tournament_id
        ORDER BY round_number ASC, match_number ASC
        LIMIT 1
      ) m
    ), '[]'::jsonb
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_tournament_matches(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_tournament_matches(uuid) TO authenticated;
