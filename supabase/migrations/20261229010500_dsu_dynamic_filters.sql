-- =============================================================================
-- Hyper eSports — Backend-Driven Dynamic Filter Catalog (AMC / DSU Extension)
-- Adds ui_filter_groups and ui_filter_options so Home, Matches, Wallet,
-- Notifications, Search, and Support filters are fetched from Supabase with
-- live Realtime updates, offline LKG caching, RBAC management RPCs, and audit logs.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Tables
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.ui_filter_groups (
    group_id text PRIMARY KEY CHECK (group_id ~ '^[a-z0-9_]{2,64}$'),
    screen_id text NOT NULL REFERENCES public.ui_screen_registry(screen_id) ON DELETE RESTRICT,
    domain_id text NOT NULL DEFAULT 'ui_screens' REFERENCES public.dsu_domains(domain_id) ON DELETE RESTRICT,
    display_name text NOT NULL CHECK (char_length(btrim(display_name)) BETWEEN 1 AND 80),
    description text,
    selection_mode text NOT NULL DEFAULT 'single' CHECK (selection_mode IN ('single', 'multi')),
    default_option_id text,
    allow_clear boolean NOT NULL DEFAULT false,
    is_visible boolean NOT NULL DEFAULT true,
    is_enabled boolean NOT NULL DEFAULT true,
    display_order integer NOT NULL DEFAULT 0,
    risk_class text NOT NULL DEFAULT 'low' CHECK (risk_class IN ('low', 'moderate', 'high', 'critical')),
    status text NOT NULL DEFAULT 'published' CHECK (status IN ('draft', 'published', 'archived')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.ui_filter_options (
    group_id text NOT NULL REFERENCES public.ui_filter_groups(group_id) ON DELETE CASCADE,
    option_id text NOT NULL CHECK (option_id ~ '^[A-Za-z0-9_.-]{1,64}$'),
    label text NOT NULL CHECK (char_length(btrim(label)) BETWEEN 1 AND 48),
    short_label text CHECK (short_label IS NULL OR char_length(btrim(short_label)) BETWEEN 1 AND 24),
    description text,
    icon_key text CHECK (icon_key IS NULL OR icon_key ~ '^[a-z0-9_]{1,48}$'),
    filter_rule_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    localized_labels_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    display_order integer NOT NULL DEFAULT 0,
    is_visible boolean NOT NULL DEFAULT true,
    is_enabled boolean NOT NULL DEFAULT true,
    is_default boolean NOT NULL DEFAULT false,
    min_app_version_code integer NOT NULL DEFAULT 100 CHECK (min_app_version_code >= 1),
    status text NOT NULL DEFAULT 'published' CHECK (status IN ('draft', 'published', 'archived')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (group_id, option_id)
);

CREATE INDEX IF NOT EXISTS idx_ui_filter_groups_screen_status_order
    ON public.ui_filter_groups (screen_id, status, display_order);

CREATE INDEX IF NOT EXISTS idx_ui_filter_options_group_status_order
    ON public.ui_filter_options (group_id, status, display_order);

-- Keep updated_at current on direct edits as well as RPC edits
CREATE OR REPLACE FUNCTION public.dsu_touch_updated_at()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_ui_filter_groups_touch_updated_at ON public.ui_filter_groups;
CREATE TRIGGER trg_ui_filter_groups_touch_updated_at
    BEFORE UPDATE ON public.ui_filter_groups
    FOR EACH ROW EXECUTE FUNCTION public.dsu_touch_updated_at();

DROP TRIGGER IF EXISTS trg_ui_filter_options_touch_updated_at ON public.ui_filter_options;
CREATE TRIGGER trg_ui_filter_options_touch_updated_at
    BEFORE UPDATE ON public.ui_filter_options
    FOR EACH ROW EXECUTE FUNCTION public.dsu_touch_updated_at();

-- -----------------------------------------------------------------------------
-- 2. Strict Rule Validation Helper (no arbitrary expressions / code / SQL)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.dsu_validate_filter_rule(p_rule jsonb)
RETURNS boolean
LANGUAGE plpgsql
IMMUTABLE
AS $$
DECLARE
    v_allowed_keys constant text[] := ARRAY[
        'all',
        'game_mode',
        'match_type',
        'special_format',
        'match_rule',
        'status',
        'min_entry_fee',
        'max_entry_fee',
        'free_only',
        'featured_only',
        'recommended_only',
        'has_available_slots',
        'registration_open_only',
        'transaction_type',
        'notification_category',
        'support_category',
        'requires_game_modes',
        'value'
    ];
    v_key text;
BEGIN
    IF p_rule IS NULL THEN
        RETURN false;
    END IF;
    IF jsonb_typeof(p_rule) <> 'object' THEN
        RETURN false;
    END IF;
    IF octet_length(p_rule::text) > 2048 THEN
        RETURN false;
    END IF;
    FOR v_key IN SELECT jsonb_object_keys(p_rule) LOOP
        IF NOT (v_key = ANY(v_allowed_keys)) THEN
            RETURN false;
        END IF;
    END LOOP;
    RETURN true;
END;
$$;

ALTER TABLE public.ui_filter_options
    DROP CONSTRAINT IF EXISTS chk_ui_filter_options_rule_valid;
ALTER TABLE public.ui_filter_options
    ADD CONSTRAINT chk_ui_filter_options_rule_valid
    CHECK (public.dsu_validate_filter_rule(filter_rule_json));

-- -----------------------------------------------------------------------------
-- 3. Row-Level Security (public read of published filters; staff-only RPC writes)
-- -----------------------------------------------------------------------------
ALTER TABLE public.ui_filter_groups ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ui_filter_options ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS ui_filter_groups_public_read ON public.ui_filter_groups;
CREATE POLICY ui_filter_groups_public_read
    ON public.ui_filter_groups
    FOR SELECT
    TO anon, authenticated
    USING (status = 'published');

DROP POLICY IF EXISTS ui_filter_groups_staff_read ON public.ui_filter_groups;
CREATE POLICY ui_filter_groups_staff_read
    ON public.ui_filter_groups
    FOR SELECT
    TO authenticated
    USING (public.is_console_staff());

DROP POLICY IF EXISTS ui_filter_options_public_read ON public.ui_filter_options;
CREATE POLICY ui_filter_options_public_read
    ON public.ui_filter_options
    FOR SELECT
    TO anon, authenticated
    USING (status = 'published');

DROP POLICY IF EXISTS ui_filter_options_staff_read ON public.ui_filter_options;
CREATE POLICY ui_filter_options_staff_read
    ON public.ui_filter_options
    FOR SELECT
    TO authenticated
    USING (public.is_console_staff());

-- -----------------------------------------------------------------------------
-- 4. Seed All Current App Filter Groups & Options (Zero Visual Change Baseline)
-- -----------------------------------------------------------------------------
INSERT INTO public.ui_filter_groups (
    group_id, screen_id, domain_id, display_name, description,
    selection_mode, default_option_id, allow_clear, is_visible, is_enabled, display_order, risk_class, status
) VALUES
    ('home_quick_filters', 'home', 'games_tournaments', 'Home Quick Filters',
     'Horizontal quick filter chips shown above the upcoming tournaments feed on Home.',
     'single', 'ALL', false, true, true, 1, 'low', 'published'),
    ('matches_status_filters', 'matches', 'games_tournaments', 'My Matches Filters',
     'Status filter chips shown on the My Matches screen.',
     'single', 'UPCOMING', false, true, true, 1, 'low', 'published'),
    ('wallet_transaction_filters', 'wallet', 'wallet_economy', 'Wallet Transaction Filters',
     'Transaction type filter chips shown above the wallet ledger.',
     'single', 'ALL', true, true, true, 1, 'low', 'published'),
    ('notifications_category_filters', 'notifications', 'notifications_reminders', 'Notifications Category Filters',
     'Category filter chips shown on the Notifications screen.',
     'single', 'ALL', true, true, true, 1, 'low', 'published'),
    ('search_game_mode_filters', 'search', 'games_tournaments', 'Search — Game Mode',
     'Game mode filter chips inside Search refine panel.',
     'single', 'ANY', true, true, true, 1, 'low', 'published'),
    ('search_match_type_filters', 'search', 'games_tournaments', 'Search — Match Type',
     'Match type filter chips inside Search refine panel.',
     'single', 'ANY', true, true, true, 2, 'low', 'published'),
    ('search_special_format_filters', 'search', 'games_tournaments', 'Search — Special Format',
     'Special format filter chips shown when CS or LW is selected in Search.',
     'single', 'STANDARD', false, true, true, 3, 'low', 'published'),
    ('search_match_rule_filters', 'search', 'games_tournaments', 'Search — Match Rule',
     'Rule filter chips inside Search refine panel.',
     'single', 'ANY', true, true, true, 4, 'low', 'published'),
    ('search_status_filters', 'search', 'games_tournaments', 'Search — Status',
     'Tournament status filter chips inside Search refine panel.',
     'single', 'ANY', true, true, true, 5, 'low', 'published'),
    ('support_ticket_categories', 'support', 'support_friday', 'Support Ticket Categories',
     'Selectable category chips shown in the New Support Request form.',
     'single', 'tournament', false, true, true, 1, 'low', 'published')
ON CONFLICT (group_id) DO NOTHING;

INSERT INTO public.ui_filter_options (
    group_id, option_id, label, filter_rule_json, display_order, is_visible, is_enabled, is_default, status
) VALUES
    -- Home Screen Quick Filters (11 options matching current HomeQuickFilter exactly)
    ('home_quick_filters', 'ALL', 'All', '{"all":true}'::jsonb, 1, true, true, true, 'published'),
    ('home_quick_filters', 'BR_SOLO', 'BR SOLO', '{"game_mode":"BR","match_type":"SOLO"}'::jsonb, 2, true, true, false, 'published'),
    ('home_quick_filters', 'BR_DUO', 'BR DUO', '{"game_mode":"BR","match_type":"DUO"}'::jsonb, 3, true, true, false, 'published'),
    ('home_quick_filters', 'BR_SQUAD', 'BR SQUAD', '{"game_mode":"BR","match_type":"SQUAD"}'::jsonb, 4, true, true, false, 'published'),
    ('home_quick_filters', 'CS_1V1', 'CS 1V1', '{"game_mode":"CS","match_type":"SOLO"}'::jsonb, 5, true, true, false, 'published'),
    ('home_quick_filters', 'CS_2V2', 'CS 2V2', '{"game_mode":"CS","match_type":"DUO"}'::jsonb, 6, true, true, false, 'published'),
    ('home_quick_filters', 'CS_SQUAD', 'CS SQUAD', '{"game_mode":"CS","match_type":"SQUAD"}'::jsonb, 7, true, true, false, 'published'),
    ('home_quick_filters', 'LW_1V1', 'LW 1V1', '{"game_mode":"LW","match_type":"SOLO"}'::jsonb, 8, true, true, false, 'published'),
    ('home_quick_filters', 'LW_2V2', 'LW 2V2', '{"game_mode":"LW","match_type":"DUO"}'::jsonb, 9, true, true, false, 'published'),
    ('home_quick_filters', 'CS_HEADSHOT', 'CS HEADSHOT', '{"game_mode":"CS","match_rule":"ONLY_HEADSHOT"}'::jsonb, 10, true, true, false, 'published'),
    ('home_quick_filters', 'LW_HEADSHOT', 'LW HEADSHOT', '{"game_mode":"LW","match_rule":"ONLY_HEADSHOT"}'::jsonb, 11, true, true, false, 'published'),

    -- Matches Screen Filters (3 options matching MatchesFilter)
    ('matches_status_filters', 'UPCOMING', 'Upcoming', '{"status":"UPCOMING"}'::jsonb, 1, true, true, true, 'published'),
    ('matches_status_filters', 'ONGOING', 'Ongoing', '{"status":"LIVE"}'::jsonb, 2, true, true, false, 'published'),
    ('matches_status_filters', 'COMPLETED', 'Completed', '{"status":"COMPLETED"}'::jsonb, 3, true, true, false, 'published'),

    -- Wallet Transaction Filters (All + 5 TransactionType values)
    ('wallet_transaction_filters', 'ALL', 'All', '{"all":true}'::jsonb, 1, true, true, true, 'published'),
    ('wallet_transaction_filters', 'DEPOSIT', 'Deposit', '{"transaction_type":"DEPOSIT"}'::jsonb, 2, true, true, false, 'published'),
    ('wallet_transaction_filters', 'WITHDRAWAL', 'Withdrawal', '{"transaction_type":"WITHDRAWAL"}'::jsonb, 3, true, true, false, 'published'),
    ('wallet_transaction_filters', 'ENTRY_FEE', 'Entry Fee', '{"transaction_type":"ENTRY_FEE"}'::jsonb, 4, true, true, false, 'published'),
    ('wallet_transaction_filters', 'WINNINGS', 'Winnings', '{"transaction_type":"WINNINGS"}'::jsonb, 5, true, true, false, 'published'),
    ('wallet_transaction_filters', 'REFUND', 'Refund', '{"transaction_type":"REFUND"}'::jsonb, 6, true, true, false, 'published'),

    -- Notifications Category Filters (All + 3 NotificationCategory values)
    ('notifications_category_filters', 'ALL', 'All', '{"all":true}'::jsonb, 1, true, true, true, 'published'),
    ('notifications_category_filters', 'MATCHES', 'Matches', '{"notification_category":"MATCHES"}'::jsonb, 2, true, true, false, 'published'),
    ('notifications_category_filters', 'TEAM', 'Team', '{"notification_category":"TEAM"}'::jsonb, 3, true, true, false, 'published'),
    ('notifications_category_filters', 'WALLET', 'Wallet', '{"notification_category":"WALLET"}'::jsonb, 4, true, true, false, 'published'),

    -- Search — Game Mode
    ('search_game_mode_filters', 'ANY', 'Any', '{"all":true}'::jsonb, 1, true, true, true, 'published'),
    ('search_game_mode_filters', 'BR', 'BR', '{"game_mode":"BR"}'::jsonb, 2, true, true, false, 'published'),
    ('search_game_mode_filters', 'CS', 'CS', '{"game_mode":"CS"}'::jsonb, 3, true, true, false, 'published'),
    ('search_game_mode_filters', 'LW', 'LW', '{"game_mode":"LW"}'::jsonb, 4, true, true, false, 'published'),

    -- Search — Match Type
    ('search_match_type_filters', 'ANY', 'Any', '{"all":true}'::jsonb, 1, true, true, true, 'published'),
    ('search_match_type_filters', 'SOLO', 'Solo', '{"match_type":"SOLO","requires_game_modes":["BR","CS","LW"]}'::jsonb, 2, true, true, false, 'published'),
    ('search_match_type_filters', 'DUO', 'Duo', '{"match_type":"DUO","requires_game_modes":["BR","CS","LW"]}'::jsonb, 3, true, true, false, 'published'),
    ('search_match_type_filters', 'SQUAD', 'Squad', '{"match_type":"SQUAD","requires_game_modes":["BR","CS"]}'::jsonb, 4, true, true, false, 'published'),

    -- Search — Special Format
    ('search_special_format_filters', 'STANDARD', 'Standard', '{"special_format":"STANDARD","requires_game_modes":["CS","LW"]}'::jsonb, 1, true, true, true, 'published'),
    ('search_special_format_filters', 'SIX_VS_SIX', '6v6', '{"special_format":"SIX_VS_SIX","requires_game_modes":["CS"]}'::jsonb, 2, true, true, false, 'published'),
    ('search_special_format_filters', 'ONE_VS_ONE', '1v1', '{"special_format":"ONE_VS_ONE","requires_game_modes":["CS","LW"]}'::jsonb, 3, true, true, false, 'published'),
    ('search_special_format_filters', 'TWO_VS_TWO', '2v2', '{"special_format":"TWO_VS_TWO","requires_game_modes":["CS","LW"]}'::jsonb, 4, true, true, false, 'published'),

    -- Search — Match Rule
    ('search_match_rule_filters', 'ANY', 'Any', '{"all":true}'::jsonb, 1, true, true, true, 'published'),
    ('search_match_rule_filters', 'NORMAL', 'Normal', '{"match_rule":"NORMAL"}'::jsonb, 2, true, true, false, 'published'),
    ('search_match_rule_filters', 'ONLY_HEADSHOT', 'Only Headshot', '{"match_rule":"ONLY_HEADSHOT"}'::jsonb, 3, true, true, false, 'published'),

    -- Search — Tournament Status
    ('search_status_filters', 'ANY', 'Any', '{"all":true}'::jsonb, 1, true, true, true, 'published'),
    ('search_status_filters', 'UPCOMING', 'Upcoming', '{"status":"UPCOMING"}'::jsonb, 2, true, true, false, 'published'),
    ('search_status_filters', 'LIVE', 'Live', '{"status":"LIVE"}'::jsonb, 3, true, true, false, 'published'),
    ('search_status_filters', 'COMPLETED', 'Completed', '{"status":"COMPLETED"}'::jsonb, 4, true, true, false, 'published'),

    -- Support Ticket Categories
    ('support_ticket_categories', 'tournament', 'Tournament', '{"support_category":"Tournament"}'::jsonb, 1, true, true, true, 'published'),
    ('support_ticket_categories', 'payment_wallet', 'Payment & Wallet', '{"support_category":"Payment & Wallet"}'::jsonb, 2, true, true, false, 'published'),
    ('support_ticket_categories', 'account', 'Account', '{"support_category":"Account"}'::jsonb, 3, true, true, false, 'published')
ON CONFLICT (group_id, option_id) DO NOTHING;

-- -----------------------------------------------------------------------------
-- 5. Public Read RPC (Android App & Live Preview)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_dsu_filter_catalog(
    p_screen_id text DEFAULT NULL,
    p_app_version_code integer DEFAULT 100
)
RETURNS jsonb
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
    SELECT coalesce(jsonb_object_agg(
        g.group_id,
        jsonb_build_object(
            'group_id', g.group_id,
            'screen_id', g.screen_id,
            'display_name', g.display_name,
            'selection_mode', g.selection_mode,
            'default_option_id', g.default_option_id,
            'allow_clear', g.allow_clear,
            'is_visible', g.is_visible,
            'is_enabled', g.is_enabled,
            'display_order', g.display_order,
            'options', coalesce((
                SELECT jsonb_agg(
                    jsonb_build_object(
                        'option_id', o.option_id,
                        'label', o.label,
                        'short_label', o.short_label,
                        'description', o.description,
                        'icon_key', o.icon_key,
                        'rule', o.filter_rule_json,
                        'localized_labels', o.localized_labels_json,
                        'display_order', o.display_order,
                        'is_visible', o.is_visible,
                        'is_enabled', o.is_enabled,
                        'is_default', o.is_default,
                        'min_app_version_code', o.min_app_version_code
                    ) ORDER BY o.display_order ASC, o.option_id ASC
                )
                FROM public.ui_filter_options o
                WHERE o.group_id = g.group_id
                  AND o.status = 'published'
                  AND o.min_app_version_code <= GREATEST(coalesce(p_app_version_code, 100), 1)
            ), '[]'::jsonb)
        )
    ), '{}'::jsonb)
    FROM public.ui_filter_groups g
    WHERE g.status = 'published'
      AND (p_screen_id IS NULL OR g.screen_id = p_screen_id);
$$;

REVOKE ALL ON FUNCTION public.get_dsu_filter_catalog(text, integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.get_dsu_filter_catalog(text, integer) TO anon, authenticated;

-- -----------------------------------------------------------------------------
-- 6. AMC Admin RPCs (Authenticated + Least-Privilege RBAC + Immutable Audit)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.amc_list_filter_groups(
    p_screen_id text DEFAULT NULL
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
        SELECT jsonb_agg(
            jsonb_build_object(
                'group_id', g.group_id,
                'screen_id', g.screen_id,
                'domain_id', g.domain_id,
                'display_name', g.display_name,
                'description', g.description,
                'selection_mode', g.selection_mode,
                'default_option_id', g.default_option_id,
                'allow_clear', g.allow_clear,
                'is_visible', g.is_visible,
                'is_enabled', g.is_enabled,
                'display_order', g.display_order,
                'risk_class', g.risk_class,
                'status', g.status,
                'updated_at', g.updated_at,
                'options', coalesce((
                    SELECT jsonb_agg(to_jsonb(o) ORDER BY o.display_order ASC, o.option_id ASC)
                    FROM public.ui_filter_options o
                    WHERE o.group_id = g.group_id
                ), '[]'::jsonb)
            ) ORDER BY g.screen_id ASC, g.display_order ASC, g.group_id ASC
        )
        FROM public.ui_filter_groups g
        WHERE p_screen_id IS NULL OR g.screen_id = p_screen_id
    ), '[]'::jsonb);
END;
$$;

REVOKE ALL ON FUNCTION public.amc_list_filter_groups(text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_list_filter_groups(text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_upsert_filter_group(
    p_group_id text,
    p_screen_id text,
    p_display_name text,
    p_description text DEFAULT NULL,
    p_selection_mode text DEFAULT 'single',
    p_default_option_id text DEFAULT NULL,
    p_allow_clear boolean DEFAULT false,
    p_is_visible boolean DEFAULT true,
    p_is_enabled boolean DEFAULT true,
    p_display_order integer DEFAULT 0,
    p_status text DEFAULT 'published',
    p_domain_id text DEFAULT 'ui_screens',
    p_reason text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_before jsonb;
    v_after jsonb;
BEGIN
    IF NOT public.dsu_has_permission(coalesce(p_domain_id, 'ui_screens'), 'edit') THEN
        RAISE EXCEPTION 'Forbidden: missing edit permission for domain %', p_domain_id USING ERRCODE = '42501';
    END IF;
    IF p_group_id IS NULL OR p_group_id !~ '^[a-z0-9_]{2,64}$' THEN
        RAISE EXCEPTION 'Invalid group_id' USING ERRCODE = '22023';
    END IF;
    IF p_selection_mode NOT IN ('single', 'multi') THEN
        RAISE EXCEPTION 'Invalid selection_mode' USING ERRCODE = '22023';
    END IF;
    IF p_status NOT IN ('draft', 'published', 'archived') THEN
        RAISE EXCEPTION 'Invalid status' USING ERRCODE = '22023';
    END IF;

    SELECT to_jsonb(g) INTO v_before FROM public.ui_filter_groups g WHERE g.group_id = p_group_id;

    INSERT INTO public.ui_filter_groups (
        group_id, screen_id, domain_id, display_name, description,
        selection_mode, default_option_id, allow_clear, is_visible, is_enabled,
        display_order, status
    ) VALUES (
        p_group_id, p_screen_id, coalesce(p_domain_id, 'ui_screens'), btrim(p_display_name),
        NULLIF(btrim(coalesce(p_description, '')), ''),
        p_selection_mode, NULLIF(btrim(coalesce(p_default_option_id, '')), ''),
        coalesce(p_allow_clear, false), coalesce(p_is_visible, true), coalesce(p_is_enabled, true),
        coalesce(p_display_order, 0), p_status
    )
    ON CONFLICT (group_id) DO UPDATE SET
        screen_id = EXCLUDED.screen_id,
        domain_id = EXCLUDED.domain_id,
        display_name = EXCLUDED.display_name,
        description = EXCLUDED.description,
        selection_mode = EXCLUDED.selection_mode,
        default_option_id = EXCLUDED.default_option_id,
        allow_clear = EXCLUDED.allow_clear,
        is_visible = EXCLUDED.is_visible,
        is_enabled = EXCLUDED.is_enabled,
        display_order = EXCLUDED.display_order,
        status = EXCLUDED.status,
        updated_at = now()
    RETURNING to_jsonb(ui_filter_groups) INTO v_after;

    PERFORM public.dsu_write_audit(
        CASE WHEN v_before IS NULL THEN 'filter_group_created' ELSE 'filter_group_updated' END,
        coalesce(p_domain_id, 'ui_screens'), 'ui_filter_groups', p_group_id,
        'low', v_before, v_after, coalesce(NULLIF(btrim(coalesce(p_reason, '')), ''), 'AMC filter group update'), 'ok'
    );

    RETURN v_after;
END;
$$;

REVOKE ALL ON FUNCTION public.amc_upsert_filter_group(text, text, text, text, text, text, boolean, boolean, boolean, integer, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_upsert_filter_group(text, text, text, text, text, text, boolean, boolean, boolean, integer, text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_upsert_filter_option(
    p_group_id text,
    p_option_id text,
    p_label text,
    p_filter_rule_json jsonb DEFAULT '{}'::jsonb,
    p_short_label text DEFAULT NULL,
    p_description text DEFAULT NULL,
    p_icon_key text DEFAULT NULL,
    p_localized_labels_json jsonb DEFAULT '{}'::jsonb,
    p_display_order integer DEFAULT 0,
    p_is_visible boolean DEFAULT true,
    p_is_enabled boolean DEFAULT true,
    p_is_default boolean DEFAULT false,
    p_min_app_version_code integer DEFAULT 100,
    p_status text DEFAULT 'published',
    p_reason text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_domain_id text;
    v_before jsonb;
    v_after jsonb;
BEGIN
    SELECT g.domain_id INTO v_domain_id FROM public.ui_filter_groups g WHERE g.group_id = p_group_id;
    IF v_domain_id IS NULL THEN
        RAISE EXCEPTION 'Unknown filter group: %', p_group_id USING ERRCODE = '22023';
    END IF;
    IF NOT public.dsu_has_permission(v_domain_id, 'edit') THEN
        RAISE EXCEPTION 'Forbidden: missing edit permission for domain %', v_domain_id USING ERRCODE = '42501';
    END IF;
    IF p_option_id IS NULL OR p_option_id !~ '^[A-Za-z0-9_.-]{1,64}$' THEN
        RAISE EXCEPTION 'Invalid option_id' USING ERRCODE = '22023';
    END IF;
    IF NOT public.dsu_validate_filter_rule(coalesce(p_filter_rule_json, '{}'::jsonb)) THEN
        RAISE EXCEPTION 'Invalid filter_rule_json keys or size' USING ERRCODE = '22023';
    END IF;
    IF p_status NOT IN ('draft', 'published', 'archived') THEN
        RAISE EXCEPTION 'Invalid status' USING ERRCODE = '22023';
    END IF;

    SELECT to_jsonb(o) INTO v_before
      FROM public.ui_filter_options o
     WHERE o.group_id = p_group_id AND o.option_id = p_option_id;

    IF coalesce(p_is_default, false) THEN
        UPDATE public.ui_filter_options
           SET is_default = false, updated_at = now()
         WHERE group_id = p_group_id AND option_id <> p_option_id AND is_default = true;
        UPDATE public.ui_filter_groups
           SET default_option_id = p_option_id, updated_at = now()
         WHERE group_id = p_group_id;
    END IF;

    INSERT INTO public.ui_filter_options (
        group_id, option_id, label, short_label, description, icon_key,
        filter_rule_json, localized_labels_json, display_order,
        is_visible, is_enabled, is_default, min_app_version_code, status
    ) VALUES (
        p_group_id, p_option_id, btrim(p_label),
        NULLIF(btrim(coalesce(p_short_label, '')), ''),
        NULLIF(btrim(coalesce(p_description, '')), ''),
        NULLIF(btrim(coalesce(p_icon_key, '')), ''),
        coalesce(p_filter_rule_json, '{}'::jsonb),
        coalesce(p_localized_labels_json, '{}'::jsonb),
        coalesce(p_display_order, 0),
        coalesce(p_is_visible, true), coalesce(p_is_enabled, true),
        coalesce(p_is_default, false), GREATEST(coalesce(p_min_app_version_code, 100), 1),
        p_status
    )
    ON CONFLICT (group_id, option_id) DO UPDATE SET
        label = EXCLUDED.label,
        short_label = EXCLUDED.short_label,
        description = EXCLUDED.description,
        icon_key = EXCLUDED.icon_key,
        filter_rule_json = EXCLUDED.filter_rule_json,
        localized_labels_json = EXCLUDED.localized_labels_json,
        display_order = EXCLUDED.display_order,
        is_visible = EXCLUDED.is_visible,
        is_enabled = EXCLUDED.is_enabled,
        is_default = EXCLUDED.is_default,
        min_app_version_code = EXCLUDED.min_app_version_code,
        status = EXCLUDED.status,
        updated_at = now()
    RETURNING to_jsonb(ui_filter_options) INTO v_after;

    PERFORM public.dsu_write_audit(
        CASE WHEN v_before IS NULL THEN 'filter_option_created' ELSE 'filter_option_updated' END,
        v_domain_id, 'ui_filter_options', p_group_id || ':' || p_option_id,
        'low', v_before, v_after, coalesce(NULLIF(btrim(coalesce(p_reason, '')), ''), 'AMC filter option update'), 'ok'
    );

    RETURN v_after;
END;
$$;

REVOKE ALL ON FUNCTION public.amc_upsert_filter_option(text, text, text, jsonb, text, text, text, jsonb, integer, boolean, boolean, boolean, integer, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_upsert_filter_option(text, text, text, jsonb, text, text, text, jsonb, integer, boolean, boolean, boolean, integer, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_delete_filter_option(
    p_group_id text,
    p_option_id text,
    p_reason text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_domain_id text;
    v_before jsonb;
BEGIN
    SELECT g.domain_id INTO v_domain_id FROM public.ui_filter_groups g WHERE g.group_id = p_group_id;
    IF v_domain_id IS NULL THEN
        RAISE EXCEPTION 'Unknown filter group: %', p_group_id USING ERRCODE = '22023';
    END IF;
    IF NOT public.dsu_has_permission(v_domain_id, 'edit') THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    SELECT to_jsonb(o) INTO v_before
      FROM public.ui_filter_options o
     WHERE o.group_id = p_group_id AND o.option_id = p_option_id;
    IF v_before IS NULL THEN
        RETURN jsonb_build_object('ok', false, 'reason', 'not_found');
    END IF;

    DELETE FROM public.ui_filter_options WHERE group_id = p_group_id AND option_id = p_option_id;

    PERFORM public.dsu_write_audit(
        'filter_option_deleted', v_domain_id, 'ui_filter_options', p_group_id || ':' || p_option_id,
        'moderate', v_before, NULL, coalesce(NULLIF(btrim(coalesce(p_reason, '')), ''), 'AMC filter option delete'), 'ok'
    );

    RETURN jsonb_build_object('ok', true, 'deleted', p_option_id);
END;
$$;

REVOKE ALL ON FUNCTION public.amc_delete_filter_option(text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_delete_filter_option(text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.amc_reorder_filter_options(
    p_group_id text,
    p_option_ids text[],
    p_reason text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'public', 'pg_catalog'
AS $$
DECLARE
    v_domain_id text;
    v_idx integer := 1;
    v_opt_id text;
BEGIN
    SELECT g.domain_id INTO v_domain_id FROM public.ui_filter_groups g WHERE g.group_id = p_group_id;
    IF v_domain_id IS NULL THEN
        RAISE EXCEPTION 'Unknown filter group: %', p_group_id USING ERRCODE = '22023';
    END IF;
    IF NOT public.dsu_has_permission(v_domain_id, 'edit') THEN
        RAISE EXCEPTION 'Forbidden' USING ERRCODE = '42501';
    END IF;

    FOREACH v_opt_id IN ARRAY coalesce(p_option_ids, ARRAY[]::text[]) LOOP
        UPDATE public.ui_filter_options
           SET display_order = v_idx, updated_at = now()
         WHERE group_id = p_group_id AND option_id = v_opt_id;
        v_idx := v_idx + 1;
    END LOOP;

    PERFORM public.dsu_write_audit(
        'filter_options_reordered', v_domain_id, 'ui_filter_groups', p_group_id,
        'low', NULL, jsonb_build_object('order', to_jsonb(p_option_ids)),
        coalesce(NULLIF(btrim(coalesce(p_reason, '')), ''), 'AMC filter option reorder'), 'ok'
    );

    RETURN jsonb_build_object('ok', true, 'group_id', p_group_id, 'count', v_idx - 1);
END;
$$;

REVOKE ALL ON FUNCTION public.amc_reorder_filter_options(text, text[], text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.amc_reorder_filter_options(text, text[], text) TO authenticated;

-- -----------------------------------------------------------------------------
-- 7. Include Filters Inside dsu_build_bundle_payload for Signed Bundles/Rollback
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
    v_filters jsonb;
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

    v_filters := public.get_dsu_filter_catalog(NULL, 100);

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
        'legal_pages', v_legal,
        'filters', v_filters
    );
END;
$$;

REVOKE ALL ON FUNCTION public.dsu_build_bundle_payload(integer, text) FROM PUBLIC, anon, authenticated;

-- -----------------------------------------------------------------------------
-- 8. Add Filter Tables to supabase_realtime Publication
-- -----------------------------------------------------------------------------
DO $$
DECLARE
    t text;
BEGIN
    IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
        FOREACH t IN ARRAY ARRAY[
            'ui_filter_groups',
            'ui_filter_options'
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
