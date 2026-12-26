-- =============================================================================
-- Hyper eSports: Security Hardening, Room Credential Fixes & RLS Optimization
-- Project: mkestgzcyybofaxwcteh
-- =============================================================================

BEGIN;

-- -----------------------------------------------------------------------------
-- 1. Department / RBAC helper (preserves owner, ceo, manager, employee + depts)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.has_console_department(p_depts text[])
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.console_staff s
        WHERE s.user_id = (select auth.uid())
          AND s.status = 'active'
          AND (
              s.power_level IN ('owner', 'ceo')
              OR (s.department_code IS NOT NULL AND s.department_code = ANY(p_depts))
          )
    );
$$;

REVOKE ALL ON FUNCTION public.has_console_department(text[]) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.has_console_department(text[]) TO authenticated;

-- Optimize is_console_staff() / is_console_executive() with (select auth.uid())
CREATE OR REPLACE FUNCTION public.is_console_staff()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.console_staff
        WHERE user_id = (select auth.uid())
          AND status = 'active'
    );
$$;

CREATE OR REPLACE FUNCTION public.is_console_executive()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.console_staff
        WHERE user_id = (select auth.uid())
          AND status = 'active'
          AND power_level IN ('owner', 'ceo')
    );
$$;

-- -----------------------------------------------------------------------------
-- 2. Revoke public/anon/authenticated EXECUTE on trigger/event_trigger funcs
-- -----------------------------------------------------------------------------
REVOKE EXECUTE ON FUNCTION public.ensure_wallet_for_profile() FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.handle_auth_user_updated() FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.handle_new_auth_user() FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.protect_profile_columns() FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.rls_auto_enable() FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.touch_console_staff_updated_at() FROM PUBLIC, anon, authenticated;
REVOKE EXECUTE ON FUNCTION public.touch_row_updated_at() FROM PUBLIC, anon, authenticated;

-- -----------------------------------------------------------------------------
-- 3. Fix Room Credential Security in get_my_registrations() & get_tournament_matches()
--    - Cancelled/disqualified registrations NEVER receive room credentials.
--    - Completed/cancelled matches NEVER expose room credentials.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_my_registrations()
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

    RETURN coalesce(
        (
            SELECT jsonb_agg(
                jsonb_build_object(
                    'id', r.id,
                    'tournament_id', r.tournament_id,
                    'slot_number', r.slot_number,
                    'status', r.status,
                    'payment_status', r.payment_status,
                    'entry_fee_paid', r.entry_fee_paid,
                    'paid_from_deposit', r.paid_from_deposit,
                    'paid_from_winning', r.paid_from_winning,
                    'transaction_reference', r.transaction_reference,
                    'player_ign', coalesce(r.player_ign, ''),
                    'player_game_uid', coalesce(r.player_game_uid, ''),
                    'team_name', r.team_name,
                    'team_code', r.team_code,
                    'registered_at', r.registered_at,
                    'is_room_published', (
                        coalesce(m.is_room_published, false)
                        AND r.status IN ('confirmed', 'checked_in', 'live')
                        AND m.status IN ('scheduled', 'live')
                        AND t.status IN ('upcoming', 'live')
                        AND nullif(btrim(coalesce(m.room_id, '')), '') IS NOT NULL
                    ),
                    'room_id', CASE
                        WHEN coalesce(m.is_room_published, false)
                         AND r.status IN ('confirmed', 'checked_in', 'live')
                         AND m.status IN ('scheduled', 'live')
                         AND t.status IN ('upcoming', 'live')
                         AND nullif(btrim(coalesce(m.room_id, '')), '') IS NOT NULL
                        THEN m.room_id
                        ELSE NULL
                    END,
                    'room_password', CASE
                        WHEN coalesce(m.is_room_published, false)
                         AND r.status IN ('confirmed', 'checked_in', 'live')
                         AND m.status IN ('scheduled', 'live')
                         AND t.status IN ('upcoming', 'live')
                         AND nullif(btrim(coalesce(m.room_id, '')), '') IS NOT NULL
                        THEN m.room_password
                        ELSE NULL
                    END,
                    'room_published_at', CASE
                        WHEN coalesce(m.is_room_published, false)
                         AND r.status IN ('confirmed', 'checked_in', 'live')
                         AND m.status IN ('scheduled', 'live')
                         AND t.status IN ('upcoming', 'live')
                        THEN m.room_published_at
                        ELSE NULL
                    END,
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
                    'payout_status', mp.payout_status,
                    'is_result_published', coalesce(mp.is_result_verified, false)
                ) ORDER BY r.registered_at DESC
            )
            FROM public.tournament_registrations r
            JOIN public.tournaments t ON t.id = r.tournament_id
            LEFT JOIN LATERAL (
                SELECT mm.*
                FROM public.matches mm
                WHERE mm.tournament_id = r.tournament_id
                ORDER BY mm.round_number ASC, mm.match_number ASC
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
        ),
        '[]'::jsonb
    );
END;
$$;

CREATE OR REPLACE FUNCTION public.get_tournament_matches(p_tournament_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_tournament public.tournaments;
    v_is_registered boolean := false;
    v_is_staff boolean := public.is_console_staff();
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_tournament FROM public.tournaments WHERE id = p_tournament_id;
    IF v_tournament.id IS NULL THEN
        RETURN '[]'::jsonb;
    END IF;

    IF NOT v_is_staff AND v_tournament.status NOT IN ('upcoming', 'live', 'completed') THEN
        RETURN '[]'::jsonb;
    END IF;

    SELECT EXISTS (
        SELECT 1
        FROM public.tournament_registrations r
        WHERE r.tournament_id = p_tournament_id
          AND r.user_id = v_uid
          AND r.status IN ('confirmed', 'checked_in', 'live')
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
                    'is_room_published', (
                        m.is_room_published
                        AND m.status IN ('scheduled', 'live')
                        AND v_tournament.status IN ('upcoming', 'live')
                        AND nullif(btrim(coalesce(m.room_id, '')), '') IS NOT NULL
                        AND (v_is_registered OR v_is_staff)
                    ),
                    'room_id', CASE
                        WHEN m.is_room_published
                         AND m.status IN ('scheduled', 'live')
                         AND v_tournament.status IN ('upcoming', 'live')
                         AND nullif(btrim(coalesce(m.room_id, '')), '') IS NOT NULL
                         AND (v_is_registered OR v_is_staff)
                        THEN m.room_id
                        ELSE NULL
                    END,
                    'room_password', CASE
                        WHEN m.is_room_published
                         AND m.status IN ('scheduled', 'live')
                         AND v_tournament.status IN ('upcoming', 'live')
                         AND nullif(btrim(coalesce(m.room_id, '')), '') IS NOT NULL
                         AND (v_is_registered OR v_is_staff)
                        THEN m.room_password
                        ELSE NULL
                    END,
                    'room_published_at', CASE
                        WHEN m.is_room_published
                         AND m.status IN ('scheduled', 'live')
                         AND v_tournament.status IN ('upcoming', 'live')
                         AND (v_is_registered OR v_is_staff)
                        THEN m.room_published_at
                        ELSE NULL
                    END
                )
            )
            FROM (
                SELECT *
                FROM public.matches
                WHERE tournament_id = p_tournament_id
                ORDER BY round_number ASC, match_number ASC
                LIMIT 1
            ) m
        ),
        '[]'::jsonb
    );
