# Hyper eSports — AMC & DSU Foundation Audit and Backend Contracts

Date: 2026-12-29  
Scope: Native Android application + Shared Supabase backend (`mkestgzcyybofaxwcteh`)  
Repository boundary: React Management Console (AMC UI) remains in its **separate repository** and integrates via the backend RPC contracts and Realtime tables documented below.

---

## Status Summary (Source of Truth)

| Area | Status | Notes |
| --- | --- | --- |
| Supabase DSU/AMC v2.0 schema (23 new tables) | **Completed** | Live on remote DB via `20261229000001_amc_dsu_foundation.sql`. All direct client write grants revoked; RLS enabled. |
| Legacy `console_*_dus_*` `'CMD' → 'MCD'` bug fix | **Completed** | Fixed in live DB; `get_dus_client_config('1.0')` stays backward-compatible. |
| Immutable audit & bundle version triggers | **Completed** | `trg_dsu_audit_events_immutable` and `trg_dsu_config_versions_immutable` verified live. |
| Supabase Realtime invalidation channels | **Completed** | 7 new tables added to `supabase_realtime` and Android `SupabaseRealtimeClient.SUBSCRIBED_TABLES`. |
| Android DSU v2.0 Runtime (`DsuRuntimeManager`, `DsuBundleStore`, `DsuCryptoVerifier`, `DsuBundleValidator`, `DsuConditionEvaluator`, `DsuWorkflowEngine`, `DsuTimerManager`, `DsuElementRegistry`) | **Completed** | Atomic `AtomicFile` LKG store with 5-snapshot ring buffer, auto-recovery, rollback, SHA-256 + ECDSA P-256 verifier. |
| Live UI wiring (App Shell, Global Header, Bottom Nav, Home, TournamentCard, Wallet, PaymentOrder, Auth, DynamicPageScreen) | **Completed** | Zero visual change under default bundle; `LocalDsuRuntime` CompositionLocal wired cleanly. |
| Full screen-by-screen UI wiring for remaining secondary screens (Teams, Settings, Profile, Leaderboard, Search, Notifications, TournamentDetails, TransactionDetails, Matches) | **Partially Completed** | All elements are registered in both Supabase and Android `DsuElementRegistry`; secondary screens retain defaults until wired per-screen. |
| Asymmetric bundle signing (server-side ECDSA P-256 private key) | **Blocked (Requires Owner Provisioning)** | Android verifies `SHA256withECDSA` public-key signatures and rejects revoked keys. Postgres holds public keys only in `dsu_signing_keys`. A server-side Edge Function holding the private key in Supabase Secrets must be provisioned before switching `allow_legacy_unsigned_bundle` to `false`. |
| Separate React Management Console (AMC) UI | **Missing (Separate Repository)** | Out of scope for this Android repo; backend contracts below are ready for immediate integration. |
| Duo Partner Invitation Timer (`duo_partner_invitation_expiry`) | **Missing (Future Feature)** | Registered in DB & Android registry with `shipped_in_android = false`; not yet shipped in Android gameplay flow. |
| Friday Cloud LLM | **Not Applicable / Native-only** | Friday currently uses the backend hybrid keyword/KB matcher + local template fallback; no cloud LLM is connected. |
| Physical-device QA & App Links domain verification | **Blocked (Manual Release Step)** | Requires physical device verification and production domain setup. |

---

## 19 Required Audit Outputs (Supplementary PRD §15)

1. **Complete screen inventory with navigation routes (27 screens/surfaces)**  
   `global_shell`, `auth`, `onboarding`, `home`, `search`, `matches`, `tournament_details/{tournamentId}`, `wallet`, `payment_order`, `transaction_details/{orderId}`, `share_receipt_sheet`, `evidence_processing_overlay`, `leaderboard`, `profile`, `player_details`, `teams`, `create_team`, `team_details/{teamId}`, `my_team`, `team_settings`, `notifications`, `settings`, `support`, `ai_support_chat`, `terms`, `privacy`, `dsu_page/{pageId}` (remote page host).
