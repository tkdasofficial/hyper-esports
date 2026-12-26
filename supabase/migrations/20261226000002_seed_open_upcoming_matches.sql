-- Hyper eSports: Seed 6 idempotent open upcoming single-match tournaments (NOT joined)
-- Zero rows inserted into tournament_registrations or match_participants so every
-- player sees these as fresh, unjoined upcoming matches on the Home screen.
--
-- Strictly adheres to:
--   - 1 tournament = 1 match = 1 prize (total_matches = 1)
--   - No room_settings column
--   - is_test_data = true, is_room_published = false

DO $$
DECLARE
  v_t_id uuid;
  v_rec record;
  v_filled integer;
BEGIN
  FOR v_rec IN
    SELECT *
    FROM (
      VALUES
        (
          'open-ff-br-squad-bermuda-1',
          'Evening Bermuda Squad Cup',
          'Battle Royale',
          'BR',
          'Squad',
          NULL::text,
          'standard',
          'normal',
          'Bermuda',
          0.00::numeric,
          2500.00::numeric,
          12,
          4,
          now() + interval '2 hours',
          now() + interval '90 minutes',
          true,
          '[
            {"place":"1st Place","reward":1250},
            {"place":"2nd Place","reward":750},
            {"place":"3rd Place","reward":350},
            {"place":"MVP","reward":150}
          ]'::jsonb
        ),
        (
          'open-ff-cs-4v4-kalahari-2',
          'Kalahari CS 4v4 Brawl',
          'Classic Clash Squad',
          'CS',
          'Squad',
          '4v4',
          'standard',
          'normal',
          'Kalahari',
          0.00::numeric,
          1600.00::numeric,
          8,
          2,
          now() + interval '4 hours',
          now() + interval '3 hours',
          true,
          '[
            {"place":"Winner","reward":1000},
            {"place":"Runner-Up","reward":450},
            {"place":"MVP","reward":150}
          ]'::jsonb
        ),
        (
          'open-ff-br-solo-purgatory-3',
          'Purgatory Solo Classic',
          'Battle Royale',
          'BR',
          'Solo',
          NULL::text,
          'standard',
          'normal',
          'Purgatory',
          20.00::numeric,
          1000.00::numeric,
          48,
          14,
          now() + interval '6 hours',
          now() + interval '5 hours',
          false,
          '[
            {"place":"1st Place","reward":500},
            {"place":"2nd Place","reward":300},
            {"place":"3rd Place","reward":120},
            {"place":"Most Kills","reward":80}
          ]'::jsonb
        ),
        (
          'open-ff-lw-1v1-ironcage-4',
          'Iron Cage Headshot 1v1',
          'Lone Wolf',
          'LW',
          'Solo',
          '1v1',
          '1v1',
          'only_headshot',
          'Iron Cage',
          0.00::numeric,
          600.00::numeric,
          8,
          3,
          now() + interval '18 hours',
          now() + interval '17 hours',
          false,
          '[
            {"place":"Winner","reward":400},
            {"place":"Runner-Up","reward":200}
          ]'::jsonb
        ),
        (
          'open-ff-br-duo-nexterra-5',
          'Nexterra Duo Clash',
          'Battle Royale',
          'BR',
          'Duo',
          NULL::text,
          'standard',
          'normal',
          'Nexterra',
          30.00::numeric,
          2000.00::numeric,
          24,
          9,
          now() + interval '1 day',
          now() + interval '22 hours',
          true,
          '[
            {"place":"1st Place","reward":1000},
            {"place":"2nd Place","reward":600},
            {"place":"3rd Place","reward":300},
            {"place":"MVP","reward":100}
          ]'::jsonb
        ),
        (
          'open-ff-cs-6v6-alpine-6',
          'Alpine 6v6 Showmatch',
          'Classic Clash Squad',
          'CS',
          'Squad',
          '6v6',
          '6v6',
          'normal',
          'Alpine',
          0.00::numeric,
          3000.00::numeric,
          2,
          1,
          now() + interval '2 days',
          now() + interval '46 hours',
          false,
          '[
            {"place":"Winner","reward":2000},
            {"place":"Runner-Up","reward":1000}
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
      entry_fee,
      prize_pool,
      max_slots,
      filled_slots,
      starts_at,
      registration_deadline,
      is_featured,
      prize_distribution
    )
  LOOP
    v_filled := GREATEST(LEAST(v_rec.filled_slots, v_rec.max_slots - 1), 0);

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
      'upcoming',
      v_rec.entry_fee,
      v_rec.prize_pool,
      v_rec.max_slots,
      v_filled,
      v_rec.starts_at,
      v_rec.registration_deadline,
      v_rec.starts_at - interval '15 minutes',
      v_rec.map_name,
      '[TEST DATA] Open upcoming single-match ' || v_rec.category || ' tournament available to join.',
      jsonb_build_array(
        'Single-match tournament: 1 tournament = 1 match = 1 prize pool.',
        'Players must join using the exact Free Fire IGN and UID saved in their profile.',
        'Emulators, hacks, exploits, and teaming are strictly prohibited.',
        'Room ID and Password are revealed strictly to registered participants prior to match start.'
      ),
      v_rec.prize_distribution,
      true,
      v_rec.is_featured,
      true,
      CASE v_rec.game_mode
        WHEN 'BR' THEN 'ff_br_squad'
        WHEN 'CS' THEN 'ff_cs_squad'
        ELSE 'ff_lw_duel'
      END,
      1,
      CASE
        WHEN v_rec.special_format = '6v6' THEN 6
        WHEN v_rec.tournament_type = 'Solo' THEN 1
        WHEN v_rec.tournament_type = 'Duo' THEN 2
        ELSE 4
      END,
      'Hyper eSports'
    )
    ON CONFLICT (slug) DO UPDATE SET
      title = EXCLUDED.title,
      status = 'upcoming',
      entry_fee = EXCLUDED.entry_fee,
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

    -- Single canonical match row with Room credentials not yet published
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
      is_room_published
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
      CASE
        WHEN v_rec.special_format = '6v6' THEN v_rec.max_slots * 6
        WHEN v_rec.tournament_type = 'Solo' THEN v_rec.max_slots
        WHEN v_rec.tournament_type = 'Duo' THEN v_rec.max_slots * 2
        ELSE v_rec.max_slots * 4
      END,
      v_rec.starts_at,
      'scheduled',
      false
    )
    ON CONFLICT (tournament_id) DO UPDATE SET
      title = EXCLUDED.title,
      map_name = EXCLUDED.map_name,
      scheduled_at = EXCLUDED.scheduled_at,
      status = 'scheduled',
      is_room_published = false,
      updated_at = now();
  END LOOP;
END $$;
