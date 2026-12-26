-- =============================================================================
-- Hyper eSports: User, Public & Authorized Web Admin RPC Completion
-- Project: mkestgzcyybofaxwcteh
-- Enforces strict department-level RBAC (TM, EM, UTM, CSD, MCD) + audit logs.
-- Preserves Owner/CEO full authority.
-- =============================================================================

BEGIN;

-- -----------------------------------------------------------------------------
-- 1. Harden existing console tournament RPCs with TM department check
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.console_create_tournament(
    p_title text,
    p_game_mode text,
    p_tournament_type text,
    p_team_format text DEFAULT NULL::text
)
RETURNS public.tournaments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_title text := btrim(coalesce(p_title, ''));
    v_mode text := upper(btrim(coalesce(p_game_mode, '')));
    v_type text := initcap(lower(btrim(coalesce(p_tournament_type, ''))));
    v_format text := nullif(btrim(coalesce(p_team_format, '')), '');
    v_slug text;
    v_game_id uuid;
    v_row public.tournaments;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM']) THEN
        RAISE EXCEPTION 'Forbidden: Tournament Management (TM) or Executive permission required' USING ERRCODE = '42501';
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

    SELECT id INTO v_game_id FROM public.games WHERE slug = 'free_fire' LIMIT 1;
    v_slug := regexp_replace(lower(v_title), '[^a-z0-9]+', '-', 'g') || '-' || substr(gen_random_uuid()::text, 1, 6);

    INSERT INTO public.tournaments (
        slug, title, game_id, game_name, game_code, game_mode, tournament_type,
        team_format, status, currency, registration_open, created_by
    )
    VALUES (
        v_slug, v_title, v_game_id, 'Garena Free Fire', 'free_fire', v_mode, v_type,
        v_format, 'draft', 'INR', true, v_actor
    )
    RETURNING * INTO v_row;

    -- Guarantee 1:1 single-match record
    INSERT INTO public.matches (tournament_id, round_number, match_number, stage_label, title, status)
    VALUES (v_row.id, 1, 1, 'Match', v_title, 'scheduled')
    ON CONFLICT (tournament_id) DO NOTHING;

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

CREATE OR REPLACE FUNCTION public.console_update_tournament_status(
    p_tournament_id uuid,
    p_status text
)
RETURNS public.tournaments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_status text := lower(btrim(coalesce(p_status, '')));
    v_existing public.tournaments;
    v_updated public.tournaments;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM']) THEN
        RAISE EXCEPTION 'Forbidden: Tournament Management (TM) or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_status NOT IN ('draft', 'upcoming', 'live', 'completed', 'cancelled') THEN
        RAISE EXCEPTION 'Invalid tournament status' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_existing FROM public.tournaments WHERE id = p_tournament_id FOR UPDATE;
    IF v_existing.id IS NULL THEN
        RAISE EXCEPTION 'Tournament not found' USING ERRCODE = 'P0002';
    END IF;

    IF v_status IN ('upcoming', 'live', 'completed') AND (
        v_existing.entry_fee IS NULL OR v_existing.prize_pool IS NULL
        OR v_existing.max_slots IS NULL OR v_existing.starts_at IS NULL
        OR v_existing.registration_deadline IS NULL
    ) THEN
        RAISE EXCEPTION 'Complete entry fee, prize pool, slots, and schedule before publishing' USING ERRCODE = '22023';
    END IF;

    UPDATE public.tournaments
    SET status = v_status,
        registration_open = CASE
            WHEN v_status IN ('live', 'completed', 'cancelled') THEN false
            ELSE registration_open
        END,
        updated_at = now()
    WHERE id = p_tournament_id
    RETURNING * INTO v_updated;

    -- Keep 1:1 match status synced and unpublish room credentials on finish/cancel
    UPDATE public.matches
    SET status = CASE
            WHEN v_status = 'live' THEN 'live'
            WHEN v_status = 'completed' THEN 'completed'
            WHEN v_status = 'cancelled' THEN 'cancelled'
            ELSE 'scheduled'
        END,
        is_room_published = CASE
            WHEN v_status IN ('completed', 'cancelled') THEN false
            ELSE is_room_published
        END,
        started_at = CASE WHEN v_status = 'live' AND started_at IS NULL THEN now() ELSE started_at END,
        completed_at = CASE WHEN v_status = 'completed' AND completed_at IS NULL THEN now() ELSE completed_at END,
        updated_at = now()
    WHERE tournament_id = p_tournament_id;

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

-- -----------------------------------------------------------------------------
-- 2. USER / PUBLIC RPCs
-- -----------------------------------------------------------------------------

CREATE OR REPLACE FUNCTION public.get_published_legal_page(p_page_type text)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_type text := upper(btrim(coalesce(p_page_type, '')));
    v_row public.legal_pages;
