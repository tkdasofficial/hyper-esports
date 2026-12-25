-- Helper for strict HEMC-only admin isolation across Supabase RLS policies.
-- Returns true iff the authenticated caller holds an active staff row in public.console_staff.
-- Use `AND NOT public.is_console_staff()` on player-only tables (wallets, registrations, teams, etc.)
-- so admins can never query or mutate player-facing app resources directly.

CREATE OR REPLACE FUNCTION public.is_console_staff()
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
  );
$$;

REVOKE ALL ON FUNCTION public.is_console_staff() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_console_staff() TO authenticated;