2. **Complete element inventory with stable IDs (79 elements)**  
   Seeded 1:1 in `public.ui_element_registry` and `DsuElementRegistry.kt` using stable dot-notation machine IDs (e.g., `home.title`, `tournament_card.join_button`, `wallet.add_funds_button`, `payment_order.countdown_timer`, `auth.otp_resend_timer`).
3. **Element type and default visibility**  
   Typed via `DsuElementCategory` (26 categories including `page`, `section`, `card`, `field`, `label`, `button`, `text`, `icon`, `image`, `badge`, `counter`, `timer`, `status`, `info_block`, `banner`, `navigation`, `tab`, `chip`, `list`, `empty_state`, `warning_message`). Default visibility matches current shipped UI (`hidden` for optional banners `global.maintenance_banner`, `home.announcement_banner`, `wallet.maintenance_banner`; `visible` for active elements).
4. **Supported visibility controls**  
   `configurable` (show/hide/conditional + enable/disable), `conditional_only` (cannot be blindly hidden without backend/state condition), and `native_only` (immutable; rejected both by SQL `ui_element_configurations` exclusion and Android `DsuBundleValidator` + `DsuRuntimeManager`).
5. **Content customization coverage**  
   Text overrides (`text`, `label`, `title`, `description`, `placeholder`, `content_description`, `prefix`, `join_suffix`, etc.) with per-locale `localized_content` map and safe fallback. All strings pass `DsuBundleValidator.sanitizeText()` blocking `<script>`, `javascript:`, `vbscript:`, `data:text/html`, and destructive SQL strings.
6. **Timer inventory (4 timers)**  
   - `payment_order_expiry` (`payment_order`, shipped = `true`, default `120s`, format `mm:ss`)
   - `otp_resend_cooldown` (`auth`, shipped = `true`, default `45s`, bounded `30..180s`, format `seconds`)
   - `match_start_countdown` (`matches`, shipped = `true`, client display label, format `hh:mm:ss`)
   - `duo_partner_invitation_expiry` (`tournament_details`, shipped = `false`, future contract `60..900s`)
7. **Timer ownership and backend expiry authority**  
   - `payment_order_expiry`: `server_authoritative` (`allow_duration_override = false`). Hiding UI only hides the visual chip; it **never** pauses, extends, disables verification, modifies settlement, or reactivates expired orders.
   - `otp_resend_cooldown`: `hybrid` (bounded client cooldown 30..180s; Supabase Auth enforces server rate limits).
   - `match_start_countdown`: `client_display` (display-only; room credentials remain gated by backend RPC).
   - `duo_partner_invitation_expiry`: `server_authoritative` (future contract).
8. **Page-level visibility coverage**  
   Remote pages (`ui_page_definitions`) render via `DynamicPageScreen` (`dsu_page/{pageId}`) using allowlisted `DsuBlock` types (`DynamicEnvelopeView`). Core native screens with `native_only` (`auth`, `onboarding`, `share_receipt_sheet`, `evidence_processing_overlay`) cannot be hidden.
9. **Section-level visibility coverage**  
   Registered & configurable: `home.filter_strip`, `home.announcement_banner`, `wallet.maintenance_banner`, `wallet.payment_orders_section`, `payment_order.upi_app_list`, `payment_order.evidence_section`, `payment_order.instructions_card`, `settings.appearance_section`, `settings.notifications_section`, `ai_support.starter_cards`, `matches.completed_stats_grid`.
10. **Field-level visibility coverage**  
    Live wired on `TournamentCard` (`game_icon`, `featured_badge`, `schedule_pill`, `title`, `tagline`, `mode_pill`, `format_pill`, `map_pill`, `prize_pool`, `slots_progress`, `join_button`), `WalletScreen` (`balance_total`, `deposit_balance`, `winning_balance`, `add_funds_button`, `withdraw_button`), `PaymentOrderScreen` (`amount_display`, `receiver_name`, `receiver_upi`, `countdown_timer`), `HyperPrimaryTopBar` (`profile_button`, `search_button`, `notifications_button`), `AuthScreen` (`email_option`, `google_option`, `otp_resend_timer`).
