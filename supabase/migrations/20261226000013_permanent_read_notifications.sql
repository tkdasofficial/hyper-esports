-- =============================================================================
-- Migration: 20261226000013_permanent_read_notifications.sql
-- Purpose: Guarantee that once a user reads a notification (or marks all read),
--          neither that row nor an identical re-delivered notification message
--          can ever appear as unread again.
-- =============================================================================

-- 1. Backfill read_at on already-read notifications
UPDATE public.notifications
SET read_at = COALESCE(read_at, created_at, now())
WHERE is_read = true
  AND read_at IS NULL;

-- 2. Partial index for fast duplicate-message read lookups per user
CREATE INDEX IF NOT EXISTS idx_notifications_user_read_content
  ON public.notifications (
    user_id,
    lower(category),
    lower(btrim(title)),
    lower(btrim(description)),
    COALESCE(reference_type, ''),
    COALESCE(reference_id, '')
  )
  WHERE is_read = true;

-- 3. Trigger: Prevent any UPDATE from flipping a read notification back to unread
CREATE OR REPLACE FUNCTION public.notifications_preserve_read_state()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  IF OLD.is_read = true OR OLD.read_at IS NOT NULL THEN
    NEW.is_read := true;
    NEW.read_at := COALESCE(OLD.read_at, NEW.read_at, now());
  ELSIF NEW.is_read = true AND NEW.read_at IS NULL THEN
    NEW.read_at := now();
  END IF;
  RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.notifications_preserve_read_state() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_notifications_preserve_read ON public.notifications;
CREATE TRIGGER trg_notifications_preserve_read
  BEFORE UPDATE ON public.notifications
  FOR EACH ROW
  EXECUTE FUNCTION public.notifications_preserve_read_state();

-- 4. Trigger: If the exact same notification message was already read by this user,
--             mark any re-inserted copy as read automatically.
CREATE OR REPLACE FUNCTION public.notifications_dedupe_already_read()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
BEGIN
  IF NEW.is_read = true THEN
    NEW.read_at := COALESCE(NEW.read_at, now());
    RETURN NEW;
  END IF;

  IF EXISTS (
    SELECT 1
    FROM public.notifications existing
    WHERE existing.user_id = NEW.user_id
      AND existing.is_read = true
      AND lower(existing.category) = lower(NEW.category)
      AND lower(btrim(existing.title)) = lower(btrim(NEW.title))
      AND lower(btrim(existing.description)) = lower(btrim(NEW.description))
      AND COALESCE(existing.reference_type, '') = COALESCE(NEW.reference_type, '')
      AND COALESCE(existing.reference_id, '') = COALESCE(NEW.reference_id, '')
  ) THEN
    NEW.is_read := true;
    NEW.read_at := now();
  END IF;

  RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.notifications_dedupe_already_read() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_notifications_dedupe_read ON public.notifications;
CREATE TRIGGER trg_notifications_dedupe_read
  BEFORE INSERT ON public.notifications
  FOR EACH ROW
  EXECUTE FUNCTION public.notifications_dedupe_already_read();

-- 5. Update mark_notification_read: set read_at and also mark identical unread copies read
CREATE OR REPLACE FUNCTION public.mark_notification_read(p_notification_id uuid)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_target record;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  SELECT category, title, description, reference_type, reference_id
  INTO v_target
  FROM public.notifications
  WHERE id = p_notification_id
    AND user_id = v_uid;

  IF NOT FOUND THEN
    RETURN;
  END IF;

  UPDATE public.notifications
  SET is_read = true,
      read_at = COALESCE(read_at, now())
  WHERE user_id = v_uid
    AND (
      id = p_notification_id
      OR (
        lower(category) = lower(v_target.category)
        AND lower(btrim(title)) = lower(btrim(v_target.title))
        AND lower(btrim(description)) = lower(btrim(v_target.description))
        AND COALESCE(reference_type, '') = COALESCE(v_target.reference_type, '')
        AND COALESCE(reference_id, '') = COALESCE(v_target.reference_id, '')
      )
    )
    AND (is_read = false OR read_at IS NULL);
END;
$$;

REVOKE ALL ON FUNCTION public.mark_notification_read(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.mark_notification_read(uuid) TO authenticated;

-- 6. Update mark_all_notifications_read: always record read_at
CREATE OR REPLACE FUNCTION public.mark_all_notifications_read()
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  UPDATE public.notifications
  SET is_read = true,
      read_at = COALESCE(read_at, now())
  WHERE user_id = v_uid
    AND (is_read = false OR read_at IS NULL);
END;
$$;

REVOKE ALL ON FUNCTION public.mark_all_notifications_read() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.mark_all_notifications_read() TO authenticated;

-- 7. Batch RPC for reliable offline/queued sync from Android clients
CREATE OR REPLACE FUNCTION public.mark_notifications_read_batch(p_notification_ids uuid[])
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
  v_uid uuid := auth.uid();
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
  END IF;

  IF p_notification_ids IS NULL OR array_length(p_notification_ids, 1) IS NULL THEN
    RETURN;
  END IF;

  WITH target_rows AS (
    SELECT
      id,
      lower(category) AS cat_key,
      lower(btrim(title)) AS title_key,
      lower(btrim(description)) AS desc_key,
      COALESCE(reference_type, '') AS ref_type_key,
      COALESCE(reference_id, '') AS ref_id_key
    FROM public.notifications
    WHERE user_id = v_uid
      AND id = ANY(p_notification_ids)
  )
  UPDATE public.notifications n
  SET is_read = true,
      read_at = COALESCE(n.read_at, now())
  WHERE n.user_id = v_uid
    AND (n.is_read = false OR n.read_at IS NULL)
    AND (
      n.id = ANY(p_notification_ids)
      OR EXISTS (
        SELECT 1
        FROM target_rows t
        WHERE lower(n.category) = t.cat_key
          AND lower(btrim(n.title)) = t.title_key
          AND lower(btrim(n.description)) = t.desc_key
          AND COALESCE(n.reference_type, '') = t.ref_type_key
          AND COALESCE(n.reference_id, '') = t.ref_id_key
      )
    );
END;
$$;

REVOKE ALL ON FUNCTION public.mark_notifications_read_batch(uuid[]) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.mark_notifications_read_batch(uuid[]) TO authenticated;