END;
$$;

-- -----------------------------------------------------------------------------
-- 4. Update register_for_tournament(): registration_open, start_at, auto-close,
--    ledger metadata & payment_status
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.register_for_tournament(
    p_tournament_id uuid,
    p_team_id uuid DEFAULT NULL::uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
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
    v_real_filled integer := 0;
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
    IF NOT coalesce(v_tournament.registration_open, true) THEN
        RAISE EXCEPTION 'Registration is currently closed for this tournament' USING ERRCODE = '22023';
    END IF;
    IF v_tournament.registration_start_at IS NOT NULL AND now() < v_tournament.registration_start_at THEN
        RAISE EXCEPTION 'Registration has not opened yet' USING ERRCODE = '22023';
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

    -- Recalculate real slot occupancy authoritatively inside the lock
    SELECT coalesce(count(DISTINCT r.slot_number), 0)::integer
    INTO v_real_filled
    FROM public.tournament_registrations r
    WHERE r.tournament_id = p_tournament_id
      AND r.status IN ('confirmed', 'checked_in', 'live', 'completed');

    IF v_tournament.max_slots IS NULL OR v_real_filled >= v_tournament.max_slots THEN
        UPDATE public.tournaments
        SET registration_open = false, filled_slots = v_real_filled, updated_at = now()
        WHERE id = p_tournament_id;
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
            ),
            '[]'::jsonb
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
    IF v_wallet.wallet_status <> 'active' THEN
        RAISE EXCEPTION 'Your wallet is currently % and cannot be debited', v_wallet.wallet_status USING ERRCODE = '42501';
    END IF;

    v_fee := coalesce(v_tournament.entry_fee, 0);
    v_balance_before := v_wallet.deposit_balance + v_wallet.winning_balance;
    IF v_balance_before < v_fee THEN
        RAISE EXCEPTION 'Insufficient wallet balance. Required: ₹%, Available: ₹%', v_fee, v_balance_before USING ERRCODE = '22023';
    END IF;

    v_balance_after := v_balance_before - v_fee;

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
            user_id, type, status, amount, currency, direction, title, description,
            reference_id, reference_type, tournament_id, balance_before, balance_after
        )
        VALUES (
            v_uid, 'entry_fee', 'success', v_fee, 'INR', 'DEBIT',
            v_tournament.title || ' Entry',
            'Tournament entry fee deduction',
            v_tx_ref, 'tournament_registration', p_tournament_id,
            v_balance_before, v_balance_after
        )
        RETURNING id INTO v_tx_id;
    END IF;

    SELECT coalesce(max(slot_number), 0) + 1 INTO v_next_slot
    FROM public.tournament_registrations
    WHERE tournament_id = p_tournament_id;

    INSERT INTO public.tournament_registrations (
        tournament_id, user_id, team_id, slot_number, status,
        registration_type, payment_status, currency, registered_by, confirmed_at,
        entry_fee_paid, paid_from_deposit, paid_from_winning,
        wallet_balance_before, wallet_balance_after,
        transaction_id, transaction_reference,
        player_username, player_ign, player_game_uid, player_email,
        team_name, team_code,
        tournament_title, game_mode, tournament_type, team_format,
        roster_snapshot, device_platform, registration_source
    )
    VALUES (
        p_tournament_id, v_uid, v_resolved_team_id, v_next_slot, 'confirmed',
        v_tournament.tournament_type, CASE WHEN v_fee > 0 THEN 'paid' ELSE 'free' END,
        'INR', v_uid, now(),
        v_fee, v_from_deposit, v_from_winning,
        v_balance_before, v_balance_after,
        v_tx_id, v_tx_ref,
        v_profile.username, v_profile.ign, v_profile.game_uid, v_profile.email,
        v_team_name, v_team_code,
        v_tournament.title, v_tournament.game_mode, v_tournament.tournament_type, v_tournament.team_format,
        v_roster, 'android', 'android_app'
    )
    RETURNING * INTO v_reg;

    -- Auto-close registration when capacity reached
    IF v_real_filled + 1 >= v_tournament.max_slots THEN
        UPDATE public.tournaments
        SET registration_open = false, updated_at = now()
        WHERE id = p_tournament_id;
    END IF;

    INSERT INTO public.tournament_activity_logs (
        tournament_id, registration_id, user_id, team_id,
        event_type, slot_number, amount, currency, transaction_reference, summary
    )
    VALUES (
        p_tournament_id, v_reg.id, v_uid, v_resolved_team_id,
        'user_joined', v_next_slot, v_fee, 'INR', v_tx_ref,
        coalesce(v_profile.ign, v_profile.username, 'Player') || ' joined slot #' || v_next_slot
    );

    PERFORM public.internal_push_notification(
        v_uid,
        'matches',
        'Registration Confirmed',
        'You are confirmed in ' || v_tournament.title || ' (Slot #' || v_next_slot || ').'
    );

    RETURN jsonb_build_object(
        'id', v_reg.id,
        'tournament_id', v_reg.tournament_id,
        'slot_number', v_reg.slot_number,
        'status', v_reg.status,
        'payment_status', v_reg.payment_status,
        'entry_fee_paid', v_reg.entry_fee_paid,
        'paid_from_deposit', v_reg.paid_from_deposit,
        'paid_from_winning', v_reg.paid_from_winning,
        'transaction_reference', v_reg.transaction_reference,
        'registered_at', v_reg.registered_at
    );
