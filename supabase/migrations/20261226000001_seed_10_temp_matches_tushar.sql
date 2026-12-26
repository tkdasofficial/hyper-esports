-- Hyper eSports: Seed 10 idempotent temporary/test single-match tournaments
-- registered under tusharkantidasofficial@gmail.com:
--   - 4 Upcoming (1 with published Room ID/Pass, 3 awaiting release)
--   - 2 Ongoing / Live (both with published Room ID/Pass)
--   - 4 Completed (with verified Rank / Kills / Points / Prize results)
--
-- Strictly adheres to:
--   - 1 tournament = 1 match = 1 prize (total_matches = 1)
--   - No room_settings column
--   - is_test_data = true, entry_fee = 0.00 (no fake wallet transactions)

DO $$
DECLARE
  v_user record;
  v_team record;
  v_t_id uuid;
  v_m_id uuid;
  v_r_id uuid;
  v_rec record;
  v_reg_status text;
  v_match_status text;
  v_slot integer;
  v_filled integer;
BEGIN
  SELECT p.id, p.email, p.username, p.ign, p.game_uid
  INTO v_user
  FROM public.profiles p
  WHERE lower(p.email) = 'tusharkantidasofficial@gmail.com'
  LIMIT 1;

  IF v_user.id IS NULL THEN
    RAISE EXCEPTION 'Account tusharkantidasofficial@gmail.com not found in public.profiles';
  END IF;

  -- Optionally fetch the player's active team for Squad / Duo registration snapshots
  SELECT t.id, t.name, t.code
  INTO v_team
  FROM public.team_members tm
  JOIN public.teams t ON t.id = tm.team_id
  WHERE tm.user_id = v_user.id
    AND t.status = 'active'
  LIMIT 1;

  FOR v_rec IN
    SELECT *
    FROM (
      VALUES
        -- UPCOMING (4)
        (
          'temp-ff-br-squad-bermuda-u1',
          'Midnight Bermuda Royale',
          'Battle Royale',
          'BR',
          'Squad',
          NULL::text,
          'standard',
          'normal',
          'Bermuda',
          'upcoming',
          3000.00::numeric,
          12,
          5,
          now() + interval '3 hours',
          now() + interval '2 hours',
          false,
          NULL::text,
          NULL::text,
          1,
          NULL::integer, NULL::integer, NULL::integer, NULL::integer, NULL::integer, 0.00::numeric, NULL::text, NULL::text, false, false,
          '[
            {"place":"1st Place","reward":1500},
            {"place":"2nd Place","reward":900},
            {"place":"3rd Place","reward":450},
            {"place":"MVP","reward":150}
          ]'::jsonb
        ),
        (
          'temp-ff-cs-4v4-nexterra-u2',
          'Nexterra Clash 4v4',
          'Classic Clash Squad',
          'CS',
          'Squad',
          '4v4',
          'standard',
          'normal',
          'Nexterra',
          'upcoming',
          1800.00::numeric,
          8,
          6,
          now() + interval '90 minutes',
          now() + interval '45 minutes',
          true,
          '4829104',
          'HXN42',
          2,
          NULL::integer, NULL::integer, NULL::integer, NULL::integer, NULL::integer, 0.00::numeric, NULL::text, NULL::text, false, false,
          '[
            {"place":"Winner","reward":1100},
            {"place":"Runner-Up","reward":500},
            {"place":"MVP","reward":200}
          ]'::jsonb
        ),
        (
          'temp-ff-br-solo-purgatory-u3',
          'Purgatory Solo Rush',
          'Battle Royale',
          'BR',
          'Solo',
          NULL::text,
          'standard',
          'normal',
          'Purgatory',
          'upcoming',
          1200.00::numeric,
          48,
          19,
          now() + interval '1 day',
          now() + interval '22 hours',
          false,
          NULL::text,
          NULL::text,
          7,
          NULL::integer, NULL::integer, NULL::integer, NULL::integer, NULL::integer, 0.00::numeric, NULL::text, NULL::text, false, false,
          '[
            {"place":"1st Place","reward":600},
            {"place":"2nd Place","reward":350},
            {"place":"3rd Place","reward":150},
            {"place":"Most Kills","reward":100}
          ]'::jsonb
        ),
        (
          'temp-ff-lw-duo-ironcage-u4',
          'Iron Cage Headshot 2v2',
          'Lone Wolf',
          'LW',
          'Duo',
          '2v2',
          '2v2',
          'only_headshot',
          'Iron Cage',
          'upcoming',
          1000.00::numeric,
          16,
          8,
          now() + interval '2 days',
          now() + interval '46 hours',
          false,
          NULL::text,
          NULL::text,
          4,
          NULL::integer, NULL::integer, NULL::integer, NULL::integer, NULL::integer, 0.00::numeric, NULL::text, NULL::text, false, false,
          '[
            {"place":"1st Place","reward":650},
            {"place":"2nd Place","reward":350}
          ]'::jsonb
        ),

        -- ONGOING / LIVE (2)
        (
          'temp-ff-br-squad-kalahari-l1',
          'Kalahari Live Showdown',
          'Battle Royale',
          'BR',
          'Squad',
          NULL::text,
          'standard',
          'normal',
          'Kalahari',
          'live',
          4000.00::numeric,
          12,
          12,
          now() - interval '12 minutes',
          now() - interval '30 minutes',
          true,
          '7731902',
          'KLH77',
          3,
          NULL::integer, NULL::integer, NULL::integer, NULL::integer, NULL::integer, 0.00::numeric, NULL::text, NULL::text, false, false,
          '[
            {"place":"1st Place","reward":2000},
            {"place":"2nd Place","reward":1200},
            {"place":"3rd Place","reward":600},
            {"place":"MVP","reward":200}
          ]'::jsonb
        ),
        (
          'temp-ff-cs-duo-alpine-l2',
          'Alpine Clash Live 2v2',
          'Classic Clash Squad',
          'CS',
          'Duo',
          '2v2',
          '2v2',
          'normal',
          'Alpine',
          'live',
          1500.00::numeric,
          8,
          8,
          now() - interval '8 minutes',
          now() - interval '25 minutes',
          true,
          '9145208',
          'ALP22',
          5,
          NULL::integer, NULL::integer, NULL::integer, NULL::integer, NULL::integer, 0.00::numeric, NULL::text, NULL::text, false, false,
          '[
            {"place":"Winner","reward":950},
            {"place":"Runner-Up","reward":400},
            {"place":"MVP","reward":150}
          ]'::jsonb
        ),

        -- COMPLETED (4)
        (
          'temp-ff-br-squad-bermuda-c1',
          'Obsidian Cup BR Squad',
          'Battle Royale',
          'BR',
          'Squad',
          NULL::text,
          'standard',
          'normal',
          'Bermuda',
          'completed',
          5000.00::numeric,
          12,
          12,
          now() - interval '1 day',
          now() - interval '25 hours',
          true,
          '6012489',
          'OBS01',
          1,
          1, 11, 12, 11, 23, 2500.00::numeric, '23 PTS', 'BOOYAH #1', true, true,
          '[
            {"place":"1st Place","reward":2500},
            {"place":"2nd Place","reward":1400},
            {"place":"3rd Place","reward":800},
            {"place":"MVP","reward":300}
          ]'::jsonb
        ),
        (
          'temp-ff-cs-4v4-kalahari-c2',
          'Kalahari CS Knockout',
          'Classic Clash Squad',
          'CS',
          'Squad',
          '4v4',
          'standard',
          'normal',
          'Kalahari',
          'completed',
          2000.00::numeric,
          8,
          8,
          now() - interval '2 days',
          now() - interval '49 hours',
          true,
          '5520193',
          'CSK04',
          4,
          2, 7, 7, 7, 14, 600.00::numeric, '14 PTS', 'RUNNER-UP', false, false,
          '[
            {"place":"Winner","reward":1200},
            {"place":"Runner-Up","reward":600},
            {"place":"MVP","reward":200}
          ]'::jsonb
        ),
        (
          'temp-ff-br-solo-alpine-c3',
          'Alpine Solo Scrim',
          'Battle Royale',
          'BR',
          'Solo',
          NULL::text,
          'standard',
          'normal',
          'Alpine',
          'completed',
          1500.00::numeric,
          48,
          48,
          now() - interval '3 days',
          now() - interval '73 hours',
          true,
          '3891042',
          'SOLO3',
          12,
          3, 6, 9, 6, 15, 300.00::numeric, '15 PTS', 'TOP 3', false, false,
          '[
            {"place":"1st Place","reward":750},
            {"place":"2nd Place","reward":450},
            {"place":"3rd Place","reward":300}
          ]'::jsonb
        ),
        (
          'temp-ff-lw-solo-ironcage-c4',
          'Lone Wolf 1v1 Duel',
          'Lone Wolf',
          'LW',
          'Solo',
          '1v1',
          '1v1',
          'only_headshot',
          'Iron Cage',
          'completed',
          800.00::numeric,
          8,
          8,
          now() - interval '4 days',
          now() - interval '97 hours',
          true,
          '2104856',
          'LW1V1',
          2,
          1, 5, 0, 5, 5, 500.00::numeric, '5 - 2', 'VICTORY', true, true,
          '[
            {"place":"Winner","reward":500},
            {"place":"Runner-Up","reward":300}
          ]'::jsonb
        )
    ) AS t(
      slug,
      title,
      category,
      game_mode,
      tournament_type,
      team_format,
      special_format,
      match_rule,
      map_name,
      status,
      prize_pool,
      max_slots,
      filled_slots,
      starts_at,
      registration_deadline,
      is_room_published,
      room_id,
      room_password,
      slot_number,
      final_rank,
      kills,
      placement_points,
      kill_points,
      total_points,
      prize_earned,
      final_score,
      match_result_label,
      is_mvp,
      is_booyah,
      prize_distribution
    )
  LOOP
    v_match_status := CASE v_rec.status
      WHEN 'live' THEN 'live'
      WHEN 'completed' THEN 'completed'
      ELSE 'scheduled'
    END;

    v_reg_status := CASE v_rec.status
      WHEN 'live' THEN 'live'
      WHEN 'completed' THEN 'completed'
      ELSE 'confirmed'
    END;

    v_slot := LEAST(GREATEST(v_rec.slot_number, 1), v_rec.max_slots);
    v_filled := GREATEST(LEAST(v_rec.filled_slots, v_rec.max_slots), 1);

    -- 1. Upsert single-match tournament
    INSERT INTO public.tournaments (
      slug,
      title,
      game_name,
      game_code,
      game_version,
      game_mode,
      tournament_type,
      team_format,
      category,
      special_format,
      match_rule,
      status,
      entry_fee,
      prize_pool,
      max_slots,
      filled_slots,
      starts_at,
      registration_deadline,
      check_in_opens_at,
      map_name,
      description,
      rules,
      prize_distribution,
      is_test_data,
      is_featured,
      is_recommended,
      image_key,
      total_matches,
      max_team_size,
      organizer_name
    )
    VALUES (
      v_rec.slug,
      v_rec.title,
      'Garena Free Fire MAX',
      'free_fire_max',
      'free_fire_max',
      v_rec.game_mode,
      v_rec.tournament_type,
      v_rec.team_format,
      v_rec.category,
      v_rec.special_format,
      v_rec.match_rule,
      v_rec.status,
      0.00,
      v_rec.prize_pool,
      v_rec.max_slots,
      v_filled,
      v_rec.starts_at,
      v_rec.registration_deadline,
      v_rec.starts_at - interval '15 minutes',
      v_rec.map_name,
      '[TEST DATA] Temporary single-match ' || v_rec.category || ' tournament seeded for ' || v_user.email || ' UI testing.',
      jsonb_build_array(
        'Single-match tournament: 1 tournament = 1 match = 1 prize pool.',
        'Players must join using the exact Free Fire IGN and UID saved in their profile.',
        'Emulators, hacks, exploits, and teaming are strictly prohibited.',
        'Room ID and Password are visible strictly to registered players once published.'
      ),
      v_rec.prize_distribution,
      true,
      (v_rec.status = 'live' OR v_rec.slug = 'temp-ff-br-squad-bermuda-u1'),
      (v_rec.status = 'upcoming'),
      CASE v_rec.game_mode
        WHEN 'BR' THEN 'ff_br_squad'
        WHEN 'CS' THEN 'ff_cs_squad'
        ELSE 'ff_lw_duel'
      END,
      1,
      CASE v_rec.tournament_type
        WHEN 'Solo' THEN 1
        WHEN 'Duo' THEN 2
        ELSE 4
      END,
      'Hyper eSports'
    )
    ON CONFLICT (slug) DO UPDATE SET
      title = EXCLUDED.title,
      status = EXCLUDED.status,
      prize_pool = EXCLUDED.prize_pool,
      filled_slots = EXCLUDED.filled_slots,
      starts_at = EXCLUDED.starts_at,
      registration_deadline = EXCLUDED.registration_deadline,
      check_in_opens_at = EXCLUDED.check_in_opens_at,
      map_name = EXCLUDED.map_name,
      prize_distribution = EXCLUDED.prize_distribution,
      total_matches = 1,
      is_test_data = true,
      updated_at = now()
    RETURNING id INTO v_t_id;

    -- 2. Upsert the single canonical match row (1 tournament = 1 match)
    INSERT INTO public.matches (
      tournament_id,
      round_number,
      match_number,
      stage_label,
      title,
      map_name,
      game_version,
      room_type,
      perspective,
      max_players,
      scheduled_at,
      status,
      room_id,
      room_password,
      is_room_published,
      room_published_at,
      winner_team_name,
      started_at,
      completed_at
    )
    VALUES (
      v_t_id,
      1,
      1,
      'Match',
      v_rec.title,
      v_rec.map_name,
      'free_fire_max',
      'Custom Room',
      'TPP',
      CASE v_rec.tournament_type
        WHEN 'Solo' THEN v_rec.max_slots
        WHEN 'Duo' THEN v_rec.max_slots * 2
        ELSE v_rec.max_slots * 4
      END,
      v_rec.starts_at,
      v_match_status,
      v_rec.room_id,
      v_rec.room_password,
      v_rec.is_room_published,
      CASE WHEN v_rec.is_room_published THEN now() - interval '5 minutes' ELSE NULL END,
      CASE WHEN v_rec.status = 'completed' AND v_rec.final_rank = 1 THEN coalesce(v_team.name, v_user.ign, v_user.username) ELSE NULL END,
      CASE WHEN v_rec.status IN ('live', 'completed') THEN v_rec.starts_at ELSE NULL END,
      CASE WHEN v_rec.status = 'completed' THEN v_rec.starts_at + interval '25 minutes' ELSE NULL END
    )
    ON CONFLICT (tournament_id) DO UPDATE SET
      title = EXCLUDED.title,
      map_name = EXCLUDED.map_name,
      scheduled_at = EXCLUDED.scheduled_at,
      status = EXCLUDED.status,
      room_id = EXCLUDED.room_id,
      room_password = EXCLUDED.room_password,
      is_room_published = EXCLUDED.is_room_published,
      room_published_at = EXCLUDED.room_published_at,
      winner_team_name = EXCLUDED.winner_team_name,
      started_at = EXCLUDED.started_at,
      completed_at = EXCLUDED.completed_at,
      updated_at = now()
    RETURNING id INTO v_m_id;

    -- 3. Upsert registration for tusharkantidasofficial@gmail.com
    INSERT INTO public.tournament_registrations (
      tournament_id,
      user_id,
      team_id,
      slot_number,
      status,
      entry_fee_paid,
      paid_from_deposit,
      paid_from_winning,
      player_username,
      player_ign,
      player_game_uid,
      player_email,
      team_name,
      team_code,
      tournament_title,
      game_mode,
      tournament_type,
      team_format,
      notes,
      registered_at
    )
    VALUES (
      v_t_id,
      v_user.id,
      CASE WHEN v_rec.tournament_type = 'Solo' THEN NULL ELSE v_team.id END,
      v_slot,
      v_reg_status,
      0.00,
      0.00,
      0.00,
      coalesce(nullif(v_user.username, ''), 'player'),
      coalesce(nullif(v_user.ign, ''), coalesce(nullif(v_user.username, ''), 'Player')),
      coalesce(nullif(v_user.game_uid, ''), '0000000000'),
      v_user.email,
      CASE WHEN v_rec.tournament_type = 'Solo' THEN NULL ELSE v_team.name END,
      CASE WHEN v_rec.tournament_type = 'Solo' THEN NULL ELSE v_team.code END,
      v_rec.title,
      v_rec.game_mode,
      v_rec.tournament_type,
      v_rec.team_format,
      '[TEST DATA] Temp registration for UI verification',
      v_rec.starts_at - interval '2 hours'
    )
    ON CONFLICT (tournament_id, user_id) DO UPDATE SET
      slot_number = EXCLUDED.slot_number,
      status = EXCLUDED.status,
      team_id = EXCLUDED.team_id,
      team_name = EXCLUDED.team_name,
      team_code = EXCLUDED.team_code,
      tournament_title = EXCLUDED.tournament_title,
      updated_at = now()
    RETURNING id INTO v_r_id;

    -- 4. Upsert verified match result rows for completed matches
    IF v_rec.status = 'completed' THEN
      INSERT INTO public.match_participants (
        match_id,
        registration_id,
        user_id,
        team_id,
        player_ign,
        player_game_uid,
        team_name,
        slot_number,
        final_rank,
        kills,
        placement_points,
        kill_points,
        total_points,
        prize_earned,
        final_score,
        match_result_label,
        is_mvp,
        is_booyah,
        is_result_verified,
        verified_at
      )
      VALUES (
        v_m_id,
        v_r_id,
        v_user.id,
        CASE WHEN v_rec.tournament_type = 'Solo' THEN NULL ELSE v_team.id END,
        coalesce(nullif(v_user.ign, ''), coalesce(nullif(v_user.username, ''), 'Player')),
        coalesce(nullif(v_user.game_uid, ''), '0000000000'),
        CASE WHEN v_rec.tournament_type = 'Solo' THEN NULL ELSE v_team.name END,
        v_slot,
        v_rec.final_rank,
        v_rec.kills,
        v_rec.placement_points,
        v_rec.kill_points,
        v_rec.total_points,
        v_rec.prize_earned,
        v_rec.final_score,
        v_rec.match_result_label,
        v_rec.is_mvp,
        v_rec.is_booyah,
        true,
        now()
      )
      ON CONFLICT (match_id, registration_id) DO UPDATE SET
        final_rank = EXCLUDED.final_rank,
        kills = EXCLUDED.kills,
        placement_points = EXCLUDED.placement_points,
        kill_points = EXCLUDED.kill_points,
        total_points = EXCLUDED.total_points,
        prize_earned = EXCLUDED.prize_earned,
        final_score = EXCLUDED.final_score,
        match_result_label = EXCLUDED.match_result_label,
        is_mvp = EXCLUDED.is_mvp,
        is_booyah = EXCLUDED.is_booyah,
        is_result_verified = true,
        verified_at = now(),
        updated_at = now();
    END IF;
  END LOOP;
END $$;
