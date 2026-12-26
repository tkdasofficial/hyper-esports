-- Hyper eSports: Reconcile winning transactions & wallet balance with verified
-- completed match prizes for tusharkantidasofficial@gmail.com.
-- Idempotent: safe to re-run without double-crediting.

DO $$
DECLARE
  v_user_id uuid;
  v_rec record;
  v_total_prizes numeric(12, 2) := 0.00;
BEGIN
  SELECT id INTO v_user_id
  FROM public.profiles
  WHERE lower(email) = 'tusharkantidasofficial@gmail.com'
  LIMIT 1;

  IF v_user_id IS NULL THEN
    RAISE EXCEPTION 'Account tusharkantidasofficial@gmail.com not found in public.profiles';
  END IF;

  INSERT INTO public.wallets (user_id, deposit_balance, winning_balance)
  VALUES (v_user_id, 0.00, 0.00)
  ON CONFLICT (user_id) DO NOTHING;

  -- Insert one verified winnings transaction per completed match with prize_earned > 0
  FOR v_rec IN
    SELECT
      t.id AS tournament_id,
      t.slug,
      t.title,
      mp.final_rank,
      mp.prize_earned,
      coalesce(m.completed_at, mp.verified_at, now()) AS credited_at
    FROM public.match_participants mp
    JOIN public.matches m ON m.id = mp.match_id
    JOIN public.tournaments t ON t.id = m.tournament_id
    WHERE mp.user_id = v_user_id
      AND mp.is_result_verified = true
      AND mp.prize_earned > 0
    ORDER BY credited_at ASC
  LOOP
    INSERT INTO public.transactions (
      user_id,
      type,
      status,
      amount,
      title,
      reference_id,
      tournament_id,
      created_at,
      updated_at
    )
    VALUES (
      v_user_id,
      'winnings',
      'success',
      v_rec.prize_earned,
      v_rec.title || ' — Rank #' || coalesce(v_rec.final_rank::text, '-'),
      'HYP-WIN-' || upper(replace(v_rec.slug, '-', '')),
      v_rec.tournament_id,
      v_rec.credited_at,
      now()
    )
    ON CONFLICT (reference_id) DO UPDATE SET
      amount = EXCLUDED.amount,
      title = EXCLUDED.title,
      status = 'success',
      updated_at = now();
  END LOOP;

  -- Reconcile wallet winning_balance = sum(success winnings) - sum(success/pending withdrawals)
  SELECT coalesce(sum(
    CASE
      WHEN type = 'winnings' AND status = 'success' THEN amount
      WHEN type = 'withdrawal' AND status IN ('pending', 'success') THEN -amount
      ELSE 0
    END
  ), 0.00)
  INTO v_total_prizes
  FROM public.transactions
  WHERE user_id = v_user_id;

  UPDATE public.wallets
  SET
    winning_balance = GREATEST(v_total_prizes, 0.00),
    updated_at = now()
  WHERE user_id = v_user_id;
END $$;
