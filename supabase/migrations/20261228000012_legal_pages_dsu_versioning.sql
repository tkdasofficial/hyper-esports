-- =============================================================================
-- Migration: 20261228000012_legal_pages_dsu_versioning.sql
-- Purpose: Integrate Terms of Service & Privacy Policy with DUS (Dynamic Update
--          System) using existing public.legal_pages table and RPCs:
--   - Adds revision tracking & immutable legal_page_versions history for safe
--     backup and rollback.
--   - Keeps exact 5-arg console_upsert_legal_page signature and adds dedicated
--     publish/unpublish, version history, and rollback RPCs for Management Console.
--   - Updates get_published_legal_page to return revision and reject blank content.
--   - Updates get_dus_client_config to include lightweight legal_pages metadata.
--   - Adds public.legal_pages to supabase_realtime publication and touches
--     dynamic_ui_configurations.updated_at on legal updates so clients also
--     invalidate immediately on unpublish.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Safe Additive Columns on Existing public.legal_pages
-- -----------------------------------------------------------------------------
ALTER TABLE public.legal_pages
    ADD COLUMN IF NOT EXISTS revision integer NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS change_note text;

-- Ensure revision stays positive
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'public.legal_pages'::regclass
          AND conname = 'legal_pages_revision_positive_chk'
    ) THEN
        ALTER TABLE public.legal_pages
            ADD CONSTRAINT legal_pages_revision_positive_chk CHECK (revision >= 1);
    END IF;
END;
$$;

-- -----------------------------------------------------------------------------
-- 2. Immutable Version History Table (Backup & Rollback)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.legal_page_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    legal_page_id uuid NOT NULL REFERENCES public.legal_pages(id) ON DELETE CASCADE,
    page_type text NOT NULL CHECK (page_type IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE')),
    revision integer NOT NULL CHECK (revision >= 1),
    version text NOT NULL,
    title text NOT NULL,
    content text NOT NULL DEFAULT '',
    is_published boolean NOT NULL DEFAULT false,
    change_note text,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (legal_page_id, revision)
);

CREATE INDEX IF NOT EXISTS idx_legal_page_versions_type_rev
    ON public.legal_page_versions (page_type, revision DESC);

ALTER TABLE public.legal_page_versions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS legal_page_versions_staff_select ON public.legal_page_versions;
CREATE POLICY legal_page_versions_staff_select ON public.legal_page_versions
    FOR SELECT TO authenticated
    USING (public.is_console_staff());

REVOKE ALL ON public.legal_page_versions FROM PUBLIC, anon;
GRANT SELECT ON public.legal_page_versions TO authenticated;

-- Backfill baseline snapshot (revision = 1) for existing rows without modifying live content/publish flags
INSERT INTO public.legal_page_versions (
    legal_page_id, page_type, revision, version, title, content, is_published, change_note, updated_by
)
SELECT
    lp.id, lp.page_type, lp.revision, lp.version, lp.title, lp.content, lp.is_published,
    coalesce(lp.change_note, 'Initial baseline snapshot'),
    lp.updated_by
FROM public.legal_pages lp
ON CONFLICT (legal_page_id, revision) DO NOTHING;

-- -----------------------------------------------------------------------------
-- 3. Public Delivery RPC (Reused Existing Signature)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_published_legal_page(p_page_type text)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_type text := upper(btrim(coalesce(p_page_type, '')));
    v_row public.legal_pages;