END;
$$;

-- -----------------------------------------------------------------------------
-- 5. Resolve auth.uid() RLS init-plan warnings across key existing policies
-- -----------------------------------------------------------------------------
DROP POLICY IF EXISTS ai_support_messages_select_own ON public.ai_support_messages;
CREATE POLICY ai_support_messages_select_own ON public.ai_support_messages
    FOR SELECT TO authenticated USING ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS ai_support_messages_delete_own ON public.ai_support_messages;
CREATE POLICY ai_support_messages_delete_own ON public.ai_support_messages
    FOR DELETE TO authenticated USING ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS ai_support_messages_insert_own ON public.ai_support_messages;
CREATE POLICY ai_support_messages_insert_own ON public.ai_support_messages
    FOR INSERT TO authenticated
    WITH CHECK (
        (select auth.uid()) = user_id
        AND EXISTS (
            SELECT 1 FROM public.ai_support_sessions s
            WHERE s.id = ai_support_messages.session_id AND s.user_id = (select auth.uid())
        )
    );

DROP POLICY IF EXISTS ai_support_sessions_select_own ON public.ai_support_sessions;
CREATE POLICY ai_support_sessions_select_own ON public.ai_support_sessions
    FOR SELECT TO authenticated USING ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS ai_support_sessions_insert_own ON public.ai_support_sessions;
CREATE POLICY ai_support_sessions_insert_own ON public.ai_support_sessions
    FOR INSERT TO authenticated WITH CHECK ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS ai_support_sessions_update_own ON public.ai_support_sessions;
