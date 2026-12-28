-- =====================================================================
-- Hyper eSports: Top 100 Overall Leaderboard + Payment & Withdrawal Fixes
-- 1. get_leaderboard: LIMIT 100, return avatar_url, Display Name (ign ->
--    legal_name -> 'Player', never username), deterministic descending
--    points ranking.
-- 2. get_my_player_stats: also return total_points and align tie-break
--    ordering with get_leaderboard.
-- 3. get_payment_order_details: return active_attempt_code so QR/UPI
--    reference always reflects the active payment attempt code.
-- 4. request_wallet_withdrawal: guard against inactive/frozen wallets
--    and accidental duplicate submissions within 15 seconds while
--    preserving the existing 2-argument RPC signature.
-- =====================================================================

CREATE OR REPLACE FUNCTION public.get_leaderboard(p_category text DEFAULT 'overall'::text)
RETURNS jsonb
LANGUAGE plpgsql
STABLE SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $function$
DECLARE
  v_uid uuid := (select auth.uid());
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
          coalesce(nullif(btrim(p.ign), ''), nullif(btrim(p.legal_name), ''), 'Player') AS player_name,
          coalesce(p.username, '') AS username,
          nullif(btrim(coalesce(p.avatar_url, '')), '') AS avatar_url,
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
        GROUP BY mp.user_id, p.ign, p.legal_name, p.username, p.avatar_url
      ),
      ranked AS (
        SELECT
          row_number() OVER (
            ORDER BY points DESC, wins DESC, earnings DESC, lower(player_name) ASC, user_id ASC
          )::int AS rank,
          user_id, player_name, username, avatar_url, points, wins, matches, earnings
        FROM stats
        ORDER BY points DESC, wins DESC, earnings DESC, lower(player_name) ASC, user_id ASC
        LIMIT 100
      )
      SELECT jsonb_agg(
        jsonb_build_object(
          'rank', rank,
          'player_name', player_name,
          'username', username,
          'avatar_url', avatar_url,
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
$function$;

REVOKE ALL ON FUNCTION public.get_leaderboard(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_leaderboard(text) TO authenticated;

CREATE OR REPLACE FUNCTION public.get_my_player_stats()
RETURNS jsonb
LANGUAGE plpgsql
STABLE SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $function$
DECLARE
  v_uid uuid := (select auth.uid());
  v_matches integer := 0;
  v_wins integer := 0;
  v_earnings numeric(12, 2) := 0;
  v_points integer := 0;
  v_rank integer := 0;
  v_avatar_url text;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT nullif(btrim(coalesce(p.avatar_url, '')), '') INTO v_avatar_url
  FROM public.profiles p
  WHERE p.id = v_uid
  LIMIT 1;

  SELECT
    count(*)::int,
    count(*) FILTER (WHERE mp.final_rank = 1)::int,
    coalesce(sum(mp.prize_earned), 0),
    coalesce(sum(coalesce(mp.total_points, 0)), 0)::int
  INTO v_matches, v_wins, v_earnings, v_points
  FROM public.match_participants mp
  WHERE mp.user_id = v_uid AND mp.is_result_verified = true;

  SELECT r.rank INTO v_rank
  FROM (
    SELECT
      mp.user_id,
      row_number() OVER (
        ORDER BY coalesce(sum(coalesce(mp.total_points, 0)), 0) DESC,
                 count(*) FILTER (WHERE mp.final_rank = 1) DESC,
                 coalesce(sum(mp.prize_earned), 0) DESC,
                 lower(coalesce(nullif(btrim(p.ign), ''), nullif(btrim(p.legal_name), ''), 'Player')) ASC,
                 mp.user_id ASC
      )::int AS rank
    FROM public.match_participants mp
    JOIN public.profiles p ON p.id = mp.user_id
    WHERE mp.is_result_verified = true
    GROUP BY mp.user_id, p.ign, p.legal_name
  ) r
  WHERE r.user_id = v_uid;

  RETURN jsonb_build_object(
    'matches_played', v_matches,
    'tournaments_won', v_wins,
    'total_earnings', v_earnings,
    'total_points', v_points,
    'current_rank', coalesce(v_rank, 0),
    'avatar_url', v_avatar_url
  );
END;
$function$;

REVOKE ALL ON FUNCTION public.get_my_player_stats() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_my_player_stats() TO authenticated;

CREATE OR REPLACE FUNCTION public.get_payment_order_details(p_order_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_order public.payment_orders;
    v_is_staff boolean := public.has_console_department(ARRAY['CSD', 'UTM']);
    v_active_attempt_code text;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    PERFORM public.internal_sync_expired_payment_orders(NULL);

    SELECT * INTO v_order FROM public.payment_orders WHERE id = p_order_id;
    IF v_order.id IS NULL THEN
        RAISE EXCEPTION 'Payment order not found' USING ERRCODE = 'P0002';
    END IF;

    IF v_order.user_id <> v_uid AND NOT v_is_staff THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    IF v_order.active_attempt_id IS NOT NULL THEN
        SELECT pa.attempt_code INTO v_active_attempt_code
        FROM public.payment_attempts pa
        WHERE pa.id = v_order.active_attempt_id
        LIMIT 1;
    END IF;

    RETURN jsonb_build_object(
        'id', v_order.id,
        'order_code', v_order.order_code,
        'amount', v_order.amount,
        'currency', v_order.currency,
        'receiver_name', v_order.receiver_name_snapshot,
        'upi_id', CASE WHEN v_order.status IN ('active', 'restarted') OR v_is_staff THEN v_order.upi_id_snapshot ELSE NULL END,
        'status', v_order.status,
        'attempt_count', v_order.attempt_count,
        'active_attempt_id', v_order.active_attempt_id,
        'active_attempt_code', v_active_attempt_code,
        'timeout_seconds', v_order.timeout_seconds_snapshot,
        'expires_at', v_order.expires_at,
        'restarted_from_at', v_order.restarted_from_at,
        'sla_label', v_order.sla_label,
        'rejection_reason', v_order.rejection_reason,
        'verified_at', v_order.verified_at,
        'credited_transaction_id', v_order.credited_transaction_id,
        'support_ticket_id', v_order.support_ticket_id,
        'created_at', v_order.created_at,
        'updated_at', v_order.updated_at,
        'server_time', now(),
        'attempts', coalesce((
            SELECT jsonb_agg(jsonb_build_object(
                'id', pa.id,
                'attempt_number', pa.attempt_number,
                'attempt_code', pa.attempt_code,
                'selected_upi_package', pa.selected_upi_package,
                'status', pa.status,
                'started_at', pa.started_at,
                'expires_at', pa.expires_at,
                'ended_at', pa.ended_at
            ) ORDER BY pa.attempt_number DESC)
            FROM public.payment_attempts pa
            WHERE pa.order_id = v_order.id
        ), '[]'::jsonb),
        'evidence', coalesce((
            SELECT jsonb_agg(jsonb_build_object(
                'id', pe.id,
                'attempt_id', pe.attempt_id,
                'route', pe.route,
                'mime_type', pe.mime_type,
                'size_bytes', pe.size_bytes,
                'user_utr', pe.user_utr,
                'user_message', pe.user_message,
                'has_file', (pe.storage_path IS NOT NULL),
                'storage_path', CASE WHEN v_is_staff OR pe.user_id = v_uid THEN pe.storage_path ELSE NULL END,
                'created_at', pe.created_at
            ) ORDER BY pe.created_at DESC)
            FROM public.payment_evidence pe
            WHERE pe.order_id = v_order.id
        ), '[]'::jsonb)
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_payment_order_details(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_payment_order_details(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.request_wallet_withdrawal(p_amount numeric, p_payout_note text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $function$
DECLARE
  v_uid uuid := (select auth.uid());
  v_note text := btrim(coalesce(p_payout_note, ''));
  v_amount numeric(12, 2) := round(coalesce(p_amount, 0), 2);
  v_wallet public.wallets;
  v_tx public.transactions;
  v_dup public.transactions;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF p_amount IS NULL OR v_amount < 50 OR v_amount > 50000 THEN
    RAISE EXCEPTION 'Withdrawal amount must be between ₹50 and ₹50,000' USING ERRCODE = '22023';
  END IF;

  IF char_length(v_note) < 5 OR char_length(v_note) > 80 THEN
    RAISE EXCEPTION 'Provide a valid UPI ID or payout reference' USING ERRCODE = '22023';
  END IF;

  INSERT INTO public.wallets (user_id) VALUES (v_uid) ON CONFLICT (user_id) DO NOTHING;
  SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid FOR UPDATE;

  IF v_wallet.wallet_status <> 'active' THEN
    RAISE EXCEPTION 'Your wallet is currently % and cannot submit withdrawals', v_wallet.wallet_status USING ERRCODE = '42501';
  END IF;

  -- Guard against accidental duplicate submissions within 15 seconds
  SELECT * INTO v_dup
  FROM public.transactions
  WHERE user_id = v_uid
    AND type = 'withdrawal'
    AND status = 'pending'
    AND amount = v_amount
    AND payment_reference = v_note
    AND created_at >= now() - interval '15 seconds'
  ORDER BY created_at DESC
  LIMIT 1;

  IF v_dup.id IS NOT NULL THEN
    RAISE EXCEPTION 'Duplicate withdrawal request detected (%). Please wait before submitting again.', v_dup.reference_id USING ERRCODE = '23505';
  END IF;

  IF v_wallet.winning_balance < v_amount THEN
    RAISE EXCEPTION 'Only Winning Balance (₹%) can be withdrawn', v_wallet.winning_balance USING ERRCODE = '22023';
  END IF;

  UPDATE public.wallets
  SET winning_balance = winning_balance - v_amount, updated_at = now()
  WHERE user_id = v_uid;

  INSERT INTO public.transactions (
    user_id, type, status, amount, title, reference_id, payment_reference, direction, balance_before, balance_after
  )
  VALUES (
    v_uid,
    'withdrawal',
    'pending',
    v_amount,
    'Withdrawal Request (Pending Payout)',
    'WDR-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
    v_note,
    'DEBIT',
    v_wallet.deposit_balance + v_wallet.winning_balance,
    v_wallet.deposit_balance + v_wallet.winning_balance - v_amount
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
$function$;

REVOKE ALL ON FUNCTION public.request_wallet_withdrawal(numeric, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.request_wallet_withdrawal(numeric, text) TO authenticated;