11. **Conditional visibility coverage**  
    `DsuConditionEvaluator` evaluates declarative `ALL`/`ANY` groups (max depth 3, max 16 leaves) over allowlisted families (`app`, `feature`, `account`, `tournament`, `payment`, `team`, `segment`, `device`) with safe operators (`eq`, `neq`, `in`, `not_in`, `gt`, `gte`, `lt`, `lte`, `exists`), priority ordering, and `highest_priority` / `deny_wins` / `allow_wins` conflict resolution.
12. **Native-only element inventory with precise technical reasons**  
    - `auth.legal_links` — Mandatory legal consent disclosure required at sign-in.
    - `profile.terms_link` / `profile.privacy_link` — Mandatory legal document entry points.
    - `wallet.restriction_notice` — Mandatory financial transparency notice when account is restricted.
    - `settings.delete_account_button` — Required store policy control for user-initiated account deletion.
    - `settings.logout_button` — Users must always retain ability to sign out.
    - Screens `auth`, `onboarding`, `share_receipt_sheet`, `evidence_processing_overlay` — Native OS/auth/H-SPVRS anti-tamper boundaries.
13. **Existing Android implementation mapping**  
    Reused `DsuModels.kt`, `DsuRepository.kt`, `DsuValidator.kt`, `DynamicUiRenderer.kt`, `SupabaseRealtimeClient.kt`, `SupabaseRestClient.kt`, `HyperViewModel.kt`, `HyperApp.kt`, `CommonComponents.kt`, `HomeScreen.kt`, `TournamentCard.kt`, `WalletScreen.kt`, `PaymentOrderScreen.kt`, `AuthScreen.kt`.
14. **Existing backend schema mapping**  
    Preserved all 7 legacy tables (`dynamic_ui_configurations`, `dynamic_ui_versions`, `dynamic_component_registry`, `dynamic_action_registry`, `dynamic_workflows`, `dynamic_feature_flags`, `dynamic_execution_logs`) + `legal_pages` / `legal_page_versions`, evolved additively with 23 `dsu_*` / `ui_*` tables linked via `linked_legacy_flag_key` and `dsu_build_bundle_payload`.
15. **Existing AMC control mapping**  
    React Management Console repository was not present here; backend RPC contracts below expose full AMC governance (overview, registry snapshot, element/timer/visibility CRUD, emergency controls, publish, attach signature, rollback, audit listing).
16. **Missing capability list**  
    - React Management Console UI (`App Element & Visibility Manager`, Preview Studio, Diff Viewer, Rollout Monitor) in separate repo.
    - Server-side ECDSA P-256 signing Edge Function holding private key in Supabase Secrets.
    - Secondary screen UI hook-ups for registered elements in Teams, Profile, Settings, Leaderboard, Search, Notifications, TournamentDetails, TransactionDetails, Matches.
    - Dedicated Duo Partner Invitation feature & timer (`duo_partner_invitation_expiry`).
17. **Migration impact**  
    Strictly additive migration (`20261229000001_amc_dsu_foundation.sql`); zero destructive column drops or table renames. Default published bundle `hyper_dsu_bundle_v1` (36.6 KB, SHA-256 verified) matches shipped defaults so existing users experience zero visual or behavioral regressions.
18. **Test coverage**  
    - `DsuFoundationUnitTest.kt`: SHA-256 tamper rejection, ECDSA P-256 valid/invalid/revoked signature checks, expiry/downgrade rejection, compatibility/URL/unsafe-pattern/tree-depth validation, `native_only` protection, condition evaluator, workflow cycle/unreachable/action checks, timer invariants, registry uniqueness/coverage.
    - `DsuRuntimeRobolectricTest.kt` (`@Config(sdk = [36])`): AtomicFile persistence, 5-snapshot ring buffer pruning, corrupted active file auto-recovery, rollback restoration, anonymous install hash stability.
