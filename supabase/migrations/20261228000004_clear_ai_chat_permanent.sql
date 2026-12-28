-- =============================================================================
-- Migration: 20261228000004_clear_ai_chat_permanent.sql
-- Purpose: Update clear_ai_chat_session so clearing chat permanently deletes
--          the caller's recent messages, conversation memory, and message
--          feedback from the database (strictly scoped to auth.uid()).
--          Audit/escalation rows use ON DELETE SET NULL and remain intact.
-- =============================================================================

CREATE OR REPLACE FUNCTION public.clear_ai_chat_session(p_session_id uuid DEFAULT NULL::uuid)
RETURNS public.ai_support_sessions
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $function$
DECLARE
    v_uid uuid := (select auth.uid());
    v_new_session public.ai_support_sessions;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    -- Permanently delete the caller's matching active/recent session(s).
    -- Cascades automatically to ai_support_messages, ai_conversation_context,
    -- and ai_feedback; sets session_id = NULL on ai_escalations, ai_response_logs,
    -- and ai_safety_events so audit trails remain intact without chat memory.
    DELETE FROM public.ai_support_sessions
    WHERE user_id = v_uid
      AND (
          (p_session_id IS NOT NULL AND id = p_session_id)
          OR status = 'active'
      );

    -- Create a clean fresh active session
    INSERT INTO public.ai_support_sessions (user_id, title, status)
    VALUES (v_uid, 'Support Assistant', 'active')
    RETURNING * INTO v_new_session;

    RETURN v_new_session;
END;
$function$;

REVOKE ALL ON FUNCTION public.clear_ai_chat_session(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.clear_ai_chat_session(uuid) TO authenticated;
