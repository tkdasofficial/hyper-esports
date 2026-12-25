-- Tighten table privileges on public.profiles to strict least privilege.
-- Supabase's default ACL on public tables grants ALL to authenticated;
-- revoke privileges not used by client flows (especially TRUNCATE, which bypasses RLS).
REVOKE ALL ON TABLE public.profiles FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE ON TABLE public.profiles TO authenticated;
GRANT ALL ON TABLE public.profiles TO service_role;
