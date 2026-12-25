-- Hyper eSports Management Console: RBAC Hierarchy, Staff Table & Audit Logs
-- Official hierarchy: owner -> ceo -> manager -> employee
-- Official departments: TM, EM, UTM, CSD, MCD (NULL only for owner / ceo)

CREATE TABLE IF NOT EXISTS public.console_staff (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL UNIQUE REFERENCES auth.users(id) ON DELETE CASCADE,
  email text NOT NULL UNIQUE,
  power_level text NOT NULL CHECK (power_level IN ('owner', 'ceo', 'manager', 'employee')),
  department_code text CHECK (department_code IS NULL OR department_code IN ('TM', 'EM', 'UTM', 'CSD', 'MCD')),
  position_title text NOT NULL,
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'active', 'suspended', 'revoked')),
  reports_to_staff_id uuid REFERENCES public.console_staff(id) ON DELETE SET NULL,
  approved_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
  approved_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT console_staff_dept_scope_chk CHECK (
    (power_level IN ('owner', 'ceo') AND department_code IS NULL)
    OR (power_level IN ('manager', 'employee') AND department_code IS NOT NULL)
  )
);

-- Physically enforce at most ONE active Owner across the entire platform.
CREATE UNIQUE INDEX IF NOT EXISTS idx_console_staff_single_active_owner
  ON public.console_staff (power_level)
  WHERE power_level = 'owner' AND status = 'active';

CREATE INDEX IF NOT EXISTS idx_console_staff_department
  ON public.console_staff (department_code, status);

CREATE TABLE IF NOT EXISTS public.console_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  category text NOT NULL CHECK (category IN ('admin', 'employee', 'tournament', 'economy', 'user_team', 'support', 'system')),
  actor_user_id uuid REFERENCES auth.users(id) ON DELETE SET NULL,
  action text NOT NULL,
  target_type text,
  target_id text,
  details jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_console_audit_logs_category_created
  ON public.console_audit_logs (category, created_at DESC);

-- Helper: true iff the current authenticated caller is an active Owner or CEO.
CREATE OR REPLACE FUNCTION public.is_console_executive()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.console_staff
    WHERE user_id = auth.uid()
      AND status = 'active'
      AND power_level IN ('owner', 'ceo')
  );
$$;

REVOKE ALL ON FUNCTION public.is_console_executive() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_console_executive() TO authenticated;

-- Helper: keep updated_at fresh on updates.
CREATE OR REPLACE FUNCTION public.touch_console_staff_updated_at()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  NEW.updated_at := now();
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_touch_console_staff_updated_at ON public.console_staff;
CREATE TRIGGER trg_touch_console_staff_updated_at
  BEFORE UPDATE ON public.console_staff
  FOR EACH ROW
  EXECUTE FUNCTION public.touch_console_staff_updated_at();

-- Enable strict Row Level Security.
ALTER TABLE public.console_staff ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.console_audit_logs ENABLE ROW LEVEL SECURITY;

-- Strict least-privilege table grants: clients can NEVER directly INSERT, UPDATE, DELETE, or TRUNCATE staff or audit logs.
REVOKE ALL ON TABLE public.console_staff FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.console_staff TO authenticated;
GRANT ALL ON TABLE public.console_staff TO service_role;

REVOKE ALL ON TABLE public.console_audit_logs FROM PUBLIC, anon, authenticated;
GRANT SELECT ON TABLE public.console_audit_logs TO authenticated;
GRANT ALL ON TABLE public.console_audit_logs TO service_role;

DROP POLICY IF EXISTS console_staff_select_own_or_exec ON public.console_staff;
CREATE POLICY console_staff_select_own_or_exec
  ON public.console_staff
  FOR SELECT
  TO authenticated
  USING (user_id = auth.uid() OR public.is_console_executive());

DROP POLICY IF EXISTS console_audit_logs_select_exec ON public.console_audit_logs;
CREATE POLICY console_audit_logs_select_exec
  ON public.console_audit_logs
  FOR SELECT
  TO authenticated
  USING (public.is_console_executive());

-- Safe RPC for the signed-in caller to read their own Console access record.
CREATE OR REPLACE FUNCTION public.get_my_console_access()
RETURNS TABLE (
  id uuid,
  user_id uuid,
  email text,
  power_level text,
  department_code text,
  position_title text,
  status text,
  approved_at timestamptz
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
  SELECT
    s.id,
    s.user_id,
    s.email,
    s.power_level,
    s.department_code,
    s.position_title,
    s.status,
    s.approved_at
  FROM public.console_staff s
  WHERE s.user_id = auth.uid()
  LIMIT 1;
$$;

REVOKE ALL ON FUNCTION public.get_my_console_access() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_my_console_access() TO authenticated;
