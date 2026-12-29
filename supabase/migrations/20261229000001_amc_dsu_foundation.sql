-- =============================================================================
-- Migration: 20261229000001_amc_dsu_foundation.sql
-- Purpose: Hyper eSports AMC / DSU Complete Backend Foundation
--   - Reuses & evolves existing dynamic_* tables (zero duplicate registries)
--   - Fixes 'CMD' -> 'MCD' typo in existing console_*_dus_* RPCs
--   - Adds full normalized AMC/DSU schema: domains, signing keys (public only),
--     versioned bundles, immutable config versions, universal screen registry,
--     universal element registry (14 PRD fields), element configs, declarative
--     conditional visibility rules, timer manager registry & configs, dynamic
--     navigation items, approved content assets, remote page definitions,
--     enriched feature definitions & assignments, targeting rules, security
--     policies, emergency controls, RBAC permission matrix, publish events,
--     preview sessions, immutable append-only audit events, client sync telemetry
--   - Strict RLS, least-privilege grants, server-side invariants, canonical
--     payload SHA-256 checksums, optional ECDSA P-256 signature storage,
--     and Realtime publication.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- -----------------------------------------------------------------------------
-- 0. Helpers: Immutable Append-Only Trigger Guard & Safe Canonical JSON Text
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.dsu_prevent_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
BEGIN
    RAISE EXCEPTION 'Immutable audit/version table: % on % is prohibited', TG_OP, TG_TABLE_NAME
        USING ERRCODE = '42501';
END;
$$;

CREATE OR REPLACE FUNCTION public.dsu_compute_payload_sha256(p_payload_raw text)
RETURNS text
LANGUAGE sql
IMMUTABLE
STRICT
SET search_path TO 'public', 'extensions', 'pg_catalog'
AS $$
    SELECT encode(digest(convert_to(p_payload_raw, 'UTF8'), 'sha256'), 'hex');
$$;

-- -----------------------------------------------------------------------------
-- 1. Domains, Role Permissions, Signing Keys (Public Only)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.dsu_domains (
    domain_id text PRIMARY KEY,
    display_name text NOT NULL,
    description text NOT NULL,
    owner_department text CHECK (owner_department IS NULL OR owner_department IN ('TM', 'EM', 'UTM', 'CSD', 'MCD')),
    default_risk_class text NOT NULL DEFAULT 'moderate'
        CHECK (default_risk_class IN ('low', 'moderate', 'high', 'critical')),
    schema_version text NOT NULL DEFAULT '1.0',
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dsu_role_permissions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    power_level text NOT NULL CHECK (power_level IN ('owner', 'ceo', 'manager', 'employee')),
    department_code text CHECK (department_code IS NULL OR department_code IN ('TM', 'EM', 'UTM', 'CSD', 'MCD')),
    domain_id text NOT NULL REFERENCES public.dsu_domains(domain_id) ON DELETE CASCADE,
    can_view boolean NOT NULL DEFAULT true,
    can_edit boolean NOT NULL DEFAULT false,
    can_validate boolean NOT NULL DEFAULT false,
    can_approve boolean NOT NULL DEFAULT false,
    can_publish boolean NOT NULL DEFAULT false,
    can_rollback boolean NOT NULL DEFAULT false,
    can_emergency boolean NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (power_level, department_code, domain_id)
);

CREATE TABLE IF NOT EXISTS public.dsu_signing_keys (
    key_id text PRIMARY KEY,
    algorithm text NOT NULL DEFAULT 'SHA256withECDSA'
        CHECK (algorithm IN ('SHA256withECDSA', 'Ed25519')),
    public_key_pem text NOT NULL,
    status text NOT NULL DEFAULT 'active'
        CHECK (status IN ('active', 'rotating', 'revoked')),
    activated_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz,
    revoked_at timestamptz,
    rotation_note text,
    created_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- 2. Targeting Rules, Bundles, Immutable Version History
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.dsu_targeting_rules (
    rule_id text PRIMARY KEY,
    display_name text NOT NULL,
    description text NOT NULL DEFAULT '',
    platform text NOT NULL DEFAULT 'android' CHECK (platform IN ('android', 'all')),
    min_app_version_code integer NOT NULL DEFAULT 1 CHECK (min_app_version_code >= 1),
    max_app_version_code integer CHECK (max_app_version_code IS NULL OR max_app_version_code >= min_app_version_code),
    min_android_api integer NOT NULL DEFAULT 24 CHECK (min_android_api >= 24),
    cohort_key text,
    rollout_percentage integer NOT NULL DEFAULT 100 CHECK (rollout_percentage BETWEEN 0 AND 100),
    account_statuses text[] NOT NULL DEFAULT ARRAY[]::text[],
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dsu_config_bundles (
    bundle_id text PRIMARY KEY,
    bundle_version integer NOT NULL UNIQUE CHECK (bundle_version >= 1),
    schema_version text NOT NULL DEFAULT '2.0',
    min_app_schema_version text NOT NULL DEFAULT '1.0',
    min_app_version_code integer NOT NULL DEFAULT 100 CHECK (min_app_version_code >= 1),
    max_app_version_code integer CHECK (max_app_version_code IS NULL OR max_app_version_code >= min_app_version_code),
    min_android_api integer NOT NULL DEFAULT 24 CHECK (min_android_api >= 24),
    required_capabilities text[] NOT NULL DEFAULT ARRAY[]::text[],
    optional_capabilities text[] NOT NULL DEFAULT ARRAY[]::text[],
    status text NOT NULL DEFAULT 'draft'
        CHECK (status IN ('draft', 'validated', 'pending_approval', 'scheduled', 'published', 'paused', 'rolled_back', 'archived')),
    risk_class text NOT NULL DEFAULT 'moderate'
        CHECK (risk_class IN ('low', 'moderate', 'high', 'critical')),
    payload_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    payload_raw text,
    integrity_checksum text,
    signature_algorithm text NOT NULL DEFAULT 'NONE'
        CHECK (signature_algorithm IN ('NONE', 'SHA256withECDSA', 'Ed25519')),
    signing_key_id text REFERENCES public.dsu_signing_keys(key_id) ON DELETE SET NULL,
    signature_base64 text,
    rollout_percentage integer NOT NULL DEFAULT 100 CHECK (rollout_percentage BETWEEN 0 AND 100),
    targeting_rule_id text REFERENCES public.dsu_targeting_rules(rule_id) ON DELETE SET NULL,
    parent_bundle_version integer,
    rolled_back_from_version integer,
    change_summary text NOT NULL DEFAULT '',
    change_reason text,
    validation_report jsonb,
    issued_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz,
    scheduled_for timestamptz,
    approved_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    approved_at timestamptz,
    published_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    published_at timestamptz,
    created_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dsu_config_versions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bundle_id text NOT NULL,
    bundle_version integer NOT NULL UNIQUE CHECK (bundle_version >= 1),
    schema_version text NOT NULL,
    min_app_schema_version text NOT NULL,
    min_app_version_code integer NOT NULL DEFAULT 100,
    max_app_version_code integer,
    required_capabilities text[] NOT NULL DEFAULT ARRAY[]::text[],
    payload_json jsonb NOT NULL,
    payload_raw text NOT NULL,
    integrity_checksum text NOT NULL,
    signature_algorithm text NOT NULL DEFAULT 'NONE',
    signing_key_id text,
    signature_base64 text,
    parent_bundle_version integer,
    rolled_back_from_version integer,
    change_summary text NOT NULL DEFAULT '',
    change_reason text,
    risk_class text NOT NULL DEFAULT 'moderate',
    approved_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    published_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    published_at timestamptz NOT NULL DEFAULT now()
);

DROP TRIGGER IF EXISTS trg_dsu_config_versions_immutable ON public.dsu_config_versions;
CREATE TRIGGER trg_dsu_config_versions_immutable
    BEFORE UPDATE OR DELETE ON public.dsu_config_versions
    FOR EACH ROW EXECUTE FUNCTION public.dsu_prevent_mutation();

-- -----------------------------------------------------------------------------
-- 3. Universal Screen, Element, Visibility Rule & Content Asset Registries
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.ui_screen_registry (
    screen_id text PRIMARY KEY,
    route text NOT NULL,
    route_pattern text,
    display_name text NOT NULL,
    description text NOT NULL DEFAULT '',
    domain_id text NOT NULL REFERENCES public.dsu_domains(domain_id) ON DELETE RESTRICT,
    is_remote_page boolean NOT NULL DEFAULT false,
    auth_required boolean NOT NULL DEFAULT true,
    visibility_support text NOT NULL DEFAULT 'configurable'
        CHECK (visibility_support IN ('configurable', 'conditional_only', 'native_only')),
    native_only_reason text,
    min_capability_version text NOT NULL DEFAULT '1.0',
    min_app_version_code integer NOT NULL DEFAULT 100,
    default_visible boolean NOT NULL DEFAULT true,
    schema_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    status text NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'beta', 'deprecated', 'disabled')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.ui_element_registry (
    element_id text PRIMARY KEY,
    screen_id text NOT NULL REFERENCES public.ui_screen_registry(screen_id) ON DELETE CASCADE,
    parent_id text REFERENCES public.ui_element_registry(element_id) ON DELETE SET NULL,
    display_name text NOT NULL,
    description text NOT NULL DEFAULT '',
    category text NOT NULL CHECK (category IN (
        'page', 'section', 'card', 'field', 'button', 'label', 'text', 'icon', 'image',
        'badge', 'counter', 'timer', 'status', 'info_block', 'helper_text', 'tooltip',
        'banner', 'dialog', 'notification', 'overlay', 'empty_state', 'loading_state',
        'error_state', 'success_message', 'warning_message', 'navigation', 'tab', 'list', 'chip'
    )),
    capability_version text NOT NULL DEFAULT '1.0',
    default_visibility text NOT NULL DEFAULT 'visible'
        CHECK (default_visibility IN ('visible', 'hidden')),
    visibility_support text NOT NULL DEFAULT 'configurable'
        CHECK (visibility_support IN ('configurable', 'conditional_only', 'native_only')),
    native_only_reason text,
    default_availability text NOT NULL DEFAULT 'enabled'
        CHECK (default_availability IN ('enabled', 'disabled', 'maintenance', 'limited')),
    content_schema jsonb NOT NULL DEFAULT '{}'::jsonb,
    presentation_schema jsonb NOT NULL DEFAULT '{}'::jsonb,
    conditions_schema jsonb NOT NULL DEFAULT '{}'::jsonb,
    default_content_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    default_order integer NOT NULL DEFAULT 0,
    action_id text REFERENCES public.dynamic_action_registry(capability_id) ON DELETE SET NULL,
    risk_class text NOT NULL DEFAULT 'low' CHECK (risk_class IN ('low', 'moderate', 'high', 'critical')),
    dependencies text[] NOT NULL DEFAULT ARRAY[]::text[],
    audit_metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ui_element_native_reason_chk CHECK (
        visibility_support <> 'native_only' OR char_length(btrim(coalesce(native_only_reason, ''))) > 0
    )
);

CREATE TABLE IF NOT EXISTS public.ui_element_configurations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    element_id text NOT NULL REFERENCES public.ui_element_registry(element_id) ON DELETE CASCADE,
    status text NOT NULL DEFAULT 'published' CHECK (status IN ('draft', 'published')),
    visibility text NOT NULL DEFAULT 'visible' CHECK (visibility IN ('visible', 'hidden', 'conditional')),
    availability text NOT NULL DEFAULT 'enabled' CHECK (availability IN ('enabled', 'disabled', 'maintenance', 'limited')),
    content_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    localized_content_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    presentation_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    display_order integer,
    variant_key text,
    targeting_rule_id text REFERENCES public.dsu_targeting_rules(rule_id) ON DELETE SET NULL,
    fallback_visibility text NOT NULL DEFAULT 'visible' CHECK (fallback_visibility IN ('visible', 'hidden')),
    change_reason text,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (element_id, status)
);

CREATE TABLE IF NOT EXISTS public.ui_visibility_rules (
    rule_id text PRIMARY KEY,
    element_id text NOT NULL REFERENCES public.ui_element_registry(element_id) ON DELETE CASCADE,
    display_name text NOT NULL DEFAULT '',
    priority integer NOT NULL DEFAULT 100,
    match_mode text NOT NULL DEFAULT 'ALL' CHECK (match_mode IN ('ALL', 'ANY')),
    conditions_json jsonb NOT NULL DEFAULT '{"groups":[],"leaves":[]}'::jsonb,
    outcome_visibility text NOT NULL CHECK (outcome_visibility IN ('visible', 'hidden')),
    conflict_policy text NOT NULL DEFAULT 'highest_priority'
        CHECK (conflict_policy IN ('highest_priority', 'deny_wins', 'allow_wins')),
    fallback_visibility text NOT NULL DEFAULT 'visible' CHECK (fallback_visibility IN ('visible', 'hidden')),
    targeting_rule_id text REFERENCES public.dsu_targeting_rules(rule_id) ON DELETE SET NULL,
    is_enabled boolean NOT NULL DEFAULT true,
    status text NOT NULL DEFAULT 'published' CHECK (status IN ('draft', 'published')),
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.ui_content_assets (
    asset_id text PRIMARY KEY,
    display_name text NOT NULL,
    storage_bucket text NOT NULL,
    object_path text NOT NULL,
    public_url text NOT NULL CHECK (public_url ~ '^https://'),
    mime_type text NOT NULL CHECK (mime_type IN ('image/png', 'image/jpeg', 'image/webp', 'image/svg+xml')),
    byte_size integer NOT NULL CHECK (byte_size > 0 AND byte_size <= 5242880),
    width_px integer,
    height_px integer,
    sha256_hash text,
    alt_text text NOT NULL DEFAULT '',
    min_app_version_code integer NOT NULL DEFAULT 100,
    is_approved boolean NOT NULL DEFAULT false,
    status text NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'archived', 'rejected')),
    uploaded_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- 4. Dedicated Timer Manager, Navigation & Remote Page Composition
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.ui_timer_registry (
    timer_id text PRIMARY KEY,
    screen_id text NOT NULL REFERENCES public.ui_screen_registry(screen_id) ON DELETE CASCADE,
    feature_id text NOT NULL,
    display_name text NOT NULL,
    description text NOT NULL DEFAULT '',
    shipped_in_android boolean NOT NULL DEFAULT true,
    backend_expiry_authority text NOT NULL
        CHECK (backend_expiry_authority IN ('server_authoritative', 'client_display', 'hybrid')),
    allow_duration_override boolean NOT NULL DEFAULT false,
    default_duration_seconds integer NOT NULL CHECK (default_duration_seconds >= 0),
    min_duration_seconds integer NOT NULL DEFAULT 0 CHECK (min_duration_seconds >= 0),
    max_duration_seconds integer NOT NULL DEFAULT 86400 CHECK (max_duration_seconds >= min_duration_seconds),
    default_display_format text NOT NULL DEFAULT 'mm:ss'
        CHECK (default_display_format IN ('mm:ss', 'hh:mm:ss', 'seconds', 'compact')),
    default_warning_threshold_seconds integer NOT NULL DEFAULT 30 CHECK (default_warning_threshold_seconds >= 0),
    allowed_expiry_actions text[] NOT NULL DEFAULT ARRAY[]::text[],
    risk_class text NOT NULL DEFAULT 'moderate' CHECK (risk_class IN ('low', 'moderate', 'high', 'critical')),
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ui_timer_payment_authority_chk CHECK (
        timer_id <> 'payment_order_expiry'
        OR (backend_expiry_authority = 'server_authoritative' AND allow_duration_override = false)
    )
);

CREATE TABLE IF NOT EXISTS public.ui_timer_configurations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    timer_id text NOT NULL REFERENCES public.ui_timer_registry(timer_id) ON DELETE CASCADE,
    status text NOT NULL DEFAULT 'published' CHECK (status IN ('draft', 'published')),
    visibility text NOT NULL DEFAULT 'visible' CHECK (visibility IN ('visible', 'hidden', 'conditional')),
    duration_seconds integer CHECK (duration_seconds IS NULL OR duration_seconds >= 0),
    display_format text NOT NULL DEFAULT 'mm:ss'
        CHECK (display_format IN ('mm:ss', 'hh:mm:ss', 'seconds', 'compact')),
    warning_enabled boolean NOT NULL DEFAULT true,
    warning_threshold_seconds integer NOT NULL DEFAULT 30 CHECK (warning_threshold_seconds >= 0),
    warning_message text NOT NULL DEFAULT '',
    expiry_message text NOT NULL DEFAULT '',
    expiry_action_id text REFERENCES public.dynamic_action_registry(capability_id) ON DELETE SET NULL,
    visibility_conditions_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    targeting_rule_id text REFERENCES public.dsu_targeting_rules(rule_id) ON DELETE SET NULL,
    fallback_visible boolean NOT NULL DEFAULT true,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (timer_id, status),
    CONSTRAINT ui_timer_cfg_payment_no_override_chk CHECK (
        timer_id <> 'payment_order_expiry' OR duration_seconds IS NULL
    )
);