19. **Rollout risks**  
    - Unsigned baseline mode (`allow_legacy_unsigned_bundle = true`) should be turned off once owner provisions the ECDSA P-256 signing Edge Function.
    - Older local-only migrations (`20261226000001..03`, `20261227000001..02`, `20261228000011..13`) exist on disk without remote migration history rows; do not run an unguarded `supabase db push` without reconciling migration history first.

---

## Backend RPC Contracts for Separate React Management Console (AMC)

All `amc_*` RPCs require `authenticated` role **and** pass `is_console_staff()` + `dsu_has_permission(domain_id, action)`. `anon` EXECUTE is revoked.

| RPC | Purpose | Key Parameters |
| --- | --- | --- |
| `get_dsu_bundle` (public/client) | Fetch latest compatible published bundle + `payload_raw` + SHA-256 + `live_emergency_controls` | `p_client_schema_version`, `p_app_version_code`, `p_android_api`, `p_cohort_seed` |
| `report_dsu_client_sync` (public/client) | Pseudonymous sync telemetry (no PII/secrets) | `p_client_install_hash`, `p_app_version_code`, `p_app_version_name`, `p_android_api`, `p_schema_version`, `p_applied_bundle_version`, `p_previous_bundle_version`, `p_sync_status`, `p_signature_status`, `p_error_code` |
| `amc_get_overview()` | Dashboard metrics, active bundle, pending counts, sync health | *(none)* |
| `amc_get_registry_snapshot()` | Full screens, elements, configs, timers, nav items, features, visibility rules, emergencies, policies | *(none)* |
| `amc_upsert_element_config(...)` | Draft/publish element visibility, availability, content, localization, presentation, order | `p_element_id`, `p_visibility`, `p_availability`, `p_content_json`, `p_localized_content_json`, `p_presentation_json`, `p_display_order`, `p_variant_key`, `p_status`, `p_reason` |
| `amc_upsert_timer_config(...)` | Draft/publish timer visibility, bounded duration, format, warning/expiry copy (server-auth enforced) | `p_timer_id`, `p_visibility`, `p_duration_seconds`, `p_display_format`, `p_warning_enabled`, `p_warning_threshold_seconds`, `p_warning_message`, `p_expiry_message`, `p_status`, `p_reason` |
| `amc_upsert_visibility_rule(...)` | Create/update declarative ALL/ANY visibility rule | `p_rule_id`, `p_element_id`, `p_display_name`, `p_priority`, `p_match_mode`, `p_conditions_json`, `p_outcome_visibility`, `p_conflict_policy`, `p_fallback_visibility`, `p_is_enabled`, `p_status`, `p_reason` |
| `amc_toggle_emergency_control(...)` | Activate/deactivate global maintenance, deposit/withdrawal/registration pause, security lockdown | `p_control_id`, `p_is_active`, `p_reason`, `p_title`, `p_message`, `p_expires_in_minutes` |
| `amc_publish_bundle(...)` | Snapshot published config into new monotonic immutable `dsu_config_bundles` + `dsu_config_versions` | `p_change_summary`, `p_change_reason`, `p_rollout_percentage`, `p_risk_class`, `p_min_app_version_code`, `p_expires_in_days` |
| `amc_attach_bundle_signature(...)` | Attach server-computed ECDSA P-256 signature to a bundle version | `p_bundle_version`, `p_signing_key_id`, `p_signature_base64` |
| `amc_rollback_bundle(...)` | Restore a prior immutable snapshot as a new monotonic version with full audit trail | `p_target_bundle_version`, `p_reason` |
| `amc_list_audit_events(...)` | Read immutable `dsu_audit_events` | `p_limit`, `p_domain_id`, `p_action` |

### Realtime Channels (`supabase_realtime`)
`dsu_config_bundles`, `dsu_emergency_controls`, `dsu_security_policies`, `dsu_feature_definitions`, `ui_element_configurations`, `ui_timer_configurations`, `dsu_navigation_items`, `dynamic_ui_configurations`, `dynamic_feature_flags`, `dynamic_workflows`, `legal_pages`.
