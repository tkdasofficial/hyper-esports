-- Hyper eSports Management Console: Live Data Read Access & Staff Management RPCs
-- Strict RBAC enforcement on the backend: zero client-only checks, zero weakening of player isolation.

-- 1. Allow active HEMC staff to SELECT individual user profiles for UTM Users, Dashboard & Reports.
--    Clients still CANNOT insert/update/delete other users' profiles.
DROP POLICY IF EXISTS profiles_select_own ON public.profiles;
CREATE POLICY profiles_select_own
  ON public.profiles
  FOR SELECT
  TO authenticated
  USING (auth.uid() = id OR public.is_console_staff());

-- 2. Live Dashboard & Reports aggregate counts (real DB rows only).
CREATE OR REPLACE FUNCTION public.get_console_dashboard_stats()
RETURNS TABLE (
  total_users bigint,
  verified_users bigint,
  total_staff bigint,
  active_staff bigint,
  pending_staff bigint,
  total_logs bigint,
  admin_logs bigint,
  system_logs bigint
)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  IF NOT public.is_console_staff() THEN
    RAISE EXCEPTION 'Forbidden: active console staff access required' USING ERRCODE = '42501';
  END IF;

  RETURN QUERY
  SELECT
    (SELECT count(*) FROM public.profiles),
    (SELECT count(*) FROM public.profiles WHERE is_verified = true),
    (SELECT count(*) FROM public.console_staff),
    (SELECT count(*) FROM public.console_staff WHERE status = 'active'),
    (SELECT count(*) FROM public.console_staff WHERE status = 'pending'),
    (SELECT count(*) FROM public.console_audit_logs),
    (SELECT count(*) FROM public.console_audit_logs WHERE category = 'admin'),
    (SELECT count(*) FROM public.console_audit_logs WHERE category = 'system');
END;
$$;

REVOKE ALL ON FUNCTION public.get_console_dashboard_stats() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_console_dashboard_stats() TO authenticated;

-- 3. Executive-only RPC to add/invite an existing auth user into public.console_staff.
--    Cannot create or overwrite an Owner row; logs every invitation to console_audit_logs.
CREATE OR REPLACE FUNCTION public.console_invite_staff(
  p_email text,
  p_power_level text,
  p_department_code text,
  p_position_title text
)
RETURNS public.console_staff
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_email text := lower(btrim(coalesce(p_email, '')));
  v_level text := lower(btrim(coalesce(p_power_level, '')));
  v_dept text := nullif(upper(btrim(coalesce(p_department_code, ''))), '');
  v_title text := btrim(coalesce(p_position_title, ''));
  v_target_user_id uuid;
  v_row public.console_staff;
BEGIN
  IF NOT public.is_console_executive() THEN
    RAISE EXCEPTION 'Forbidden: Owner or CEO permission required' USING ERRCODE = '42501';
  END IF;

  IF v_email = '' OR v_email NOT LIKE '%@%' THEN
    RAISE EXCEPTION 'Enter a valid email address' USING ERRCODE = '22023';
  END IF;

  IF v_level NOT IN ('ceo', 'manager', 'employee') THEN
    RAISE EXCEPTION 'Power level must be ceo, manager, or employee' USING ERRCODE = '22023';
  END IF;

  IF v_title = '' OR length(v_title) < 2 THEN
    RAISE EXCEPTION 'Position title is required' USING ERRCODE = '22023';
  END IF;

  IF v_level = 'ceo' THEN
    v_dept := NULL;
  ELSIF v_dept IS NULL OR v_dept NOT IN ('TM', 'EM', 'UTM', 'CSD', 'MCD') THEN
    RAISE EXCEPTION 'Valid department code (TM, EM, UTM, CSD, MCD) is required' USING ERRCODE = '22023';
  END IF;

  SELECT id INTO v_target_user_id FROM auth.users WHERE lower(email) = v_email LIMIT 1;
  IF v_target_user_id IS NULL THEN
    RAISE EXCEPTION 'User account must sign up first before being invited' USING ERRCODE = 'P0002';
  END IF;

  IF EXISTS (SELECT 1 FROM public.console_staff WHERE user_id = v_target_user_id AND power_level = 'owner') THEN
    RAISE EXCEPTION 'Owner role cannot be modified through invitations' USING ERRCODE = '42501';
  END IF;

  INSERT INTO public.console_staff (
    user_id, email, power_level, department_code, position_title, status
  )
  VALUES (
    v_target_user_id, v_email, v_level, v_dept, v_title, 'pending'
  )
  ON CONFLICT (user_id) DO NOTHING
  RETURNING * INTO v_row;

  IF v_row.id IS NULL THEN
    RAISE EXCEPTION 'This user already has a staff record' USING ERRCODE = '23505';
  END IF;

  INSERT INTO public.console_audit_logs (
    category, actor_user_id, action, target_type, target_id, details
  )
  VALUES (
    'employee', v_actor, 'staff_invited', 'console_staff', v_row.id::text,
    jsonb_build_object('email', v_email, 'power_level', v_level, 'department_code', v_dept, 'position_title', v_title)
  );

  RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.console_invite_staff(text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_invite_staff(text, text, text, text) TO authenticated;

-- 4. Executive-only RPC to update status (active / suspended / revoked) of non-Owner staff.
CREATE OR REPLACE FUNCTION public.console_update_staff_status(
  p_staff_id uuid,
  p_status text
)
RETURNS public.console_staff
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_status text := lower(btrim(coalesce(p_status, '')));
  v_existing public.console_staff;
  v_updated public.console_staff;
BEGIN
  IF NOT public.is_console_executive() THEN
    RAISE EXCEPTION 'Forbidden: Owner or CEO permission required' USING ERRCODE = '42501';
  END IF;

  IF v_status NOT IN ('active', 'suspended', 'revoked') THEN
    RAISE EXCEPTION 'Invalid status' USING ERRCODE = '22023';
  END IF;

  SELECT * INTO v_existing FROM public.console_staff WHERE id = p_staff_id;
  IF v_existing.id IS NULL THEN
    RAISE EXCEPTION 'Staff record not found' USING ERRCODE = 'P0002';
  END IF;

  IF v_existing.power_level = 'owner' THEN
    RAISE EXCEPTION 'Owner status cannot be changed' USING ERRCODE = '42501';
  END IF;

  UPDATE public.console_staff
  SET
    status = v_status,
    approved_by = CASE WHEN v_status = 'active' THEN v_actor ELSE approved_by END,
    approved_at = CASE WHEN v_status = 'active' AND approved_at IS NULL THEN now() ELSE approved_at END,
    updated_at = now()
  WHERE id = p_staff_id
  RETURNING * INTO v_updated;

  INSERT INTO public.console_audit_logs (
    category, actor_user_id, action, target_type, target_id, details
  )
  VALUES (
    'employee', v_actor, 'staff_status_updated', 'console_staff', v_updated.id::text,
    jsonb_build_object('email', v_updated.email, 'old_status', v_existing.status, 'new_status', v_status)
  );

  RETURN v_updated;
END;
$$;

REVOKE ALL ON FUNCTION public.console_update_staff_status(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_update_staff_status(uuid, text) TO authenticated;