CREATE TABLE IF NOT EXISTS public.dsu_navigation_items (
    nav_id text PRIMARY KEY,
    screen_id text NOT NULL REFERENCES public.ui_screen_registry(screen_id) ON DELETE CASCADE,
    nav_surface text NOT NULL CHECK (nav_surface IN ('bottom_bar', 'primary_header', 'profile_menu', 'settings_menu', 'deep_link')),
    route text NOT NULL,
    icon_key text NOT NULL,
    default_label text NOT NULL,
    label_override text,
    display_order integer NOT NULL DEFAULT 0,
    is_visible boolean NOT NULL DEFAULT true,
    availability text NOT NULL DEFAULT 'enabled' CHECK (availability IN ('enabled', 'disabled', 'maintenance', 'limited')),
    auth_required boolean NOT NULL DEFAULT true,
    min_app_version_code integer NOT NULL DEFAULT 100,
    fallback_route text,
    deep_link_pattern text,
    targeting_rule_id text REFERENCES public.dsu_targeting_rules(rule_id) ON DELETE SET NULL,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.ui_page_definitions (
    page_id text PRIMARY KEY,
    schema_version text NOT NULL DEFAULT '1.0',
    capability_version text NOT NULL DEFAULT '1.0',
    route text NOT NULL UNIQUE,
    title text NOT NULL,
    access_policy_ref text NOT NULL DEFAULT 'authenticated',
    component_tree_json jsonb NOT NULL DEFAULT '[]'::jsonb,
    data_bindings_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    visibility_rules_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    fallback_policy text NOT NULL DEFAULT 'hide_invalid_blocks'
        CHECK (fallback_policy IN ('hide_invalid_blocks', 'show_fallback_message', 'redirect_home')),
    owner_domain text NOT NULL REFERENCES public.dsu_domains(domain_id) ON DELETE RESTRICT,
    min_app_version_code integer NOT NULL DEFAULT 100,
    status text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft', 'validated', 'published', 'disabled', 'archived')),
    version integer NOT NULL DEFAULT 1,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    published_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- 5. Enriched Feature Definitions, Security Policies, Emergency Controls
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.dsu_feature_definitions (
    feature_id text PRIMARY KEY,
    domain_id text NOT NULL REFERENCES public.dsu_domains(domain_id) ON DELETE RESTRICT,
    display_name text NOT NULL,
    description text NOT NULL DEFAULT '',
    owner_department text CHECK (owner_department IS NULL OR owner_department IN ('TM', 'EM', 'UTM', 'CSD', 'MCD')),
    state text NOT NULL DEFAULT 'enabled'
        CHECK (state IN ('draft', 'disabled', 'enabled', 'limited', 'maintenance', 'deprecated', 'blocked')),
    risk_class text NOT NULL DEFAULT 'moderate'
        CHECK (risk_class IN ('low', 'moderate', 'high', 'critical')),
    min_app_version_code integer NOT NULL DEFAULT 100,
    dependencies text[] NOT NULL DEFAULT ARRAY[]::text[],
    config_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    kill_switch_reason text,
    kill_switch_expires_at timestamptz,
    linked_legacy_flag_key text REFERENCES public.dynamic_feature_flags(flag_key) ON DELETE SET NULL,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dsu_feature_assignments (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    feature_id text NOT NULL REFERENCES public.dsu_feature_definitions(feature_id) ON DELETE CASCADE,
    targeting_rule_id text NOT NULL REFERENCES public.dsu_targeting_rules(rule_id) ON DELETE CASCADE,
    state text NOT NULL CHECK (state IN ('disabled', 'enabled', 'limited', 'maintenance', 'blocked')),
    starts_at timestamptz,
    ends_at timestamptz,
    is_active boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (feature_id, targeting_rule_id)
);

CREATE TABLE IF NOT EXISTS public.dsu_security_policies (
    policy_id text PRIMARY KEY,
    domain_id text NOT NULL REFERENCES public.dsu_domains(domain_id) ON DELETE RESTRICT,
    display_name text NOT NULL,
    risk_class text NOT NULL DEFAULT 'high' CHECK (risk_class IN ('moderate', 'high', 'critical')),
    revision integer NOT NULL DEFAULT 1 CHECK (revision >= 1),
    policy_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    fail_closed_on_expiry boolean NOT NULL DEFAULT false,
    issued_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz,
    status text NOT NULL DEFAULT 'published' CHECK (status IN ('draft', 'published', 'revoked')),
    checksum_sha256 text,
    signing_key_id text REFERENCES public.dsu_signing_keys(key_id) ON DELETE SET NULL,
    signature_base64 text,
    updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dsu_emergency_controls (
    control_id text PRIMARY KEY,
    control_type text NOT NULL CHECK (control_type IN (
        'global_maintenance', 'domain_maintenance', 'feature_kill_switch',
        'suspend_deposits', 'suspend_withdrawals', 'suspend_registrations',
        'restrict_app_version', 'security_lockdown', 'emergency_banner'
    )),
    scope_type text NOT NULL DEFAULT 'global' CHECK (scope_type IN ('global', 'domain', 'feature', 'app_version', 'cohort')),
    scope_id text NOT NULL DEFAULT '*',
    is_active boolean NOT NULL DEFAULT false,
    title text NOT NULL DEFAULT '',
    message text NOT NULL DEFAULT '',
    reason text NOT NULL DEFAULT '',
    rollback_bundle_version integer,
    starts_at timestamptz,
    expires_at timestamptz,
    activated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    deactivated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- 6. Governance: Publish Events, Preview Sessions, Immutable Audit & Sync Status
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.dsu_publish_events (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    bundle_id text,
    bundle_version integer,
    event_type text NOT NULL CHECK (event_type IN (
        'draft_created', 'validated', 'approval_requested', 'approved',
        'rejected', 'scheduled', 'published', 'paused', 'resumed', 'rolled_back', 'signed'
    )),
    scope text NOT NULL DEFAULT 'bundle',
    actor_user_id uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    approver_user_id uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    outcome text NOT NULL CHECK (outcome IN ('ok', 'blocked', 'failed')),
    summary text NOT NULL DEFAULT '',
    details_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.ui_preview_sessions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_user_id uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    bundle_version integer,
    screen_id text,
    app_version_code integer NOT NULL DEFAULT 100,
    window_class text NOT NULL DEFAULT 'compact' CHECK (window_class IN ('compact', 'medium', 'expanded')),
    context_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    validation_output_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.dsu_audit_events (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_user_id uuid REFERENCES auth.users(id) ON DELETE SET NULL,
    actor_role text,
    action text NOT NULL,
    domain_id text,
    resource_type text NOT NULL,
    resource_id text NOT NULL,
    risk_class text NOT NULL DEFAULT 'moderate' CHECK (risk_class IN ('low', 'moderate', 'high', 'critical')),
    before_json jsonb,
    after_json jsonb,
    reason text,
    outcome text NOT NULL DEFAULT 'ok' CHECK (outcome IN ('ok', 'denied', 'failed')),
    created_at timestamptz NOT NULL DEFAULT now()
);

DROP TRIGGER IF EXISTS trg_dsu_audit_events_immutable ON public.dsu_audit_events;
CREATE TRIGGER trg_dsu_audit_events_immutable
    BEFORE UPDATE OR DELETE ON public.dsu_audit_events
    FOR EACH ROW EXECUTE FUNCTION public.dsu_prevent_mutation();

CREATE TABLE IF NOT EXISTS public.dsu_client_sync_status (
    client_install_hash text PRIMARY KEY CHECK (client_install_hash ~ '^[0-9a-f]{32,64}$'),
    app_version_code integer NOT NULL CHECK (app_version_code >= 1),
    app_version_name text NOT NULL DEFAULT '1.0.0',
    android_api integer NOT NULL DEFAULT 24 CHECK (android_api >= 21),
    schema_version text NOT NULL DEFAULT '2.0',
    applied_bundle_version integer NOT NULL DEFAULT 0 CHECK (applied_bundle_version >= 0),
    previous_bundle_version integer CHECK (previous_bundle_version IS NULL OR previous_bundle_version >= 0),
    sync_status text NOT NULL CHECK (sync_status IN ('applied', 'cached_lkg', 'rejected', 'failed', 'offline')),
    signature_status text NOT NULL DEFAULT 'none' CHECK (signature_status IN (
        'signature_verified', 'checksum_verified', 'legacy_unsigned', 'rejected', 'none'
    )),
    error_code text CHECK (error_code IS NULL OR char_length(error_code) <= 64),
    last_sync_at timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- 7. Indexes for Fast Reads, Governance & Telemetry Queries
-- -----------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_ui_elements_screen ON public.ui_element_registry (screen_id, default_order);
CREATE INDEX IF NOT EXISTS idx_ui_element_cfgs_status ON public.ui_element_configurations (status, element_id);
CREATE INDEX IF NOT EXISTS idx_ui_vis_rules_element ON public.ui_visibility_rules (element_id, priority) WHERE is_enabled = true;
CREATE INDEX IF NOT EXISTS idx_ui_timer_cfgs_status ON public.ui_timer_configurations (status, timer_id);
CREATE INDEX IF NOT EXISTS idx_dsu_nav_surface_order ON public.dsu_navigation_items (nav_surface, display_order);
CREATE INDEX IF NOT EXISTS idx_dsu_bundles_status_ver ON public.dsu_config_bundles (status, bundle_version DESC);
CREATE INDEX IF NOT EXISTS idx_dsu_audit_domain_created ON public.dsu_audit_events (domain_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_dsu_audit_actor_created ON public.dsu_audit_events (actor_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_dsu_publish_events_created ON public.dsu_publish_events (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_dsu_client_sync_ver ON public.dsu_client_sync_status (applied_bundle_version, app_version_code);
CREATE INDEX IF NOT EXISTS idx_dsu_emergency_active ON public.dsu_emergency_controls (is_active, control_type);

-- -----------------------------------------------------------------------------
-- 8. Row Level Security & Strict Least-Privilege Grants
-- -----------------------------------------------------------------------------
ALTER TABLE public.dsu_domains ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_role_permissions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_signing_keys ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_targeting_rules ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_config_bundles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_config_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_screen_registry ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_element_registry ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_element_configurations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_visibility_rules ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_content_assets ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_timer_registry ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_timer_configurations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_navigation_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_page_definitions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_feature_definitions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_feature_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_security_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_emergency_controls ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_publish_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_preview_sessions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_audit_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dsu_client_sync_status ENABLE ROW LEVEL SECURITY;

-- Revoke ALL direct mutations from PUBLIC, anon, authenticated (writes go strictly through audited RPCs)
DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'dsu_domains', 'dsu_role_permissions', 'dsu_signing_keys', 'dsu_targeting_rules',
        'dsu_config_bundles', 'dsu_config_versions', 'ui_screen_registry', 'ui_element_registry',
        'ui_element_configurations', 'ui_visibility_rules', 'ui_content_assets',
        'ui_timer_registry', 'ui_timer_configurations', 'dsu_navigation_items',
        'ui_page_definitions', 'dsu_feature_definitions', 'dsu_feature_assignments',
        'dsu_security_policies', 'dsu_emergency_controls', 'dsu_publish_events',
        'ui_preview_sessions', 'dsu_audit_events', 'dsu_client_sync_status'
    ] LOOP
        EXECUTE format('REVOKE ALL ON TABLE public.%I FROM PUBLIC, anon, authenticated', t);
        EXECUTE format('GRANT SELECT ON TABLE public.%I TO authenticated', t);
        EXECUTE format('GRANT ALL ON TABLE public.%I TO service_role', t);
    END LOOP;
END;
$$;

-- Safe anon read strictly on published client-visible Realtime trigger tables (zero drafts/audit/keys)
GRANT SELECT ON TABLE
    public.dsu_config_bundles,
    public.dsu_emergency_controls,
    public.dsu_security_policies,
    public.dsu_feature_definitions,
    public.ui_element_configurations,
    public.ui_timer_configurations,
    public.dsu_navigation_items
TO anon;

-- Policies
DROP POLICY IF EXISTS dsu_domains_read ON public.dsu_domains;
CREATE POLICY dsu_domains_read ON public.dsu_domains FOR SELECT TO authenticated USING (public.is_console_staff());

DROP POLICY IF EXISTS dsu_role_perms_read ON public.dsu_role_permissions;
CREATE POLICY dsu_role_perms_read ON public.dsu_role_permissions FOR SELECT TO authenticated USING (public.is_console_staff());

DROP POLICY IF EXISTS dsu_signing_keys_staff_read ON public.dsu_signing_keys;
CREATE POLICY dsu_signing_keys_staff_read ON public.dsu_signing_keys FOR SELECT TO authenticated USING (public.is_console_staff());

DROP POLICY IF EXISTS dsu_targeting_staff_read ON public.dsu_targeting_rules;
CREATE POLICY dsu_targeting_staff_read ON public.dsu_targeting_rules FOR SELECT TO authenticated USING (public.is_console_staff());

DROP POLICY IF EXISTS dsu_bundles_read ON public.dsu_config_bundles;
CREATE POLICY dsu_bundles_read ON public.dsu_config_bundles FOR SELECT TO anon, authenticated
    USING (status = 'published' OR public.is_console_staff());

DROP POLICY IF EXISTS dsu_versions_staff_read ON public.dsu_config_versions;
CREATE POLICY dsu_versions_staff_read ON public.dsu_config_versions FOR SELECT TO authenticated
    USING (public.is_console_staff());

DROP POLICY IF EXISTS ui_screens_read ON public.ui_screen_registry;
CREATE POLICY ui_screens_read ON public.ui_screen_registry FOR SELECT TO authenticated USING (public.is_console_staff());

DROP POLICY IF EXISTS ui_elements_read ON public.ui_element_registry;
CREATE POLICY ui_elements_read ON public.ui_element_registry FOR SELECT TO authenticated USING (public.is_console_staff());

DROP POLICY IF EXISTS ui_element_cfgs_read ON public.ui_element_configurations;
CREATE POLICY ui_element_cfgs_read ON public.ui_element_configurations FOR SELECT TO anon, authenticated
    USING (status = 'published' OR public.is_console_staff());

DROP POLICY IF EXISTS ui_vis_rules_read ON public.ui_visibility_rules;
CREATE POLICY ui_vis_rules_read ON public.ui_visibility_rules FOR SELECT TO authenticated
    USING (status = 'published' OR public.is_console_staff());

DROP POLICY IF EXISTS ui_assets_read ON public.ui_content_assets;
CREATE POLICY ui_assets_read ON public.ui_content_assets FOR SELECT TO authenticated
    USING ((is_approved = true AND status = 'active') OR public.is_console_staff());

DROP POLICY IF EXISTS ui_timers_read ON public.ui_timer_registry;
CREATE POLICY ui_timers_read ON public.ui_timer_registry FOR SELECT TO authenticated USING (public.is_console_staff());

DROP POLICY IF EXISTS ui_timer_cfgs_read ON public.ui_timer_configurations;
CREATE POLICY ui_timer_cfgs_read ON public.ui_timer_configurations FOR SELECT TO anon, authenticated
    USING (status = 'published' OR public.is_console_staff());

DROP POLICY IF EXISTS dsu_nav_read ON public.dsu_navigation_items;
CREATE POLICY dsu_nav_read ON public.dsu_navigation_items FOR SELECT TO anon, authenticated USING (true);

DROP POLICY IF EXISTS ui_pages_read ON public.ui_page_definitions;
CREATE POLICY ui_pages_read ON public.ui_page_definitions FOR SELECT TO authenticated
    USING (status = 'published' OR public.is_console_staff());

DROP POLICY IF EXISTS dsu_features_read ON public.dsu_feature_definitions;
CREATE POLICY dsu_features_read ON public.dsu_feature_definitions FOR SELECT TO anon, authenticated USING (true);

DROP POLICY IF EXISTS dsu_feature_assign_read ON public.dsu_feature_assignments;
CREATE POLICY dsu_feature_assign_read ON public.dsu_feature_assignments FOR SELECT TO authenticated
    USING (public.is_console_staff());

DROP POLICY IF EXISTS dsu_sec_policies_read ON public.dsu_security_policies;
CREATE POLICY dsu_sec_policies_read ON public.dsu_security_policies FOR SELECT TO anon, authenticated
    USING (status = 'published' OR public.is_console_staff());

DROP POLICY IF EXISTS dsu_emergency_read ON public.dsu_emergency_controls;
CREATE POLICY dsu_emergency_read ON public.dsu_emergency_controls FOR SELECT TO anon, authenticated USING (true);

DROP POLICY IF EXISTS dsu_publish_events_staff_read ON public.dsu_publish_events;
CREATE POLICY dsu_publish_events_staff_read ON public.dsu_publish_events FOR SELECT TO authenticated
    USING (public.is_console_staff());

DROP POLICY IF EXISTS ui_preview_staff_read ON public.ui_preview_sessions;
CREATE POLICY ui_preview_staff_read ON public.ui_preview_sessions FOR SELECT TO authenticated
    USING (public.is_console_staff());

DROP POLICY IF EXISTS dsu_audit_staff_read ON public.dsu_audit_events;
CREATE POLICY dsu_audit_staff_read ON public.dsu_audit_events FOR SELECT TO authenticated
    USING (public.is_console_staff());

DROP POLICY IF EXISTS dsu_client_sync_staff_read ON public.dsu_client_sync_status;
CREATE POLICY dsu_client_sync_staff_read ON public.dsu_client_sync_status FOR SELECT TO authenticated
    USING (public.is_console_staff());

-- -----------------------------------------------------------------------------
-- 9. RBAC Permission Helper & Immutable Audit Writer
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.dsu_has_permission(p_domain_id text, p_action text)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.console_staff s
        LEFT JOIN public.dsu_role_permissions rp
          ON rp.power_level = s.power_level
         AND rp.department_code IS NOT DISTINCT FROM s.department_code
         AND rp.domain_id = p_domain_id
        WHERE s.user_id = (select auth.uid())
          AND s.status = 'active'
          AND (
              s.power_level IN ('owner', 'ceo')
              OR (
                  rp.id IS NOT NULL AND CASE p_action
                      WHEN 'view' THEN rp.can_view
                      WHEN 'edit' THEN rp.can_edit
                      WHEN 'validate' THEN rp.can_validate
                      WHEN 'approve' THEN rp.can_approve
                      WHEN 'publish' THEN rp.can_publish
                      WHEN 'rollback' THEN rp.can_rollback
                      WHEN 'emergency' THEN rp.can_emergency
                      ELSE false
                  END
              )
          )
    );
$$;

REVOKE ALL ON FUNCTION public.dsu_has_permission(text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.dsu_has_permission(text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.dsu_write_audit(
    p_action text,
    p_domain_id text,
    p_resource_type text,
    p_resource_id text,
    p_risk_class text DEFAULT 'moderate',
    p_before jsonb DEFAULT NULL,
    p_after jsonb DEFAULT NULL,
    p_reason text DEFAULT NULL,
    p_outcome text DEFAULT 'ok'
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_role text;
BEGIN
    SELECT concat_ws(':', s.power_level, coalesce(s.department_code, 'EXEC'))
      INTO v_role
      FROM public.console_staff s
     WHERE s.user_id = v_uid
     LIMIT 1;

    INSERT INTO public.dsu_audit_events (
        actor_user_id, actor_role, action, domain_id, resource_type,
        resource_id, risk_class, before_json, after_json, reason, outcome
    ) VALUES (
        v_uid, coalesce(v_role, 'system'), p_action, p_domain_id, p_resource_type,
        p_resource_id, coalesce(p_risk_class, 'moderate'), p_before, p_after, p_reason, p_outcome
    );
END;
$$;

REVOKE ALL ON FUNCTION public.dsu_write_audit(text, text, text, text, text, jsonb, jsonb, text, text) FROM PUBLIC, anon, authenticated;

-- -----------------------------------------------------------------------------
-- 10. Seed Domains, RBAC Matrix, Targeting Rules, Screens, Elements, Timers,
--     Navigation, Features, Security Policies & Emergency Controls
-- -----------------------------------------------------------------------------
INSERT INTO public.dsu_domains (domain_id, display_name, description, owner_department, default_risk_class)
VALUES
    ('app_shell', 'App Shell & Global UI', 'Top bar, global overlays, feedback states, theme tokens.', 'MCD', 'moderate'),
    ('ui_screens', 'UI Screens & Elements', 'Universal screen, section, card, and field controls.', 'MCD', 'moderate'),
    ('navigation', 'Navigation & Deep Links', 'Bottom nav tabs, header shortcuts, deep-link routing.', 'MCD', 'moderate'),
    ('features', 'Features & Modules', 'Feature flags, rollout cohorts, module lifecycle.', 'CSD', 'moderate'),
    ('workflows', 'Workflows & Actions', 'Declarative workflows and allowlisted action registry.', 'CSD', 'high'),
    ('games_tournaments', 'Games & Tournaments', 'Tournament cards, modes, scoring displays, schedules.', 'TM', 'high'),
    ('wallet_economy', 'Wallet & Economy', 'Balance display, deposit/withdrawal entry points & limits copy.', 'EM', 'critical'),
    ('hspvrs_payments', 'H-SPVRS Payments', 'Manual UPI payment screen, QR, receipts, review status.', 'EM', 'critical'),
    ('auth_identity', 'Auth & Identity', 'Login options, OTP resend timer, onboarding field copy.', 'CSD', 'critical'),
    ('teams_players', 'Teams & Players', 'Team creation, invites, join requests, profile fields.', 'UTM', 'moderate'),
    ('support_friday', 'Support & Friday', 'Support categories, Friday assistant config & starters.', 'CSD', 'low'),
    ('notifications_reminders', 'Notifications & Reminders', 'Notification badges, categories, reminder guidance.', 'MCD', 'low'),
    ('legal_compliance', 'Legal & Compliance', 'Terms of Service, Privacy Policy, consent notices.', 'MCD', 'high'),
    ('security_policies', 'Security Policies', 'Remote rate-limit hints, min version, risk policies.', 'CSD', 'critical'),
    ('device_offline', 'Device & Offline', 'Cache retention, sync intervals, offline fallback copy.', 'CSD', 'moderate'),
    ('backend_api', 'Backend & API', 'Endpoint compatibility metadata, retry/backoff bounds.', 'CSD', 'high'),
    ('emergency', 'Emergency Controls', 'Maintenance mode, kill switches, incident lockdown.', 'CSD', 'critical')
ON CONFLICT (domain_id) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    owner_department = EXCLUDED.owner_department,
    default_risk_class = EXCLUDED.default_risk_class;

-- Default least-privilege RBAC matrix for department managers & employees (owner/ceo inherit full governance in dsu_has_permission)
INSERT INTO public.dsu_role_permissions (power_level, department_code, domain_id, can_view, can_edit, can_validate, can_approve, can_publish, can_rollback, can_emergency)
VALUES
    ('manager', 'MCD', 'app_shell', true, true, true, false, true, true, false),
    ('manager', 'MCD', 'ui_screens', true, true, true, false, true, true, false),
    ('manager', 'MCD', 'navigation', true, true, true, false, true, true, false),
    ('manager', 'MCD', 'legal_compliance', true, true, true, true, true, true, false),
    ('manager', 'MCD', 'notifications_reminders', true, true, true, false, true, true, false),
    ('employee', 'MCD', 'ui_screens', true, true, true, false, false, false, false),
    ('employee', 'MCD', 'legal_compliance', true, true, true, false, false, false, false),
    ('manager', 'CSD', 'features', true, true, true, true, true, true, true),
    ('manager', 'CSD', 'workflows', true, true, true, true, true, true, false),
    ('manager', 'CSD', 'support_friday', true, true, true, true, true, true, false),
    ('manager', 'CSD', 'security_policies', true, true, true, false, false, false, true),
    ('manager', 'CSD', 'device_offline', true, true, true, false, true, true, false),
    ('manager', 'CSD', 'backend_api', true, true, true, false, false, false, false),
    ('manager', 'CSD', 'emergency', true, true, true, false, false, false, true),
    ('employee', 'CSD', 'support_friday', true, true, true, false, false, false, false),
    ('manager', 'TM', 'games_tournaments', true, true, true, false, true, true, false),
    ('employee', 'TM', 'games_tournaments', true, true, true, false, false, false, false),
    ('manager', 'EM', 'wallet_economy', true, true, true, false, false, false, false),
    ('manager', 'EM', 'hspvrs_payments', true, true, true, false, false, false, false),
    ('manager', 'UTM', 'teams_players', true, true, true, false, true, true, false),
    ('employee', 'UTM', 'teams_players', true, true, true, false, false, false, false)
ON CONFLICT (power_level, department_code, domain_id) DO NOTHING;

INSERT INTO public.dsu_targeting_rules (rule_id, display_name, description, platform, min_app_version_code, min_android_api, rollout_percentage)
VALUES
    ('global_all', 'All Compatible Android Clients', 'Applies to all compatible Hyper eSports Android clients.', 'android', 100, 24, 100)
ON CONFLICT (rule_id) DO NOTHING;

-- Universal Screen Registry (exact mapping to real HyperRoutes + global surfaces)
INSERT INTO public.ui_screen_registry (screen_id, route, route_pattern, display_name, description, domain_id, is_remote_page, auth_required, visibility_support, native_only_reason, default_visible)
VALUES
    ('global_shell', 'global_shell', NULL, 'Global App Shell', 'Primary top bar, bottom navigation bar, maintenance banner, and global feedback overlays.', 'app_shell', false, false, 'conditional_only', NULL, true),
    ('auth', 'auth', NULL, 'Authentication', 'Email OTP & Google Sign-In welcome and verification screens.', 'auth_identity', false, false, 'native_only', 'Entry screen required for user sign-in; hiding breaks authentication.', true),
    ('onboarding', 'onboarding', NULL, 'Player Onboarding', 'Two-step personal and Free Fire profile setup flow.', 'auth_identity', false, true, 'native_only', 'Required by backend account completeness rules before playing.', true),
    ('home', 'home', NULL, 'Home Feed', 'Upcoming open tournaments feed with quick mode filters.', 'games_tournaments', false, true, 'configurable', NULL, true),
    ('search', 'search', NULL, 'Tournament Search', 'Embedded live tournament search and multi-filter sheet inside Home.', 'games_tournaments', false, true, 'configurable', NULL, true),
    ('matches', 'matches', NULL, 'My Matches', 'Joined upcoming, ongoing, and completed matches with room details.', 'games_tournaments', false, true, 'configurable', NULL, true),
    ('tournament_details', 'tournament_details', 'tournament_details/{tournamentId}', 'Tournament Details', 'Overview, Prize Distribution, Slots, Rules, and protected Room Credentials.', 'games_tournaments', false, true, 'configurable', NULL, true),
    ('wallet', 'wallet', NULL, 'Wallet & Ledger', 'Balance summary, Add Funds, Withdraw, Payment Orders, and transaction history.', 'wallet_economy', false, true, 'configurable', NULL, true),
    ('payment_order', 'payment_order', NULL, 'H-SPVRS Payment Order', 'Server-timed manual UPI QR payment order and gallery receipt submission.', 'hspvrs_payments', false, true, 'configurable', NULL, true),
    ('transaction_details', 'transaction_details', 'transaction_details/{orderId}', 'Transaction / Order Details', 'Detailed status, evidence verification summary, and rejection reason.', 'hspvrs_payments', false, true, 'configurable', NULL, true),
    ('share_receipt_sheet', 'share_receipt_sheet', NULL, 'Sharesheet Receipt Receiver', 'Modal receiver sheet for Android ACTION_SEND payment evidence.', 'hspvrs_payments', false, true, 'native_only', 'Bound to Android Intent ACTION_SEND contract and H-SPVRS pipeline.', true),
    ('evidence_processing_overlay', 'evidence_processing_overlay', NULL, 'Receipt Processing Overlay', 'Non-dismissible OCR & verification progress overlay.', 'hspvrs_payments', false, true, 'native_only', 'Critical anti-tamper guard during active receipt preprocessing.', true),
    ('leaderboard', 'leaderboard', NULL, 'Overall Leaderboard', 'Top 100 player standings ranked by backend-authoritative scoring.', 'games_tournaments', false, true, 'configurable', NULL, true),
    ('profile', 'profile', NULL, 'Player Profile', 'Player identity card, shortcuts to Team, Wallet, Settings, Support, and Legal.', 'teams_players', false, true, 'configurable', NULL, true),
    ('player_details', 'player_details', NULL, 'Edit Player Details', 'Legal name, username, IGN, and Free Fire UID editor.', 'teams_players', false, true, 'configurable', NULL, true),
    ('teams', 'teams', NULL, 'Browse Teams', 'Public teams directory, team code search, and invitations sheet.', 'teams_players', false, true, 'configurable', NULL, true),
    ('create_team', 'create_team', NULL, 'Create Team', 'Squad creation form and initial invite flow.', 'teams_players', false, true, 'configurable', NULL, true),
    ('team_details', 'team_details', 'team_details/{teamId}', 'Team Details', 'Public team roster, join request, and invitation acceptance.', 'teams_players', false, true, 'configurable', NULL, true),
    ('my_team', 'my_team', NULL, 'My Team Dashboard', 'Member management, invitations, join requests, and leadership transfer.', 'teams_players', false, true, 'configurable', NULL, true),
    ('team_settings', 'team_settings', NULL, 'Team Settings', 'Team info editor, invitations, leave team, and disband team controls.', 'teams_players', false, true, 'configurable', NULL, true),
    ('notifications', 'notifications', NULL, 'Notifications Center', 'In-app notification feed with mark-read controls.', 'notifications_reminders', false, true, 'configurable', NULL, true),
    ('settings', 'settings', NULL, 'Settings', 'Appearance mode, notification preferences, security prefs, logout, and account deletion.', 'app_shell', false, true, 'configurable', NULL, true),
    ('support', 'support', NULL, 'Support Hub', 'Legacy support route wired to Friday Support Assistant.', 'support_friday', false, true, 'configurable', NULL, true),
    ('ai_support_chat', 'ai_support_chat', NULL, 'Friday Support Assistant', 'Hybrid keyword/KB support assistant with DSU block renderer.', 'support_friday', false, true, 'configurable', NULL, true),
    ('terms', 'terms', NULL, 'Terms of Service', 'Versioned legal document delivered from Supabase legal_pages.', 'legal_compliance', false, false, 'conditional_only', NULL, true),
    ('privacy', 'privacy', NULL, 'Privacy Policy', 'Versioned legal document delivered from Supabase legal_pages.', 'legal_compliance', false, false, 'conditional_only', NULL, true),
    ('dynamic_page', 'dsu_page/{pageId}', 'dsu_page/{pageId}', 'Dynamic Remote Page Host', 'Generic shipped Compose renderer for AMC-defined remote pages.', 'ui_screens', true, true, 'configurable', NULL, true)
ON CONFLICT (screen_id) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    domain_id = EXCLUDED.domain_id,
    route = EXCLUDED.route,
    visibility_support = EXCLUDED.visibility_support,
    native_only_reason = EXCLUDED.native_only_reason;

-- Universal Element Registry (real mapped elements with stable machine IDs)
INSERT INTO public.ui_element_registry (
    element_id, screen_id, display_name, description, category, default_visibility, visibility_support, native_only_reason, default_availability, default_content_json, default_order, risk_class, action_id
) VALUES
    -- Global Shell & Navigation
    ('global.maintenance_banner', 'global_shell', 'Global Maintenance Banner', 'Emergency or scheduled maintenance notice shown at top of app shell.', 'banner', 'hidden', 'configurable', NULL, 'enabled', '{"title":"Maintenance Notice","text":""}'::jsonb, 1, 'high', NULL),
    ('global.top_bar.profile_button', 'global_shell', 'Header Profile Button', 'Circular profile shortcut on primary screens.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"content_description":"Profile"}'::jsonb, 1, 'low', NULL),
    ('global.top_bar.search_button', 'global_shell', 'Header Search Button', 'Search shortcut on Home screen header.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"content_description":"Search tournaments"}'::jsonb, 2, 'low', 'search_matches'),
    ('global.top_bar.notifications_button', 'global_shell', 'Header Notifications Button', 'Notifications shortcut with unread indicator dot.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"content_description":"Notifications"}'::jsonb, 3, 'low', NULL),
    ('global.bottom_nav', 'global_shell', 'Bottom Navigation Bar', 'Primary 4-tab navigation surface.', 'navigation', 'visible', 'conditional_only', NULL, 'enabled', '{}'::jsonb, 10, 'high', NULL),

    -- Home Screen
    ('home.title', 'home', 'Home Header Title', 'Primary screen title text.', 'label', 'visible', 'configurable', NULL, 'enabled', '{"text":"Hyper eSports"}'::jsonb, 1, 'low', NULL),
    ('home.announcement_banner', 'home', 'Home Announcement Banner', 'Optional remote banner above the tournament feed.', 'banner', 'hidden', 'configurable', NULL, 'enabled', '{"title":"","text":""}'::jsonb, 2, 'low', NULL),
    ('home.filter_strip', 'home', 'Home Quick Filter Strip', 'Horizontal chips (All, BR SOLO, BR DUO, BR SQUAD, CS, LW).', 'chip', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 3, 'low', NULL),
    ('home.tournament_feed', 'home', 'Home Tournament Feed', 'Upcoming open tournament cards list.', 'list', 'visible', 'conditional_only', NULL, 'enabled', '{}'::jsonb, 4, 'moderate', 'search_matches'),
    ('home.empty_state', 'home', 'Home Empty State', 'Displayed when no upcoming open matches match filter.', 'empty_state', 'visible', 'configurable', NULL, 'enabled', '{"title":"No Open Matches","description":"No published upcoming tournaments are available right now."}'::jsonb, 5, 'low', NULL),

    -- Reusable Tournament Card (field-level controls matching Supplementary PRD §5.2)
    ('tournament_card.game_icon', 'home', 'Card Game Icon / Thumbnail', 'Square game artwork thumbnail.', 'image', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 1, 'low', NULL),
    ('tournament_card.featured_badge', 'home', 'Card Featured / Live Badge', 'Corner TOP or LIVE pill badge on thumbnail.', 'badge', 'visible', 'configurable', NULL, 'enabled', '{"live_label":"LIVE","top_label":"TOP"}'::jsonb, 2, 'low', NULL),
    ('tournament_card.schedule_pill', 'home', 'Card Date & Time Pill', 'Compact schedule pill below thumbnail.', 'label', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 3, 'low', NULL),
    ('tournament_card.title', 'home', 'Card Mode/Format Title', 'Bold uppercase short title (e.g. BR SQUAD).', 'label', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 4, 'low', NULL),
    ('tournament_card.tagline', 'home', 'Card Subtitle Tagline', 'Short descriptor below title.', 'text', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 5, 'low', NULL),
    ('tournament_card.mode_pill', 'home', 'Card Match Type Pill', 'BR / CS / LW capsule tag.', 'badge', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 6, 'low', NULL),
    ('tournament_card.format_pill', 'home', 'Card Format Pill', 'SOLO / DUO / SQUAD / 2V2 capsule tag.', 'badge', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 7, 'low', NULL),
    ('tournament_card.map_pill', 'home', 'Card Map Pill', 'Map name capsule tag.', 'badge', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 8, 'low', NULL),
    ('tournament_card.prize_pool', 'home', 'Card Prize Pool Row', 'Prize pool label and INR amount.', 'field', 'visible', 'configurable', NULL, 'enabled', '{"label":"PRIZE POOL"}'::jsonb, 9, 'low', NULL),
    ('tournament_card.slots_progress', 'home', 'Card Slots Progress & Count', 'Filled/total slot bar and numeric ratio.', 'counter', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 10, 'low', NULL),
    ('tournament_card.join_button', 'home', 'Card Join / View CTA Button', 'Bottom-right primary action button on tournament card.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"join_suffix":"JOIN","joined_label":"JOINED","view_label":"VIEW","full_label":"FULL","closed_label":"CLOSED"}'::jsonb, 11, 'high', 'join_tournament'),

    -- Matches Screen
    ('matches.title', 'matches', 'My Matches Title', 'Header title text.', 'label', 'visible', 'configurable', NULL, 'enabled', '{"text":"My Matches"}'::jsonb, 1, 'low', NULL),
    ('matches.filter_strip', 'matches', 'Matches Filter Chips', 'Upcoming / Ongoing / Completed chips.', 'chip', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 2, 'low', NULL),
    ('matches.room_credentials_section', 'matches', 'Room Credentials Boxes', 'Room ID and Password display once authorized by backend.', 'section', 'visible', 'conditional_only', NULL, 'enabled', '{}'::jsonb, 3, 'critical', NULL),
    ('matches.countdown_label', 'matches', 'Match Starting Countdown', 'Countdown label when credentials are not yet released.', 'timer', 'visible', 'configurable', NULL, 'enabled', '{"label":"MATCH STARTING IN"}'::jsonb, 4, 'low', NULL),
    ('matches.completed_stats_grid', 'matches', 'Completed Match Stats Grid', 'Rank, Kills, Score, Prize 4-cell footer.', 'section', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 5, 'low', NULL),
    ('matches.empty_state', 'matches', 'Matches Empty State', 'Displayed when player has no matches in selected tab.', 'empty_state', 'visible', 'configurable', NULL, 'enabled', '{"title":"No Matches Yet","description":"Join an upcoming tournament to see it here."}'::jsonb, 6, 'low', NULL),

    -- Tournament Details
    ('tournament_details.prize_tab', 'tournament_details', 'Prize Distribution Tab', 'Prize breakdown tab inside Tournament Details.', 'tab', 'visible', 'configurable', NULL, 'enabled', '{"label":"Prize"}'::jsonb, 1, 'low', NULL),
    ('tournament_details.players_tab', 'tournament_details', 'Players / Slots Tab', 'Registered players/slots tab.', 'tab', 'visible', 'configurable', NULL, 'enabled', '{"label":"Slots"}'::jsonb, 2, 'low', NULL),
    ('tournament_details.rules_tab', 'tournament_details', 'Rules Tab', 'Official tournament rules and scoring tab.', 'tab', 'visible', 'configurable', NULL, 'enabled', '{"label":"Rules"}'::jsonb, 3, 'low', NULL),
    ('tournament_details.room_credentials_card', 'tournament_details', 'Room Credentials Card', 'Protected Room ID & Password card gated strictly by backend RPC.', 'card', 'visible', 'conditional_only', NULL, 'enabled', '{}'::jsonb, 4, 'critical', NULL),
    ('tournament_details.join_button', 'tournament_details', 'Tournament Join Button', 'Atomic registration trigger.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Join Tournament"}'::jsonb, 5, 'high', 'join_tournament'),

    -- Wallet Screen
    ('wallet.title', 'wallet', 'Wallet Title', 'Header title text.', 'label', 'visible', 'configurable', NULL, 'enabled', '{"text":"Wallet"}'::jsonb, 1, 'low', NULL),
    ('wallet.maintenance_banner', 'wallet', 'Wallet Maintenance Notice', 'Optional notice banner above balance card.', 'banner', 'hidden', 'configurable', NULL, 'enabled', '{"title":"Wallet Notice","text":""}'::jsonb, 2, 'high', NULL),
    ('wallet.balance_total', 'wallet', 'Total Balance Display', 'Total combined INR wallet balance.', 'field', 'visible', 'configurable', NULL, 'enabled', '{"label":"TOTAL BALANCE"}'::jsonb, 3, 'moderate', 'get_wallet_balance'),
    ('wallet.add_funds_button', 'wallet', 'Add Funds Button', 'Opens H-SPVRS deposit amount selector sheet.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Add Funds"}'::jsonb, 4, 'critical', NULL),
    ('wallet.withdraw_button', 'wallet', 'Withdraw Button', 'Opens withdrawal request sheet.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Withdraw"}'::jsonb, 5, 'critical', NULL),
    ('wallet.deposit_balance', 'wallet', 'Deposit Balance Cell', 'Sub-balance cell showing deposit INR balance.', 'field', 'visible', 'configurable', NULL, 'enabled', '{"label":"DEPOSIT"}'::jsonb, 6, 'moderate', NULL),
    ('wallet.winning_balance', 'wallet', 'Winning Balance Cell', 'Sub-balance cell showing withdrawable winnings.', 'field', 'visible', 'configurable', NULL, 'enabled', '{"label":"WINNINGS"}'::jsonb, 7, 'moderate', NULL),
    ('wallet.restriction_notice', 'wallet', 'Wallet Restriction Notice', 'Server-driven restriction alert card (cannot be hidden when restricted).', 'warning_message', 'visible', 'native_only', 'Mandatory financial transparency notice when account is restricted.', 'enabled', '{}'::jsonb, 8, 'critical', NULL),
    ('wallet.payment_orders_section', 'wallet', 'Payment Orders Ledger', 'Recent H-SPVRS deposit orders list.', 'section', 'visible', 'configurable', NULL, 'enabled', '{"title":"PAYMENT ORDERS"}'::jsonb, 9, 'moderate', 'get_payment_order'),
    ('wallet.transaction_filters', 'wallet', 'Transaction Filter Chips', 'All / Deposit / Entry / Winnings / Withdrawal filters.', 'chip', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 10, 'low', NULL),
    ('wallet.transaction_history', 'wallet', 'Transaction History List', 'Chronological wallet ledger rows.', 'list', 'visible', 'configurable', NULL, 'enabled', '{"title":"TRANSACTIONS"}'::jsonb, 11, 'moderate', NULL),

    -- Payment Order / H-SPVRS Screen
    ('payment_order.amount_display', 'payment_order', 'Locked Order Amount', 'Exact INR amount required for this order.', 'field', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 1, 'critical', NULL),
    ('payment_order.receiver_name', 'payment_order', 'Receiver Account Name', 'Merchant/receiver display name.', 'field', 'visible', 'configurable', NULL, 'enabled', '{"label":"PAYING TO"}'::jsonb, 2, 'critical', NULL),
    ('payment_order.receiver_upi', 'payment_order', 'Receiver UPI ID & Copy', 'Copyable receiver UPI VPA.', 'field', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 3, 'critical', NULL),
    ('payment_order.countdown_timer', 'payment_order', 'Payment Order Countdown', 'Display-only countdown; hiding never stops server expiry.', 'timer', 'visible', 'configurable', NULL, 'enabled', '{"prefix":"Expires in"}'::jsonb, 4, 'critical', NULL),
    ('payment_order.qr_code', 'payment_order', 'Dynamic UPI QR Code', 'Generated 1:1 UPI QR code image.', 'image', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 5, 'high', NULL),
    ('payment_order.qr_download_button', 'payment_order', 'Download QR Code Button', 'Saves QR image to device gallery.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Download QR Code"}'::jsonb, 6, 'low', NULL),
    ('payment_order.upi_app_list', 'payment_order', 'UPI App Launch Row', 'BHIM, Google Pay, PhonePe, Paytm, More launch row.', 'section', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 7, 'high', NULL),
    ('payment_order.instructions_card', 'payment_order', 'Manual Payment Instructions', 'Helper guidance explaining manual verification.', 'info_block', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 8, 'moderate', NULL),
    ('payment_order.evidence_section', 'payment_order', 'Receipt Evidence Upload', 'Zero-permission Photo Picker screenshot & UTR submission.', 'section', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 9, 'high', NULL),
    ('payment_order.help_button', 'payment_order', 'Payment Help Button', 'Opens Friday Support Assistant scoped to order.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Help"}'::jsonb, 10, 'low', NULL),
    ('payment_order.expired_card', 'payment_order', 'Expired Order Notice Card', 'Informs player single session expired and links to support.', 'warning_message', 'visible', 'configurable', NULL, 'enabled', '{"title":"Payment Session Expired"}'::jsonb, 11, 'high', NULL),

    -- Transaction Details
    ('tx_details.status_badge', 'transaction_details', 'Order Status Indicator', 'Pending / Manual Review / Approved / Rejected / Expired badge.', 'status', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 1, 'moderate', NULL),
    ('tx_details.rejection_reason', 'transaction_details', 'Rejection Reason Block', 'Explains why manual payment evidence was rejected.', 'warning_message', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 2, 'moderate', NULL),
    ('tx_details.support_button', 'transaction_details', 'Ask Support Button', 'Escalates order to Friday Support Assistant.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Need Help?"}'::jsonb, 3, 'low', NULL),

    -- Auth & Onboarding
    ('auth.email_option', 'auth', 'Continue with Email Button', 'Email OTP login entry button.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Continue with Email"}'::jsonb, 1, 'critical', NULL),
    ('auth.google_option', 'auth', 'Continue with Google Button', 'Native Credential Manager Google Sign-In entry button.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Continue with Google"}'::jsonb, 2, 'critical', NULL),
    ('auth.otp_resend_timer', 'auth', 'OTP Resend Cooldown Timer', 'Countdown label before OTP can be resent.', 'timer', 'visible', 'configurable', NULL, 'enabled', '{"label":"Resend OTP"}'::jsonb, 3, 'moderate', NULL),
    ('auth.legal_links', 'auth', 'Auth Terms & Privacy Links', 'Mandatory Terms & Privacy links below auth buttons.', 'section', 'visible', 'native_only', 'Mandatory legal consent disclosure required at sign-in.', 'enabled', '{}'::jsonb, 4, 'critical', NULL),

    -- Leaderboard
    ('leaderboard.title', 'leaderboard', 'Leaderboard Title', 'Header title text.', 'label', 'visible', 'configurable', NULL, 'enabled', '{"text":"Leaderboard"}'::jsonb, 1, 'low', NULL),
    ('leaderboard.category_filters', 'leaderboard', 'Leaderboard Category Filters', 'Category filter strip.', 'chip', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 2, 'low', NULL),
    ('leaderboard.standings_list', 'leaderboard', 'Top 100 Standings List', 'Ranked players with backend-authoritative points.', 'list', 'visible', 'conditional_only', NULL, 'enabled', '{}'::jsonb, 3, 'moderate', NULL),

    -- Teams & Profile
    ('profile.team_entry', 'profile', 'Profile Team Shortcut', 'Shortcut row to My Team or Browse Teams.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Team"}'::jsonb, 1, 'low', NULL),
    ('profile.wallet_entry', 'profile', 'Profile Wallet Shortcut', 'Shortcut row to Wallet.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Wallet"}'::jsonb, 2, 'low', NULL),
    ('profile.support_entry', 'profile', 'Profile Support Shortcut', 'Shortcut row to Friday Support Assistant.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Help & Support"}'::jsonb, 3, 'low', NULL),
    ('profile.terms_link', 'profile', 'Profile Terms Link', 'Opens versioned Terms of Service.', 'button', 'visible', 'native_only', 'Mandatory legal document entry point for compliance.', 'enabled', '{"label":"Terms of Service"}'::jsonb, 4, 'high', NULL),
    ('profile.privacy_link', 'profile', 'Profile Privacy Link', 'Opens versioned Privacy Policy.', 'button', 'visible', 'native_only', 'Mandatory legal document entry point for compliance.', 'enabled', '{"label":"Privacy Policy"}'::jsonb, 5, 'high', NULL),
    ('teams.create_button', 'teams', 'Create Team Button', 'Navigates to CreateTeamScreen.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Create Team"}'::jsonb, 1, 'low', NULL),
    ('teams.invitations_entry', 'teams', 'Team Invitations Entry', 'Opens pending team invitations sheet.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Invitations"}'::jsonb, 2, 'low', NULL),

    -- Settings, Notifications, Search, Support
    ('settings.appearance_section', 'settings', 'Appearance Selector', 'Dark/Light/System theme selector.', 'section', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 1, 'low', NULL),
    ('settings.notifications_section', 'settings', 'Notification Preferences', 'User notification toggles.', 'section', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 2, 'low', NULL),
    ('settings.delete_account_button', 'settings', 'Delete Account Entry', 'Initiates backend-authoritative account deletion request.', 'button', 'visible', 'native_only', 'Required store policy control for user-initiated account deletion.', 'enabled', '{"label":"Delete Account"}'::jsonb, 3, 'critical', NULL),
    ('settings.logout_button', 'settings', 'Sign Out Button', 'Signs out current user session.', 'button', 'visible', 'native_only', 'Users must always retain ability to sign out of their account.', 'enabled', '{"label":"Sign Out"}'::jsonb, 4, 'critical', NULL),
    ('search.input_field', 'search', 'Tournament Search Input', 'Search box inside SearchScreen.', 'field', 'visible', 'configurable', NULL, 'enabled', '{"placeholder":"Search tournaments..."}'::jsonb, 1, 'low', 'search_matches'),
    ('ai_support.composer', 'ai_support_chat', 'Friday Message Composer', 'Text input bar for support assistant.', 'field', 'visible', 'configurable', NULL, 'enabled', '{"placeholder":"Ask Support Assistant..."}'::jsonb, 1, 'low', NULL),
    ('ai_support.starter_cards', 'ai_support_chat', 'Friday Starter Cards', 'Grid of quick-help starter prompts.', 'section', 'visible', 'configurable', NULL, 'enabled', '{}'::jsonb, 2, 'low', NULL),
    ('notifications.mark_all_read', 'notifications', 'Mark All Read Action', 'Header action marking all notifications read.', 'button', 'visible', 'configurable', NULL, 'enabled', '{"label":"Mark All Read"}'::jsonb, 1, 'low', NULL)
ON CONFLICT (element_id) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    category = EXCLUDED.category,
    visibility_support = EXCLUDED.visibility_support,
    native_only_reason = EXCLUDED.native_only_reason,
    default_content_json = EXCLUDED.default_content_json,
    risk_class = EXCLUDED.risk_class;

-- Published default element configurations (mirrors element defaults so zero visual change occurs out of the box)
INSERT INTO public.ui_element_configurations (element_id, status, visibility, availability, content_json, display_order, fallback_visibility)
SELECT
    e.element_id,
    'published',
    e.default_visibility,
    e.default_availability,
    e.default_content_json,
    e.default_order,
    e.default_visibility
FROM public.ui_element_registry e
WHERE e.visibility_support <> 'native_only'
ON CONFLICT (element_id, status) DO NOTHING;

-- Dedicated Timer Registry & Published Defaults
INSERT INTO public.ui_timer_registry (
    timer_id, screen_id, feature_id, display_name, description, shipped_in_android,
    backend_expiry_authority, allow_duration_override, default_duration_seconds,
    min_duration_seconds, max_duration_seconds, default_display_format,
    default_warning_threshold_seconds, allowed_expiry_actions, risk_class
) VALUES
    ('payment_order_expiry', 'payment_order', 'hspvrs_manual_upi', 'Payment Order Countdown',
     '120-second server-authoritative payment order timer. Hiding only hides UI; server expiry never pauses or extends.',
     true, 'server_authoritative', false, 120, 120, 120, 'mm:ss', 30, ARRAY[]::text[], 'critical'),
    ('otp_resend_cooldown', 'auth', 'auth_email_otp', 'OTP Resend Cooldown',
     'Cooldown timer before user can tap Resend OTP.',
     true, 'hybrid', true, 45, 30, 180, 'seconds', 10, ARRAY[]::text[], 'moderate'),
    ('match_start_countdown', 'matches', 'tournament_matches', 'Match Start Countdown',
     'Countdown indicator shown on upcoming registered matches before room credentials release.',
     true, 'client_display', false, 0, 0, 86400, 'hh:mm:ss', 600, ARRAY[]::text[], 'low'),
    ('duo_partner_invitation_expiry', 'tournament_details', 'duo_partner_invitation', 'Duo Partner Invitation Timer',
     'Planned contract for future Duo Partner Invitation reservation expiry (not yet shipped in Android client).',
     false, 'server_authoritative', false, 300, 60, 900, 'mm:ss', 60, ARRAY[]::text[], 'high')
ON CONFLICT (timer_id) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    shipped_in_android = EXCLUDED.shipped_in_android,
    backend_expiry_authority = EXCLUDED.backend_expiry_authority,
    allow_duration_override = EXCLUDED.allow_duration_override;

INSERT INTO public.ui_timer_configurations (
    timer_id, status, visibility, duration_seconds, display_format, warning_enabled,
    warning_threshold_seconds, warning_message, expiry_message, fallback_visible
) VALUES
    ('payment_order_expiry', 'published', 'visible', NULL, 'mm:ss', true, 30,
     'Complete your UPI payment before the timer ends.',
     'Payment session expired. Do not pay again.', true),
    ('otp_resend_cooldown', 'published', 'visible', 45, 'seconds', false, 10,
     '', 'You can request a new OTP now.', true),
    ('match_start_countdown', 'published', 'visible', NULL, 'hh:mm:ss', true, 600,
     'Room credentials will appear soon.', 'Match starting now.', true)
ON CONFLICT (timer_id, status) DO NOTHING;

-- Dynamic Navigation Registry (matches real 4 bottom tabs + 3 primary header controls)
INSERT INTO public.dsu_navigation_items (nav_id, screen_id, nav_surface, route, icon_key, default_label, display_order, is_visible, availability, auth_required)
VALUES
    ('tab_home', 'home', 'bottom_bar', 'home', 'home', 'Home', 0, true, 'enabled', true),
    ('tab_matches', 'matches', 'bottom_bar', 'matches', 'sports_esports', 'Matches', 1, true, 'enabled', true),
    ('tab_wallet', 'wallet', 'bottom_bar', 'wallet', 'account_balance_wallet', 'Wallet', 2, true, 'enabled', true),
    ('tab_leaderboard', 'leaderboard', 'bottom_bar', 'leaderboard', 'emoji_events', 'Leaderboard', 3, true, 'enabled', true),
    ('hdr_profile', 'profile', 'primary_header', 'profile', 'person', 'Profile', 0, true, 'enabled', true),
    ('hdr_search', 'search', 'primary_header', 'search', 'search', 'Search', 1, true, 'enabled', true),
    ('hdr_notifications', 'notifications', 'primary_header', 'notifications', 'notifications', 'Notifications', 2, true, 'enabled', true)
ON CONFLICT (nav_id) DO NOTHING;

-- Enriched Feature Definitions (linked 1:1 to existing dynamic_feature_flags)
INSERT INTO public.dsu_feature_definitions (feature_id, domain_id, display_name, description, owner_department, state, risk_class, linked_legacy_flag_key)
VALUES
    ('dus_enabled', 'features', 'DSU Rendering Master Switch', 'Master switch for Dynamic System Updates UI rendering.', 'CSD', 'enabled', 'high', 'dus_enabled'),
    ('match_discovery_cards', 'support_friday', 'Live Match Cards in Support', 'Display live joinable tournament cards inside Friday.', 'CSD', 'enabled', 'low', 'match_discovery_cards'),
    ('password_change_workflow', 'auth_identity', 'In-Chat Password Change Workflow', 'Direct Supabase Auth password change card in Friday.', 'CSD', 'enabled', 'high', 'password_change_workflow'),
    ('profile_update_workflow', 'teams_players', 'Profile Update Shortcut Workflow', 'Profile summary and edit shortcut card in Friday.', 'UTM', 'enabled', 'low', 'profile_update_workflow'),
    ('inline_feedback', 'support_friday', 'Assistant Inline Feedback', 'Thumbs up/down feedback on assistant replies.', 'CSD', 'enabled', 'low', 'inline_feedback'),
    ('streaming_replies', 'support_friday', 'Assistant Streaming Effect', 'Typing animation for assistant replies.', 'CSD', 'enabled', 'low', 'streaming_replies'),
    ('action_cards', 'support_friday', 'Contextual Action Cards', 'Navigation action chips below assistant replies.', 'CSD', 'enabled', 'low', 'action_cards'),
    ('hspvrs_manual_upi', 'hspvrs_payments', 'H-SPVRS Manual UPI Deposits', 'Server-timed manual UPI QR deposit & evidence verification flow.', 'EM', 'enabled', 'critical', NULL),
    ('withdrawals', 'wallet_economy', 'Wallet Withdrawals', 'User withdrawal requests subject to manual finance review.', 'EM', 'enabled', 'critical', NULL),
    ('tournament_registration', 'games_tournaments', 'Tournament Registration', 'Atomic slot reservation and entry fee deduction.', 'TM', 'enabled', 'critical', NULL),
    ('teams_management', 'teams_players', 'Teams & Invitations', 'Team creation, join requests, invitations, leadership transfer.', 'UTM', 'enabled', 'moderate', NULL),
    ('auth_google_signin', 'auth_identity', 'Google Sign-In', 'Native Credential Manager Google authentication.', 'CSD', 'enabled', 'critical', NULL),
    ('auth_email_otp', 'auth_identity', 'Email OTP Sign-In', 'Passwordless 8-digit email OTP authentication.', 'CSD', 'enabled', 'critical', NULL),
    ('legal_pages_dsu', 'legal_compliance', 'Versioned Legal Pages', 'Remote Terms of Service & Privacy Policy delivery.', 'MCD', 'enabled', 'high', NULL),
    ('remote_pages_renderer', 'ui_screens', 'Dynamic Remote Pages', 'Generic shipped Compose host for AMC-composed pages.', 'MCD', 'enabled', 'moderate', NULL)
ON CONFLICT (feature_id) DO NOTHING;

-- Baseline Security Policies
INSERT INTO public.dsu_security_policies (policy_id, domain_id, display_name, risk_class, revision, policy_json, fail_closed_on_expiry, expires_at, status)
VALUES
    ('client_compatibility_policy', 'security_policies', 'Client Compatibility & Min Version', 'critical', 1,
     '{"min_app_version_code":100,"recommended_app_version_code":100,"require_tls":true,"allow_legacy_unsigned_bundle":true}'::jsonb,
     false, now() + interval '180 days', 'published'),
    ('hspvrs_safety_policy', 'hspvrs_payments', 'H-SPVRS Safety Invariants', 'critical', 1,
     '{"manual_review_required":true,"allow_auto_credit":false,"single_session_per_order":true,"order_timeout_seconds":120}'::jsonb,
     false, now() + interval '180 days', 'published'),
    ('dsu_payload_limits_policy', 'device_offline', 'DSU Payload & Tree Bounds', 'high', 1,
     '{"max_payload_bytes":262144,"max_tree_depth":6,"max_node_count":120,"lkg_rollback_retention":5}'::jsonb,
     false, now() + interval '180 days', 'published')
ON CONFLICT (policy_id) DO NOTHING;

-- Baseline Emergency Controls (all inactive by default)
INSERT INTO public.dsu_emergency_controls (control_id, control_type, scope_type, scope_id, is_active, title, message, reason)
VALUES
    ('global_maintenance', 'global_maintenance', 'global', '*', false, 'Scheduled Maintenance', 'Hyper eSports is undergoing brief maintenance. Please check back shortly.', 'Initialized inactive'),
    ('suspend_deposits', 'suspend_deposits', 'domain', 'hspvrs_payments', false, 'Deposits Paused', 'Wallet deposits are temporarily paused for maintenance.', 'Initialized inactive'),
    ('suspend_withdrawals', 'suspend_withdrawals', 'domain', 'wallet_economy', false, 'Withdrawals Paused', 'Wallet withdrawals are temporarily paused for review.', 'Initialized inactive'),
    ('suspend_registrations', 'suspend_registrations', 'domain', 'games_tournaments', false, 'Registrations Paused', 'New tournament registrations are temporarily paused.', 'Initialized inactive'),
    ('security_lockdown', 'security_lockdown', 'global', '*', false, 'Security Lockdown', 'Some actions are temporarily restricted while we complete a security check.', 'Initialized inactive')
ON CONFLICT (control_id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- 11. Helper to Build Canonical Bundle Payload JSON
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.dsu_build_bundle_payload(
    p_bundle_version integer DEFAULT 1,
    p_schema_version text DEFAULT '2.0'
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_legacy_cfg jsonb;
    v_legacy_flags jsonb;
    v_features jsonb;
    v_elements jsonb;
    v_vis_rules jsonb;
    v_timers jsonb;
    v_nav jsonb;
    v_pages jsonb;
    v_policies jsonb;
    v_emergencies jsonb;
    v_assets jsonb;
    v_components jsonb;
    v_workflows jsonb;
    v_actions jsonb;
    v_legal jsonb;
BEGIN
    SELECT coalesce(config_json, '{}'::jsonb)
      INTO v_legacy_cfg
      FROM public.dynamic_ui_configurations
     WHERE config_key = 'support_assistant_default' AND status = 'published'
     LIMIT 1;

    SELECT coalesce(jsonb_object_agg(flag_key, is_enabled), '{}'::jsonb)
      INTO v_legacy_flags
      FROM public.dynamic_feature_flags;

    SELECT coalesce(jsonb_object_agg(f.feature_id, jsonb_build_object(
        'state', f.state,
        'domain_id', f.domain_id,
        'risk_class', f.risk_class,
        'min_app_version_code', f.min_app_version_code,
        'dependencies', to_jsonb(f.dependencies),
        'config', f.config_json,
        'kill_switch_reason', f.kill_switch_reason,
        'kill_switch_expires_at', f.kill_switch_expires_at
    )), '{}'::jsonb)
      INTO v_features
      FROM public.dsu_feature_definitions f;

    SELECT coalesce(jsonb_object_agg(ec.element_id, jsonb_build_object(
        'screen_id', er.screen_id,
        'category', er.category,
        'visibility', ec.visibility,
        'availability', ec.availability,
        'visibility_support', er.visibility_support,
        'content', ec.content_json,
        'localized_content', ec.localized_content_json,
        'presentation', ec.presentation_json,
        'order', coalesce(ec.display_order, er.default_order),
        'variant_key', ec.variant_key,
        'fallback_visibility', ec.fallback_visibility,
        'action_id', er.action_id
    )), '{}'::jsonb)
      INTO v_elements
      FROM public.ui_element_configurations ec
      JOIN public.ui_element_registry er ON er.element_id = ec.element_id
     WHERE ec.status = 'published'
       AND er.visibility_support <> 'native_only';

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'rule_id', r.rule_id,
        'element_id', r.element_id,
        'priority', r.priority,
        'match_mode', r.match_mode,
        'conditions', r.conditions_json,
        'outcome_visibility', r.outcome_visibility,
        'conflict_policy', r.conflict_policy,
        'fallback_visibility', r.fallback_visibility
    ) ORDER BY r.priority ASC, r.rule_id ASC), '[]'::jsonb)
      INTO v_vis_rules
      FROM public.ui_visibility_rules r
     WHERE r.status = 'published' AND r.is_enabled = true;

    SELECT coalesce(jsonb_object_agg(tr.timer_id, jsonb_build_object(
        'screen_id', tr.screen_id,
        'feature_id', tr.feature_id,
        'shipped_in_android', tr.shipped_in_android,
        'backend_expiry_authority', tr.backend_expiry_authority,
        'allow_duration_override', tr.allow_duration_override,
        'visibility', coalesce(tc.visibility, 'visible'),
        'duration_seconds', CASE
            WHEN tr.allow_duration_override AND tc.duration_seconds IS NOT NULL
                THEN LEAST(GREATEST(tc.duration_seconds, tr.min_duration_seconds), tr.max_duration_seconds)
            ELSE tr.default_duration_seconds
        END,
        'display_format', coalesce(tc.display_format, tr.default_display_format),
        'warning_enabled', coalesce(tc.warning_enabled, true),
        'warning_threshold_seconds', coalesce(tc.warning_threshold_seconds, tr.default_warning_threshold_seconds),
        'warning_message', coalesce(tc.warning_message, ''),
        'expiry_message', coalesce(tc.expiry_message, ''),
        'expiry_action_id', tc.expiry_action_id,
        'visibility_conditions', coalesce(tc.visibility_conditions_json, '{}'::jsonb),
        'fallback_visible', coalesce(tc.fallback_visible, true)
    )), '{}'::jsonb)
      INTO v_timers
      FROM public.ui_timer_registry tr
      LEFT JOIN public.ui_timer_configurations tc
        ON tc.timer_id = tr.timer_id AND tc.status = 'published'
     WHERE tr.shipped_in_android = true;

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'nav_id', n.nav_id,
        'screen_id', n.screen_id,
        'nav_surface', n.nav_surface,
        'route', n.route,
        'icon_key', n.icon_key,
        'label', coalesce(nullif(btrim(n.label_override), ''), n.default_label),
        'display_order', n.display_order,
        'is_visible', n.is_visible,
        'availability', n.availability,
        'auth_required', n.auth_required,
        'min_app_version_code', n.min_app_version_code,
        'fallback_route', n.fallback_route
    ) ORDER BY n.nav_surface ASC, n.display_order ASC), '[]'::jsonb)
      INTO v_nav
      FROM public.dsu_navigation_items n;

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'page_id', p.page_id,
        'schema_version', p.schema_version,
        'capability_version', p.capability_version,
        'route', p.route,
        'title', p.title,
        'access_policy_ref', p.access_policy_ref,
        'component_tree', p.component_tree_json,
        'data_bindings', p.data_bindings_json,
        'visibility_rules', p.visibility_rules_json,
        'fallback_policy', p.fallback_policy,
        'min_app_version_code', p.min_app_version_code,
        'version', p.version
    ) ORDER BY p.page_id ASC), '[]'::jsonb)
      INTO v_pages
      FROM public.ui_page_definitions p
     WHERE p.status = 'published';

    SELECT coalesce(jsonb_object_agg(sp.policy_id, jsonb_build_object(
        'domain_id', sp.domain_id,
        'risk_class', sp.risk_class,
        'revision', sp.revision,
        'policy', sp.policy_json,
        'fail_closed_on_expiry', sp.fail_closed_on_expiry,
        'issued_at', sp.issued_at,
        'expires_at', sp.expires_at
    )), '{}'::jsonb)
      INTO v_policies
      FROM public.dsu_security_policies sp
     WHERE sp.status = 'published';

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'control_id', em.control_id,
        'control_type', em.control_type,
        'scope_type', em.scope_type,
        'scope_id', em.scope_id,
        'is_active', em.is_active,
        'title', em.title,
        'message', em.message,
        'starts_at', em.starts_at,
        'expires_at', em.expires_at
    ) ORDER BY em.control_id ASC), '[]'::jsonb)
      INTO v_emergencies
      FROM public.dsu_emergency_controls em
     WHERE em.is_active = true
       AND (em.expires_at IS NULL OR em.expires_at > now());

    SELECT coalesce(jsonb_object_agg(a.asset_id, jsonb_build_object(
        'public_url', a.public_url,
        'mime_type', a.mime_type,
        'byte_size', a.byte_size,
        'sha256_hash', a.sha256_hash,
        'alt_text', a.alt_text
    )), '{}'::jsonb)
      INTO v_assets
      FROM public.ui_content_assets a
     WHERE a.is_approved = true AND a.status = 'active';

    SELECT coalesce(jsonb_agg(component_type ORDER BY component_type), '[]'::jsonb)
      INTO v_components
      FROM public.dynamic_component_registry
     WHERE is_enabled = true;

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'workflow_key', w.workflow_key,
        'version', w.version,
        'auth_required', w.auth_required,
        'guest_allowed', w.guest_allowed,
        'definition', w.definition_json
    ) ORDER BY w.workflow_key ASC), '[]'::jsonb)
      INTO v_workflows
      FROM public.dynamic_workflows w
     WHERE w.is_enabled = true;

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'capability_id', a.capability_id,
        'version', a.version,
        'auth_required', a.auth_required,
        'guest_allowed', a.guest_allowed,
        'timeout_ms', a.timeout_ms
    ) ORDER BY a.capability_id ASC), '[]'::jsonb)
      INTO v_actions
      FROM public.dynamic_action_registry a
     WHERE a.is_enabled = true;

    SELECT coalesce(jsonb_object_agg(lp.page_type, jsonb_build_object(
        'version', lp.version,
        'revision', lp.revision,
        'is_published', (lp.is_published AND char_length(btrim(coalesce(lp.content, ''))) > 0),
        'published_at', CASE WHEN lp.is_published THEN lp.published_at ELSE NULL END,
        'updated_at', lp.updated_at
    )), '{}'::jsonb)
      INTO v_legal
      FROM public.legal_pages lp;

    RETURN jsonb_build_object(
        'schema_version', p_schema_version,
        'bundle_version', p_bundle_version,
        'assistant_config', coalesce(v_legacy_cfg, '{}'::jsonb),
        'feature_flags', v_legacy_flags,
        'features', v_features,
        'elements', v_elements,
        'visibility_rules', v_vis_rules,
        'timers', v_timers,
        'navigation_items', v_nav,
        'remote_pages', v_pages,
        'security_policies', v_policies,
        'emergency_controls', v_emergencies,
        'content_assets', v_assets,
        'supported_components', v_components,
        'workflows', v_workflows,
        'capabilities', v_actions,
        'legal_pages', v_legal
    );