CREATE POLICY ai_support_sessions_update_own ON public.ai_support_sessions
    FOR UPDATE TO authenticated
    USING ((select auth.uid()) = user_id)
    WITH CHECK ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS ai_support_sessions_delete_own ON public.ai_support_sessions;
CREATE POLICY ai_support_sessions_delete_own ON public.ai_support_sessions
    FOR DELETE TO authenticated USING ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS console_staff_select_own_or_exec ON public.console_staff;
CREATE POLICY console_staff_select_own_or_exec ON public.console_staff
    FOR SELECT TO authenticated USING (user_id = (select auth.uid()) OR public.is_console_executive());

DROP POLICY IF EXISTS match_disputes_select_policy ON public.match_disputes;
CREATE POLICY match_disputes_select_policy ON public.match_disputes
    FOR SELECT TO authenticated USING (public.is_console_staff() OR reporter_user_id = (select auth.uid()));

DROP POLICY IF EXISTS match_participants_select_policy ON public.match_participants;
CREATE POLICY match_participants_select_policy ON public.match_participants
    FOR SELECT TO authenticated USING (public.is_console_staff() OR (user_id = (select auth.uid()) AND is_result_verified = true));

DROP POLICY IF EXISTS notifications_select_own ON public.notifications;
CREATE POLICY notifications_select_own ON public.notifications
    FOR SELECT TO authenticated USING (public.is_console_staff() OR user_id = (select auth.uid()));

DROP POLICY IF EXISTS profiles_select_own ON public.profiles;
CREATE POLICY profiles_select_own ON public.profiles
    FOR SELECT TO authenticated USING ((select auth.uid()) = id OR public.is_console_staff());

DROP POLICY IF EXISTS profiles_update_own ON public.profiles;
CREATE POLICY profiles_update_own ON public.profiles
    FOR UPDATE TO authenticated
    USING ((select auth.uid()) = id)
    WITH CHECK ((select auth.uid()) = id);

DROP POLICY IF EXISTS profiles_insert_own ON public.profiles;
CREATE POLICY profiles_insert_own ON public.profiles
    FOR INSERT TO authenticated
    WITH CHECK (
        (select auth.uid()) = id
        AND is_verified = false
        AND email = lower(coalesce((select auth.jwt()) ->> 'email', email))
    );

DROP POLICY IF EXISTS support_tickets_select_own ON public.support_tickets;
CREATE POLICY support_tickets_select_own ON public.support_tickets
    FOR SELECT TO authenticated USING (public.is_console_staff() OR user_id = (select auth.uid()));

DROP POLICY IF EXISTS support_ticket_messages_select ON public.support_ticket_messages;
CREATE POLICY support_ticket_messages_select ON public.support_ticket_messages
    FOR SELECT TO authenticated
    USING (
        public.is_console_staff()
        OR EXISTS (
            SELECT 1 FROM public.support_tickets st
            WHERE st.id = support_ticket_messages.ticket_id AND st.user_id = (select auth.uid())
        )
    );

DROP POLICY IF EXISTS tal_select_policy ON public.tournament_activity_logs;
CREATE POLICY tal_select_policy ON public.tournament_activity_logs
    FOR SELECT TO authenticated USING (public.is_console_staff() OR user_id = (select auth.uid()));

DROP POLICY IF EXISTS tournament_registrations_select_policy ON public.tournament_registrations;
CREATE POLICY tournament_registrations_select_policy ON public.tournament_registrations
    FOR SELECT TO authenticated USING (public.is_console_staff() OR user_id = (select auth.uid()));

DROP POLICY IF EXISTS transactions_select_own ON public.transactions;
CREATE POLICY transactions_select_own ON public.transactions
    FOR SELECT TO authenticated USING (public.is_console_staff() OR user_id = (select auth.uid()));

DROP POLICY IF EXISTS wallets_select_own ON public.wallets;
CREATE POLICY wallets_select_own ON public.wallets
    FOR SELECT TO authenticated USING (public.is_console_staff() OR user_id = (select auth.uid()));

DROP POLICY IF EXISTS user_preferences_select_own ON public.user_preferences;
CREATE POLICY user_preferences_select_own ON public.user_preferences
    FOR SELECT TO authenticated USING ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS user_preferences_insert_own ON public.user_preferences;
CREATE POLICY user_preferences_insert_own ON public.user_preferences
    FOR INSERT TO authenticated WITH CHECK ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS user_preferences_update_own ON public.user_preferences;
CREATE POLICY user_preferences_update_own ON public.user_preferences
    FOR UPDATE TO authenticated
    USING ((select auth.uid()) = user_id)
    WITH CHECK ((select auth.uid()) = user_id);

COMMIT;
