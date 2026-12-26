-- Optimize RLS initplan evaluation on team tables by wrapping auth.uid() in (select auth.uid()).
-- Preserves exact access semantics for authenticated users and console staff.

DROP POLICY IF EXISTS teams_select_policy ON public.teams;
CREATE POLICY teams_select_policy ON public.teams
  FOR SELECT
  TO authenticated
  USING (
    is_console_staff()
    OR (
      status = 'active'::text
      AND (
        visibility = 'public'::text
        OR leader_id = (select auth.uid())
        OR EXISTS (
          SELECT 1
          FROM public.team_members tm
          WHERE tm.team_id = teams.id
            AND tm.user_id = (select auth.uid())
        )
        OR EXISTS (
          SELECT 1
          FROM public.team_invitations ti
          WHERE ti.team_id = teams.id
            AND ti.invitee_user_id = (select auth.uid())
            AND ti.status = 'pending'::text
        )
      )
    )
  );

DROP POLICY IF EXISTS team_members_select_policy ON public.team_members;
CREATE POLICY team_members_select_policy ON public.team_members
  FOR SELECT
  TO authenticated
  USING (
    is_console_staff()
    OR user_id = (select auth.uid())
    OR EXISTS (
      SELECT 1
      FROM public.teams t
      WHERE t.id = team_members.team_id
        AND t.status = 'active'::text
        AND (
          t.visibility = 'public'::text
          OR t.leader_id = (select auth.uid())
        )
    )
    OR EXISTS (
      SELECT 1
      FROM public.team_members self_m
      WHERE self_m.team_id = team_members.team_id
        AND self_m.user_id = (select auth.uid())
    )
  );

DROP POLICY IF EXISTS team_invitations_select_policy ON public.team_invitations;
CREATE POLICY team_invitations_select_policy ON public.team_invitations
  FOR SELECT
  TO authenticated
  USING (
    is_console_staff()
    OR invitee_user_id = (select auth.uid())
    OR EXISTS (
      SELECT 1
      FROM public.teams t
      WHERE t.id = team_invitations.team_id
        AND t.leader_id = (select auth.uid())
    )
  );

DROP POLICY IF EXISTS team_join_requests_select_policy ON public.team_join_requests;
CREATE POLICY team_join_requests_select_policy ON public.team_join_requests
  FOR SELECT
  TO authenticated
  USING (
    is_console_staff()
    OR applicant_user_id = (select auth.uid())
    OR EXISTS (
      SELECT 1
      FROM public.teams t
      WHERE t.id = team_join_requests.team_id
        AND t.leader_id = (select auth.uid())
    )
  );