END;
$$;

REVOKE ALL ON FUNCTION public.dsu_build_bundle_payload(integer, text) FROM PUBLIC, anon, authenticated;

-- Seed initial published bundle v1 if none exists
DO $$
DECLARE
    v_payload jsonb;
    v_raw text;
    v_sum text;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM public.dsu_config_bundles WHERE bundle_version = 1) THEN
        v_payload := public.dsu_build_bundle_payload(1, '2.0');
        v_raw := v_payload::text;
        v_sum := public.dsu_compute_payload_sha256(v_raw);

        INSERT INTO public.dsu_config_bundles (
            bundle_id, bundle_version, schema_version, min_app_schema_version,
            min_app_version_code, min_android_api, required_capabilities,
            status, risk_class, payload_json, payload_raw, integrity_checksum,
            signature_algorithm, rollout_percentage, targeting_rule_id,
            change_summary, change_reason, issued_at, expires_at, published_at
        ) VALUES (
            'hyper_dsu_bundle_v1', 1, '2.0', '1.0',
            100, 24, ARRAY['element_registry_v1', 'timer_manager_v1', 'visibility_rules_v1', 'dynamic_ui_v1'],
            'published', 'moderate', v_payload, v_raw, v_sum,
            'NONE', 100, 'global_all',
            'Initial AMC/DSU v2.0 foundation baseline bundle matching shipped Android defaults.',
            'Initial foundation setup',
            now(), now() + interval '90 days', now()
        );

        INSERT INTO public.dsu_config_versions (
            bundle_id, bundle_version, schema_version, min_app_schema_version,
            min_app_version_code, required_capabilities, payload_json, payload_raw,
            integrity_checksum, signature_algorithm, change_summary, change_reason,
            risk_class, published_at
        ) VALUES (
            'hyper_dsu_bundle_v1', 1, '2.0', '1.0',
            100, ARRAY['element_registry_v1', 'timer_manager_v1', 'visibility_rules_v1', 'dynamic_ui_v1'],
            v_payload, v_raw, v_sum, 'NONE',
            'Initial AMC/DSU v2.0 foundation baseline bundle matching shipped Android defaults.',
            'Initial foundation setup', 'moderate', now()
        );
    END IF;
