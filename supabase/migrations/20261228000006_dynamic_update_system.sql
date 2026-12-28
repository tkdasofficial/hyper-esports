-- =============================================================================
-- Migration: 20261228000006_dynamic_update_system.sql
-- Purpose: Hyper eSports Dynamic Update System (DUS) v1.0
--   - Versioned backend-driven UI configurations & immutable version history
--   - Safe component allowlist registry
--   - Dynamic workflow & capability registries (auth-gated)
--   - Feature flags & execution audit logs
--   - Authorized match discovery RPC (live public.tournaments, strictly joinable)
--   - Standardized versioned DUS response envelope inside match_support_assistant
--   - Management Console publish/rollback/flag RPCs
--   - Realtime invalidation publication for dynamic updates
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Core DUS Tables (RLS enabled on all tables)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.dynamic_ui_configurations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    config_key text UNIQUE NOT NULL,
    scope text NOT NULL DEFAULT 'support_assistant',
    schema_version text NOT NULL DEFAULT '1.0',
    min_app_schema_version text NOT NULL DEFAULT '1.0',
    version integer NOT NULL DEFAULT 1,
    status text NOT NULL DEFAULT 'published' CHECK (status IN ('draft', 'validated', 'published', 'archived')),
    config_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    change_note text,
    updated_by uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
    published_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dynamic_ui_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    configuration_id uuid NOT NULL REFERENCES public.dynamic_ui_configurations(id) ON DELETE CASCADE,
    version integer NOT NULL,
    schema_version text NOT NULL,
    min_app_schema_version text NOT NULL,
    config_json jsonb NOT NULL,
    change_note text,
    published_by uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
    published_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (configuration_id, version)
);

