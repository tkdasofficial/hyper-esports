-- =============================================================================
-- Hyper eSports: Tournament Tagline Column (Max 40 Characters incl. spaces)
-- Project: mkestgzcyybofaxwcteh
-- Adds a nullable `tagline` column to `public.tournaments` for the short
-- subtitle shown on tournament cards (e.g. "Purgatory Solo Classic").
-- Enforces a strict 40-character limit counting all text, numbers, symbols,
-- and spaces/gaps.
-- =============================================================================

BEGIN;

ALTER TABLE public.tournaments
    ADD COLUMN IF NOT EXISTS tagline text;

ALTER TABLE public.tournaments
    DROP CONSTRAINT IF EXISTS tournaments_tagline_length_chk;

ALTER TABLE public.tournaments
    ADD CONSTRAINT tournaments_tagline_length_chk
    CHECK (tagline IS NULL OR char_length(tagline) <= 40);

COMMENT ON COLUMN public.tournaments.tagline IS
    'Optional short subtitle displayed on tournament cards (e.g. "Purgatory Solo Classic"). Maximum 40 characters including all letters, numbers, symbols, and spaces.';

-- Admin Panel helper RPC (TM department or Owner/CEO)
CREATE OR REPLACE FUNCTION public.console_update_tournament_tagline(
    p_tournament_id uuid,
    p_tagline text
)
RETURNS public.tournaments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_tagline text := nullif(p_tagline, '');
    v_updated public.tournaments;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM']) THEN
        RAISE EXCEPTION 'Forbidden: Tournament Management (TM) or Executive permission required' USING ERRCODE = '42501';
    END IF;

    IF v_tagline IS NOT NULL AND btrim(v_tagline) = '' THEN
        v_tagline := NULL;
    END IF;

    IF v_tagline IS NOT NULL AND char_length(v_tagline) > 40 THEN
        RAISE EXCEPTION 'Tagline must be 40 characters or fewer (including spaces and numbers)' USING ERRCODE = '22023';
    END IF;

    UPDATE public.tournaments
    SET tagline = v_tagline,
        updated_at = now()
    WHERE id = p_tournament_id
    RETURNING * INTO v_updated;

    IF v_updated.id IS NULL THEN
        RAISE EXCEPTION 'Tournament not found' USING ERRCODE = 'P0002';
    END IF;

    INSERT INTO public.console_audit_logs (
        category, actor_user_id, action, target_type, target_id, details
    )
    VALUES (
        'tournament', v_actor, 'tournament_tagline_updated', 'tournaments', v_updated.id::text,
        jsonb_build_object('title', v_updated.title, 'tagline', v_tagline)
    );

    RETURN v_updated;
END;
$$;

REVOKE ALL ON FUNCTION public.console_update_tournament_tagline(uuid, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.console_update_tournament_tagline(uuid, text) TO authenticated;

COMMIT;