END;
$$;

-- -----------------------------------------------------------------------------
-- 12. Fix existing console_*_dus_* RPCs ('CMD' -> 'MCD') & Enrich Legacy Config RPC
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
    v_bundle public.dsu_config_bundles;
    v_flags jsonb;
    v_components jsonb;
    v_workflows jsonb;
    v_actions jsonb;
    v_legal_meta jsonb;
    v_maint boolean := false;
BEGIN
    SELECT * INTO v_cfg
      FROM public.dynamic_ui_configurations
     WHERE config_key = 'support_assistant_default' AND status = 'published'
     LIMIT 1;

    SELECT * INTO v_bundle
      FROM public.dsu_config_bundles
     WHERE status = 'published'
     ORDER BY bundle_version DESC
     LIMIT 1;

    SELECT EXISTS (
        SELECT 1 FROM public.dsu_emergency_controls
         WHERE control_type = 'global_maintenance'
           AND is_active = true
           AND (expires_at IS NULL OR expires_at > now())
    ) INTO v_maint;

    SELECT coalesce(jsonb_object_agg(flag_key, is_enabled), '{}'::jsonb) INTO v_flags FROM public.dynamic_feature_flags;
    SELECT coalesce(jsonb_agg(component_type ORDER BY component_type), '[]'::jsonb) INTO v_components FROM public.dynamic_component_registry WHERE is_enabled = true;
    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'workflow_key', workflow_key, 'display_name', display_name, 'version', version,
        'auth_required', auth_required, 'guest_allowed', guest_allowed, 'enabled', is_enabled
    ) ORDER BY workflow_key), '[]'::jsonb) INTO v_workflows FROM public.dynamic_workflows WHERE is_enabled = true;
    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'capability_id', capability_id, 'auth_required', auth_required, 'guest_allowed', guest_allowed,
        'enabled', is_enabled, 'version', version
    ) ORDER BY capability_id), '[]'::jsonb) INTO v_actions FROM public.dynamic_action_registry WHERE is_enabled = true;
    SELECT coalesce(jsonb_object_agg(lp.page_type, jsonb_build_object(
        'version', lp.version, 'revision', lp.revision,
        'is_published', (lp.is_published AND char_length(btrim(coalesce(lp.content, ''))) > 0),
        'published_at', CASE WHEN lp.is_published THEN lp.published_at ELSE NULL END,
        'updated_at', lp.updated_at
    )), '{}'::jsonb) INTO v_legal_meta FROM public.legal_pages lp;

    RETURN jsonb_build_object(
        'schema_version', coalesce(v_cfg.schema_version, '1.0'),
        'min_app_schema_version', coalesce(v_cfg.min_app_schema_version, '1.0'),
        'configuration_version', coalesce(v_cfg.version, 1),
        'bundle_version', coalesce(v_bundle.bundle_version, 1),
        'emergency_maintenance', v_maint,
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
    IF NOT public.has_console_department(ARRAY['CSD', 'MCD']) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    IF p_config_json IS NULL OR jsonb_typeof(p_config_json) <> 'object' THEN
        RAISE EXCEPTION 'Configuration JSON must be an object' USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.dynamic_ui_configurations (
        config_key, schema_version, min_app_schema_version, version, status,
        config_json, change_note, updated_by, published_at, updated_at
    ) VALUES (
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
    ) VALUES (
        v_cfg.id, v_cfg.version, v_cfg.schema_version, v_cfg.min_app_schema_version, v_cfg.config_json, p_change_note, v_uid
    );

    PERFORM public.dsu_write_audit('legacy_config_published', 'support_friday', 'dynamic_ui_configurations', v_cfg.config_key, 'moderate', NULL, v_cfg.config_json, p_change_note, 'ok');
    RETURN jsonb_build_object('ok', true, 'config_key', v_cfg.config_key, 'version', v_cfg.version, 'published_at', v_cfg.published_at);
END;
$$;

CREATE OR REPLACE FUNCTION public.console_rollback_dus_configuration(p_config_key text, p_target_version integer)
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
    IF NOT public.has_console_department(ARRAY['CSD', 'MCD']) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    SELECT * INTO v_cfg FROM public.dynamic_ui_configurations WHERE config_key = btrim(p_config_key) LIMIT 1;
    IF v_cfg.id IS NULL THEN RAISE EXCEPTION 'Configuration not found' USING ERRCODE = 'P0002'; END IF;
    SELECT * INTO v_ver FROM public.dynamic_ui_versions WHERE configuration_id = v_cfg.id AND version = p_target_version LIMIT 1;
    IF v_ver.id IS NULL THEN RAISE EXCEPTION 'Target version not found' USING ERRCODE = 'P0002'; END IF;

    UPDATE public.dynamic_ui_configurations
       SET version = version + 1,
           config_json = v_ver.config_json,
           min_app_schema_version = v_ver.min_app_schema_version,
           change_note = 'Rolled back to version ' || p_target_version::text,
           updated_by = v_uid, published_at = now(), updated_at = now()
     WHERE id = v_cfg.id
     RETURNING * INTO v_cfg;

    INSERT INTO public.dynamic_ui_versions (
        configuration_id, version, schema_version, min_app_schema_version, config_json, change_note, published_by
    ) VALUES (v_cfg.id, v_cfg.version, v_cfg.schema_version, v_cfg.min_app_schema_version, v_cfg.config_json, v_cfg.change_note, v_uid);

    PERFORM public.dsu_write_audit('legacy_config_rolled_back', 'support_friday', 'dynamic_ui_configurations', v_cfg.config_key, 'moderate', NULL, v_cfg.config_json, v_cfg.change_note, 'ok');
    RETURN jsonb_build_object('ok', true, 'config_key', v_cfg.config_key, 'version', v_cfg.version, 'restored_from', p_target_version);
END;
$$;

CREATE OR REPLACE FUNCTION public.console_toggle_dus_feature_flag(p_flag_key text, p_is_enabled boolean, p_note text DEFAULT NULL)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'MCD']) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    UPDATE public.dynamic_feature_flags
       SET is_enabled = p_is_enabled, rollout_note = coalesce(p_note, rollout_note),
           updated_by = v_uid, updated_at = now()
     WHERE flag_key = btrim(p_flag_key);
    IF NOT FOUND THEN RAISE EXCEPTION 'Feature flag not found' USING ERRCODE = 'P0002'; END IF;

    UPDATE public.dsu_feature_definitions
       SET state = CASE WHEN p_is_enabled THEN 'enabled' ELSE 'disabled' END,
           updated_by = v_uid, updated_at = now()
     WHERE linked_legacy_flag_key = btrim(p_flag_key);

    PERFORM public.dsu_write_audit('legacy_flag_toggled', 'features', 'dynamic_feature_flags', btrim(p_flag_key), 'moderate', NULL, jsonb_build_object('is_enabled', p_is_enabled), p_note, 'ok');
    RETURN jsonb_build_object('ok', true, 'flag_key', btrim(p_flag_key), 'is_enabled', p_is_enabled);
