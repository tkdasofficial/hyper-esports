-- =============================================================================
-- Hyper eSports: HEAVEN Native Cloud Messaging (HNCM) Backend Schema & RPCs
-- Project: mkestgzcyybofaxwcteh
-- Additive, non-destructive migration reusing public.notifications,
-- public.user_preferences, and existing console department RBAC.
-- Zero FCM / Zero third-party push provider dependency.
-- =============================================================================

BEGIN;

-- -----------------------------------------------------------------------------
-- 1. Extend existing public.user_preferences with cloud_announcements toggle
-- -----------------------------------------------------------------------------
ALTER TABLE public.user_preferences
    ADD COLUMN IF NOT EXISTS cloud_announcements boolean NOT NULL DEFAULT true;

-- -----------------------------------------------------------------------------
-- 2. Device Registrations (privacy-safe installation UUIDs, no IMEI/MAC/PII)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.hncm_devices (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    app_id text NOT NULL CHECK (char_length(btrim(app_id)) BETWEEN 3 AND 128),
    installation_id text NOT NULL CHECK (char_length(btrim(installation_id)) BETWEEN 8 AND 128),
    platform text NOT NULL DEFAULT 'android' CHECK (platform IN ('android', 'ios', 'web')),
    sdk_version text NOT NULL DEFAULT '1.0.0',
    app_version text NOT NULL DEFAULT '1.0.0',
    notifications_enabled boolean NOT NULL DEFAULT true,
    is_active boolean NOT NULL DEFAULT true,
    last_sync_at timestamptz,
    last_seen_at timestamptz NOT NULL DEFAULT now(),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, app_id, installation_id)
);

CREATE INDEX IF NOT EXISTS idx_hncm_devices_user_active
    ON public.hncm_devices (user_id, is_active);

ALTER TABLE public.hncm_devices ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.hncm_devices FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.hncm_devices FROM authenticated;
GRANT SELECT ON TABLE public.hncm_devices TO authenticated;

