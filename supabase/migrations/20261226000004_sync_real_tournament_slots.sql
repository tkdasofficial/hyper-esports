-- Hyper eSports: Fix desynced tournament filled_slots count
-- Root cause:
--   1. Seed migrations (20261226000001 / 20261226000002) populated hardcoded
--      filled_slots values on tournaments with fewer (or zero) rows in
--      public.tournament_registrations.
--   2. No trigger recalculated filled_slots on INSERT/UPDATE/DELETE of
--      public.tournament_registrations, allowing stale or phantom counts.
--
-- Fix:
--   - Add recalculate_tournament_filled_slots(uuid) counting only active
--     occupied slot numbers from public.tournament_registrations.
--   - Attach trigger AFTER INSERT, UPDATE (tournament_id, slot_number, status),
--     or DELETE on public.tournament_registrations.
--   - Backfill all existing rows in public.tournaments to match real data.
--   - Add lightweight public-to-authenticated RPC get_tournament_occupied_counts()
--     so list views can cross-check live occupancy if needed.

CREATE OR REPLACE FUNCTION public.recalculate_tournament_filled_slots(p_tournament_id uuid)
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_real_count integer := 0;
BEGIN
  IF p_tournament_id IS NULL THEN
    RETURN 0;
  END IF;

  SELECT coalesce(count(DISTINCT r.slot_number), 0)::integer
    INTO v_real_count
  FROM public.tournament_registrations r
  WHERE r.tournament_id = p_tournament_id
    AND r.status IN ('confirmed', 'checked_in', 'live', 'completed');

  UPDATE public.tournaments
  SET filled_slots = v_real_count,
      updated_at = now()
  WHERE id = p_tournament_id
    AND filled_slots IS DISTINCT FROM v_real_count;

  RETURN v_real_count;
END;
$$;

REVOKE ALL ON FUNCTION public.recalculate_tournament_filled_slots(uuid) FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION public.trg_sync_tournament_filled_slots()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    PERFORM public.recalculate_tournament_filled_slots(OLD.tournament_id);
    RETURN OLD;
  ELSIF TG_OP = 'UPDATE' THEN
    IF OLD.tournament_id IS DISTINCT FROM NEW.tournament_id THEN
      PERFORM public.recalculate_tournament_filled_slots(OLD.tournament_id);
    END IF;
    PERFORM public.recalculate_tournament_filled_slots(NEW.tournament_id);
    RETURN NEW;
  ELSE
    PERFORM public.recalculate_tournament_filled_slots(NEW.tournament_id);
    RETURN NEW;
  END IF;
END;
$$;

REVOKE ALL ON FUNCTION public.trg_sync_tournament_filled_slots() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_sync_tournament_filled_slots ON public.tournament_registrations;
CREATE TRIGGER trg_sync_tournament_filled_slots
  AFTER INSERT OR DELETE OR UPDATE OF tournament_id, slot_number, status
  ON public.tournament_registrations
  FOR EACH ROW
  EXECUTE FUNCTION public.trg_sync_tournament_filled_slots();

-- Backfill every tournament so unjoined tournaments strictly report 0 filled slots
UPDATE public.tournaments t
SET filled_slots = coalesce((
  SELECT count(DISTINCT r.slot_number)::integer
  FROM public.tournament_registrations r
  WHERE r.tournament_id = t.id
    AND r.status IN ('confirmed', 'checked_in', 'live', 'completed')
), 0),
updated_at = now()
WHERE t.filled_slots IS DISTINCT FROM coalesce((
  SELECT count(DISTINCT r.slot_number)::integer
  FROM public.tournament_registrations r
  WHERE r.tournament_id = t.id
    AND r.status IN ('confirmed', 'checked_in', 'live', 'completed')
), 0);

-- Read-only aggregate RPC returning true occupied slot counts per tournament
CREATE OR REPLACE FUNCTION public.get_tournament_occupied_counts()
RETURNS TABLE (tournament_id uuid, occupied_slots integer)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
  SELECT
    t.id AS tournament_id,
    coalesce(count(DISTINCT r.slot_number), 0)::integer AS occupied_slots
  FROM public.tournaments t
  LEFT JOIN public.tournament_registrations r
    ON r.tournament_id = t.id
   AND r.status IN ('confirmed', 'checked_in', 'live', 'completed')
  WHERE t.status IN ('upcoming', 'live', 'completed')
  GROUP BY t.id;
$$;

REVOKE ALL ON FUNCTION public.get_tournament_occupied_counts() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_tournament_occupied_counts() TO authenticated;