END;
$$;

CREATE OR REPLACE FUNCTION public.console_get_dus_overview()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
BEGIN
    IF NOT public.has_console_department(ARRAY['CSD', 'MCD']) THEN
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

-- -----------------------------------------------------------------------------
-- 13. Client Delivery & Telemetry RPCs (DSU v2.0 Bundle Envelope)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_dsu_bundle(
    p_client_schema_version text DEFAULT '2.0',
    p_app_version_code integer DEFAULT 100,
    p_android_api integer DEFAULT 24,
    p_cohort_seed text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_bundle public.dsu_config_bundles;
    v_found boolean := false;
    v_bucket integer := 0;
    v_key_status text := 'none';
    v_key_pem text := NULL;
    v_emergencies jsonb;
BEGIN
    -- Pick latest eligible published bundle compatible with caller version & deterministic rollout bucket
    FOR v_bundle IN
        SELECT *
          FROM public.dsu_config_bundles
         WHERE status = 'published'
           AND min_app_version_code <= coalesce(p_app_version_code, 100)
           AND (max_app_version_code IS NULL OR max_app_version_code >= coalesce(p_app_version_code, 100))
           AND min_android_api <= coalesce(p_android_api, 24)
           AND (expires_at IS NULL OR expires_at > now())
         ORDER BY bundle_version DESC
         LIMIT 5
    LOOP
        IF v_bundle.rollout_percentage >= 100 THEN
            v_found := true;
            EXIT;
        END IF;
        IF p_cohort_seed IS NOT NULL AND char_length(btrim(p_cohort_seed)) > 0 THEN
            v_bucket := (abs(('x' || substr(public.dsu_compute_payload_sha256(v_bundle.bundle_id || ':' || p_cohort_seed), 1, 8))::bit(32)::int) % 100);
            IF v_bucket < v_bundle.rollout_percentage THEN
                v_found := true;
                EXIT;
            END IF;
        END IF;
    END LOOP;

    IF NOT v_found THEN
        RETURN NULL;
    END IF;

    IF v_bundle.signing_key_id IS NOT NULL THEN
        SELECT k.status, CASE WHEN k.status <> 'revoked' THEN k.public_key_pem ELSE NULL END
          INTO v_key_status, v_key_pem
          FROM public.dsu_signing_keys k
         WHERE k.key_id = v_bundle.signing_key_id
         LIMIT 1;
    END IF;

    -- Always include live active emergency controls so kill switches propagate instantly
    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'control_id', em.control_id,
        'control_type', em.control_type,
        'scope_type', em.scope_type,
        'scope_id', em.scope_id,
        'is_active', em.is_active,
        'title', em.title,
        'message', em.message,
        'starts_at', em.starts_at,
        'expires_at', em.expires_at
    ) ORDER BY em.control_id ASC), '[]'::jsonb)
      INTO v_emergencies
      FROM public.dsu_emergency_controls em
     WHERE em.is_active = true
       AND (em.expires_at IS NULL OR em.expires_at > now());

    RETURN jsonb_build_object(
        'bundle_id', v_bundle.bundle_id,
        'bundle_version', v_bundle.bundle_version,
        'schema_version', v_bundle.schema_version,
        'min_app_schema_version', v_bundle.min_app_schema_version,
        'min_app_version_code', v_bundle.min_app_version_code,
        'max_app_version_code', v_bundle.max_app_version_code,
        'min_android_api', v_bundle.min_android_api,
        'required_capabilities', to_jsonb(v_bundle.required_capabilities),
        'optional_capabilities', to_jsonb(v_bundle.optional_capabilities),
        'issued_at', v_bundle.issued_at,
        'expires_at', v_bundle.expires_at,
        'published_at', v_bundle.published_at,
        'rollout_percentage', v_bundle.rollout_percentage,
        'parent_bundle_version', v_bundle.parent_bundle_version,
        'rolled_back_from_version', v_bundle.rolled_back_from_version,
        'change_summary', v_bundle.change_summary,
        'integrity_checksum', v_bundle.integrity_checksum,
        'signature_algorithm', v_bundle.signature_algorithm,
        'signing_key_id', v_bundle.signing_key_id,
        'signing_key_status', coalesce(v_key_status, 'none'),
        'signing_public_key_pem', v_key_pem,
        'signature_base64', v_bundle.signature_base64,
        'payload_raw', coalesce(v_bundle.payload_raw, v_bundle.payload_json::text),
        'live_emergency_controls', v_emergencies
    );
