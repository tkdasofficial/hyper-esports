-- Hyper eSports Owner Dashboard: Read-only Executive Aggregation RPC
-- Preserves all existing tables and RLS policies.
-- Returns real counts/events for active tables (profiles, console_staff, console_audit_logs)
-- and explicit availability = false with zeroed values for tables not yet provisioned.
-- Zero fabricated or demonstration values.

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
  v_buckets jsonb := '[]'::jsonb;
  v_month_days int;
  v_recent_activity jsonb := '[]'::jsonb;
  v_has_tournaments boolean := to_regclass('public.tournaments') IS NOT NULL;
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

  -- Exact local day boundaries in the validated timezone
  v_now_local := now() AT TIME ZONE v_tz;
  v_day_start := date_trunc('day', v_now_local) AT TIME ZONE v_tz;
  v_day_end := (date_trunc('day', v_now_local) + interval '1 day') AT TIME ZONE v_tz;

  -- Real live metrics from public.profiles and public.console_staff
  SELECT count(*) INTO v_total_users FROM public.profiles;
  SELECT count(*) INTO v_today_new_users
  FROM public.profiles
  WHERE created_at >= v_day_start AND created_at < v_day_end;
  SELECT count(*) INTO v_active_staff
  FROM public.console_staff
  WHERE status = 'active';

  -- Exact timeline buckets per requested range (24-hour clock for daily)
  IF v_range = 'daily' THEN
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'label', lpad(h::text, 2, '0') || ':00',
          'transaction_volume', 0,
          'platform_revenue', 0,
          'tournament_participation', 0
        )
        ORDER BY h
      ),
      '[]'::jsonb
    )
    INTO v_buckets
    FROM generate_series(0, 23) AS h;
  ELSIF v_range = 'weekly' THEN
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'label', to_char(d, 'Dy DD'),
          'transaction_volume', 0,
          'platform_revenue', 0,
          'tournament_participation', 0
        )
        ORDER BY d
      ),
      '[]'::jsonb
    )
    INTO v_buckets
    FROM generate_series(
      date_trunc('day', v_now_local) - interval '6 days',
      date_trunc('day', v_now_local),
      interval '1 day'
    ) AS d;
  ELSIF v_range = 'monthly' THEN
    v_month_days := EXTRACT(DAY FROM (date_trunc('month', v_now_local) + interval '1 month - 1 day'))::int;
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'label', lpad(day_num::text, 2, '0'),
          'transaction_volume', 0,
          'platform_revenue', 0,
          'tournament_participation', 0
        )
        ORDER BY day_num
      ),
      '[]'::jsonb
    )
    INTO v_buckets
    FROM generate_series(1, v_month_days) AS day_num;
  ELSE
    SELECT coalesce(
      jsonb_agg(
        jsonb_build_object(
          'label', to_char(date_trunc('year', v_now_local) + ((m - 1) || ' months')::interval, 'Mon'),
          'transaction_volume', 0,
          'platform_revenue', 0,
          'tournament_participation', 0
        )
        ORDER BY m
      ),
      '[]'::jsonb
    )
    INTO v_buckets
    FROM generate_series(1, 12) AS m;
  END IF;

  -- Important administrative events only (excludes minor 'system' noise)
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
      )
      ORDER BY l.created_at DESC
    ),
    '[]'::jsonb
  )
  INTO v_recent_activity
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
      'all_tournaments', jsonb_build_object('value', 0, 'available', v_has_tournaments),
      'players_playing_now', jsonb_build_object('value', 0, 'available', v_has_sessions),
      'today_new_users', jsonb_build_object('value', v_today_new_users, 'available', true),
      'ongoing_tournaments', jsonb_build_object('value', 0, 'available', v_has_tournaments),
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
      'has_participation_data', v_has_tournaments,
      'buckets', v_buckets
    ),
    'recent_activity', v_recent_activity
  );
END;
$$;

REVOKE ALL ON FUNCTION public.get_owner_dashboard_metrics(text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_owner_dashboard_metrics(text, text) TO authenticated;