BEGIN
    IF v_type NOT IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE') THEN
        RAISE EXCEPTION 'Invalid legal page type' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_row
    FROM public.legal_pages
    WHERE page_type = v_type AND is_published = true
    LIMIT 1;

    IF v_row.id IS NULL THEN
        RETURN NULL;
    END IF;

    RETURN jsonb_build_object(
        'id', v_row.id,
        'page_type', v_row.page_type,
        'title', v_row.title,
        'slug', v_row.slug,
        'content', v_row.content,
        'version', v_row.version,
        'is_published', v_row.is_published,
        'published_at', v_row.published_at,
        'updated_at', v_row.updated_at
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_published_legal_page(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_published_legal_page(text) TO anon, authenticated;

CREATE OR REPLACE FUNCTION public.upsert_my_game_profile(
    p_game_slug text,
    p_in_game_name text,
    p_game_uid text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_slug text := lower(btrim(coalesce(p_game_slug, 'free_fire')));
    v_ign text := btrim(coalesce(p_in_game_name, ''));
    v_gid_text text := btrim(coalesce(p_game_uid, ''));
    v_game_id uuid;
    v_row public.user_game_profiles;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF char_length(v_ign) < 2 OR char_length(v_ign) > 32 THEN
        RAISE EXCEPTION 'In-game name must be 2-32 characters' USING ERRCODE = '22023';
    END IF;
    IF v_gid_text !~ '^[0-9]{5,15}$' THEN
        RAISE EXCEPTION 'Game UID must be 5-15 digits' USING ERRCODE = '22023';
    END IF;

    SELECT id INTO v_game_id FROM public.games WHERE slug = v_slug AND is_active = true LIMIT 1;
    IF v_game_id IS NULL THEN
        RAISE EXCEPTION 'Selected game is not available' USING ERRCODE = 'P0002';
    END IF;

    INSERT INTO public.user_game_profiles (user_id, game_id, in_game_name, game_uid, verification_status)
    VALUES (v_uid, v_game_id, v_ign, v_gid_text, 'unverified')
    ON CONFLICT (user_id) DO UPDATE
    SET game_id = EXCLUDED.game_id,
        in_game_name = EXCLUDED.in_game_name,
        game_uid = EXCLUDED.game_uid,
        verification_status = CASE
            WHEN user_game_profiles.game_id = EXCLUDED.game_id
             AND user_game_profiles.game_uid = EXCLUDED.game_uid
            THEN user_game_profiles.verification_status
            ELSE 'unverified'
        END,
        updated_at = now()
    RETURNING * INTO v_row;

    -- Keep legacy profiles.ign / game_uid synced for Free Fire compatibility
    IF v_slug = 'free_fire' THEN
        UPDATE public.profiles
        SET ign = v_ign, game_uid = v_gid_text, updated_at = now()
        WHERE id = v_uid;
    END IF;

    RETURN jsonb_build_object(
        'id', v_row.id,
        'user_id', v_row.user_id,
        'game_id', v_row.game_id,
        'game_slug', v_slug,
        'in_game_name', v_row.in_game_name,
        'game_uid', v_row.game_uid,
        'verification_status', v_row.verification_status,
        'updated_at', v_row.updated_at
    );
END;
$$;

REVOKE ALL ON FUNCTION public.upsert_my_game_profile(text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.upsert_my_game_profile(text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.post_my_support_ticket_message(
    p_ticket_id uuid,
    p_body text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_body text := btrim(coalesce(p_body, ''));
    v_ticket public.support_tickets;
    v_msg public.support_ticket_messages;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF char_length(v_body) < 2 OR char_length(v_body) > 2000 THEN
        RAISE EXCEPTION 'Message must be 2-2000 characters' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_ticket FROM public.support_tickets WHERE id = p_ticket_id;
    IF v_ticket.id IS NULL OR v_ticket.user_id <> v_uid THEN
        RAISE EXCEPTION 'Support ticket not found' USING ERRCODE = 'P0002';
    END IF;
    IF v_ticket.status = 'closed' THEN
        RAISE EXCEPTION 'Closed tickets cannot accept new replies' USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.support_ticket_messages (ticket_id, sender_user_id, body, is_staff_reply)
    VALUES (p_ticket_id, v_uid, v_body, false)
    RETURNING * INTO v_msg;

    UPDATE public.support_tickets SET updated_at = now() WHERE id = p_ticket_id;

    RETURN jsonb_build_object(
        'id', v_msg.id,
        'ticket_id', v_msg.ticket_id,
        'body', v_msg.body,
        'is_staff_reply', v_msg.is_staff_reply,
        'created_at', v_msg.created_at
    );
END;
$$;

REVOKE ALL ON FUNCTION public.post_my_support_ticket_message(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.post_my_support_ticket_message(uuid, text) TO authenticated;

-- -----------------------------------------------------------------------------
-- 3. ADMIN RPCs — TOURNAMENTS, ROOMS, RESULTS & PRIZES (TM / EM)
-- -----------------------------------------------------------------------------

CREATE OR REPLACE FUNCTION public.console_set_registration_open(
    p_tournament_id uuid,
    p_open boolean
)
RETURNS public.tournaments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_row public.tournaments;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM']) THEN
        RAISE EXCEPTION 'Forbidden: TM or Executive permission required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_row FROM public.tournaments WHERE id = p_tournament_id FOR UPDATE;
    IF v_row.id IS NULL THEN
        RAISE EXCEPTION 'Tournament not found' USING ERRCODE = 'P0002';
    END IF;
    IF p_open AND v_row.status NOT IN ('draft', 'upcoming') THEN
        RAISE EXCEPTION 'Cannot reopen registration for % tournaments', v_row.status USING ERRCODE = '22023';
    END IF;
    IF p_open AND v_row.max_slots IS NOT NULL AND v_row.filled_slots >= v_row.max_slots THEN
        RAISE EXCEPTION 'Cannot reopen registration while tournament is full' USING ERRCODE = '22023';
    END IF;

    UPDATE public.tournaments
    SET registration_open = p_open, updated_at = now()
    WHERE id = p_tournament_id
    RETURNING * INTO v_row;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('tournament', v_actor, 'tournament_registration_toggled', 'tournaments', v_row.id::text,
            jsonb_build_object('registration_open', p_open));

    RETURN v_row;
END;
$$;

CREATE OR REPLACE FUNCTION public.console_publish_room_credentials(
    p_tournament_id uuid,
    p_room_id text,
    p_room_password text,
    p_publish boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_tournament public.tournaments;
    v_match public.matches;
    v_rid text := nullif(btrim(coalesce(p_room_id, '')), '');
    v_rpw text := nullif(btrim(coalesce(p_room_password, '')), '');
    v_reg record;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM']) THEN
        RAISE EXCEPTION 'Forbidden: TM or Executive permission required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_tournament FROM public.tournaments WHERE id = p_tournament_id;
    IF v_tournament.id IS NULL THEN
        RAISE EXCEPTION 'Tournament not found' USING ERRCODE = 'P0002';
    END IF;
    IF p_publish AND v_tournament.status IN ('completed', 'cancelled') THEN
        RAISE EXCEPTION 'Cannot publish room credentials for % tournaments', v_tournament.status USING ERRCODE = '22023';
    END IF;
    IF p_publish AND (v_rid IS NULL OR v_rpw IS NULL) THEN
        RAISE EXCEPTION 'Room ID and Password are required to publish' USING ERRCODE = '22023';
    END IF;

    UPDATE public.matches
    SET room_id = CASE WHEN p_publish THEN v_rid ELSE room_id END,
        room_password = CASE WHEN p_publish THEN v_rpw ELSE room_password END,
        is_room_published = p_publish,
        room_published_at = CASE WHEN p_publish THEN now() ELSE room_published_at END,
        updated_at = now()
    WHERE tournament_id = p_tournament_id
    RETURNING * INTO v_match;

    IF v_match.id IS NULL THEN
        RAISE EXCEPTION 'Match record not found for tournament' USING ERRCODE = 'P0002';
    END IF;

    IF p_publish THEN
        FOR v_reg IN
            SELECT user_id FROM public.tournament_registrations
            WHERE tournament_id = p_tournament_id
              AND status IN ('confirmed', 'checked_in', 'live')
        LOOP
            PERFORM public.internal_push_notification(
                v_reg.user_id, 'matches', 'Room Credentials Published',
                'Room ID & Password are now available for ' || v_tournament.title || '.'
            );
        END LOOP;
    END IF;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('tournament', v_actor, CASE WHEN p_publish THEN 'room_published' ELSE 'room_unpublished' END,
            'matches', v_match.id::text, jsonb_build_object('tournament_id', p_tournament_id, 'published', p_publish));

    RETURN jsonb_build_object(
        'match_id', v_match.id,
        'tournament_id', p_tournament_id,
        'is_room_published', v_match.is_room_published,
        'room_published_at', v_match.room_published_at
    );
END;
$$;

CREATE OR REPLACE FUNCTION public.console_update_tournament_details(
    p_tournament_id uuid,
    p_title text DEFAULT NULL,
    p_description text DEFAULT NULL,
    p_map_name text DEFAULT NULL,
    p_entry_fee numeric DEFAULT NULL,
    p_prize_pool numeric DEFAULT NULL,
    p_max_slots integer DEFAULT NULL,
    p_starts_at timestamptz DEFAULT NULL,
    p_registration_deadline timestamptz DEFAULT NULL,
    p_rules jsonb DEFAULT NULL,
    p_prize_distribution jsonb DEFAULT NULL,
    p_scoring_system jsonb DEFAULT NULL
)
RETURNS public.tournaments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_existing public.tournaments;
    v_updated public.tournaments;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM']) THEN
        RAISE EXCEPTION 'Forbidden: TM or Executive permission required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_existing FROM public.tournaments WHERE id = p_tournament_id FOR UPDATE;
    IF v_existing.id IS NULL THEN
        RAISE EXCEPTION 'Tournament not found' USING ERRCODE = 'P0002';
    END IF;
    IF p_max_slots IS NOT NULL AND p_max_slots < v_existing.filled_slots THEN
        RAISE EXCEPTION 'max_slots (%) cannot be lower than filled_slots (%)', p_max_slots, v_existing.filled_slots USING ERRCODE = '22023';
    END IF;

    UPDATE public.tournaments
    SET title = coalesce(nullif(btrim(p_title), ''), title),
        description = coalesce(p_description, description),
        map_name = coalesce(nullif(btrim(p_map_name), ''), map_name),
        entry_fee = coalesce(p_entry_fee, entry_fee),
        prize_pool = coalesce(p_prize_pool, prize_pool),
        max_slots = coalesce(p_max_slots, max_slots),
        starts_at = coalesce(p_starts_at, starts_at),
        registration_deadline = coalesce(p_registration_deadline, registration_deadline),
        rules = coalesce(p_rules, rules),
        prize_distribution = coalesce(p_prize_distribution, prize_distribution),
        scoring_system = coalesce(p_scoring_system, scoring_system),
        updated_at = now()
    WHERE id = p_tournament_id
    RETURNING * INTO v_updated;

    UPDATE public.matches
    SET title = v_updated.title,
        map_name = v_updated.map_name,
        scheduled_at = v_updated.starts_at,
        updated_at = now()
    WHERE tournament_id = p_tournament_id;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('tournament', v_actor, 'tournament_updated', 'tournaments', v_updated.id::text,
            jsonb_build_object('title', v_updated.title));

    RETURN v_updated;
END;
$$;

CREATE OR REPLACE FUNCTION public.console_verify_match_result(
    p_participant_id uuid,
    p_final_rank integer,
    p_kills integer,
    p_placement_points integer,
    p_kill_points integer,
    p_prize_earned numeric,
    p_is_verified boolean DEFAULT true,
    p_is_mvp boolean DEFAULT false,
    p_is_booyah boolean DEFAULT false,
    p_match_result_label text DEFAULT NULL,
    p_final_score text DEFAULT NULL
)
RETURNS public.match_participants
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_row public.match_participants;
    v_total integer;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM']) THEN
        RAISE EXCEPTION 'Forbidden: TM or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF p_prize_earned < 0 THEN
        RAISE EXCEPTION 'Prize amount cannot be negative' USING ERRCODE = '22023';
    END IF;

    v_total := coalesce(p_placement_points, 0) + coalesce(p_kill_points, 0);

    UPDATE public.match_participants
    SET final_rank = p_final_rank,
        kills = p_kills,
        placement_points = p_placement_points,
        kill_points = p_kill_points,
        total_points = v_total,
        prize_earned = round(coalesce(p_prize_earned, 0), 2),
        is_result_verified = p_is_verified,
        verified_at = CASE WHEN p_is_verified THEN now() ELSE NULL END,
        is_mvp = p_is_mvp,
        is_booyah = p_is_booyah,
        match_result_label = p_match_result_label,
        final_score = p_final_score,
        payout_status = CASE
            WHEN payout_status = 'paid' THEN 'paid'
            WHEN p_is_verified AND round(coalesce(p_prize_earned, 0), 2) = 0 THEN 'not_applicable'
            ELSE 'pending'
        END,
        updated_at = now()
    WHERE id = p_participant_id
    RETURNING * INTO v_row;

    IF v_row.id IS NULL THEN
        RAISE EXCEPTION 'Match participant record not found' USING ERRCODE = 'P0002';
    END IF;

    IF p_is_verified AND p_final_rank = 1 THEN
        UPDATE public.matches
        SET winner_registration_id = v_row.registration_id,
            winner_team_name = coalesce(v_row.team_name, v_row.player_ign),
            updated_at = now()
        WHERE id = v_row.match_id;
    END IF;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('tournament', v_actor, 'result_verified', 'match_participants', v_row.id::text,
            jsonb_build_object('rank', p_final_rank, 'total_points', v_total, 'prize_earned', v_row.prize_earned, 'verified', p_is_verified));

    RETURN v_row;
END;
$$;

CREATE OR REPLACE FUNCTION public.console_credit_match_prize(p_participant_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_mp public.match_participants;
    v_match public.matches;
    v_wallet public.wallets;
    v_tx public.transactions;
    v_before numeric(12,2);
    v_after numeric(12,2);
    v_ref text;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM', 'EM']) THEN
        RAISE EXCEPTION 'Forbidden: TM, EM, or Executive permission required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_mp FROM public.match_participants WHERE id = p_participant_id FOR UPDATE;
    IF v_mp.id IS NULL THEN
        RAISE EXCEPTION 'Match participant record not found' USING ERRCODE = 'P0002';
    END IF;
    IF NOT v_mp.is_result_verified THEN
        RAISE EXCEPTION 'Cannot credit prize for an unverified result' USING ERRCODE = '22023';
    END IF;
    IF v_mp.payout_status = 'paid' OR v_mp.payout_transaction_id IS NOT NULL THEN
        RAISE EXCEPTION 'Prize has already been credited for this participant' USING ERRCODE = '23505';
    END IF;
    IF v_mp.prize_earned <= 0 THEN
        RAISE EXCEPTION 'Participant has no prize amount to credit' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_match FROM public.matches WHERE id = v_mp.match_id;
    INSERT INTO public.wallets (user_id) VALUES (v_mp.user_id) ON CONFLICT (user_id) DO NOTHING;
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_mp.user_id FOR UPDATE;

    v_before := v_wallet.deposit_balance + v_wallet.winning_balance;
    v_after := v_before + v_mp.prize_earned;
    v_ref := 'WIN-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10));

    UPDATE public.wallets
    SET winning_balance = winning_balance + v_mp.prize_earned, updated_at = now()
    WHERE user_id = v_mp.user_id;

    INSERT INTO public.transactions (
        user_id, type, status, amount, currency, direction, title, description,
        reference_id, reference_type, tournament_id, balance_before, balance_after
    )
    VALUES (
        v_mp.user_id, 'winnings', 'success', v_mp.prize_earned, 'INR', 'CREDIT',
        'Tournament Winnings',
        coalesce(v_match.title, 'Match') || ' prize payout',
        v_ref, 'match_participant', v_match.tournament_id, v_before, v_after
    )
    RETURNING * INTO v_tx;

    UPDATE public.match_participants
    SET payout_status = 'paid', payout_transaction_id = v_tx.id, paid_at = now(), updated_at = now()
    WHERE id = p_participant_id;

    PERFORM public.internal_push_notification(
        v_mp.user_id, 'wallet', 'Prize Credited!',
        '₹' || v_mp.prize_earned || ' winnings credited (' || v_ref || ').'
    );

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('economy', v_actor, 'prize_credited', 'match_participants', v_mp.id::text,
            jsonb_build_object('amount', v_mp.prize_earned, 'reference_id', v_ref));

    RETURN jsonb_build_object('participant_id', v_mp.id, 'transaction_id', v_tx.id, 'reference_id', v_ref, 'amount', v_mp.prize_earned);
END;
$$;

-- -----------------------------------------------------------------------------
-- 4. ADMIN RPCs — ECONOMY / REFUNDS (EM / TM)
-- -----------------------------------------------------------------------------

CREATE OR REPLACE FUNCTION public.console_review_wallet_transaction(
    p_transaction_id uuid,
    p_approve boolean,
    p_note text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_tx public.transactions;
    v_wallet public.wallets;
    v_before numeric(12,2);
    v_after numeric(12,2);
    v_new_status text;
BEGIN
    IF NOT public.has_console_department(ARRAY['EM']) THEN
        RAISE EXCEPTION 'Forbidden: Economy Management (EM) or Executive permission required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_tx FROM public.transactions WHERE id = p_transaction_id FOR UPDATE;
    IF v_tx.id IS NULL THEN
        RAISE EXCEPTION 'Transaction not found' USING ERRCODE = 'P0002';
    END IF;
    IF v_tx.status <> 'pending' THEN
        RAISE EXCEPTION 'Only pending transactions can be reviewed (current: %)', v_tx.status USING ERRCODE = '22023';
    END IF;
    IF v_tx.type NOT IN ('deposit', 'withdrawal') THEN
        RAISE EXCEPTION 'Unsupported transaction type for review: %', v_tx.type USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.wallets (user_id) VALUES (v_tx.user_id) ON CONFLICT (user_id) DO NOTHING;
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_tx.user_id FOR UPDATE;
    v_before := v_wallet.deposit_balance + v_wallet.winning_balance;
    v_after := v_before;
    v_new_status := CASE WHEN p_approve THEN 'success' ELSE 'failed' END;

    IF v_tx.type = 'deposit' AND p_approve THEN
        UPDATE public.wallets
        SET deposit_balance = deposit_balance + v_tx.amount, updated_at = now()
        WHERE user_id = v_tx.user_id;
        v_after := v_before + v_tx.amount;
    ELSIF v_tx.type = 'withdrawal' AND NOT p_approve THEN
        -- Refund previously held winning_balance back to user on rejection
        UPDATE public.wallets
        SET winning_balance = winning_balance + v_tx.amount, updated_at = now()
        WHERE user_id = v_tx.user_id;
        v_after := v_before + v_tx.amount;
    END IF;

    UPDATE public.transactions
    SET status = v_new_status,
        description = coalesce(nullif(btrim(p_note), ''), description),
        balance_before = v_before,
        balance_after = v_after,
        updated_at = now()
    WHERE id = p_transaction_id;

    PERFORM public.internal_push_notification(
        v_tx.user_id, 'wallet',
        initcap(v_tx.type) || ' ' || CASE WHEN p_approve THEN 'Approved' ELSE 'Rejected' END,
        '₹' || v_tx.amount || ' (' || v_tx.reference_id || ') was ' || CASE WHEN p_approve THEN 'approved.' ELSE 'rejected.' END
    );

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('economy', v_actor, 'wallet_tx_' || v_new_status, 'transactions', v_tx.id::text,
            jsonb_build_object('type', v_tx.type, 'amount', v_tx.amount, 'approved', p_approve, 'note', p_note));

    RETURN jsonb_build_object('transaction_id', v_tx.id, 'status', v_new_status, 'balance_after', v_after);
END;
$$;

CREATE OR REPLACE FUNCTION public.console_refund_registration(
    p_registration_id uuid,
    p_reason text DEFAULT 'Cancelled by administrator'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_reg public.tournament_registrations;
    v_wallet public.wallets;
    v_before numeric(12,2);
    v_after numeric(12,2);
    v_ref text := NULL;
    v_tx_id uuid := NULL;
BEGIN
    IF NOT public.has_console_department(ARRAY['EM', 'TM']) THEN
        RAISE EXCEPTION 'Forbidden: EM, TM, or Executive permission required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_reg FROM public.tournament_registrations WHERE id = p_registration_id FOR UPDATE;
    IF v_reg.id IS NULL THEN
        RAISE EXCEPTION 'Registration not found' USING ERRCODE = 'P0002';
    END IF;
    IF v_reg.status = 'cancelled' THEN
        RAISE EXCEPTION 'Registration is already cancelled' USING ERRCODE = '22023';
    END IF;

    IF v_reg.entry_fee_paid > 0 AND v_reg.refund_amount = 0 THEN
        INSERT INTO public.wallets (user_id) VALUES (v_reg.user_id) ON CONFLICT (user_id) DO NOTHING;
        SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_reg.user_id FOR UPDATE;
        v_before := v_wallet.deposit_balance + v_wallet.winning_balance;
        v_after := v_before + v_reg.entry_fee_paid;
        v_ref := 'REF-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10));

        UPDATE public.wallets
        SET deposit_balance = deposit_balance + v_reg.paid_from_deposit,
            winning_balance = winning_balance + v_reg.paid_from_winning,
            updated_at = now()
        WHERE user_id = v_reg.user_id;

        INSERT INTO public.transactions (
            user_id, type, status, amount, currency, direction, title, description,
            reference_id, reference_type, tournament_id, balance_before, balance_after
        )
        VALUES (
            v_reg.user_id, 'refund', 'success', v_reg.entry_fee_paid, 'INR', 'CREDIT',
            'Tournament Refund', p_reason,
            v_ref, 'tournament_registration', v_reg.tournament_id, v_before, v_after
        )
        RETURNING id INTO v_tx_id;
    END IF;

    UPDATE public.tournament_registrations
    SET status = 'cancelled',
        payment_status = CASE WHEN v_reg.entry_fee_paid > 0 THEN 'refunded' ELSE payment_status END,
        cancelled_at = now(),
        refund_amount = v_reg.entry_fee_paid,
        notes = p_reason,
        updated_at = now()
    WHERE id = p_registration_id;

    INSERT INTO public.tournament_activity_logs (
        tournament_id, registration_id, user_id, team_id, event_type, slot_number, amount, currency, transaction_reference, summary
    )
    VALUES (
        v_reg.tournament_id, v_reg.id, v_reg.user_id, v_reg.team_id,
        'refund_issued', v_reg.slot_number, v_reg.entry_fee_paid, 'INR', v_ref, p_reason
    );

    PERFORM public.internal_push_notification(
        v_reg.user_id, 'wallet', 'Registration Cancelled & Refunded',
        CASE WHEN v_reg.entry_fee_paid > 0 THEN '₹' || v_reg.entry_fee_paid || ' refunded (' || v_ref || ').'
             ELSE 'Your registration was cancelled.' END
    );

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('economy', v_actor, 'registration_refunded', 'tournament_registrations', v_reg.id::text,
            jsonb_build_object('refund_amount', v_reg.entry_fee_paid, 'reason', p_reason));

    RETURN jsonb_build_object('registration_id', v_reg.id, 'refund_amount', v_reg.entry_fee_paid, 'transaction_id', v_tx_id, 'reference_id', v_ref);
END;
$$;

-- -----------------------------------------------------------------------------
-- 5. ADMIN RPCs — SUPPORT, DISPUTES, FAQs, LEGAL & TEAM MODERATION
-- -----------------------------------------------------------------------------

CREATE OR REPLACE FUNCTION public.console_resolve_match_dispute(
    p_dispute_id uuid,
    p_status text,
    p_resolution_note text
)
RETURNS public.match_disputes
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_status text := lower(btrim(coalesce(p_status, '')));
    v_row public.match_disputes;
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'TM']) THEN
        RAISE EXCEPTION 'Forbidden: CSD, TM, or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_status NOT IN ('open', 'investigating', 'resolved', 'rejected') THEN
        RAISE EXCEPTION 'Invalid dispute status' USING ERRCODE = '22023';
    END IF;

    UPDATE public.match_disputes
    SET status = v_status,
        resolution_note = p_resolution_note,
        resolved_at = CASE WHEN v_status IN ('resolved', 'rejected') THEN now() ELSE NULL END,
        updated_at = now()
    WHERE id = p_dispute_id
    RETURNING * INTO v_row;

    IF v_row.id IS NULL THEN
        RAISE EXCEPTION 'Dispute not found' USING ERRCODE = 'P0002';
    END IF;

    PERFORM public.internal_push_notification(
        v_row.reporter_user_id, 'matches', 'Dispute Updated',
        'Your dispute status is now ' || v_status || '.'
    );

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('support', v_actor, 'dispute_updated', 'match_disputes', v_row.id::text,
            jsonb_build_object('status', v_status));

    RETURN v_row;
END;
$$;

CREATE OR REPLACE FUNCTION public.console_reply_support_ticket(
    p_ticket_id uuid,
    p_body text,
    p_new_status text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_ticket public.support_tickets;
    v_msg public.support_ticket_messages;
    v_status text := nullif(lower(btrim(coalesce(p_new_status, ''))), '');
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD']) THEN
        RAISE EXCEPTION 'Forbidden: CSD or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF char_length(btrim(coalesce(p_body, ''))) < 2 THEN
        RAISE EXCEPTION 'Reply body is required' USING ERRCODE = '22023';
    END IF;
    IF v_status IS NOT NULL AND v_status NOT IN ('open', 'in_review', 'resolved', 'closed') THEN
        RAISE EXCEPTION 'Invalid ticket status' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_ticket FROM public.support_tickets WHERE id = p_ticket_id FOR UPDATE;
    IF v_ticket.id IS NULL THEN
        RAISE EXCEPTION 'Support ticket not found' USING ERRCODE = 'P0002';
    END IF;

    INSERT INTO public.support_ticket_messages (ticket_id, sender_user_id, body, is_staff_reply)
    VALUES (p_ticket_id, v_actor, btrim(p_body), true)
    RETURNING * INTO v_msg;

    UPDATE public.support_tickets
    SET status = coalesce(v_status, status),
        resolved_at = CASE WHEN v_status IN ('resolved', 'closed') THEN now() ELSE resolved_at END,
        updated_at = now()
    WHERE id = p_ticket_id;

    PERFORM public.internal_push_notification(
        v_ticket.user_id, 'system', 'Support Reply',
        'Support replied to ticket ' || v_ticket.ticket_code || '.'
    );

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('support', v_actor, 'ticket_replied', 'support_tickets', v_ticket.id::text,
            jsonb_build_object('new_status', coalesce(v_status, v_ticket.status)));

    RETURN jsonb_build_object('message_id', v_msg.id, 'ticket_id', v_ticket.id, 'status', coalesce(v_status, v_ticket.status));
END;
$$;

CREATE OR REPLACE FUNCTION public.console_upsert_faq(
    p_id uuid DEFAULT NULL,
    p_slug text DEFAULT NULL,
    p_category text DEFAULT 'General',
    p_question text DEFAULT NULL,
    p_answer text DEFAULT NULL,
    p_sort_order integer DEFAULT 0,
    p_is_active boolean DEFAULT true
)
RETURNS public.faqs
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_row public.faqs;
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'MCD']) THEN
        RAISE EXCEPTION 'Forbidden: CSD, MCD, or Executive permission required' USING ERRCODE = '42501';
    END IF;

    IF p_id IS NOT NULL THEN
        UPDATE public.faqs
        SET category = coalesce(nullif(btrim(p_category), ''), category),
            question = coalesce(nullif(btrim(p_question), ''), question),
            answer = coalesce(nullif(btrim(p_answer), ''), answer),
            sort_order = coalesce(p_sort_order, sort_order),
            is_active = coalesce(p_is_active, is_active)
        WHERE id = p_id
        RETURNING * INTO v_row;
    ELSE
        INSERT INTO public.faqs (slug, category, question, answer, sort_order, is_active)
        VALUES (
            coalesce(nullif(lower(btrim(p_slug)), ''), 'faq-' || substr(gen_random_uuid()::text, 1, 8)),
            btrim(coalesce(p_category, 'General')),
            btrim(p_question),
            btrim(p_answer),
            coalesce(p_sort_order, 0),
            coalesce(p_is_active, true)
        )
        RETURNING * INTO v_row;
    END IF;

    IF v_row.id IS NULL THEN
        RAISE EXCEPTION 'FAQ not found' USING ERRCODE = 'P0002';
    END IF;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('support', v_actor, 'faq_upserted', 'faqs', v_row.id::text, jsonb_build_object('is_active', v_row.is_active));

    RETURN v_row;
END;
$$;

CREATE OR REPLACE FUNCTION public.console_upsert_legal_page(
    p_page_type text,
    p_title text,
    p_content text,
    p_version text DEFAULT '1.0',
    p_is_published boolean DEFAULT false
)
RETURNS public.legal_pages
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_type text := upper(btrim(coalesce(p_page_type, '')));
    v_slug text;
    v_row public.legal_pages;
BEGIN
    IF NOT public.has_console_department(ARRAY['MCD']) THEN
        RAISE EXCEPTION 'Forbidden: MCD or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_type NOT IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE') THEN
        RAISE EXCEPTION 'Invalid legal page type' USING ERRCODE = '22023';
    END IF;

    v_slug := CASE WHEN v_type = 'PRIVACY_POLICY' THEN 'privacy-policy' ELSE 'terms-of-service' END;

    INSERT INTO public.legal_pages (page_type, title, slug, content, version, is_published, published_at, updated_by)
    VALUES (
        v_type,
        btrim(p_title),
        v_slug,
        coalesce(p_content, ''),
        coalesce(nullif(btrim(p_version), ''), '1.0'),
        p_is_published,
        CASE WHEN p_is_published THEN now() ELSE NULL END,
        v_actor
    )
    ON CONFLICT (page_type) DO UPDATE
    SET title = EXCLUDED.title,
        content = EXCLUDED.content,
        version = EXCLUDED.version,
        is_published = EXCLUDED.is_published,
        published_at = CASE WHEN EXCLUDED.is_published THEN now() ELSE legal_pages.published_at END,
        updated_by = v_actor,
        updated_at = now()
    RETURNING * INTO v_row;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('system', v_actor, 'legal_page_updated', 'legal_pages', v_row.id::text,
            jsonb_build_object('page_type', v_type, 'version', v_row.version, 'is_published', p_is_published));

    RETURN v_row;
END;
$$;

CREATE OR REPLACE FUNCTION public.console_moderate_team(
    p_team_id uuid,
    p_status text,
    p_is_verified boolean DEFAULT NULL,
    p_reason text DEFAULT NULL
)
RETURNS public.teams
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_status text := lower(btrim(coalesce(p_status, '')));
    v_row public.teams;
BEGIN
    IF NOT public.has_console_department(ARRAY['UTM']) THEN
        RAISE EXCEPTION 'Forbidden: UTM or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_status NOT IN ('active', 'disbanded', 'suspended') THEN
        RAISE EXCEPTION 'Invalid team status' USING ERRCODE = '22023';
    END IF;

    UPDATE public.teams
    SET status = v_status,
        is_verified = coalesce(p_is_verified, is_verified),
        updated_at = now()
    WHERE id = p_team_id
    RETURNING * INTO v_row;

    IF v_row.id IS NULL THEN
        RAISE EXCEPTION 'Team not found' USING ERRCODE = 'P0002';
    END IF;

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES ('user_team', v_actor, 'team_moderated', 'teams', v_row.id::text,
            jsonb_build_object('status', v_status, 'is_verified', v_row.is_verified, 'reason', p_reason));

    RETURN v_row;
END;
$$;

-- Restrict EXECUTE on all new admin RPCs strictly to authenticated users
REVOKE ALL ON FUNCTION public.console_set_registration_open(uuid, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_set_registration_open(uuid, boolean) TO authenticated;
REVOKE ALL ON FUNCTION public.console_publish_room_credentials(uuid, text, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_publish_room_credentials(uuid, text, text, boolean) TO authenticated;
REVOKE ALL ON FUNCTION public.console_update_tournament_details(uuid, text, text, text, numeric, numeric, integer, timestamptz, timestamptz, jsonb, jsonb, jsonb) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_update_tournament_details(uuid, text, text, text, numeric, numeric, integer, timestamptz, timestamptz, jsonb, jsonb, jsonb) TO authenticated;
REVOKE ALL ON FUNCTION public.console_verify_match_result(uuid, integer, integer, integer, integer, numeric, boolean, boolean, boolean, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_verify_match_result(uuid, integer, integer, integer, integer, numeric, boolean, boolean, boolean, text, text) TO authenticated;
REVOKE ALL ON FUNCTION public.console_credit_match_prize(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_credit_match_prize(uuid) TO authenticated;
REVOKE ALL ON FUNCTION public.console_review_wallet_transaction(uuid, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_review_wallet_transaction(uuid, boolean, text) TO authenticated;
REVOKE ALL ON FUNCTION public.console_refund_registration(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_refund_registration(uuid, text) TO authenticated;
REVOKE ALL ON FUNCTION public.console_resolve_match_dispute(uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_resolve_match_dispute(uuid, text, text) TO authenticated;
REVOKE ALL ON FUNCTION public.console_reply_support_ticket(uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_reply_support_ticket(uuid, text, text) TO authenticated;
REVOKE ALL ON FUNCTION public.console_upsert_faq(uuid, text, text, text, text, integer, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_upsert_faq(uuid, text, text, text, text, integer, boolean) TO authenticated;
REVOKE ALL ON FUNCTION public.console_upsert_legal_page(text, text, text, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_upsert_legal_page(text, text, text, text, boolean) TO authenticated;
REVOKE ALL ON FUNCTION public.console_moderate_team(uuid, text, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_moderate_team(uuid, text, boolean, text) TO authenticated;

COMMIT;