BEGIN
    IF v_type NOT IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE') THEN
        RAISE EXCEPTION 'Invalid legal page type' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_row
    FROM public.legal_pages
    WHERE page_type = v_type
      AND is_published = true
      AND char_length(btrim(coalesce(content, ''))) > 0
    LIMIT 1;

    IF v_row.id IS NULL THEN
        RETURN NULL;
    END IF;

    RETURN jsonb_build_object(
        'id', v_row.id,
        'page_type', v_row.page_type,
        'title', v_row.title,
        'slug', v_row.slug,
        'content', v_row.content,
        'version', v_row.version,
        'revision', v_row.revision,
        'is_published', v_row.is_published,
        'published_at', v_row.published_at,
        'updated_at', v_row.updated_at
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_published_legal_page(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_published_legal_page(text) TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 4. Update get_dus_client_config to Expose Lightweight Legal Metadata
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_dus_client_config(p_client_schema_version text DEFAULT '1.0')
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_cfg public.dynamic_ui_configurations;
    v_flags jsonb;
    v_components jsonb;
    v_workflows jsonb;
    v_actions jsonb;
    v_legal_meta jsonb;
BEGIN
    SELECT * INTO v_cfg
    FROM public.dynamic_ui_configurations
    WHERE config_key = 'support_assistant_default'
      AND status = 'published'
    LIMIT 1;

    SELECT coalesce(jsonb_object_agg(flag_key, is_enabled), '{}'::jsonb)
    INTO v_flags
    FROM public.dynamic_feature_flags;

    SELECT coalesce(jsonb_agg(component_type ORDER BY component_type), '[]'::jsonb)
    INTO v_components
    FROM public.dynamic_component_registry
    WHERE is_enabled = true;

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'workflow_key', workflow_key,
        'display_name', display_name,
        'version', version,
        'auth_required', auth_required,
        'guest_allowed', guest_allowed,
        'enabled', is_enabled
    ) ORDER BY workflow_key), '[]'::jsonb)
    INTO v_workflows
    FROM public.dynamic_workflows
    WHERE is_enabled = true;

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'capability_id', capability_id,
        'auth_required', auth_required,
        'guest_allowed', guest_allowed,
        'enabled', is_enabled,
        'version', version
    ) ORDER BY capability_id), '[]'::jsonb)
    INTO v_actions
    FROM public.dynamic_action_registry
    WHERE is_enabled = true;

    SELECT coalesce(
        jsonb_object_agg(
            lp.page_type,
            jsonb_build_object(
                'version', lp.version,
                'revision', lp.revision,
                'is_published', (lp.is_published AND char_length(btrim(coalesce(lp.content, ''))) > 0),
                'published_at', CASE WHEN lp.is_published THEN lp.published_at ELSE NULL END,
                'updated_at', lp.updated_at
            )
        ),
        '{}'::jsonb
    )
    INTO v_legal_meta
    FROM public.legal_pages lp;

    RETURN jsonb_build_object(
        'schema_version', coalesce(v_cfg.schema_version, '1.0'),
        'min_app_schema_version', coalesce(v_cfg.min_app_schema_version, '1.0'),
        'configuration_version', coalesce(v_cfg.version, 1),
        'client_schema_version', coalesce(p_client_schema_version, '1.0'),
        'published_at', v_cfg.published_at,
        'config', coalesce(v_cfg.config_json, '{}'::jsonb),
        'feature_flags', v_flags,
        'supported_components', v_components,
        'workflows', v_workflows,
        'capabilities', v_actions,
        'legal_pages', v_legal_meta
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_dus_client_config(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_dus_client_config(text) TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 5. Management Console RPCs (Create / Edit / Publish / Unpublish / Rollback)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.console_upsert_legal_page(
    p_page_type text,
    p_title text,
    p_content text,
    p_version text DEFAULT '1.0',
    p_is_published boolean DEFAULT false
)
RETURNS public.legal_pages
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_type text := upper(btrim(coalesce(p_page_type, '')));
    v_title text := btrim(coalesce(p_title, ''));
    v_content text := coalesce(p_content, '');
    v_version text := coalesce(nullif(btrim(p_version), ''), '1.0');
    v_slug text;
    v_row public.legal_pages;
BEGIN
    IF NOT public.has_console_department(ARRAY['MCD']) THEN
        RAISE EXCEPTION 'Forbidden: MCD or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_type NOT IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE') THEN
        RAISE EXCEPTION 'Invalid legal page type' USING ERRCODE = '22023';
    END IF;
    IF char_length(v_title) < 3 THEN
        RAISE EXCEPTION 'Legal page title must be at least 3 characters' USING ERRCODE = '22023';
    END IF;
    IF octet_length(v_content) > 262144 THEN
        RAISE EXCEPTION 'Legal page content exceeds 256 KB limit' USING ERRCODE = '22023';
    END IF;
    IF coalesce(p_is_published, false) AND char_length(btrim(v_content)) = 0 THEN
        RAISE EXCEPTION 'Cannot publish empty legal page content' USING ERRCODE = '22023';
    END IF;

    v_slug := CASE WHEN v_type = 'PRIVACY_POLICY' THEN 'privacy-policy' ELSE 'terms-of-service' END;

    INSERT INTO public.legal_pages (
        page_type, title, slug, content, version, revision, is_published, published_at, change_note, updated_by
    )
    VALUES (
        v_type,
        v_title,
        v_slug,
        v_content,
        v_version,
        1,
        coalesce(p_is_published, false),
        CASE WHEN coalesce(p_is_published, false) THEN now() ELSE NULL END,
        CASE WHEN coalesce(p_is_published, false) THEN 'Published v' || v_version ELSE 'Saved draft v' || v_version END,
        v_actor
    )
    ON CONFLICT (page_type) DO UPDATE
    SET title = EXCLUDED.title,
        content = EXCLUDED.content,
        version = EXCLUDED.version,
        revision = public.legal_pages.revision + 1,
        is_published = EXCLUDED.is_published,
        published_at = CASE WHEN EXCLUDED.is_published THEN now() ELSE public.legal_pages.published_at END,
        change_note = CASE WHEN EXCLUDED.is_published THEN 'Published v' || EXCLUDED.version ELSE 'Updated draft v' || EXCLUDED.version END,
        updated_by = v_actor,
        updated_at = now()
    RETURNING * INTO v_row;

    INSERT INTO public.legal_page_versions (
        legal_page_id, page_type, revision, version, title, content, is_published, change_note, updated_by
    )
    VALUES (
        v_row.id, v_row.page_type, v_row.revision, v_row.version, v_row.title, v_row.content,
        v_row.is_published, v_row.change_note, v_actor
    );

    -- Broadcast DUS realtime invalidation so clients also react immediately to unpublish events
    UPDATE public.dynamic_ui_configurations
    SET updated_at = now()
    WHERE config_key = 'support_assistant_default';

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES (
        'system',
        v_actor,
        'legal_page_updated',
        'legal_pages',
        v_row.id::text,
        jsonb_build_object(
            'page_type', v_type,
            'version', v_row.version,
            'revision', v_row.revision,
            'is_published', v_row.is_published
        )
    );

    RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.console_upsert_legal_page(text, text, text, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_upsert_legal_page(text, text, text, text, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_set_legal_page_published(
    p_page_type text,
    p_is_published boolean,
    p_change_note text DEFAULT NULL
)
RETURNS public.legal_pages
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_type text := upper(btrim(coalesce(p_page_type, '')));
    v_existing public.legal_pages;
    v_row public.legal_pages;
    v_note text;
BEGIN
    IF NOT public.has_console_department(ARRAY['MCD']) THEN
        RAISE EXCEPTION 'Forbidden: MCD or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_type NOT IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE') THEN
        RAISE EXCEPTION 'Invalid legal page type' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_existing FROM public.legal_pages WHERE page_type = v_type LIMIT 1;
    IF v_existing.id IS NULL THEN
        RAISE EXCEPTION 'Legal page not found' USING ERRCODE = 'P0002';
    END IF;
    IF coalesce(p_is_published, false) AND char_length(btrim(coalesce(v_existing.content, ''))) = 0 THEN
        RAISE EXCEPTION 'Cannot publish empty legal page content' USING ERRCODE = '22023';
    END IF;

    v_note := coalesce(
        nullif(btrim(p_change_note), ''),
        CASE WHEN coalesce(p_is_published, false) THEN 'Published v' || v_existing.version ELSE 'Unpublished v' || v_existing.version END
    );

    UPDATE public.legal_pages
    SET is_published = coalesce(p_is_published, false),
        published_at = CASE WHEN coalesce(p_is_published, false) THEN now() ELSE published_at END,
        revision = revision + 1,
        change_note = v_note,
        updated_by = v_actor,
        updated_at = now()
    WHERE id = v_existing.id
    RETURNING * INTO v_row;

    INSERT INTO public.legal_page_versions (
        legal_page_id, page_type, revision, version, title, content, is_published, change_note, updated_by
    )
    VALUES (
        v_row.id, v_row.page_type, v_row.revision, v_row.version, v_row.title, v_row.content,
        v_row.is_published, v_row.change_note, v_actor
    );

    UPDATE public.dynamic_ui_configurations
    SET updated_at = now()
    WHERE config_key = 'support_assistant_default';

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES (
        'system',
        v_actor,
        CASE WHEN v_row.is_published THEN 'legal_page_published' ELSE 'legal_page_unpublished' END,
        'legal_pages',
        v_row.id::text,
        jsonb_build_object(
            'page_type', v_type,
            'version', v_row.version,
            'revision', v_row.revision,
            'is_published', v_row.is_published,
            'change_note', v_note
        )
    );

    RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.console_set_legal_page_published(text, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_set_legal_page_published(text, boolean, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_get_legal_page_versions(p_page_type text)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_type text := upper(btrim(coalesce(p_page_type, '')));
BEGIN
    IF NOT public.has_console_department(ARRAY['MCD']) THEN
        RAISE EXCEPTION 'Forbidden: MCD or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_type NOT IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE') THEN
        RAISE EXCEPTION 'Invalid legal page type' USING ERRCODE = '22023';
    END IF;

    RETURN coalesce((
        SELECT jsonb_agg(jsonb_build_object(
            'id', v.id,
            'page_type', v.page_type,
            'revision', v.revision,
            'version', v.version,
            'title', v.title,
            'content_length', char_length(v.content),
            'is_published', v.is_published,
            'change_note', v.change_note,
            'updated_by', v.updated_by,
            'created_at', v.created_at
        ) ORDER BY v.revision DESC)
        FROM public.legal_page_versions v
        WHERE v.page_type = v_type
    ), '[]'::jsonb);
END;
$$;

REVOKE ALL ON FUNCTION public.console_get_legal_page_versions(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_get_legal_page_versions(text) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_rollback_legal_page(
    p_page_type text,
    p_target_revision integer,
    p_change_note text DEFAULT NULL
)
RETURNS public.legal_pages
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_actor uuid := (select auth.uid());
    v_type text := upper(btrim(coalesce(p_page_type, '')));
    v_target public.legal_page_versions;
    v_row public.legal_pages;
    v_note text;
BEGIN
    IF NOT public.has_console_department(ARRAY['MCD']) THEN
        RAISE EXCEPTION 'Forbidden: MCD or Executive permission required' USING ERRCODE = '42501';
    END IF;
    IF v_type NOT IN ('PRIVACY_POLICY', 'TERMS_OF_SERVICE') THEN
        RAISE EXCEPTION 'Invalid legal page type' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_target
    FROM public.legal_page_versions
    WHERE page_type = v_type AND revision = p_target_revision
    LIMIT 1;
    IF v_target.id IS NULL THEN
        RAISE EXCEPTION 'Target legal page revision not found' USING ERRCODE = 'P0002';
    END IF;
    IF v_target.is_published AND char_length(btrim(coalesce(v_target.content, ''))) = 0 THEN
        RAISE EXCEPTION 'Target revision cannot be published because content is empty' USING ERRCODE = '22023';
    END IF;

    v_note := coalesce(
        nullif(btrim(p_change_note), ''),
        'Rolled back to revision ' || p_target_revision::text
    );

    UPDATE public.legal_pages
    SET title = v_target.title,
        content = v_target.content,
        version = v_target.version,
        revision = revision + 1,
        is_published = v_target.is_published,
        published_at = CASE WHEN v_target.is_published THEN now() ELSE published_at END,
        change_note = v_note,
        updated_by = v_actor,
        updated_at = now()
    WHERE id = v_target.legal_page_id
    RETURNING * INTO v_row;

    INSERT INTO public.legal_page_versions (
        legal_page_id, page_type, revision, version, title, content, is_published, change_note, updated_by
    )
    VALUES (
        v_row.id, v_row.page_type, v_row.revision, v_row.version, v_row.title, v_row.content,
        v_row.is_published, v_row.change_note, v_actor
    );

    UPDATE public.dynamic_ui_configurations
    SET updated_at = now()
    WHERE config_key = 'support_assistant_default';

    INSERT INTO public.console_audit_logs (category, actor_user_id, action, target_type, target_id, details)
    VALUES (
        'system',
        v_actor,
        'legal_page_rolled_back',
        'legal_pages',
        v_row.id::text,
        jsonb_build_object(
            'page_type', v_type,
            'restored_from_revision', p_target_revision,
            'new_revision', v_row.revision,
            'is_published', v_row.is_published
        )
    );

    RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.console_rollback_legal_page(text, integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_rollback_legal_page(text, integer, text) TO authenticated;

-- -----------------------------------------------------------------------------
-- 6. Add public.legal_pages to supabase_realtime Publication
-- -----------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
        IF NOT EXISTS (
            SELECT 1 FROM pg_publication_tables
            WHERE pubname = 'supabase_realtime'
              AND schemaname = 'public'
              AND tablename = 'legal_pages'
        ) THEN
            ALTER PUBLICATION supabase_realtime ADD TABLE public.legal_pages;
        END IF;
    END IF;
END;
$$;
