-- Hyper eSports: Backend-level AI Customer Support Chat schema
-- Stores per-user support chat sessions and ordered message history with strict RLS.
-- Zero anonymous/public access; every row is scoped to auth.uid() = user_id.

CREATE TABLE IF NOT EXISTS public.ai_support_sessions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  title text NOT NULL DEFAULT 'Support Chat',
  status text NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'archived')),
  message_count integer NOT NULL DEFAULT 0 CHECK (message_count >= 0),
  last_message_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_ai_support_sessions_user_status
  ON public.ai_support_sessions (user_id, status, updated_at DESC);

CREATE TABLE IF NOT EXISTS public.ai_support_messages (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  session_id uuid NOT NULL REFERENCES public.ai_support_sessions(id) ON DELETE CASCADE,
  user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  role text NOT NULL CHECK (role IN ('user', 'assistant', 'system')),
  content text NOT NULL CHECK (char_length(content) BETWEEN 1 AND 4000),
  response_source text NOT NULL DEFAULT 'template' CHECK (response_source IN ('ai', 'template', 'system')),
  latency_ms integer CHECK (latency_ms IS NULL OR latency_ms >= 0),
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_ai_support_messages_session_created
  ON public.ai_support_messages (session_id, created_at ASC);

CREATE INDEX IF NOT EXISTS idx_ai_support_messages_user_created
  ON public.ai_support_messages (user_id, created_at DESC);

-- Strict Row Level Security
ALTER TABLE public.ai_support_sessions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ai_support_messages ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.ai_support_sessions FROM PUBLIC, anon;
REVOKE ALL ON TABLE public.ai_support_messages FROM PUBLIC, anon;

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.ai_support_sessions TO authenticated;
GRANT SELECT, INSERT, DELETE ON TABLE public.ai_support_messages TO authenticated;

DROP POLICY IF EXISTS ai_support_sessions_select_own ON public.ai_support_sessions;
CREATE POLICY ai_support_sessions_select_own
  ON public.ai_support_sessions FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);

DROP POLICY IF EXISTS ai_support_sessions_insert_own ON public.ai_support_sessions;
CREATE POLICY ai_support_sessions_insert_own
  ON public.ai_support_sessions FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS ai_support_sessions_update_own ON public.ai_support_sessions;
CREATE POLICY ai_support_sessions_update_own
  ON public.ai_support_sessions FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS ai_support_sessions_delete_own ON public.ai_support_sessions;
CREATE POLICY ai_support_sessions_delete_own
  ON public.ai_support_sessions FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

DROP POLICY IF EXISTS ai_support_messages_select_own ON public.ai_support_messages;
CREATE POLICY ai_support_messages_select_own
  ON public.ai_support_messages FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);

DROP POLICY IF EXISTS ai_support_messages_insert_own ON public.ai_support_messages;
CREATE POLICY ai_support_messages_insert_own
  ON public.ai_support_messages FOR INSERT
  TO authenticated
  WITH CHECK (
    auth.uid() = user_id
    AND EXISTS (
      SELECT 1 FROM public.ai_support_sessions s
      WHERE s.id = session_id AND s.user_id = auth.uid()
    )
  );

DROP POLICY IF EXISTS ai_support_messages_delete_own ON public.ai_support_messages;
CREATE POLICY ai_support_messages_delete_own
  ON public.ai_support_messages FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

-- Keep session message_count and last_message_at synced automatically
CREATE OR REPLACE FUNCTION public.trg_sync_ai_support_session_stats()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_session_id uuid := CASE WHEN TG_OP = 'DELETE' THEN OLD.session_id ELSE NEW.session_id END;
  v_count integer;
  v_last timestamptz;
BEGIN
  SELECT count(*)::integer, max(created_at)
    INTO v_count, v_last
  FROM public.ai_support_messages
  WHERE session_id = v_session_id;

  UPDATE public.ai_support_sessions
  SET message_count = coalesce(v_count, 0),
      last_message_at = v_last,
      updated_at = now()
  WHERE id = v_session_id;

  RETURN coalesce(NEW, OLD);
END;
$$;

REVOKE ALL ON FUNCTION public.trg_sync_ai_support_session_stats() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_ai_support_messages_sync_session ON public.ai_support_messages;
CREATE TRIGGER trg_ai_support_messages_sync_session
  AFTER INSERT OR DELETE ON public.ai_support_messages
  FOR EACH ROW
  EXECUTE FUNCTION public.trg_sync_ai_support_session_stats();

-- RPC: fetch active session or create a fresh one for the authenticated user
CREATE OR REPLACE FUNCTION public.get_or_create_ai_chat_session()
RETURNS public.ai_support_sessions
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_session public.ai_support_sessions;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT *
    INTO v_session
  FROM public.ai_support_sessions
  WHERE user_id = v_uid
    AND status = 'active'
  ORDER BY updated_at DESC
  LIMIT 1;

  IF v_session.id IS NULL THEN
    INSERT INTO public.ai_support_sessions (user_id, title, status)
    VALUES (v_uid, 'Support Chat', 'active')
    RETURNING * INTO v_session;
  END IF;

  RETURN v_session;
END;
$$;

REVOKE ALL ON FUNCTION public.get_or_create_ai_chat_session() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.get_or_create_ai_chat_session() TO authenticated;

-- RPC: archive current session and open a clean new one
CREATE OR REPLACE FUNCTION public.clear_ai_chat_session(p_session_id uuid DEFAULT NULL)
RETURNS public.ai_support_sessions
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_new_session public.ai_support_sessions;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  UPDATE public.ai_support_sessions
  SET status = 'archived',
      updated_at = now()
  WHERE user_id = v_uid
    AND status = 'active'
    AND (p_session_id IS NULL OR id = p_session_id);

  INSERT INTO public.ai_support_sessions (user_id, title, status)
  VALUES (v_uid, 'Support Chat', 'active')
  RETURNING * INTO v_new_session;

  RETURN v_new_session;
END;
$$;

REVOKE ALL ON FUNCTION public.clear_ai_chat_session(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.clear_ai_chat_session(uuid) TO authenticated;