DROP POLICY IF EXISTS hncm_devices_select_policy ON public.hncm_devices;
CREATE POLICY hncm_devices_select_policy ON public.hncm_devices
    FOR SELECT TO authenticated
    USING (user_id = (select auth.uid()) OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_hncm_devices_touch_updated_at ON public.hncm_devices;
CREATE TRIGGER trg_hncm_devices_touch_updated_at
    BEFORE UPDATE ON public.hncm_devices
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

-- -----------------------------------------------------------------------------
-- 3. Cloud Messages (authored only by authorized Management Console staff)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.hncm_messages (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    title text NOT NULL CHECK (char_length(btrim(title)) BETWEEN 2 AND 120),
    description text NOT NULL DEFAULT '' CHECK (char_length(description) <= 1000),
    sender_id uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
    audience_type text NOT NULL CHECK (audience_type IN ('all_users', 'specific_user', 'specific_device', 'group')),
    target_user_id uuid REFERENCES public.profiles(id) ON DELETE CASCADE,
    target_device_id uuid REFERENCES public.hncm_devices(id) ON DELETE CASCADE,
    category text NOT NULL DEFAULT 'announcement'
        CHECK (category IN ('matches', 'team', 'wallet', 'announcement', 'system')),
    status text NOT NULL DEFAULT 'published'
        CHECK (status IN ('created', 'published', 'archived', 'expired')),
    deep_link text CHECK (deep_link IS NULL OR char_length(deep_link) <= 300),
    reference_type text,
    reference_id text,
    scheduled_at timestamptz,
    expires_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT hncm_messages_target_chk CHECK (
        (audience_type = 'all_users')
        OR (audience_type = 'specific_user' AND target_user_id IS NOT NULL)
        OR (audience_type = 'specific_device' AND target_device_id IS NOT NULL)
        OR (audience_type = 'group')
    )
);

CREATE INDEX IF NOT EXISTS idx_hncm_messages_status_created
    ON public.hncm_messages (status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_hncm_messages_target_user
    ON public.hncm_messages (target_user_id)
    WHERE target_user_id IS NOT NULL;

ALTER TABLE public.hncm_messages ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.hncm_messages FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.hncm_messages FROM authenticated;
GRANT SELECT ON TABLE public.hncm_messages TO authenticated;

DROP POLICY IF EXISTS hncm_messages_select_policy ON public.hncm_messages;
CREATE POLICY hncm_messages_select_policy ON public.hncm_messages
    FOR SELECT TO authenticated
    USING (
        public.is_console_staff()
        OR (
            status = 'published'
            AND (scheduled_at IS NULL OR scheduled_at <= now())
            AND (expires_at IS NULL OR expires_at > now())
            AND (
                audience_type = 'all_users'
                OR (audience_type = 'specific_user' AND target_user_id = (select auth.uid()))
                OR (
                    audience_type = 'specific_device'
                    AND EXISTS (
                        SELECT 1 FROM public.hncm_devices d
                        WHERE d.id = target_device_id AND d.user_id = (select auth.uid())
                    )
                )
            )
        )
    );

DROP TRIGGER IF EXISTS trg_hncm_messages_touch_updated_at ON public.hncm_messages;
CREATE TRIGGER trg_hncm_messages_touch_updated_at
    BEFORE UPDATE ON public.hncm_messages
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

-- -----------------------------------------------------------------------------
-- 4. Per-Device Delivery & Read Records (monotonic read state, zero duplicates)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.hncm_deliveries (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    message_id uuid NOT NULL REFERENCES public.hncm_messages(id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
    device_id uuid NOT NULL REFERENCES public.hncm_devices(id) ON DELETE CASCADE,
    state text NOT NULL DEFAULT 'pending_sync'
        CHECK (state IN ('pending_sync', 'synced', 'read', 'expired')),
    synced_at timestamptz,
    acked_at timestamptz,
    read_at timestamptz,
    retry_count integer NOT NULL DEFAULT 0 CHECK (retry_count >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (message_id, device_id)
);

CREATE INDEX IF NOT EXISTS idx_hncm_deliveries_user_state
    ON public.hncm_deliveries (user_id, state, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_hncm_deliveries_message_state
    ON public.hncm_deliveries (message_id, state);

ALTER TABLE public.hncm_deliveries ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.hncm_deliveries FROM PUBLIC, anon;
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLE public.hncm_deliveries FROM authenticated;
GRANT SELECT ON TABLE public.hncm_deliveries TO authenticated;

DROP POLICY IF EXISTS hncm_deliveries_select_policy ON public.hncm_deliveries;
CREATE POLICY hncm_deliveries_select_policy ON public.hncm_deliveries
    FOR SELECT TO authenticated
    USING (user_id = (select auth.uid()) OR public.is_console_staff());

DROP TRIGGER IF EXISTS trg_hncm_deliveries_touch_updated_at ON public.hncm_deliveries;
CREATE TRIGGER trg_hncm_deliveries_touch_updated_at
    BEFORE UPDATE ON public.hncm_deliveries
    FOR EACH ROW EXECUTE FUNCTION public.touch_row_updated_at();

-- Trigger: never allow a read delivery record to revert to unread/pending
CREATE OR REPLACE FUNCTION public.hncm_deliveries_preserve_read()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
BEGIN
    IF OLD.state = 'read' OR OLD.read_at IS NOT NULL THEN
        NEW.state := 'read';
        NEW.read_at := COALESCE(OLD.read_at, NEW.read_at, now());
    ELSIF NEW.state = 'read' AND NEW.read_at IS NULL THEN
        NEW.read_at := now();
    END IF;
    RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.hncm_deliveries_preserve_read() FROM PUBLIC, anon, authenticated;

DROP TRIGGER IF EXISTS trg_hncm_deliveries_preserve_read ON public.hncm_deliveries;
CREATE TRIGGER trg_hncm_deliveries_preserve_read
    BEFORE UPDATE ON public.hncm_deliveries
    FOR EACH ROW EXECUTE FUNCTION public.hncm_deliveries_preserve_read();

-- Safely publish hncm_deliveries to Supabase Realtime (used strictly as signal)
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime'
          AND schemaname = 'public'
          AND tablename = 'hncm_deliveries'
    ) THEN
        ALTER PUBLICATION supabase_realtime ADD TABLE public.hncm_deliveries;
    END IF;
END;
$$;

-- -----------------------------------------------------------------------------
-- 5. Client SDK RPCs (authenticated users only; strictly scoped to auth.uid())
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.hncm_register_device(
    p_app_id text,
    p_installation_id text,
    p_platform text DEFAULT 'android',
    p_sdk_version text DEFAULT '1.0.0',
    p_app_version text DEFAULT '1.0.0',
    p_notifications_enabled boolean DEFAULT true
)
RETURNS public.hncm_devices
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_platform text := lower(btrim(coalesce(p_platform, 'android')));
    v_row public.hncm_devices;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF v_platform NOT IN ('android', 'ios', 'web') THEN
        v_platform := 'android';
    END IF;

    INSERT INTO public.hncm_devices (
        user_id, app_id, installation_id, platform, sdk_version, app_version,
        notifications_enabled, is_active, last_seen_at
    )
    VALUES (
        v_uid, btrim(p_app_id), btrim(p_installation_id), v_platform,
        coalesce(nullif(btrim(p_sdk_version), ''), '1.0.0'),
        coalesce(nullif(btrim(p_app_version), ''), '1.0.0'),
        coalesce(p_notifications_enabled, true),
        true,
        now()
    )
    ON CONFLICT (user_id, app_id, installation_id)
    DO UPDATE SET
        platform = EXCLUDED.platform,
        sdk_version = EXCLUDED.sdk_version,
        app_version = EXCLUDED.app_version,
        notifications_enabled = EXCLUDED.notifications_enabled,
        is_active = true,
        last_seen_at = now(),
        updated_at = now()
    RETURNING * INTO v_row;

    RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.hncm_register_device(text, text, text, text, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.hncm_register_device(text, text, text, text, text, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.hncm_deactivate_device(p_device_id uuid)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    UPDATE public.hncm_devices
    SET is_active = false, updated_at = now()
    WHERE id = p_device_id AND user_id = v_uid;
END;
$$;

REVOKE ALL ON FUNCTION public.hncm_deactivate_device(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.hncm_deactivate_device(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.hncm_update_preferences(
    p_device_id uuid DEFAULT NULL,
    p_cloud_enabled boolean DEFAULT true,
    p_match_reminders boolean DEFAULT true,
    p_room_credentials boolean DEFAULT true,
    p_wallet_alerts boolean DEFAULT true,
    p_team_invites boolean DEFAULT true,
    p_cloud_announcements boolean DEFAULT true
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    INSERT INTO public.user_preferences (
        user_id, match_reminders, room_credentials, wallet_alerts, team_invites, cloud_announcements
    )
    VALUES (
        v_uid, coalesce(p_match_reminders, true), coalesce(p_room_credentials, true),
        coalesce(p_wallet_alerts, true), coalesce(p_team_invites, true),
        coalesce(p_cloud_announcements, true)
    )
    ON CONFLICT (user_id)
    DO UPDATE SET
        match_reminders = EXCLUDED.match_reminders,
        room_credentials = EXCLUDED.room_credentials,
        wallet_alerts = EXCLUDED.wallet_alerts,
        team_invites = EXCLUDED.team_invites,
        cloud_announcements = EXCLUDED.cloud_announcements,
        updated_at = now();

    IF p_device_id IS NOT NULL THEN
        UPDATE public.hncm_devices
        SET notifications_enabled = coalesce(p_cloud_enabled, true),
            updated_at = now()
        WHERE id = p_device_id AND user_id = v_uid;
    END IF;
END;
$$;

REVOKE ALL ON FUNCTION public.hncm_update_preferences(uuid, boolean, boolean, boolean, boolean, boolean, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.hncm_update_preferences(uuid, boolean, boolean, boolean, boolean, boolean, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.hncm_sync_messages(
    p_device_id uuid,
    p_since timestamptz DEFAULT NULL,
    p_limit integer DEFAULT 50
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_limit integer := least(greatest(coalesce(p_limit, 50), 1), 100);
    v_result jsonb := '[]'::jsonb;
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    -- Confirm caller owns this registered device
    IF NOT EXISTS (
        SELECT 1 FROM public.hncm_devices
        WHERE id = p_device_id AND user_id = v_uid
    ) THEN
        RAISE EXCEPTION 'Device registration not found for user' USING ERRCODE = '42501';
    END IF;

    -- Expire stale rows lazily on sync
    UPDATE public.hncm_messages
    SET status = 'expired', updated_at = now()
    WHERE status = 'published' AND expires_at IS NOT NULL AND expires_at <= now();

    -- Upsert delivery records for eligible messages retrieved by this device
    WITH eligible AS (
        SELECT m.*
        FROM public.hncm_messages m
        WHERE m.status = 'published'
          AND (m.scheduled_at IS NULL OR m.scheduled_at <= now())
          AND (m.expires_at IS NULL OR m.expires_at > now())
          AND (p_since IS NULL OR m.created_at >= p_since - interval '5 minutes')
          AND (
              m.audience_type = 'all_users'
              OR (m.audience_type = 'specific_user' AND m.target_user_id = v_uid)
              OR (m.audience_type = 'specific_device' AND m.target_device_id = p_device_id)
          )
        ORDER BY m.created_at DESC
        LIMIT v_limit
    ),
    upserted AS (
        INSERT INTO public.hncm_deliveries (message_id, user_id, device_id, state, synced_at)
        SELECT e.id, v_uid, p_device_id, 'synced', now()
        FROM eligible e
        ON CONFLICT (message_id, device_id)
        DO UPDATE SET
            state = CASE WHEN hncm_deliveries.state = 'read' THEN 'read' ELSE 'synced' END,
            synced_at = coalesce(hncm_deliveries.synced_at, now()),
            updated_at = now()
        RETURNING message_id, state, synced_at, read_at
    )
    SELECT coalesce(jsonb_agg(
        jsonb_build_object(
            'id', e.id,
            'title', e.title,
            'description', e.description,
            'category', e.category,
            'audience_type', e.audience_type,
            'delivery_state', u.state,
            'deep_link', e.deep_link,
            'reference_type', e.reference_type,
            'reference_id', e.reference_id,
            'created_at', e.created_at,
            'expires_at', e.expires_at,
            'synced_at', u.synced_at,
            'read_at', u.read_at
        )
        ORDER BY e.created_at DESC
    ), '[]'::jsonb)
    INTO v_result
    FROM eligible e
    JOIN upserted u ON u.message_id = e.id;

    UPDATE public.hncm_devices
    SET last_sync_at = now(), last_seen_at = now(), updated_at = now()
    WHERE id = p_device_id AND user_id = v_uid;

    RETURN v_result;
END;
$$;

REVOKE ALL ON FUNCTION public.hncm_sync_messages(uuid, timestamptz, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.hncm_sync_messages(uuid, timestamptz, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.hncm_ack_delivery(
    p_message_id uuid,
    p_device_id uuid
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    UPDATE public.hncm_deliveries
    SET state = CASE WHEN state = 'read' THEN 'read' ELSE 'synced' END,
        synced_at = coalesce(synced_at, now()),
        acked_at = coalesce(acked_at, now()),
        updated_at = now()
    WHERE message_id = p_message_id
      AND device_id = p_device_id
      AND user_id = v_uid;
END;
$$;

REVOKE ALL ON FUNCTION public.hncm_ack_delivery(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.hncm_ack_delivery(uuid, uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.hncm_mark_read(
    p_message_id uuid,
    p_device_id uuid
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;

    UPDATE public.hncm_deliveries
    SET state = 'read',
        synced_at = coalesce(synced_at, now()),
        acked_at = coalesce(acked_at, now()),
        read_at = coalesce(read_at, now()),
        updated_at = now()
    WHERE message_id = p_message_id
      AND user_id = v_uid;
END;
$$;

REVOKE ALL ON FUNCTION public.hncm_mark_read(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.hncm_mark_read(uuid, uuid) TO authenticated;

-- -----------------------------------------------------------------------------
-- 6. Management Console Staff RPCs (strictly RBAC-gated; truthful stats)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.console_publish_hncm_message(
    p_title text,
    p_description text,
    p_audience_type text,
    p_target_user_id uuid DEFAULT NULL,
    p_target_device_id uuid DEFAULT NULL,
    p_category text DEFAULT 'announcement',
    p_deep_link text DEFAULT NULL,
    p_scheduled_at timestamptz DEFAULT NULL,
    p_expires_at timestamptz DEFAULT NULL
)
RETURNS public.hncm_messages
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_title text := btrim(coalesce(p_title, ''));
    v_desc text := btrim(coalesce(p_description, ''));
    v_audience text := lower(btrim(coalesce(p_audience_type, '')));
    v_category text := lower(btrim(coalesce(p_category, 'announcement')));
    v_notif_category text;
    v_msg public.hncm_messages;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM', 'CSD', 'MCD']) THEN
        RAISE EXCEPTION 'Forbidden: Notification publishing permission required' USING ERRCODE = '42501';
    END IF;
    IF char_length(v_title) < 2 OR char_length(v_title) > 120 THEN
        RAISE EXCEPTION 'Title must be between 2 and 120 characters' USING ERRCODE = '22023';
    END IF;
    IF v_audience NOT IN ('all_users', 'specific_user', 'specific_device') THEN
        RAISE EXCEPTION 'Unsupported audience type' USING ERRCODE = '22023';
    END IF;
    IF v_audience = 'specific_user' AND p_target_user_id IS NULL THEN
        RAISE EXCEPTION 'Target user is required for specific_user audience' USING ERRCODE = '22023';
    END IF;
    IF v_audience = 'specific_device' AND p_target_device_id IS NULL THEN
        RAISE EXCEPTION 'Target device is required for specific_device audience' USING ERRCODE = '22023';
    END IF;
    IF v_category NOT IN ('matches', 'team', 'wallet', 'announcement', 'system') THEN
        v_category := 'announcement';
    END IF;

    INSERT INTO public.hncm_messages (
        title, description, sender_id, audience_type, target_user_id, target_device_id,
        category, status, deep_link, scheduled_at, expires_at
    )
    VALUES (
        v_title, v_desc, v_actor, v_audience, p_target_user_id, p_target_device_id,
        v_category, 'published', nullif(btrim(coalesce(p_deep_link, '')), ''),
        p_scheduled_at, p_expires_at
    )
    RETURNING * INTO v_msg;

    -- Fan out pending_sync delivery rows for currently registered active devices
    INSERT INTO public.hncm_deliveries (message_id, user_id, device_id, state)
    SELECT v_msg.id, d.user_id, d.id, 'pending_sync'
    FROM public.hncm_devices d
    WHERE d.is_active = true
      AND (
          v_audience = 'all_users'
          OR (v_audience = 'specific_user' AND d.user_id = p_target_user_id)
          OR (v_audience = 'specific_device' AND d.id = p_target_device_id)
      )
    ON CONFLICT (message_id, device_id) DO NOTHING;

    -- Mirror into existing public.notifications inbox for seamless backward compatibility
    v_notif_category := CASE
        WHEN v_category IN ('matches', 'team', 'wallet') THEN v_category
        ELSE 'system'
    END;
    IF v_audience = 'all_users' THEN
        INSERT INTO public.notifications (user_id, category, title, description)
        SELECT p.id, v_notif_category, v_title, v_desc
        FROM public.profiles p;
    ELSIF v_audience = 'specific_user' THEN
        INSERT INTO public.notifications (user_id, category, title, description)
        VALUES (p_target_user_id, v_notif_category, v_title, v_desc);
    ELSIF v_audience = 'specific_device' THEN
        INSERT INTO public.notifications (user_id, category, title, description)
        SELECT d.user_id, v_notif_category, v_title, v_desc
        FROM public.hncm_devices d
        WHERE d.id = p_target_device_id;
    END IF;

    INSERT INTO public.console_audit_logs (
        category, actor_user_id, action, target_type, target_id, details
    )
    VALUES (
        'notification', v_actor, 'hncm_message_published', 'hncm_messages', v_msg.id::text,
        jsonb_build_object('title', v_title, 'audience_type', v_audience, 'category', v_category)
    );

    RETURN v_msg;
END;
$$;

REVOKE ALL ON FUNCTION public.console_publish_hncm_message(text, text, text, uuid, uuid, text, text, timestamptz, timestamptz) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_publish_hncm_message(text, text, text, uuid, uuid, text, text, timestamptz, timestamptz) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_archive_hncm_message(p_message_id uuid)
RETURNS public.hncm_messages
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_msg public.hncm_messages;
BEGIN
    IF NOT public.has_console_department(ARRAY['TM', 'CSD', 'MCD']) THEN
        RAISE EXCEPTION 'Forbidden: Notification management permission required' USING ERRCODE = '42501';
    END IF;

    UPDATE public.hncm_messages
    SET status = 'archived', updated_at = now()
    WHERE id = p_message_id
    RETURNING * INTO v_msg;

    IF v_msg.id IS NULL THEN
        RAISE EXCEPTION 'Message not found' USING ERRCODE = 'P0002';
    END IF;

    INSERT INTO public.console_audit_logs (
        category, actor_user_id, action, target_type, target_id, details
    )
    VALUES (
        'notification', v_actor, 'hncm_message_archived', 'hncm_messages', v_msg.id::text,
        jsonb_build_object('title', v_msg.title)
    );

    RETURN v_msg;
END;
$$;

REVOKE ALL ON FUNCTION public.console_archive_hncm_message(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_archive_hncm_message(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_get_hncm_delivery_stats(p_message_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_msg public.hncm_messages;
    v_target_users bigint := 0;
    v_registered_devices bigint := 0;
    v_pending bigint := 0;
    v_synced bigint := 0;
    v_read bigint := 0;
    v_expired bigint := 0;
BEGIN
    IF NOT public.is_console_staff() THEN
        RAISE EXCEPTION 'Forbidden: Console staff permission required' USING ERRCODE = '42501';
    END IF;

    SELECT * INTO v_msg FROM public.hncm_messages WHERE id = p_message_id;
    IF v_msg.id IS NULL THEN
        RAISE EXCEPTION 'Message not found' USING ERRCODE = 'P0002';
    END IF;

    IF v_msg.audience_type = 'all_users' THEN
        SELECT count(*) INTO v_target_users FROM public.profiles;
        SELECT count(*) INTO v_registered_devices FROM public.hncm_devices WHERE is_active = true;
    ELSIF v_msg.audience_type = 'specific_user' THEN
        v_target_users := 1;
        SELECT count(*) INTO v_registered_devices
        FROM public.hncm_devices WHERE user_id = v_msg.target_user_id AND is_active = true;
    ELSIF v_msg.audience_type = 'specific_device' THEN
        v_target_users := 1;
        SELECT count(*) INTO v_registered_devices
        FROM public.hncm_devices WHERE id = v_msg.target_device_id AND is_active = true;
    END IF;

    SELECT
        count(*) FILTER (WHERE state = 'pending_sync'),
        count(*) FILTER (WHERE state IN ('synced', 'read')),
        count(*) FILTER (WHERE state = 'read'),
        count(*) FILTER (WHERE state = 'expired')
    INTO v_pending, v_synced, v_read, v_expired
    FROM public.hncm_deliveries
    WHERE message_id = p_message_id;

    RETURN jsonb_build_object(
        'message_id', p_message_id,
        'status', v_msg.status,
        'audience_type', v_msg.audience_type,
        'total_target_users', v_target_users,
        'registered_devices', v_registered_devices,
        'pending_sync', v_pending,
        'synced_or_delivered', v_synced,
        'read', v_read,
        'expired', v_expired
    );
END;
$$;

REVOKE ALL ON FUNCTION public.console_get_hncm_delivery_stats(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_get_hncm_delivery_stats(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.hncm_expire_stale_messages()
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_count integer := 0;
BEGIN
    IF NOT public.is_console_staff() THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    WITH expired_msgs AS (
        UPDATE public.hncm_messages
        SET status = 'expired', updated_at = now()
        WHERE status = 'published' AND expires_at IS NOT NULL AND expires_at <= now()
        RETURNING id
    )
    UPDATE public.hncm_deliveries d
    SET state = 'expired', updated_at = now()
    FROM expired_msgs em
    WHERE d.message_id = em.id AND d.state = 'pending_sync';

    GET DIAGNOSTICS v_count = ROW_COUNT;
    RETURN v_count;
END;
$$;

REVOKE ALL ON FUNCTION public.hncm_expire_stale_messages() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.hncm_expire_stale_messages() TO authenticated;

COMMIT;