END;
$$;

REVOKE ALL ON FUNCTION public.get_dsu_bundle(text, integer, integer, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_dsu_bundle(text, integer, integer, text) TO anon, authenticated;

CREATE OR REPLACE FUNCTION public.report_dsu_client_sync(
    p_client_install_hash text,
    p_app_version_code integer,
    p_app_version_name text,
    p_android_api integer,
    p_schema_version text,
    p_applied_bundle_version integer,
    p_previous_bundle_version integer DEFAULT NULL,
    p_sync_status text DEFAULT 'applied',
    p_signature_status text DEFAULT 'none',
    p_error_code text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_hash text := lower(btrim(coalesce(p_client_install_hash, '')));
    v_err text := NULLIF(left(btrim(coalesce(p_error_code, '')), 64), '');
BEGIN
    IF v_hash !~ '^[0-9a-f]{32,64}$' THEN
        RAISE EXCEPTION 'Invalid install hash' USING ERRCODE = '22023';
    END IF;
    IF p_sync_status NOT IN ('applied', 'cached_lkg', 'rejected', 'failed', 'offline') THEN
        RAISE EXCEPTION 'Invalid sync status' USING ERRCODE = '22023';
    END IF;
    IF p_signature_status NOT IN ('signature_verified', 'checksum_verified', 'legacy_unsigned', 'rejected', 'none') THEN
        RAISE EXCEPTION 'Invalid signature status' USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.dsu_client_sync_status (
        client_install_hash, app_version_code, app_version_name, android_api,
        schema_version, applied_bundle_version, previous_bundle_version,
        sync_status, signature_status, error_code, last_sync_at
    ) VALUES (
        v_hash, GREATEST(coalesce(p_app_version_code, 1), 1),
        left(coalesce(nullif(btrim(p_app_version_name), ''), '1.0.0'), 32),
        LEAST(GREATEST(coalesce(p_android_api, 24), 21), 99),
        left(coalesce(nullif(btrim(p_schema_version), ''), '2.0'), 16),
        GREATEST(coalesce(p_applied_bundle_version, 0), 0),
        CASE WHEN p_previous_bundle_version IS NULL THEN NULL ELSE GREATEST(p_previous_bundle_version, 0) END,
        p_sync_status, p_signature_status, v_err, now()
    )
    ON CONFLICT (client_install_hash) DO UPDATE SET
        app_version_code = EXCLUDED.app_version_code,
        app_version_name = EXCLUDED.app_version_name,
        android_api = EXCLUDED.android_api,
        schema_version = EXCLUDED.schema_version,
        applied_bundle_version = EXCLUDED.applied_bundle_version,
        previous_bundle_version = EXCLUDED.previous_bundle_version,
        sync_status = EXCLUDED.sync_status,
        signature_status = EXCLUDED.signature_status,
        error_code = EXCLUDED.error_code,
        last_sync_at = now();

    RETURN jsonb_build_object('ok', true);
END;
$$;

REVOKE ALL ON FUNCTION public.report_dsu_client_sync(text, integer, text, integer, text, integer, integer, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.report_dsu_client_sync(text, integer, text, integer, text, integer, integer, text, text, text) TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 14. AMC Governance, Registry, Element, Timer, Navigation, Emergency & Rollback RPCs
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.amc_get_overview()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
BEGIN
    IF NOT public.is_console_staff() THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    RETURN jsonb_build_object(
        'active_bundle', (
            SELECT jsonb_build_object(
                'bundle_id', b.bundle_id, 'bundle_version', b.bundle_version,
                'schema_version', b.schema_version, 'status', b.status,
                'signature_algorithm', b.signature_algorithm, 'integrity_checksum', b.integrity_checksum,
                'rollout_percentage', b.rollout_percentage, 'published_at', b.published_at,
                'expires_at', b.expires_at, 'change_summary', b.change_summary
            )
            FROM public.dsu_config_bundles b WHERE b.status = 'published' ORDER BY b.bundle_version DESC LIMIT 1
        ),
        'pending_drafts_count', (SELECT count(*)::int FROM public.dsu_config_bundles WHERE status IN ('draft', 'validated', 'pending_approval', 'scheduled')),
        'pending_approvals_count', (SELECT count(*)::int FROM public.dsu_config_bundles WHERE status = 'pending_approval'),
        'coverage', jsonb_build_object(
            'screens_total', (SELECT count(*)::int FROM public.ui_screen_registry),
            'elements_total', (SELECT count(*)::int FROM public.ui_element_registry),
            'elements_configurable', (SELECT count(*)::int FROM public.ui_element_registry WHERE visibility_support = 'configurable'),
            'elements_conditional_only', (SELECT count(*)::int FROM public.ui_element_registry WHERE visibility_support = 'conditional_only'),
            'elements_native_only', (SELECT count(*)::int FROM public.ui_element_registry WHERE visibility_support = 'native_only'),
            'timers_total', (SELECT count(*)::int FROM public.ui_timer_registry),
            'timers_shipped', (SELECT count(*)::int FROM public.ui_timer_registry WHERE shipped_in_android = true),
            'nav_items_total', (SELECT count(*)::int FROM public.dsu_navigation_items),
            'features_total', (SELECT count(*)::int FROM public.dsu_feature_definitions),
            'active_emergency_count', (SELECT count(*)::int FROM public.dsu_emergency_controls WHERE is_active = true)
        ),
        'client_adoption', coalesce((
            SELECT jsonb_agg(row_to_json(t)) FROM (
                SELECT app_version_code, applied_bundle_version, sync_status, signature_status, count(*)::int AS client_count
                  FROM public.dsu_client_sync_status
                 GROUP BY app_version_code, applied_bundle_version, sync_status, signature_status
                 ORDER BY applied_bundle_version DESC
                 LIMIT 30
            ) t
        ), '[]'::jsonb),
        'active_emergencies', coalesce((SELECT jsonb_agg(to_jsonb(e)) FROM public.dsu_emergency_controls e WHERE e.is_active = true), '[]'::jsonb),
        'recent_publish_events', coalesce((SELECT jsonb_agg(to_jsonb(p)) FROM (SELECT * FROM public.dsu_publish_events ORDER BY created_at DESC LIMIT 15) p), '[]'::jsonb),
        'recent_audit_events', coalesce((SELECT jsonb_agg(to_jsonb(a)) FROM (SELECT * FROM public.dsu_audit_events ORDER BY created_at DESC LIMIT 20) a), '[]'::jsonb)
    );
END;
$$;

REVOKE ALL ON FUNCTION public.amc_get_overview() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_get_overview() TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_get_registry_snapshot()
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
BEGIN
    IF NOT public.is_console_staff() THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    RETURN jsonb_build_object(
        'domains', coalesce((SELECT jsonb_agg(to_jsonb(d) ORDER BY d.domain_id) FROM public.dsu_domains d), '[]'::jsonb),
        'screens', coalesce((SELECT jsonb_agg(to_jsonb(s) ORDER BY s.screen_id) FROM public.ui_screen_registry s), '[]'::jsonb),
        'elements', coalesce((SELECT jsonb_agg(to_jsonb(e) ORDER BY e.screen_id, e.default_order, e.element_id) FROM public.ui_element_registry e), '[]'::jsonb),
        'element_configurations', coalesce((SELECT jsonb_agg(to_jsonb(ec) ORDER BY ec.element_id, ec.status) FROM public.ui_element_configurations ec), '[]'::jsonb),
        'visibility_rules', coalesce((SELECT jsonb_agg(to_jsonb(r) ORDER BY r.element_id, r.priority) FROM public.ui_visibility_rules r), '[]'::jsonb),
        'timers', coalesce((SELECT jsonb_agg(to_jsonb(t) ORDER BY t.timer_id) FROM public.ui_timer_registry t), '[]'::jsonb),
        'timer_configurations', coalesce((SELECT jsonb_agg(to_jsonb(tc) ORDER BY tc.timer_id, tc.status) FROM public.ui_timer_configurations tc), '[]'::jsonb),
        'navigation_items', coalesce((SELECT jsonb_agg(to_jsonb(n) ORDER BY n.nav_surface, n.display_order) FROM public.dsu_navigation_items n), '[]'::jsonb),
        'remote_pages', coalesce((SELECT jsonb_agg(to_jsonb(p) ORDER BY p.page_id) FROM public.ui_page_definitions p), '[]'::jsonb),
        'features', coalesce((SELECT jsonb_agg(to_jsonb(f) ORDER BY f.domain_id, f.feature_id) FROM public.dsu_feature_definitions f), '[]'::jsonb),
        'components', coalesce((SELECT jsonb_agg(to_jsonb(c) ORDER BY c.category, c.component_type) FROM public.dynamic_component_registry c), '[]'::jsonb),
        'actions', coalesce((SELECT jsonb_agg(to_jsonb(a) ORDER BY a.capability_id) FROM public.dynamic_action_registry a), '[]'::jsonb),
        'workflows', coalesce((SELECT jsonb_agg(to_jsonb(w) ORDER BY w.workflow_key) FROM public.dynamic_workflows w), '[]'::jsonb),
        'security_policies', coalesce((SELECT jsonb_agg(to_jsonb(sp) ORDER BY sp.policy_id) FROM public.dsu_security_policies sp), '[]'::jsonb),
        'emergency_controls', coalesce((SELECT jsonb_agg(to_jsonb(em) ORDER BY em.control_id) FROM public.dsu_emergency_controls em), '[]'::jsonb)
    );
END;
$$;

REVOKE ALL ON FUNCTION public.amc_get_registry_snapshot() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_get_registry_snapshot() TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_upsert_element_config(
    p_element_id text,
    p_visibility text,
    p_availability text DEFAULT 'enabled',
    p_content_json jsonb DEFAULT '{}'::jsonb,
    p_localized_content_json jsonb DEFAULT '{}'::jsonb,
    p_presentation_json jsonb DEFAULT '{}'::jsonb,
    p_display_order integer DEFAULT NULL,
    p_variant_key text DEFAULT NULL,
    p_status text DEFAULT 'draft',
    p_reason text DEFAULT 'Updated via AMC'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_el public.ui_element_registry;
    v_screen public.ui_screen_registry;
    v_before jsonb;
    v_row public.ui_element_configurations;
BEGIN
    SELECT * INTO v_el FROM public.ui_element_registry WHERE element_id = btrim(p_element_id);
    IF v_el.element_id IS NULL THEN
        RAISE EXCEPTION 'Element not registered: %', p_element_id USING ERRCODE = 'P0002';
    END IF;
    IF v_el.visibility_support = 'native_only' THEN
        RAISE EXCEPTION 'Element % is native-only: %', v_el.element_id, v_el.native_only_reason USING ERRCODE = '42501';
    END IF;
    SELECT * INTO v_screen FROM public.ui_screen_registry WHERE screen_id = v_el.screen_id;
    IF NOT public.dsu_has_permission(v_screen.domain_id, CASE WHEN p_status = 'published' THEN 'publish' ELSE 'edit' END) THEN
        PERFORM public.dsu_write_audit('element_config_denied', v_screen.domain_id, 'ui_element_configurations', v_el.element_id, v_el.risk_class, NULL, NULL, p_reason, 'denied');
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    IF p_status NOT IN ('draft', 'published') THEN RAISE EXCEPTION 'Invalid status' USING ERRCODE = '22023'; END IF;
    IF p_visibility NOT IN ('visible', 'hidden', 'conditional') THEN RAISE EXCEPTION 'Invalid visibility' USING ERRCODE = '22023'; END IF;
    IF p_availability NOT IN ('enabled', 'disabled', 'maintenance', 'limited') THEN RAISE EXCEPTION 'Invalid availability' USING ERRCODE = '22023'; END IF;
    IF octet_length(coalesce(p_content_json, '{}'::jsonb)::text) > 16384 THEN
        RAISE EXCEPTION 'Element content exceeds 16 KB limit' USING ERRCODE = '22023';
    END IF;

    SELECT to_jsonb(ec) INTO v_before FROM public.ui_element_configurations ec WHERE element_id = v_el.element_id AND status = p_status;

    INSERT INTO public.ui_element_configurations (
        element_id, status, visibility, availability, content_json, localized_content_json,
        presentation_json, display_order, variant_key, fallback_visibility, change_reason, updated_by, updated_at
    ) VALUES (
        v_el.element_id, p_status, p_visibility, p_availability,
        coalesce(p_content_json, '{}'::jsonb), coalesce(p_localized_content_json, '{}'::jsonb),
        coalesce(p_presentation_json, '{}'::jsonb), p_display_order, p_variant_key,
        v_el.default_visibility, p_reason, v_uid, now()
    )
    ON CONFLICT (element_id, status) DO UPDATE SET
        visibility = EXCLUDED.visibility,
        availability = EXCLUDED.availability,
        content_json = EXCLUDED.content_json,
        localized_content_json = EXCLUDED.localized_content_json,
        presentation_json = EXCLUDED.presentation_json,
        display_order = EXCLUDED.display_order,
        variant_key = EXCLUDED.variant_key,
        change_reason = EXCLUDED.change_reason,
        updated_by = v_uid,
        updated_at = now()
    RETURNING * INTO v_row;

    PERFORM public.dsu_write_audit('element_config_upserted', v_screen.domain_id, 'ui_element_configurations', v_el.element_id, v_el.risk_class, v_before, to_jsonb(v_row), p_reason, 'ok');
    RETURN jsonb_build_object('ok', true, 'element', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.amc_upsert_element_config(text, text, text, jsonb, jsonb, jsonb, integer, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_upsert_element_config(text, text, text, jsonb, jsonb, jsonb, integer, text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_upsert_timer_config(
    p_timer_id text,
    p_visibility text,
    p_duration_seconds integer DEFAULT NULL,
    p_display_format text DEFAULT 'mm:ss',
    p_warning_enabled boolean DEFAULT true,
    p_warning_threshold_seconds integer DEFAULT 30,
    p_warning_message text DEFAULT '',
    p_expiry_message text DEFAULT '',
    p_status text DEFAULT 'draft',
    p_reason text DEFAULT 'Updated timer via AMC'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_tr public.ui_timer_registry;
    v_screen public.ui_screen_registry;
    v_row public.ui_timer_configurations;
BEGIN
    SELECT * INTO v_tr FROM public.ui_timer_registry WHERE timer_id = btrim(p_timer_id);
    IF v_tr.timer_id IS NULL THEN RAISE EXCEPTION 'Timer not registered' USING ERRCODE = 'P0002'; END IF;
    SELECT * INTO v_screen FROM public.ui_screen_registry WHERE screen_id = v_tr.screen_id;
    IF NOT public.dsu_has_permission(v_screen.domain_id, CASE WHEN p_status = 'published' THEN 'publish' ELSE 'edit' END) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    IF p_duration_seconds IS NOT NULL THEN
        IF NOT v_tr.allow_duration_override THEN
            RAISE EXCEPTION 'Timer % is server-authoritative and duration cannot be overridden remotely', v_tr.timer_id USING ERRCODE = '42501';
        END IF;
        IF p_duration_seconds < v_tr.min_duration_seconds OR p_duration_seconds > v_tr.max_duration_seconds THEN
            RAISE EXCEPTION 'Timer duration out of allowed bounds [%, %]', v_tr.min_duration_seconds, v_tr.max_duration_seconds USING ERRCODE = '22023';
        END IF;
    END IF;

    INSERT INTO public.ui_timer_configurations (
        timer_id, status, visibility, duration_seconds, display_format,
        warning_enabled, warning_threshold_seconds, warning_message, expiry_message, updated_by, updated_at
    ) VALUES (
        v_tr.timer_id, p_status, p_visibility, p_duration_seconds, p_display_format,
        p_warning_enabled, GREATEST(p_warning_threshold_seconds, 0), left(coalesce(p_warning_message, ''), 240),
        left(coalesce(p_expiry_message, ''), 240), v_uid, now()
    )
    ON CONFLICT (timer_id, status) DO UPDATE SET
        visibility = EXCLUDED.visibility,
        duration_seconds = EXCLUDED.duration_seconds,
        display_format = EXCLUDED.display_format,
        warning_enabled = EXCLUDED.warning_enabled,
        warning_threshold_seconds = EXCLUDED.warning_threshold_seconds,
        warning_message = EXCLUDED.warning_message,
        expiry_message = EXCLUDED.expiry_message,
        updated_by = v_uid,
        updated_at = now()
    RETURNING * INTO v_row;

    PERFORM public.dsu_write_audit('timer_config_upserted', v_screen.domain_id, 'ui_timer_configurations', v_tr.timer_id, v_tr.risk_class, NULL, to_jsonb(v_row), p_reason, 'ok');
    RETURN jsonb_build_object('ok', true, 'timer', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.amc_upsert_timer_config(text, text, integer, text, boolean, integer, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_upsert_timer_config(text, text, integer, text, boolean, integer, text, text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_upsert_visibility_rule(
    p_rule_id text,
    p_element_id text,
    p_display_name text,
    p_priority integer,
    p_match_mode text,
    p_conditions_json jsonb,
    p_outcome_visibility text,
    p_conflict_policy text DEFAULT 'highest_priority',
    p_fallback_visibility text DEFAULT 'visible',
    p_is_enabled boolean DEFAULT true,
    p_status text DEFAULT 'draft',
    p_reason text DEFAULT 'Updated visibility rule via AMC'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_el public.ui_element_registry;
    v_screen public.ui_screen_registry;
    v_row public.ui_visibility_rules;
    v_raw text := coalesce(p_conditions_json, '{}'::jsonb)::text;
BEGIN
    SELECT * INTO v_el FROM public.ui_element_registry WHERE element_id = btrim(p_element_id);
    IF v_el.element_id IS NULL THEN RAISE EXCEPTION 'Element not registered' USING ERRCODE = 'P0002'; END IF;
    IF v_el.visibility_support = 'native_only' THEN RAISE EXCEPTION 'Native-only element cannot use visibility rules' USING ERRCODE = '42501'; END IF;
    SELECT * INTO v_screen FROM public.ui_screen_registry WHERE screen_id = v_el.screen_id;
    IF NOT public.dsu_has_permission(v_screen.domain_id, CASE WHEN p_status = 'published' THEN 'publish' ELSE 'edit' END) THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    IF octet_length(v_raw) > 8192 THEN RAISE EXCEPTION 'Rule AST exceeds 8 KB bound' USING ERRCODE = '22023'; END IF;
    IF v_raw ~* '(javascript:|<script|\bdrop\s+table\b|\bdelete\s+from\b|\bselect\s+\*|\beval\s*\()' THEN
        RAISE EXCEPTION 'Unsafe expression detected in visibility rule' USING ERRCODE = '22023';
    END IF;

    INSERT INTO public.ui_visibility_rules (
        rule_id, element_id, display_name, priority, match_mode, conditions_json,
        outcome_visibility, conflict_policy, fallback_visibility, is_enabled, status, updated_by, updated_at
    ) VALUES (
        btrim(p_rule_id), v_el.element_id, left(coalesce(p_display_name, ''), 120), p_priority,
        p_match_mode, coalesce(p_conditions_json, '{}'::jsonb), p_outcome_visibility,
        p_conflict_policy, p_fallback_visibility, p_is_enabled, p_status, v_uid, now()
    )
    ON CONFLICT (rule_id) DO UPDATE SET
        element_id = EXCLUDED.element_id, display_name = EXCLUDED.display_name,
        priority = EXCLUDED.priority, match_mode = EXCLUDED.match_mode,
        conditions_json = EXCLUDED.conditions_json, outcome_visibility = EXCLUDED.outcome_visibility,
        conflict_policy = EXCLUDED.conflict_policy, fallback_visibility = EXCLUDED.fallback_visibility,
        is_enabled = EXCLUDED.is_enabled, status = EXCLUDED.status,
        updated_by = v_uid, updated_at = now()
    RETURNING * INTO v_row;

    PERFORM public.dsu_write_audit('visibility_rule_upserted', v_screen.domain_id, 'ui_visibility_rules', v_row.rule_id, v_el.risk_class, NULL, to_jsonb(v_row), p_reason, 'ok');
    RETURN jsonb_build_object('ok', true, 'rule', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.amc_upsert_visibility_rule(text, text, text, integer, text, jsonb, text, text, text, boolean, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_upsert_visibility_rule(text, text, text, integer, text, jsonb, text, text, text, boolean, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_toggle_emergency_control(
    p_control_id text,
    p_is_active boolean,
    p_reason text,
    p_title text DEFAULT NULL,
    p_message text DEFAULT NULL,
    p_expires_in_minutes integer DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_before jsonb;
    v_row public.dsu_emergency_controls;
BEGIN
    IF NOT public.dsu_has_permission('emergency', 'emergency') THEN
        PERFORM public.dsu_write_audit('emergency_denied', 'emergency', 'dsu_emergency_controls', btrim(p_control_id), 'critical', NULL, NULL, p_reason, 'denied');
        RAISE EXCEPTION 'Forbidden: emergency permission required' USING ERRCODE = '42501';
    END IF;
    IF char_length(btrim(coalesce(p_reason, ''))) < 5 THEN
        RAISE EXCEPTION 'Mandatory reason (min 5 chars) required for emergency control changes' USING ERRCODE = '22023';
    END IF;

    SELECT to_jsonb(e) INTO v_before FROM public.dsu_emergency_controls e WHERE control_id = btrim(p_control_id);
    IF v_before IS NULL THEN RAISE EXCEPTION 'Emergency control not found' USING ERRCODE = 'P0002'; END IF;

    UPDATE public.dsu_emergency_controls
       SET is_active = p_is_active,
           title = coalesce(nullif(btrim(p_title), ''), title),
           message = coalesce(nullif(btrim(p_message), ''), message),
           reason = btrim(p_reason),
           starts_at = CASE WHEN p_is_active THEN now() ELSE starts_at END,
           expires_at = CASE
               WHEN NOT p_is_active THEN NULL
               WHEN p_expires_in_minutes IS NOT NULL AND p_expires_in_minutes > 0 THEN now() + make_interval(mins => LEAST(p_expires_in_minutes, 10080))
               ELSE NULL
           END,
           activated_by = CASE WHEN p_is_active THEN v_uid ELSE activated_by END,
           deactivated_by = CASE WHEN NOT p_is_active THEN v_uid ELSE deactivated_by END,
           updated_at = now()
     WHERE control_id = btrim(p_control_id)
     RETURNING * INTO v_row;

    PERFORM public.dsu_write_audit(
        CASE WHEN p_is_active THEN 'emergency_activated' ELSE 'emergency_deactivated' END,
        'emergency', 'dsu_emergency_controls', v_row.control_id, 'critical',
        v_before, to_jsonb(v_row), p_reason, 'ok'
    );
    RETURN jsonb_build_object('ok', true, 'control', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.amc_toggle_emergency_control(text, boolean, text, text, text, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_toggle_emergency_control(text, boolean, text, text, text, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_publish_bundle(
    p_change_summary text,
    p_change_reason text,
    p_rollout_percentage integer DEFAULT 100,
    p_risk_class text DEFAULT 'moderate',
    p_min_app_version_code integer DEFAULT 100,
    p_expires_in_days integer DEFAULT 90
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_next_ver integer;
    v_prev_ver integer;
    v_bundle_id text;
    v_payload jsonb;
    v_raw text;
    v_checksum text;
    v_bundle public.dsu_config_bundles;
BEGIN
    IF NOT public.dsu_has_permission('ui_screens', 'publish') AND NOT public.is_console_executive() THEN
        PERFORM public.dsu_write_audit('bundle_publish_denied', 'ui_screens', 'dsu_config_bundles', 'next', p_risk_class, NULL, NULL, p_change_reason, 'denied');
        RAISE EXCEPTION 'Forbidden: publish permission required' USING ERRCODE = '42501';
    END IF;
    IF char_length(btrim(coalesce(p_change_summary, ''))) < 3 THEN
        RAISE EXCEPTION 'Change summary is required' USING ERRCODE = '22023';
    END IF;
    IF p_risk_class IN ('high', 'critical') AND char_length(btrim(coalesce(p_change_reason, ''))) < 5 THEN
        RAISE EXCEPTION 'Change reason is required for high/critical releases' USING ERRCODE = '22023';
    END IF;

    SELECT coalesce(max(bundle_version), 0) INTO v_prev_ver FROM public.dsu_config_bundles;
    v_next_ver := v_prev_ver + 1;
    v_bundle_id := 'hyper_dsu_bundle_v' || v_next_ver::text;
    v_payload := public.dsu_build_bundle_payload(v_next_ver, '2.0');
    v_raw := v_payload::text;
    IF octet_length(v_raw) > 262144 THEN
        RAISE EXCEPTION 'Bundle payload exceeds 256 KB client limit' USING ERRCODE = '22023';
    END IF;
    v_checksum := public.dsu_compute_payload_sha256(v_raw);

    INSERT INTO public.dsu_config_bundles (
        bundle_id, bundle_version, schema_version, min_app_schema_version,
        min_app_version_code, min_android_api, required_capabilities,
        status, risk_class, payload_json, payload_raw, integrity_checksum,
        signature_algorithm, rollout_percentage, targeting_rule_id,
        parent_bundle_version, change_summary, change_reason,
        issued_at, expires_at, published_by, published_at, created_by
    ) VALUES (
        v_bundle_id, v_next_ver, '2.0', '1.0',
        GREATEST(coalesce(p_min_app_version_code, 100), 1), 24,
        ARRAY['element_registry_v1', 'timer_manager_v1', 'visibility_rules_v1', 'dynamic_ui_v1'],
        'published', p_risk_class, v_payload, v_raw, v_checksum,
        'NONE', LEAST(GREATEST(coalesce(p_rollout_percentage, 100), 1), 100), 'global_all',
        CASE WHEN v_prev_ver > 0 THEN v_prev_ver ELSE NULL END,
        btrim(p_change_summary), btrim(coalesce(p_change_reason, p_change_summary)),
        now(), now() + make_interval(days => LEAST(GREATEST(coalesce(p_expires_in_days, 90), 1), 365)),
        v_uid, now(), v_uid
    ) RETURNING * INTO v_bundle;

    INSERT INTO public.dsu_config_versions (
        bundle_id, bundle_version, schema_version, min_app_schema_version,
        min_app_version_code, required_capabilities, payload_json, payload_raw,
        integrity_checksum, signature_algorithm, parent_bundle_version,
        change_summary, change_reason, risk_class, published_by, published_at
    ) VALUES (
        v_bundle.bundle_id, v_bundle.bundle_version, v_bundle.schema_version, v_bundle.min_app_schema_version,
        v_bundle.min_app_version_code, v_bundle.required_capabilities, v_bundle.payload_json, v_bundle.payload_raw,
        v_bundle.integrity_checksum, v_bundle.signature_algorithm, v_bundle.parent_bundle_version,
        v_bundle.change_summary, v_bundle.change_reason, v_bundle.risk_class, v_uid, now()
    );

    -- Touch legacy configuration updated_at so older clients invalidate too
    UPDATE public.dynamic_ui_configurations SET updated_at = now() WHERE config_key = 'support_assistant_default';

    INSERT INTO public.dsu_publish_events (bundle_id, bundle_version, event_type, actor_user_id, outcome, summary)
    VALUES (v_bundle.bundle_id, v_bundle.bundle_version, 'published', v_uid, 'ok', v_bundle.change_summary);

    PERFORM public.dsu_write_audit('bundle_published', 'ui_screens', 'dsu_config_bundles', v_bundle.bundle_id, v_bundle.risk_class, NULL, jsonb_build_object('bundle_version', v_bundle.bundle_version, 'checksum', v_checksum), p_change_reason, 'ok');

    RETURN jsonb_build_object(
        'ok', true,
        'bundle_id', v_bundle.bundle_id,
        'bundle_version', v_bundle.bundle_version,
        'integrity_checksum', v_bundle.integrity_checksum,
        'published_at', v_bundle.published_at
    );
END;
$$;

REVOKE ALL ON FUNCTION public.amc_publish_bundle(text, text, integer, text, integer, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_publish_bundle(text, text, integer, text, integer, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_attach_bundle_signature(
    p_bundle_version integer,
    p_signing_key_id text,
    p_signature_base64 text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_key public.dsu_signing_keys;
BEGIN
    IF NOT public.is_console_executive() THEN
        RAISE EXCEPTION 'Forbidden: owner/ceo permission required to attach bundle signatures' USING ERRCODE = '42501';
    END IF;
    SELECT * INTO v_key FROM public.dsu_signing_keys WHERE key_id = btrim(p_signing_key_id) AND status = 'active';
    IF v_key.key_id IS NULL THEN RAISE EXCEPTION 'Active signing key not found' USING ERRCODE = 'P0002'; END IF;
    IF char_length(btrim(coalesce(p_signature_base64, ''))) < 32 THEN
        RAISE EXCEPTION 'Invalid signature payload' USING ERRCODE = '22023';
    END IF;

    UPDATE public.dsu_config_bundles
       SET signing_key_id = v_key.key_id,
           signature_algorithm = v_key.algorithm,
           signature_base64 = btrim(p_signature_base64),
           updated_at = now()
     WHERE bundle_version = p_bundle_version;
    IF NOT FOUND THEN RAISE EXCEPTION 'Bundle version not found' USING ERRCODE = 'P0002'; END IF;

    INSERT INTO public.dsu_publish_events (bundle_id, bundle_version, event_type, actor_user_id, outcome, summary)
    VALUES ('hyper_dsu_bundle_v' || p_bundle_version::text, p_bundle_version, 'signed', v_uid, 'ok', 'Attached signature using key ' || v_key.key_id);

    PERFORM public.dsu_write_audit('bundle_signed', 'security_policies', 'dsu_config_bundles', p_bundle_version::text, 'critical', NULL, jsonb_build_object('signing_key_id', v_key.key_id, 'algorithm', v_key.algorithm), 'External signature attached', 'ok');
    RETURN jsonb_build_object('ok', true, 'bundle_version', p_bundle_version, 'signing_key_id', v_key.key_id);
END;
$$;

REVOKE ALL ON FUNCTION public.amc_attach_bundle_signature(integer, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_attach_bundle_signature(integer, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_rollback_bundle(
    p_target_bundle_version integer,
    p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_uid uuid := (select auth.uid());
    v_target public.dsu_config_versions;
    v_next_ver integer;
    v_bundle public.dsu_config_bundles;
BEGIN
    IF NOT public.dsu_has_permission('ui_screens', 'rollback') AND NOT public.is_console_executive() THEN
        PERFORM public.dsu_write_audit('bundle_rollback_denied', 'ui_screens', 'dsu_config_bundles', p_target_bundle_version::text, 'high', NULL, NULL, p_reason, 'denied');
        RAISE EXCEPTION 'Forbidden: rollback permission required' USING ERRCODE = '42501';
    END IF;
    IF char_length(btrim(coalesce(p_reason, ''))) < 5 THEN
        RAISE EXCEPTION 'Rollback reason (min 5 chars) is required' USING ERRCODE = '22023';
    END IF;

    SELECT * INTO v_target FROM public.dsu_config_versions WHERE bundle_version = p_target_bundle_version;
    IF v_target.id IS NULL THEN RAISE EXCEPTION 'Target bundle version not found in immutable history' USING ERRCODE = 'P0002'; END IF;

    SELECT coalesce(max(bundle_version), 0) + 1 INTO v_next_ver FROM public.dsu_config_bundles;

    INSERT INTO public.dsu_config_bundles (
        bundle_id, bundle_version, schema_version, min_app_schema_version,
        min_app_version_code, max_app_version_code, required_capabilities,
        status, risk_class, payload_json, payload_raw, integrity_checksum,
        signature_algorithm, rollout_percentage, targeting_rule_id,
        parent_bundle_version, rolled_back_from_version, change_summary, change_reason,
        issued_at, expires_at, published_by, published_at, created_by
    ) VALUES (
        'hyper_dsu_bundle_v' || v_next_ver::text, v_next_ver, v_target.schema_version, v_target.min_app_schema_version,
        v_target.min_app_version_code, v_target.max_app_version_code, v_target.required_capabilities,
        'published', 'high', v_target.payload_json, v_target.payload_raw, v_target.integrity_checksum,
        'NONE', 100, 'global_all',
        v_next_ver - 1, p_target_bundle_version,
        'Rolled back to bundle v' || p_target_bundle_version::text, btrim(p_reason),
        now(), now() + interval '90 days', v_uid, now(), v_uid
    ) RETURNING * INTO v_bundle;

    INSERT INTO public.dsu_config_versions (
        bundle_id, bundle_version, schema_version, min_app_schema_version,
        min_app_version_code, max_app_version_code, required_capabilities,
        payload_json, payload_raw, integrity_checksum, signature_algorithm,
        parent_bundle_version, rolled_back_from_version, change_summary, change_reason,
        risk_class, published_by, published_at
    ) VALUES (
        v_bundle.bundle_id, v_bundle.bundle_version, v_bundle.schema_version, v_bundle.min_app_schema_version,
        v_bundle.min_app_version_code, v_bundle.max_app_version_code, v_bundle.required_capabilities,
        v_bundle.payload_json, v_bundle.payload_raw, v_bundle.integrity_checksum, 'NONE',
        v_bundle.parent_bundle_version, p_target_bundle_version, v_bundle.change_summary, v_bundle.change_reason,
        'high', v_uid, now()
    );

    UPDATE public.dynamic_ui_configurations SET updated_at = now() WHERE config_key = 'support_assistant_default';

    INSERT INTO public.dsu_publish_events (bundle_id, bundle_version, event_type, actor_user_id, outcome, summary, details_json)
    VALUES (v_bundle.bundle_id, v_bundle.bundle_version, 'rolled_back', v_uid, 'ok', v_bundle.change_summary, jsonb_build_object('restored_from', p_target_bundle_version));

    PERFORM public.dsu_write_audit('bundle_rolled_back', 'ui_screens', 'dsu_config_bundles', v_bundle.bundle_id, 'high', jsonb_build_object('previous_version', v_next_ver - 1), jsonb_build_object('restored_from', p_target_bundle_version, 'new_bundle_version', v_next_ver), p_reason, 'ok');

    RETURN jsonb_build_object('ok', true, 'new_bundle_version', v_next_ver, 'restored_from', p_target_bundle_version, 'integrity_checksum', v_bundle.integrity_checksum);
END;
$$;

REVOKE ALL ON FUNCTION public.amc_rollback_bundle(integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_rollback_bundle(integer, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_list_audit_events(
    p_limit integer DEFAULT 50,
    p_domain_id text DEFAULT NULL,
    p_action text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
BEGIN
    IF NOT public.is_console_staff() THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;
    RETURN coalesce((
        SELECT jsonb_agg(to_jsonb(a) ORDER BY a.created_at DESC)
          FROM (
              SELECT * FROM public.dsu_audit_events
               WHERE (p_domain_id IS NULL OR domain_id = p_domain_id)
                 AND (p_action IS NULL OR action = p_action)
               ORDER BY created_at DESC
               LIMIT LEAST(GREATEST(coalesce(p_limit, 50), 1), 200)
          ) a
    ), '[]'::jsonb);
END;
$$;

REVOKE ALL ON FUNCTION public.amc_list_audit_events(integer, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_list_audit_events(integer, text, text) TO authenticated;

-- -----------------------------------------------------------------------------
-- 15. Add New DSU/AMC Tables to supabase_realtime Publication
-- -----------------------------------------------------------------------------
DO $$
DECLARE
    t text;
BEGIN
    IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
        FOREACH t IN ARRAY ARRAY[
            'dsu_config_bundles',
            'dsu_emergency_controls',
            'dsu_security_policies',
            'dsu_feature_definitions',
            'ui_element_configurations',
            'ui_timer_configurations',
            'dsu_navigation_items'
        ] LOOP
            IF NOT EXISTS (
                SELECT 1 FROM pg_publication_tables
                 WHERE pubname = 'supabase_realtime'
                   AND schemaname = 'public'
                   AND tablename = t
            ) THEN
                EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', t);
            END IF;
        END LOOP;
    END IF;
END;
$$;