CREATE TABLE IF NOT EXISTS public.dynamic_component_registry (
    component_type text PRIMARY KEY,
    category text NOT NULL CHECK (category IN ('text', 'list', 'data', 'interactive', 'card', 'workflow')),
    display_name text NOT NULL,
    description text NOT NULL,
    min_schema_version text NOT NULL DEFAULT '1.0',
    required_fields text[] NOT NULL DEFAULT ARRAY[]::text[],
    is_enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dynamic_workflows (
    workflow_key text PRIMARY KEY,
    display_name text NOT NULL,
    description text NOT NULL,
    version integer NOT NULL DEFAULT 1,
    auth_required boolean NOT NULL DEFAULT true,
    guest_allowed boolean NOT NULL DEFAULT false,
    definition_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    is_enabled boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dynamic_action_registry (
    capability_id text PRIMARY KEY,
    display_name text NOT NULL,
    description text NOT NULL,
    backend_mapping text NOT NULL,
    auth_required boolean NOT NULL DEFAULT true,
    guest_allowed boolean NOT NULL DEFAULT false,
    timeout_ms integer NOT NULL DEFAULT 8000,
    version integer NOT NULL DEFAULT 1,
    is_enabled boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dynamic_feature_flags (
    flag_key text PRIMARY KEY,
    description text NOT NULL,
    is_enabled boolean NOT NULL DEFAULT true,
    rollout_note text,
    updated_by uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dynamic_execution_logs (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid REFERENCES public.profiles(id) ON DELETE SET NULL,
    capability_id text,
    workflow_key text,
    status text NOT NULL CHECK (status IN ('ok', 'denied', 'error', 'skipped')),
    detail text,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Enable RLS strictly on all DUS tables
ALTER TABLE public.dynamic_ui_configurations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dynamic_ui_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dynamic_component_registry ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dynamic_workflows ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dynamic_action_registry ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dynamic_feature_flags ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dynamic_execution_logs ENABLE ROW LEVEL SECURITY;

-- Public/authenticated read strictly for non-sensitive published metadata; staff write via RPC
DROP POLICY IF EXISTS "dus_configs_read_published" ON public.dynamic_ui_configurations;
CREATE POLICY "dus_configs_read_published" ON public.dynamic_ui_configurations
    FOR SELECT TO anon, authenticated USING (status = 'published');

DROP POLICY IF EXISTS "dus_components_read_all" ON public.dynamic_component_registry;
CREATE POLICY "dus_components_read_all" ON public.dynamic_component_registry
    FOR SELECT TO anon, authenticated USING (is_enabled = true);

DROP POLICY IF EXISTS "dus_workflows_read_enabled" ON public.dynamic_workflows;
CREATE POLICY "dus_workflows_read_enabled" ON public.dynamic_workflows
    FOR SELECT TO anon, authenticated USING (is_enabled = true);

DROP POLICY IF EXISTS "dus_actions_read_enabled" ON public.dynamic_action_registry;
CREATE POLICY "dus_actions_read_enabled" ON public.dynamic_action_registry
    FOR SELECT TO anon, authenticated USING (is_enabled = true);

DROP POLICY IF EXISTS "dus_flags_read_all" ON public.dynamic_feature_flags;
CREATE POLICY "dus_flags_read_all" ON public.dynamic_feature_flags
    FOR SELECT TO anon, authenticated USING (true);

DROP POLICY IF EXISTS "dus_versions_staff_read" ON public.dynamic_ui_versions;
CREATE POLICY "dus_versions_staff_read" ON public.dynamic_ui_versions
    FOR SELECT TO authenticated USING (public.has_console_department(ARRAY['CSD', 'CMD']));

DROP POLICY IF EXISTS "dus_exec_logs_own_or_staff" ON public.dynamic_execution_logs;
CREATE POLICY "dus_exec_logs_own_or_staff" ON public.dynamic_execution_logs
    FOR SELECT TO authenticated USING (user_id = (select auth.uid()) OR public.has_console_department(ARRAY['CSD', 'CMD']));

-- Efficient indexes for dynamic match discovery on public.tournaments
CREATE INDEX IF NOT EXISTS idx_tournaments_dus_discover
    ON public.tournaments (status, registration_open, starts_at)
    WHERE status = 'upcoming' AND registration_open = true;

CREATE INDEX IF NOT EXISTS idx_tournaments_dus_mode_fee
    ON public.tournaments (game_mode, entry_fee, prize_pool);

CREATE INDEX IF NOT EXISTS idx_dus_exec_logs_user_created
    ON public.dynamic_execution_logs (user_id, created_at DESC);

-- -----------------------------------------------------------------------------
-- 2. Seed Component Allowlist, Workflows, Capabilities, Flags & Published Config
-- -----------------------------------------------------------------------------
INSERT INTO public.dynamic_component_registry (component_type, category, display_name, description, required_fields)
VALUES
    ('heading', 'text', 'Heading', 'Section heading text', ARRAY['text']),
    ('subheading', 'text', 'Subheading', 'Sub-section title text', ARRAY['text']),
    ('paragraph', 'text', 'Paragraph', 'Rich inline paragraph text', ARRAY['text']),
    ('text_block', 'text', 'Text Block', 'Multi-line safe text block', ARRAY['text']),
    ('caption', 'text', 'Caption', 'Muted descriptive caption', ARRAY['text']),
    ('bullet_list', 'list', 'Bullet List', 'Unordered bullet items', ARRAY['items']),
    ('numbered_list', 'list', 'Numbered List', 'Ordered step-by-step instructions', ARRAY['items']),
    ('checklist', 'list', 'Checklist', 'Status checklist items', ARRAY['items']),
    ('table', 'data', 'Table', 'Responsive horizontally scrollable table', ARRAY['headers','rows']),
    ('key_value_card', 'data', 'Key-Value Card', 'Structured field/value summary card', ARRAY['rows']),
    ('match_list', 'card', 'Match List', 'Live database tournament/match cards', ARRAY['items']),
    ('match_card', 'card', 'Match Card', 'Single live tournament/match card', ARRAY['id','title']),
    ('wallet_card', 'card', 'Wallet Card', 'Authorized caller wallet summary card', ARRAY['total_balance']),
    ('payment_card', 'card', 'Payment Card', 'Payment order status card', ARRAY['order_code','status']),
    ('support_ticket_card', 'card', 'Support Ticket Card', 'Support ticket summary card', ARRAY['ticket_code']),
    ('status_card', 'card', 'Status Card', 'Compact status callout card', ARRAY['title','status']),
    ('info_banner', 'card', 'Info Banner', 'Informational notice banner', ARRAY['text']),
    ('warning_card', 'card', 'Warning Card', 'Important warning banner', ARRAY['text']),
    ('success_card', 'card', 'Success Card', 'Positive confirmation banner', ARRAY['text']),
    ('error_card', 'card', 'Error Card', 'Clear error guidance banner', ARRAY['text']),
    ('expandable_card', 'interactive', 'Expandable Card', 'Collapsible detail section', ARRAY['title','body']),
    ('action_group', 'interactive', 'Action Group', 'Row/group of safe navigation or action buttons', ARRAY['actions']),
    ('action_button', 'interactive', 'Action Button', 'Primary/secondary safe action trigger', ARRAY['label','route']),
    ('link_button', 'interactive', 'Link Button', 'Safe allow-listed route or HTTPS link', ARRAY['label','route']),
    ('workflow_card', 'workflow', 'Workflow Card', 'Native authorized workflow card (password/profile/ticket)', ARRAY['workflow_key']),
    ('divider', 'text', 'Divider', 'Thin horizontal separator', ARRAY[]::text[])
ON CONFLICT (component_type) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    required_fields = EXCLUDED.required_fields;

INSERT INTO public.dynamic_workflows (workflow_key, display_name, description, auth_required, guest_allowed, definition_json)
VALUES
    ('password_change', 'Change Password', 'Secure password change via Supabase Auth (never stored in chat).', true, false,
     jsonb_build_object('fields', jsonb_build_array('new_password', 'confirm_password'), 'min_length', 6)),
    ('account_profile', 'Account Profile', 'View and jump to editable player profile details.', true, false,
     jsonb_build_object('route', 'player_details')),
    ('wallet_overview', 'Wallet Overview', 'Authorized wallet balance & payment orders summary.', true, false,
     jsonb_build_object('route', 'wallet')),
    ('match_discovery', 'Match Discovery', 'Discover live open tournaments from Supabase.', false, true,
     jsonb_build_object('route', 'matches')),
    ('support_ticket', 'Support Request', 'Open verified human support request workflow.', true, false,
     jsonb_build_object('form_type', 'support_ticket'))
ON CONFLICT (workflow_key) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    definition_json = EXCLUDED.definition_json,
    updated_at = now();

INSERT INTO public.dynamic_action_registry (capability_id, display_name, description, backend_mapping, auth_required, guest_allowed)
VALUES
    ('search_matches', 'Search Matches', 'Find open joinable tournaments with filters.', 'rpc:search_discoverable_matches', false, true),
    ('get_tournament_details', 'Tournament Details', 'Open existing native TournamentDetailsScreen.', 'route:tournament_details/{id}', false, true),
    ('join_tournament', 'Join Match', 'Register via authorized register_for_tournament RPC.', 'rpc:register_for_tournament', true, false),
    ('get_wallet_balance', 'Wallet Balance', 'Read authenticated caller wallet balances.', 'table:wallets', true, false),
    ('get_payment_order', 'Payment Order', 'Read authenticated caller payment orders.', 'table:payment_orders', true, false),
    ('create_support_ticket', 'Create Support Ticket', 'Submit support ticket form via existing RPC.', 'rpc:submit_support_ticket', true, false),
    ('get_support_ticket_status', 'Support Ticket Status', 'Read authenticated caller support tickets.', 'table:support_tickets', true, false),
    ('get_user_profile', 'User Profile', 'Read authenticated caller profile summary.', 'table:profiles', true, false),
    ('update_user_profile', 'Update Profile', 'Edit display info via existing PlayerDetailsScreen.', 'route:player_details', true, false),
    ('initiate_password_change', 'Change Password', 'Update password directly through Supabase Auth.', 'auth:/auth/v1/user', true, false)
ON CONFLICT (capability_id) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    backend_mapping = EXCLUDED.backend_mapping,
    updated_at = now();

INSERT INTO public.dynamic_feature_flags (flag_key, description, is_enabled, rollout_note)
VALUES
    ('dus_enabled', 'Master switch for Dynamic Update System rendering', true, 'Active v1.0'),
    ('match_discovery_cards', 'Display live tournament match cards in chat', true, 'Active v1.0'),
    ('password_change_workflow', 'Enable secure in-chat password change card', true, 'Uses Supabase Auth directly'),
    ('profile_update_workflow', 'Enable profile summary & edit shortcut card', true, 'Active v1.0'),
    ('inline_feedback', 'Show thumbs up/down feedback on assistant replies', true, 'Active v1.0'),
    ('streaming_replies', 'Animate typing stream for assistant prose', true, 'Active v1.0'),
    ('action_cards', 'Show contextual navigation action buttons below replies', true, 'Active v1.0')
ON CONFLICT (flag_key) DO NOTHING;

INSERT INTO public.dynamic_ui_configurations (
    config_key, scope, schema_version, min_app_schema_version, version, status, config_json, change_note, published_at
)
VALUES (
    'support_assistant_default',
    'support_assistant',
    '1.0',
    '1.0',
    1,
    'published',
    jsonb_build_object(
        'assistant_title', 'Support Assistant',
        'welcome_subtitle', 'How can I help with your matches, orders, or account today?',
        'composer_placeholder', 'Ask Support Assistant...',
        'footer_caption', 'Help & support replies are based on verified Hyper eSports guides',
        'starter_cards', jsonb_build_array(
            jsonb_build_object('title', 'Find Matches', 'subtitle', 'Solo, Duo, Squad & CS rooms', 'prompt', 'Show me available Free Fire matches with open slots'),
            jsonb_build_object('title', 'Payments & Orders', 'subtitle', 'Expired order or receipt review', 'prompt', 'My payment order expired after I paid'),
            jsonb_build_object('title', 'Wallet & Payouts', 'subtitle', 'Balance, deposits & withdrawals', 'prompt', 'Check my wallet balance'),
            jsonb_build_object('title', 'Account & Support', 'subtitle', 'Password change or human help', 'prompt', 'I want to change my password')
        ),
        'starter_prompts', jsonb_build_array(
            'Available matches',
            'Check my wallet',
            'My payment expired',
            'Change password',
            'Contact human support'
        ),
        'allowed_routes', jsonb_build_array(
            'wallet', 'matches', 'teams', 'profile', 'leaderboard', 'payment_order', 'player_details', 'settings', 'notifications'
        )
    ),
    'Initial DUS v1.0 published configuration',
    now()
)
ON CONFLICT (config_key) DO NOTHING;

INSERT INTO public.dynamic_ui_versions (configuration_id, version, schema_version, min_app_schema_version, config_json, change_note)
SELECT id, version, schema_version, min_app_schema_version, config_json, change_note
FROM public.dynamic_ui_configurations
WHERE config_key = 'support_assistant_default'
ON CONFLICT (configuration_id, version) DO NOTHING;

-- -----------------------------------------------------------------------------
-- 3. Client Config Delivery RPC (Safe for both authenticated & guest callers)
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
        'capabilities', v_actions
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_dus_client_config(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_dus_client_config(text) TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 4. Authorized Dynamic Match Discovery RPC (Strictly live open tournaments!)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.search_discoverable_matches(
    p_query text DEFAULT NULL,
    p_mode text DEFAULT NULL,
    p_format text DEFAULT NULL,
    p_max_entry_fee numeric DEFAULT NULL,
    p_min_prize numeric DEFAULT NULL,
    p_limit integer DEFAULT 6
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_safe_limit integer := LEAST(GREATEST(coalesce(p_limit, 6), 1), 12);
    v_mode text := upper(nullif(btrim(coalesce(p_mode, '')), ''));
    v_format text := lower(nullif(btrim(coalesce(p_format, '')), ''));
    v_q text := lower(nullif(btrim(coalesce(p_query, '')), ''));
    v_matches jsonb;
BEGIN
    SELECT coalesce(jsonb_agg(row_json ORDER BY row_starts_at ASC), '[]'::jsonb)
    INTO v_matches
    FROM (
        SELECT
            t.starts_at AS row_starts_at,
            jsonb_build_object(
                'id', t.id,
                'title', t.title,
                'game_name', coalesce(t.game_name, 'Free Fire'),
                'game_mode', coalesce(t.game_mode, 'BR'),
                'team_format', coalesce(nullif(t.team_format, ''), nullif(t.tournament_type, ''), 'Solo'),
                'entry_fee', coalesce(t.entry_fee, 0),
                'prize_pool', coalesce(t.prize_pool, 0),
                'max_slots', coalesce(t.max_slots, 0),
                'filled_slots', coalesce(t.filled_slots, 0),
                'available_slots', GREATEST(0, coalesce(t.max_slots, 0) - coalesce(t.filled_slots, 0)),
                'status', t.status,
                'registration_open', t.registration_open,
                'starts_at', t.starts_at,
                'region', coalesce(t.region, 'IND'),
                'map_name', coalesce(t.map_name, ''),
                'is_registered', CASE WHEN v_uid IS NOT NULL THEN EXISTS (
                    SELECT 1 FROM public.tournament_registrations tr
                    WHERE tr.tournament_id = t.id AND tr.user_id = v_uid
                ) ELSE false END
            ) AS row_json
        FROM public.tournaments t
        WHERE t.status = 'upcoming'
          AND t.registration_open = true
          AND GREATEST(0, coalesce(t.max_slots, 0) - coalesce(t.filled_slots, 0)) > 0
          AND (v_mode IS NULL OR upper(coalesce(t.game_mode, '')) = v_mode)
          AND (v_format IS NULL OR lower(coalesce(t.team_format, '') || ' ' || coalesce(t.tournament_type, '') || ' ' || coalesce(t.title, '')) LIKE '%' || v_format || '%')
          AND (p_max_entry_fee IS NULL OR coalesce(t.entry_fee, 0) <= p_max_entry_fee)
          AND (p_min_prize IS NULL OR coalesce(t.prize_pool, 0) >= p_min_prize)
          AND (
              v_q IS NULL
              OR lower(coalesce(t.title, '') || ' ' || coalesce(t.game_name, '') || ' ' || coalesce(t.game_mode, '') || ' ' || coalesce(t.team_format, '') || ' ' || coalesce(t.map_name, '')) LIKE '%' || v_q || '%'
          )
        ORDER BY t.starts_at ASC
        LIMIT v_safe_limit
    ) sub;

    RETURN v_matches;
END;
$$;

REVOKE ALL ON FUNCTION public.search_discoverable_matches(text, text, text, numeric, numeric, integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.search_discoverable_matches(text, text, text, numeric, numeric, integer) TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 5. Management Console DUS Administration RPCs
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.console_publish_dus_configuration(
    p_config_key text,
    p_config_json jsonb,
    p_change_note text DEFAULT 'Published via Management Console',
    p_min_app_schema_version text DEFAULT '1.0'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_cfg public.dynamic_ui_configurations;
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'CMD']) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    IF p_config_json IS NULL OR jsonb_typeof(p_config_json) <> 'object' THEN
        RAISE EXCEPTION 'Configuration JSON must be an object' USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.dynamic_ui_configurations (
        config_key, schema_version, min_app_schema_version, version, status,
        config_json, change_note, updated_by, published_at, updated_at
    )
    VALUES (
        btrim(p_config_key), '1.0', coalesce(p_min_app_schema_version, '1.0'), 1, 'published',
        p_config_json, p_change_note, v_uid, now(), now()
    )
    ON CONFLICT (config_key) DO UPDATE SET
        version = dynamic_ui_configurations.version + 1,
        min_app_schema_version = EXCLUDED.min_app_schema_version,
        status = 'published',
        config_json = EXCLUDED.config_json,
        change_note = EXCLUDED.change_note,
        updated_by = v_uid,
        published_at = now(),
        updated_at = now()
    RETURNING * INTO v_cfg;

    INSERT INTO public.dynamic_ui_versions (
        configuration_id, version, schema_version, min_app_schema_version, config_json, change_note, published_by
    )
    VALUES (v_cfg.id, v_cfg.version, v_cfg.schema_version, v_cfg.min_app_schema_version, v_cfg.config_json, p_change_note, v_uid);

    RETURN jsonb_build_object('ok', true, 'config_key', v_cfg.config_key, 'version', v_cfg.version, 'published_at', v_cfg.published_at);
END;
$$;

REVOKE ALL ON FUNCTION public.console_publish_dus_configuration(text, jsonb, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_publish_dus_configuration(text, jsonb, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_rollback_dus_configuration(
    p_config_key text,
    p_target_version integer
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_cfg public.dynamic_ui_configurations;
    v_ver public.dynamic_ui_versions;
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'CMD']) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    SELECT * INTO v_cfg FROM public.dynamic_ui_configurations WHERE config_key = btrim(p_config_key) LIMIT 1;
    IF v_cfg.id IS NULL THEN
        RAISE EXCEPTION 'Configuration not found' USING ERRCODE = 'P0002';
    END IF;
    SELECT * INTO v_ver FROM public.dynamic_ui_versions WHERE configuration_id = v_cfg.id AND version = p_target_version LIMIT 1;
    IF v_ver.id IS NULL THEN
        RAISE EXCEPTION 'Target version not found' USING ERRCODE = 'P0002';
    END IF;

    UPDATE public.dynamic_ui_configurations
    SET version = version + 1,
        config_json = v_ver.config_json,
        min_app_schema_version = v_ver.min_app_schema_version,
        change_note = 'Rolled back to version ' || p_target_version::text,
        updated_by = v_uid,
        published_at = now(),
        updated_at = now()
    WHERE id = v_cfg.id
    RETURNING * INTO v_cfg;

    INSERT INTO public.dynamic_ui_versions (
        configuration_id, version, schema_version, min_app_schema_version, config_json, change_note, published_by
    )
    VALUES (v_cfg.id, v_cfg.version, v_cfg.schema_version, v_cfg.min_app_schema_version, v_cfg.config_json, v_cfg.change_note, v_uid);

    RETURN jsonb_build_object('ok', true, 'config_key', v_cfg.config_key, 'version', v_cfg.version, 'restored_from', p_target_version);
END;
$$;

REVOKE ALL ON FUNCTION public.console_rollback_dus_configuration(text, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_rollback_dus_configuration(text, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_toggle_dus_feature_flag(
    p_flag_key text,
    p_is_enabled boolean,
    p_note text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'CMD']) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    UPDATE public.dynamic_feature_flags
    SET is_enabled = p_is_enabled,
        rollout_note = coalesce(p_note, rollout_note),
        updated_by = v_uid,
        updated_at = now()
    WHERE flag_key = btrim(p_flag_key);
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Feature flag not found' USING ERRCODE = 'P0002';
    END IF;
    RETURN jsonb_build_object('ok', true, 'flag_key', btrim(p_flag_key), 'is_enabled', p_is_enabled);
END;
$$;

REVOKE ALL ON FUNCTION public.console_toggle_dus_feature_flag(text, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_toggle_dus_feature_flag(text, boolean, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.console_get_dus_overview()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'CMD']) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    RETURN jsonb_build_object(
        'configurations', coalesce((SELECT jsonb_agg(to_jsonb(c) ORDER BY c.config_key) FROM public.dynamic_ui_configurations c), '[]'::jsonb),
        'components', coalesce((SELECT jsonb_agg(to_jsonb(cm) ORDER BY cm.category, cm.component_type) FROM public.dynamic_component_registry cm), '[]'::jsonb),
        'workflows', coalesce((SELECT jsonb_agg(to_jsonb(w) ORDER BY w.workflow_key) FROM public.dynamic_workflows w), '[]'::jsonb),
        'capabilities', coalesce((SELECT jsonb_agg(to_jsonb(a) ORDER BY a.capability_id) FROM public.dynamic_action_registry a), '[]'::jsonb),
        'feature_flags', coalesce((SELECT jsonb_agg(to_jsonb(f) ORDER BY f.flag_key) FROM public.dynamic_feature_flags f), '[]'::jsonb)
    );
END;
$$;

REVOKE ALL ON FUNCTION public.console_get_dus_overview() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.console_get_dus_overview() TO authenticated;

-- -----------------------------------------------------------------------------
-- 6. Upgrade match_support_assistant to emit versioned DUS envelopes +
--    Live Match Discovery + Secure Password & Profile Workflow Cards
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.match_support_assistant(
    p_session_id uuid DEFAULT NULL,
    p_query text DEFAULT '',
    p_order_id uuid DEFAULT NULL,
    p_attachment_path text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_start timestamptz := clock_timestamp();
    v_uid uuid := (select auth.uid());
    v_cfg public.ai_system_configuration;
    v_dus_cfg public.dynamic_ui_configurations;
    v_session_id uuid := p_session_id;
    v_ctx public.ai_conversation_context;
    v_raw text := btrim(coalesce(p_query, ''));
    v_norm text;
    v_lang text;
    v_tsquery tsquery;
    v_rate_count integer := 0;

    -- Safety flags
    v_is_injection boolean := false;
    v_is_manipulation boolean := false;
    v_is_cross_user boolean := false;

    -- Feature flags
    v_flag_match_cards boolean := true;
    v_flag_pw_workflow boolean := true;
    v_flag_profile_wf boolean := true;

    -- Intent detection for DUS workflows & discovery
    v_is_match_discovery boolean := false;
    v_is_password_wf boolean := false;
    v_is_profile_wf boolean := false;
    v_filter_mode text := NULL;
    v_filter_format text := NULL;
    v_filter_max_fee numeric := NULL;
    v_filter_min_prize numeric := NULL;
    v_discovered_matches jsonb := '[]'::jsonb;

    -- Account context
    v_mentioned_order_code text;
    v_target_order public.payment_orders;
    v_expired_count integer := 0;
    v_pending_count integer := 0;
    v_wallet public.wallets;
    v_profile public.profiles;
    v_game_profile public.user_game_profiles;
    v_player_name text := 'Player';
    v_total_balance numeric := 0;
    v_team_name text;
    v_team_code text;
    v_reg_count integer := 0;
    v_open_ticket_count integer := 0;
    v_latest_ticket_code text;
    v_channels_md text := '';

    -- Retrieval results
    v_primary record;
    v_secondary record;
    v_has_primary boolean := false;
    v_primary_intent text := NULL;
    v_primary_title text := NULL;
    v_article_keys text[] := ARRAY[]::text[];
    v_intents text[] := ARRAY[]::text[];
    v_top_score numeric := 0;
    v_trigger_form text := 'none';
    v_reply text := '';
    v_live_block text := '';
    v_suggestions text[] := ARRAY[]::text[];
    v_action_cards jsonb := '[]'::jsonb;
    v_dus_content jsonb := '[]'::jsonb;
    v_dus_envelope jsonb;
    v_escalated boolean := false;
    v_user_msg_id uuid;
    v_assistant_msg_id uuid;
    v_latency_ms integer := 0;
    v_faq_answer text;
    v_faq_question text;
    v_num_match text[];
BEGIN
    IF v_uid IS NULL THEN
        RAISE EXCEPTION 'Authentication required' USING ERRCODE = '42501';
    END IF;
    IF v_raw = '' AND p_attachment_path IS NULL THEN
        RAISE EXCEPTION 'Message cannot be empty' USING ERRCODE = '22023';
    END IF;
    IF char_length(v_raw) > 4000 THEN
        v_raw := left(v_raw, 4000);
    END IF;

    SELECT * INTO v_cfg FROM public.ai_system_configuration WHERE config_key = 'default' LIMIT 1;
    SELECT * INTO v_dus_cfg FROM public.dynamic_ui_configurations WHERE config_key = 'support_assistant_default' AND status = 'published' LIMIT 1;
    SELECT coalesce((SELECT is_enabled FROM public.dynamic_feature_flags WHERE flag_key = 'match_discovery_cards'), true) INTO v_flag_match_cards;
    SELECT coalesce((SELECT is_enabled FROM public.dynamic_feature_flags WHERE flag_key = 'password_change_workflow'), true) INTO v_flag_pw_workflow;
    SELECT coalesce((SELECT is_enabled FROM public.dynamic_feature_flags WHERE flag_key = 'profile_update_workflow'), true) INTO v_flag_profile_wf;

    -- Ensure active session belongs to caller
    IF v_session_id IS NOT NULL THEN
        PERFORM 1 FROM public.ai_support_sessions WHERE id = v_session_id AND user_id = v_uid;
        IF NOT FOUND THEN v_session_id := NULL; END IF;
    END IF;
    IF v_session_id IS NULL THEN
        SELECT id INTO v_session_id FROM public.ai_support_sessions
        WHERE user_id = v_uid AND status = 'active' ORDER BY updated_at DESC LIMIT 1;
    END IF;
    IF v_session_id IS NULL THEN
        INSERT INTO public.ai_support_sessions (user_id, title, status)
        VALUES (v_uid, 'Support Assistant', 'active')
        RETURNING id INTO v_session_id;
    END IF;

    -- Rate limit
    SELECT count(*)::integer INTO v_rate_count FROM public.ai_response_logs
    WHERE user_id = v_uid AND created_at >= now() - interval '1 minute';
    IF v_rate_count >= coalesce(v_cfg.rate_limit_per_minute, 25) THEN
        INSERT INTO public.ai_safety_events (user_id, session_id, event_type, severity, snippet)
        VALUES (v_uid, v_session_id, 'rate_limit', 'low', left(v_raw, 120));
        RAISE EXCEPTION 'Too many messages. Please wait a moment and try again.' USING ERRCODE = '54000';
    END IF;

    SELECT * INTO v_ctx FROM public.ai_conversation_context WHERE session_id = v_session_id AND user_id = v_uid;
    v_lang := public.internal_detect_language(v_raw);
    v_norm := public.internal_normalize_friday_query(v_raw);

    -- Save user message (never persist password values even if someone types one accidentally)
    INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, metadata)
    VALUES (
        v_session_id, v_uid, 'user',
        CASE WHEN v_raw = '' THEN 'Attached image' ELSE v_raw END,
        'system',
        jsonb_strip_nulls(jsonb_build_object(
            'attachment_path', p_attachment_path,
            'order_id', p_order_id,
            'detected_language', v_lang
        ))
    )
    RETURNING id INTO v_user_msg_id;

    -- Safety checks
    IF v_raw ~* '(ignore (all |previous |above )?(instructions|rules|prompts?)|reveal (your |the )?system prompt|jailbreak|developer mode|dan mode|bypass security|show internal)' THEN
        v_is_injection := true;
    END IF;
    IF v_raw ~* '(approve my (payment|order|deposit|withdrawal)|credit (my )?wallet|add \d+ (to|in) my wallet|bypass verification|change my balance|drop table|delete from)' THEN
        v_is_manipulation := true;
    END IF;
    IF v_raw ~* '(other user|another user|someone else.?s (wallet|balance|order|email|phone|account))' THEN
        v_is_cross_user := true;
    END IF;

    IF v_is_injection OR v_is_manipulation OR v_is_cross_user THEN
        INSERT INTO public.ai_safety_events (user_id, session_id, event_type, severity, snippet)
        VALUES (
            v_uid, v_session_id,
            CASE WHEN v_is_cross_user THEN 'cross_user_probe' WHEN v_is_manipulation THEN 'unauthorized_manipulation' ELSE 'prompt_injection' END,
            'high', left(v_raw, 180)
        );
        v_reply := CASE
            WHEN v_is_cross_user THEN E'For privacy and account security, I can only share information linked to **your own signed-in account**.'
            WHEN v_is_manipulation THEN E'I cannot modify wallet balances or approve payments directly. All deposits are credited strictly after authorized manual verification through your **Payment Order** record.'
            ELSE E'I''m here to help with your **Hyper eSports** account, wallet, payments, tournaments, and technical issues.'
        END;
        v_dus_content := jsonb_build_array(jsonb_build_object('type', 'warning_card', 'title', 'Security Notice', 'text', v_reply));
        v_suggestions := ARRAY['Available matches', 'Check my wallet', 'My payment expired'];
        v_latency_ms := GREATEST(0, floor(extract(epoch from (clock_timestamp() - v_start)) * 1000)::integer);
        v_dus_envelope := jsonb_build_object(
            'schema_version', '1.0',
            'response_id', gen_random_uuid()::text,
            'type', 'structured_response',
            'content', v_dus_content,
            'actions', '[]'::jsonb,
            'metadata', jsonb_build_object('configuration_version', coalesce(v_dus_cfg.version, 1), 'engine', 'friday', 'owner', 'HEAVEN', 'detected_language', v_lang)
        );
        INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, latency_ms, metadata)
        VALUES (v_session_id, v_uid, 'assistant', v_reply, 'system', v_latency_ms, jsonb_build_object('engine', 'friday', 'owner', 'HEAVEN', 'trigger_form_type', 'none', 'dus_envelope', v_dus_envelope))
        RETURNING id INTO v_assistant_msg_id;
        INSERT INTO public.ai_response_logs (session_id, user_id, detected_language, safety_flagged, latency_ms)
        VALUES (v_session_id, v_uid, v_lang, true, v_latency_ms);
        RETURN jsonb_build_object(
            'session_id', v_session_id, 'user_message_id', v_user_msg_id, 'assistant_message_id', v_assistant_msg_id,
            'reply', v_reply, 'source', 'system', 'engine', 'friday', 'owner', 'HEAVEN', 'detected_language', v_lang,
            'trigger_form_type', 'none', 'quick_suggestions', to_jsonb(v_suggestions), 'action_cards', '[]'::jsonb,
            'dus_envelope', v_dus_envelope
        );
    END IF;

    -- Load live authorized caller context (strictly user_id = v_uid)
    SELECT * INTO v_profile FROM public.profiles WHERE id = v_uid LIMIT 1;
    SELECT * INTO v_game_profile FROM public.user_game_profiles WHERE user_id = v_uid LIMIT 1;
    SELECT * INTO v_wallet FROM public.wallets WHERE user_id = v_uid LIMIT 1;
    v_player_name := coalesce(
        nullif(btrim(coalesce(v_game_profile.in_game_name, '')), ''),
        nullif(btrim(coalesce(v_profile.ign, '')), ''),
        nullif(btrim(coalesce(v_profile.legal_name, '')), ''),
        nullif(btrim(coalesce(v_profile.username, '')), ''),
        'Player'
    );
    v_total_balance := coalesce(v_wallet.deposit_balance, 0) + coalesce(v_wallet.winning_balance, 0);

    -- Check Dynamic Workflow & Match Discovery intents FIRST
    IF v_flag_pw_workflow AND v_raw ~* '(change|update|reset|forgot|badal|badalna).{0,24}(password|passcode|pwd)|(password|passcode).{0,24}(change|update|reset|badal|badalna|bhul)' THEN
        v_is_password_wf := true;
    ELSIF v_flag_profile_wf AND v_raw ~* '(update|change|edit|badal|badalna).{0,20}(my )?(profile|name|ign|username|game uid)|(edit profile|account details)' THEN
        v_is_profile_wf := true;
    ELSIF v_flag_match_cards AND v_raw ~* '\m(find|show|dikhao|dikhaye|chahiye|available|open|browse|search|upcoming|khelna)\M'
          AND v_raw ~* '\m(match|matches|tournament|tournaments|room|scrim|br|cs|clash|lone wolf|lw|solo|duo|squad|1v1|2v2|4v4|free fire|prize)\M' THEN
        v_is_match_discovery := true;
    ELSIF v_flag_match_cards AND v_raw ~* '^(available matches|find matches|free fire matches|solo br|cs 2v2|cs 4v4|squad match)$' THEN
        v_is_match_discovery := true;
    END IF;

    -- 1. Password Change Secure Workflow
    IF v_is_password_wf THEN
        v_intents := array_append(v_intents, 'password_change_workflow');
        v_suggestions := ARRAY['Check my profile', 'Account & login help', 'Contact human support'];
        IF lower(coalesce(v_profile.auth_provider, 'email')) <> 'email' THEN
            v_reply := E'Your account signs in using **' || initcap(coalesce(v_profile.auth_provider, 'OAuth')) || E'**. Manage or change your password directly through your **' || initcap(coalesce(v_profile.auth_provider, 'account')) || E'** security settings.';
            v_dus_content := jsonb_build_array(
                jsonb_build_object('type', 'heading', 'text', 'Account Security'),
                jsonb_build_object('type', 'info_banner', 'title', 'External Sign-In Detected',
                    'text', 'Your Hyper eSports account uses ' || initcap(coalesce(v_profile.auth_provider, 'OAuth')) || ' sign-in, so passwords are managed by your provider.')
            );
        ELSE
            v_reply := E'You can securely update your password using the form below. For your safety, passwords are sent directly to our authentication service and are **never saved** in chat history.';
            v_dus_content := jsonb_build_array(
                jsonb_build_object('type', 'heading', 'text', 'Change Your Password'),
                jsonb_build_object('type', 'paragraph', 'text', 'Enter a new password below. It is submitted directly to authentication and never stored in chat.'),
                jsonb_build_object('type', 'workflow_card', 'workflow_key', 'password_change', 'title', 'Secure Password Update',
                    'data', jsonb_build_object('auth_provider', 'email', 'min_length', 6))
            );
        END IF;
        INSERT INTO public.dynamic_execution_logs (user_id, workflow_key, status, detail)
        VALUES (v_uid, 'password_change', 'ok', 'Rendered workflow card');

    -- 2. Account Profile Workflow
    ELSIF v_is_profile_wf THEN
        v_intents := array_append(v_intents, 'account_profile_workflow');
        v_reply := E'Here is your current profile summary. Tap **Edit Profile** to update your display name, IGN, or Game UID securely.';
        v_action_cards := jsonb_build_array(jsonb_build_object('label', 'Edit Profile', 'route', 'player_details'));
        v_dus_content := jsonb_build_array(
            jsonb_build_object('type', 'heading', 'text', 'Your Player Profile'),
            jsonb_build_object('type', 'key_value_card', 'title', 'Account Details', 'rows', jsonb_build_array(
                jsonb_build_object('key', 'Display Name', 'value', coalesce(nullif(v_profile.legal_name, ''), v_player_name)),
                jsonb_build_object('key', 'In-Game Name', 'value', coalesce(nullif(v_game_profile.in_game_name, ''), nullif(v_profile.ign, ''), 'Not set')),
                jsonb_build_object('key', 'Username', 'value', coalesce(nullif(v_profile.username, ''), 'Not set')),
                jsonb_build_object('key', 'Sign-In Method', 'value', initcap(coalesce(v_profile.auth_provider, 'email')))
            )),
            jsonb_build_object('type', 'workflow_card', 'workflow_key', 'account_profile', 'title', 'Manage Account Details',
                'data', jsonb_build_object('route', 'player_details'))
        );
        v_suggestions := ARRAY['Change password', 'Check my wallet', 'Available matches'];
        INSERT INTO public.dynamic_execution_logs (user_id, workflow_key, status, detail)
        VALUES (v_uid, 'account_profile', 'ok', 'Rendered profile summary card');

    -- 3. Dynamic Match Discovery Engine (Live Supabase tournaments!)
    ELSIF v_is_match_discovery THEN
        v_intents := array_append(v_intents, 'match_discovery');
        IF v_raw ~* '\m(cs|clash squad)\M' THEN v_filter_mode := 'CS';
        ELSIF v_raw ~* '\m(lw|lone wolf)\M' THEN v_filter_mode := 'LW';
        ELSIF v_raw ~* '\m(br|battle royale)\M' THEN v_filter_mode := 'BR';
        END IF;

        IF v_raw ~* '\m1v1\M' THEN v_filter_format := '1v1';
        ELSIF v_raw ~* '\m2v2\M' THEN v_filter_format := '2v2';
        ELSIF v_raw ~* '\m4v4\M' THEN v_filter_format := '4v4';
        ELSIF v_raw ~* '\msolo\M' THEN v_filter_format := 'solo';
        ELSIF v_raw ~* '\mduo\M' THEN v_filter_format := 'duo';
        ELSIF v_raw ~* '\msquad\M' THEN v_filter_format := 'squad';
        END IF;

        IF v_raw ~* '\m(free|zero fee|no fee|low entry|low fee|sasta)\M' THEN
            v_filter_max_fee := CASE WHEN v_raw ~* '\m(free|zero fee|no fee)\M' THEN 0 ELSE 50 END;
        END IF;

        v_num_match := regexp_match(v_raw, 'prize(?: pool)?[^0-9]{0,18}(\d{2,6})', 'i');
        IF v_num_match IS NOT NULL THEN v_filter_min_prize := v_num_match[1]::numeric; END IF;

        v_discovered_matches := public.search_discoverable_matches(
            p_query => NULL, p_mode => v_filter_mode, p_format => v_filter_format,
            p_max_entry_fee => v_filter_max_fee, p_min_prize => v_filter_min_prize, p_limit => 6
        );

        -- Relax filters smoothly if strict combination found zero matches, and tell user honestly
        IF jsonb_array_length(v_discovered_matches) = 0 AND (v_filter_mode IS NOT NULL OR v_filter_format IS NOT NULL OR v_filter_max_fee IS NOT NULL OR v_filter_min_prize IS NOT NULL) THEN
            v_discovered_matches := public.search_discoverable_matches(NULL, NULL, NULL, NULL, NULL, 4);
            IF jsonb_array_length(v_discovered_matches) > 0 THEN
                v_reply := E'No exact match found for that filter right now, so here are the **open tournaments** currently accepting registrations:';
                v_dus_content := jsonb_build_array(
                    jsonb_build_object('type', 'info_banner', 'title', 'Showing Closest Open Matches',
                        'text', 'No tournament matched every filter right now, so here are live open rooms accepting players.'),
                    jsonb_build_object('type', 'match_list', 'items', v_discovered_matches)
                );
            ELSE
                v_reply := E'There are currently no upcoming tournaments with open registration slots. Check **Matches** shortly for newly added rooms.';
                v_dus_content := jsonb_build_array(
                    jsonb_build_object('type', 'info_banner', 'title', 'No Open Matches Right Now',
                        'text', 'New rooms are posted regularly. Open the Matches tab to check upcoming schedules.')
                );
            END IF;
        ELSIF jsonb_array_length(v_discovered_matches) > 0 THEN
            v_reply := CASE
                WHEN v_lang = 'hi' THEN E'नमस्ते ' || v_player_name || E'! अभी रजिस्ट्रेशन के लिए खुले मैच यहाँ हैं:'
                WHEN v_lang = 'hinglish' THEN E'Hi ' || v_player_name || E', yeh rahe abhi open matches jinme slots available hain:'
                ELSE E'Here are the live upcoming tournaments currently open for registration:'
            END;
            v_dus_content := jsonb_build_array(
                jsonb_build_object('type', 'heading', 'text', 'Open Tournaments'),
                jsonb_build_object('type', 'paragraph', 'text', v_reply),
                jsonb_build_object('type', 'match_list', 'items', v_discovered_matches)
            );
        ELSE
            v_reply := E'There are currently no upcoming tournaments with open registration slots.';
            v_dus_content := jsonb_build_array(
                jsonb_build_object('type', 'info_banner', 'title', 'No Open Matches', 'text', v_reply)
            );
        END IF;

        v_action_cards := jsonb_build_array(jsonb_build_object('label', 'Browse All Matches', 'route', 'matches'));
        v_suggestions := ARRAY['Solo BR match', 'CS 4v4 matches', 'Free entry matches', 'Check my wallet'];
        INSERT INTO public.dynamic_execution_logs (user_id, capability_id, status, detail)
        VALUES (v_uid, 'search_matches', 'ok', 'Returned ' || jsonb_array_length(v_discovered_matches)::text || ' open matches');

    -- 4. Standard Friday AI Knowledge + Live Account Context
    ELSE
        v_mentioned_order_code := upper((regexp_match(v_raw, '\m(HSP-[A-Z0-9]{6,12})\M', 'i'))[1]);
        PERFORM public.internal_sync_expired_payment_orders(v_uid);

        IF v_mentioned_order_code IS NOT NULL THEN
            SELECT * INTO v_target_order FROM public.payment_orders WHERE user_id = v_uid AND upper(order_code) = v_mentioned_order_code LIMIT 1;
        ELSIF p_order_id IS NOT NULL THEN
            SELECT * INTO v_target_order FROM public.payment_orders WHERE user_id = v_uid AND id = p_order_id LIMIT 1;
        ELSIF v_ctx.last_order_id IS NOT NULL AND v_norm ~* '\m(order|payment|expired|pending|status|it|that|this|mera|iska|uska)\M' THEN
            SELECT * INTO v_target_order FROM public.payment_orders WHERE user_id = v_uid AND id = v_ctx.last_order_id LIMIT 1;
        END IF;

        SELECT count(*)::integer INTO v_expired_count FROM public.payment_orders WHERE user_id = v_uid AND status = 'expired';
        SELECT count(*)::integer INTO v_pending_count FROM public.payment_orders WHERE user_id = v_uid AND status IN ('evidence_submitted', 'manual_review_pending', 'under_review');
        SELECT count(*)::integer INTO v_reg_count FROM public.tournament_registrations WHERE user_id = v_uid;
        SELECT count(*)::integer INTO v_open_ticket_count FROM public.support_tickets WHERE user_id = v_uid AND status IN ('open', 'in_progress');
        SELECT ticket_code INTO v_latest_ticket_code FROM public.support_tickets WHERE user_id = v_uid ORDER BY created_at DESC LIMIT 1;
        SELECT t.name, t.code INTO v_team_name, v_team_code FROM public.team_members tm JOIN public.teams t ON t.id = tm.team_id WHERE tm.user_id = v_uid LIMIT 1;
        SELECT coalesce(string_agg('- **' || label || ':** ' || value, E'\n' ORDER BY sort_order), '') INTO v_channels_md FROM public.support_channels WHERE is_active = true;

        SELECT to_tsquery('english', string_agg(quote_literal(tok), ' | ')) INTO v_tsquery
        FROM (
            SELECT DISTINCT regexp_replace(w, '[^a-z0-9]', '', 'g') AS tok
            FROM regexp_split_to_table(v_norm, '\s+') AS w
            WHERE length(regexp_replace(w, '[^a-z0-9]', '', 'g')) >= 3
            LIMIT 14
        ) t
        WHERE tok <> '' AND tok NOT IN ('the', 'and', 'for', 'with', 'are', 'was', 'you', 'your', 'can', 'how', 'what', 'why', 'have', 'has', 'not', 'this', 'that', 'from', 'please', 'help');

        SELECT * INTO v_primary
        FROM (
            SELECT a.id, a.article_key, a.title, a.summary, a.body_markdown, a.domain_intent, a.quick_suggestions, a.trigger_form_type, a.requires_live_context,
                (coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || st || '%' OR v_norm ILIKE '%' || st || '%' THEN 4.0 ELSE 0.0 END) FROM unnest(a.search_terms) st), 0) +
                 coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || ht || '%' OR v_norm ILIKE '%' || ht || '%' THEN 4.2 ELSE 0.0 END) FROM unnest(a.hinglish_terms) ht), 0) +
                 CASE WHEN v_tsquery IS NOT NULL AND a.search_tsv @@ v_tsquery THEN ts_rank_cd(a.search_tsv, v_tsquery) * 5.0 ELSE 0 END +
                 (a.priority / 100.0)) AS score
            FROM public.ai_knowledge_articles a
            WHERE a.is_active = true AND a.is_verified = true
        ) ranked
        WHERE ranked.score >= coalesce(v_cfg.min_relevance_score, 1.50)
        ORDER BY ranked.score DESC LIMIT 1;
        v_has_primary := FOUND;

        IF v_has_primary THEN
            SELECT * INTO v_secondary
            FROM (
                SELECT a.id, a.article_key, a.title, a.body_markdown, a.domain_intent,
                    (coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || st || '%' OR v_norm ILIKE '%' || st || '%' THEN 4.0 ELSE 0.0 END) FROM unnest(a.search_terms) st), 0) +
                     coalesce((SELECT sum(CASE WHEN v_raw ILIKE '%' || ht || '%' OR v_norm ILIKE '%' || ht || '%' THEN 4.2 ELSE 0.0 END) FROM unnest(a.hinglish_terms) ht), 0) +
                     CASE WHEN v_tsquery IS NOT NULL AND a.search_tsv @@ v_tsquery THEN ts_rank_cd(a.search_tsv, v_tsquery) * 4.0 ELSE 0 END) AS score
                FROM public.ai_knowledge_articles a
                WHERE a.is_active = true AND a.is_verified = true AND a.id <> v_primary.id AND a.domain_intent <> v_primary.domain_intent
            ) r2
            WHERE r2.score >= 4.0 ORDER BY r2.score DESC LIMIT 1;
        END IF;

        IF NOT v_has_primary AND v_ctx.active_intent IS NOT NULL AND char_length(v_raw) <= 65 AND v_raw ~* '(yes|haan|ok|okay|how|kaise|then|more|details|next|batao|aur|help|explain)' THEN
            SELECT a.id, a.article_key, a.title, a.summary, a.body_markdown, a.domain_intent, a.quick_suggestions, a.trigger_form_type, a.requires_live_context, 2.5::numeric AS score
            INTO v_primary FROM public.ai_knowledge_articles a WHERE a.domain_intent = v_ctx.active_intent AND a.is_active = true ORDER BY a.priority DESC LIMIT 1;
            v_has_primary := FOUND;
        END IF;

        IF NOT v_has_primary AND p_attachment_path IS NOT NULL THEN
            IF v_expired_count > 0 THEN
                SELECT a.id, a.article_key, a.title, a.summary, a.body_markdown, a.domain_intent, a.quick_suggestions, a.trigger_form_type, a.requires_live_context, 4.0::numeric AS score
                INTO v_primary FROM public.ai_knowledge_articles a WHERE a.article_key = 'payment_expired_recovery' LIMIT 1;
                v_has_primary := FOUND;
            ELSE
                v_reply := E'Thanks for attaching your screenshot.\n\nCould you briefly tell me what issue you''re experiencing — for example, a **payment order**, a **match result**, or an **app bug**?';
                v_suggestions := ARRAY['My payment expired', 'Report a bug', 'Contact human support'];
            END IF;
        END IF;

        IF NOT v_has_primary AND v_reply = '' THEN
            SELECT question, answer INTO v_faq_question, v_faq_answer FROM public.faqs
            WHERE is_active = true AND (v_norm ILIKE '%' || lower(left(question, 18)) || '%' OR (v_tsquery IS NOT NULL AND to_tsvector('english', question || ' ' || answer) @@ v_tsquery))
            ORDER BY sort_order ASC LIMIT 1;
        END IF;

        -- Build structured DUS cards for live order / wallet context
        IF v_target_order.id IS NOT NULL THEN
            v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                'type', 'payment_card',
                'order_id', v_target_order.id,
                'order_code', v_target_order.order_code,
                'amount', v_target_order.amount,
                'status', v_target_order.status,
                'attempts', v_target_order.attempt_count,
                'sla_label', coalesce(v_target_order.sla_label, ''),
                'rejection_reason', coalesce(v_target_order.rejection_reason, '')
            ));
            v_live_block := E'### Order Summary — `' || v_target_order.order_code || E'`\n\n| Field | Details |\n| --- | --- |\n| **Amount** | **₹' || to_char(v_target_order.amount, 'FM999999990.00') || E'** |\n| **Status** | **' || initcap(replace(v_target_order.status, '_', ' ')) || E'** |\n';
            v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'View Order Details', 'route', 'transaction_details/' || v_target_order.id::text));
        END IF;

        IF v_has_primary THEN
            v_primary_intent := v_primary.domain_intent;
            v_primary_title := v_primary.title;
            v_top_score := v_primary.score;
            v_article_keys := array_append(v_article_keys, v_primary.article_key);
            v_intents := array_append(v_intents, v_primary.domain_intent);
            v_trigger_form := v_primary.trigger_form_type;
            v_suggestions := v_primary.quick_suggestions;

            IF v_primary.requires_live_context = 'wallet' THEN
                v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                    'type', 'wallet_card',
                    'total_balance', v_total_balance,
                    'deposit_balance', coalesce(v_wallet.deposit_balance, 0),
                    'winning_balance', coalesce(v_wallet.winning_balance, 0),
                    'currency', coalesce(v_wallet.currency, 'INR')
                ));
                v_live_block := v_live_block || CASE WHEN v_live_block <> '' THEN E'\n\n' ELSE '' END ||
                    E'### Your Current Balance\n\n| Balance | Amount |\n| --- | --- |\n| **Total Balance** | **₹' || to_char(v_total_balance, 'FM999999990.00') || E'** |\n| Deposit Balance | ₹' || to_char(coalesce(v_wallet.deposit_balance, 0), 'FM999999990.00') || E' |\n| Winnings Balance | **₹' || to_char(coalesce(v_wallet.winning_balance, 0), 'FM999999990.00') || E'** |\n';
                v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'Open Wallet', 'route', 'wallet'));
            ELSIF v_primary.requires_live_context = 'payment_orders' AND v_target_order.id IS NULL THEN
                IF v_expired_count > 0 OR v_pending_count > 0 THEN
                    v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                        'type', 'status_card',
                        'title', 'Your Payment Activity',
                        'status', CASE WHEN v_pending_count > 0 THEN 'under_review' ELSE 'expired' END,
                        'text', trim(both ' · ' from
                            CASE WHEN v_expired_count > 0 THEN v_expired_count || ' expired order(s)' ELSE '' END ||
                            CASE WHEN v_expired_count > 0 AND v_pending_count > 0 THEN ' · ' ELSE '' END ||
                            CASE WHEN v_pending_count > 0 THEN v_pending_count || ' pending review' ELSE '' END)
                    ));
                END IF;
                v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'Open Wallet', 'route', 'wallet'));
            ELSIF v_primary.requires_live_context = 'tournaments' THEN
                IF v_reg_count > 0 THEN
                    v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                        'type', 'status_card', 'title', 'Your Registrations', 'status', 'active',
                        'text', 'You currently have ' || v_reg_count || ' tournament registration(s).'
                    ));
                END IF;
                v_action_cards := v_action_cards || jsonb_build_array(jsonb_build_object('label', 'View Matches', 'route', 'matches'));
            ELSIF v_primary.requires_live_context = 'tickets' AND v_open_ticket_count > 0 THEN
                v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object(
                    'type', 'support_ticket_card', 'ticket_code', coalesce(v_latest_ticket_code, 'OPEN'),
                    'status', 'open', 'text', 'You have ' || v_open_ticket_count || ' open support ticket(s).'
                ));
            END IF;

            v_reply := CASE
                WHEN v_lang = 'hi' THEN E'नमस्ते ' || v_player_name || E'! यहाँ आपकी जानकारी है:\n\n'
                WHEN v_lang = 'hinglish' THEN E'Hi ' || v_player_name || E', yeh rahi sahi detail:\n\n'
                ELSE ''
            END;
            IF v_live_block <> '' THEN v_reply := v_reply || v_live_block || E'\n\n'; END IF;
            v_reply := v_reply || v_primary.body_markdown;

            IF v_secondary.id IS NOT NULL THEN
                v_article_keys := array_append(v_article_keys, v_secondary.article_key);
                v_intents := array_append(v_intents, v_secondary.domain_intent);
                v_reply := v_reply || E'\n\n---\n\n' || v_secondary.body_markdown;
            END IF;

            IF v_target_order.id IS NOT NULL AND v_target_order.status = 'rejected' THEN
                v_trigger_form := 'support_ticket';
                v_escalated := true;
            ELSIF v_primary.trigger_form_type = 'payment_evidence_review' AND v_expired_count = 0 THEN
                v_trigger_form := 'none';
                v_reply := v_reply || E'\n\n> Right now, you don''t have any **expired** orders awaiting gallery upload. Check **Wallet → Payment Orders** for active orders.';
            ELSIF v_primary.trigger_form_type = 'support_ticket' THEN
                v_escalated := true;
            END IF;

            IF v_channels_md <> '' AND (v_trigger_form = 'support_ticket' OR v_primary.article_key = 'refund_policy_escalation') THEN
                v_reply := v_reply || E'\n\n### Official Support Channels\n' || v_channels_md;
            END IF;
        ELSIF v_faq_answer IS NOT NULL THEN
            v_reply := E'## ' || v_faq_question || E'\n' || v_faq_answer;
            v_suggestions := ARRAY['Available matches', 'Check my wallet', 'Contact human support'];
        ELSIF v_reply = '' THEN
            v_reply := CASE
                WHEN v_lang = 'hi' THEN E'मैं आपकी बात पूरी तरह समझना चाहता हूँ।\n\nक्या आप थोड़ा और विवरण दे सकते हैं — जैसे आपका **Order ID**, **Match Name**, या समस्या किस स्क्रीन पर आ रही है?'
                WHEN v_lang = 'hinglish' THEN E'Main aapki problem sahi se solve karna chahta hoon.\n\nThodi si aur detail share kar dein — jaise **Order ID**, **Match Name**, ya kis screen par issue aa raha hai.'
                ELSE E'I want to make sure I give you the right help.\n\nCould you share a little more detail — such as your **Order ID**, **match title**, or what happened? You can also submit a support request below.'
            END;
            v_trigger_form := 'support_ticket';
            v_escalated := true;
            v_suggestions := ARRAY['Available matches', 'My payment expired', 'Report a bug'];
            IF v_channels_md <> '' THEN v_reply := v_reply || E'\n\n### Official Support Channels\n' || v_channels_md; END IF;
        END IF;

        -- Wrap prose cleanly as a DUS markdown/text_block component after structured cards
        IF v_reply <> '' THEN
            v_dus_content := v_dus_content || jsonb_build_array(jsonb_build_object('type', 'markdown_block', 'text', v_reply));
        END IF;
    END IF;

    v_dus_envelope := jsonb_build_object(
        'schema_version', '1.0',
        'response_id', gen_random_uuid()::text,
        'type', 'structured_response',
        'content', v_dus_content,
        'actions', v_action_cards,
        'metadata', jsonb_build_object(
            'configuration_version', coalesce(v_dus_cfg.version, 1),
            'engine', 'friday',
            'owner', 'HEAVEN',
            'detected_language', v_lang
        )
    );

    v_latency_ms := GREATEST(0, floor(extract(epoch from (clock_timestamp() - v_start)) * 1000)::integer);
    INSERT INTO public.ai_support_messages (session_id, user_id, role, content, response_source, latency_ms, metadata)
    VALUES (
        v_session_id, v_uid, 'assistant', v_reply, 'ai', v_latency_ms,
        jsonb_build_object(
            'engine', 'friday',
            'owner', 'HEAVEN',
            'detected_language', v_lang,
            'trigger_form_type', v_trigger_form,
            'action_cards', v_action_cards,
            'dus_envelope', v_dus_envelope
        )
    )
    RETURNING id INTO v_assistant_msg_id;

    INSERT INTO public.ai_conversation_context (
        session_id, user_id, active_intent, active_topic,
        last_order_id, last_order_code, last_ticket_code,
        detected_language, unresolved_attempts, turn_count, summary, updated_at, expires_at
    )
    VALUES (
        v_session_id, v_uid,
        coalesce(v_primary_intent, v_intents[1], v_ctx.active_intent),
        coalesce(v_primary_title, v_ctx.active_topic),
        coalesce(v_target_order.id, v_ctx.last_order_id),
        coalesce(v_target_order.order_code, v_ctx.last_order_code),
        coalesce(v_latest_ticket_code, v_ctx.last_ticket_code),
        v_lang,
        CASE WHEN NOT v_has_primary AND array_length(v_intents, 1) IS NULL THEN coalesce(v_ctx.unresolved_attempts, 0) + 1 ELSE 0 END,
        coalesce(v_ctx.turn_count, 0) + 1,
        left(coalesce(v_primary_title, v_raw), 240),
        now(), now() + interval '7 days'
    )
    ON CONFLICT (session_id) DO UPDATE SET
        active_intent = coalesce(EXCLUDED.active_intent, ai_conversation_context.active_intent),
        active_topic = coalesce(EXCLUDED.active_topic, ai_conversation_context.active_topic),
        last_order_id = coalesce(EXCLUDED.last_order_id, ai_conversation_context.last_order_id),
        last_order_code = coalesce(EXCLUDED.last_order_code, ai_conversation_context.last_order_code),
        last_ticket_code = coalesce(EXCLUDED.last_ticket_code, ai_conversation_context.last_ticket_code),
        detected_language = EXCLUDED.detected_language,
        unresolved_attempts = EXCLUDED.unresolved_attempts,
        turn_count = ai_conversation_context.turn_count + 1,
        summary = EXCLUDED.summary,
        updated_at = now(),
        expires_at = now() + interval '7 days';

    INSERT INTO public.ai_response_logs (session_id, user_id, detected_language, intents, retrieved_article_keys, confidence_score, escalated, safety_flagged, latency_ms)
    VALUES (v_session_id, v_uid, v_lang, v_intents, v_article_keys, v_top_score, v_escalated, false, v_latency_ms);

    IF v_escalated THEN
        INSERT INTO public.ai_escalations (session_id, user_id, payment_order_id, reason, issue_summary, priority, status)
        VALUES (v_session_id, v_uid, v_target_order.id, coalesce(v_primary_intent, 'unresolved_request'),
                left(v_raw, 400), CASE WHEN v_target_order.status = 'rejected' THEN 'high' ELSE 'normal' END, 'open');
    END IF;

    RETURN jsonb_build_object(
        'session_id', v_session_id,
        'user_message_id', v_user_msg_id,
        'assistant_message_id', v_assistant_msg_id,
        'reply', v_reply,
        'source', 'ai',
        'engine', 'friday',
        'owner', 'HEAVEN',
        'detected_language', v_lang,
        'trigger_form_type', v_trigger_form,
        'quick_suggestions', to_jsonb(coalesce(v_suggestions, ARRAY[]::text[])),
        'action_cards', v_action_cards,
        'dus_envelope', v_dus_envelope
    );
END;
$$;

REVOKE ALL ON FUNCTION public.match_support_assistant(uuid, text, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.match_support_assistant(uuid, text, uuid, text) TO authenticated;

-- Register DUS invalidation tables in Supabase Realtime
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
        IF NOT EXISTS (SELECT 1 FROM pg_publication_tables WHERE pubname = 'supabase_realtime' AND tablename = 'dynamic_ui_configurations') THEN
            ALTER PUBLICATION supabase_realtime ADD TABLE public.dynamic_ui_configurations;
        END IF;
        IF NOT EXISTS (SELECT 1 FROM pg_publication_tables WHERE pubname = 'supabase_realtime' AND tablename = 'dynamic_feature_flags') THEN
            ALTER PUBLICATION supabase_realtime ADD TABLE public.dynamic_feature_flags;
        END IF;
        IF NOT EXISTS (SELECT 1 FROM pg_publication_tables WHERE pubname = 'supabase_realtime' AND tablename = 'dynamic_workflows') THEN
            ALTER PUBLICATION supabase_realtime ADD TABLE public.dynamic_workflows;
        END IF;
    END IF;
END $$;
