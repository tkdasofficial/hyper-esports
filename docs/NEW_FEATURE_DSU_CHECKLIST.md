# Mandatory New-Feature DSU Integration Checklist

Every new Hyper eSports Android feature **must** complete this checklist before being marked production-ready (Parent PRD Appendix B):

- [ ] Stable machine-readable `feature_id` and owning department (`TM`, `EM`, `UTM`, `CSD`, `MCD`) assigned.
- [ ] Screen registered in both `public.ui_screen_registry` and `DsuElementRegistry.screens` (or explicitly documented as `native_only` with technical reason).
- [ ] Every safely configurable UI element, field, label, button, banner, and empty state registered with a stable dot-notation `element_id` in both `public.ui_element_registry` and `DsuElementRegistry.elements`.
- [ ] Required 14 registry fields populated: `element_id`, `screen_id`, `parent_id`, `category`, `capability_version`, `default_visibility`, `visibility_support`, `content_schema`, `presentation_schema`, `conditions_schema`, `action_id`, `risk_class`, `dependencies`, `owner`/`schemaVersion`/`deprecated`.
- [ ] All countdowns/timeouts registered in `public.ui_timer_registry` and `DsuElementRegistry.timers` with explicit `backend_expiry_authority` (`server_authoritative`, `hybrid`, or `client_display`).
- [ ] Default values guarantee safe fallback behavior when offline, when config is missing, or when a rule fails validation.
- [ ] Navigation destinations and deep links added to `DsuElementRegistry.ALLOWED_ROUTES` / `ALLOWED_ROUTE_PREFIXES` and `public.dsu_navigation_items`.
- [ ] Any declarative workflow steps/actions registered in `DsuElementRegistry.ALLOWED_ACTION_IDS` and validated through `DsuWorkflowEngine`.
- [ ] Mandatory backend authorization/RLS/RPC invariants enforced server-side (never rely on hiding a UI element as security).
- [ ] Security risk classification (`low`, `moderate`, `high`, `critical`) assigned and reflected in `dsu_role_permissions`.
- [ ] Offline / LKG behavior tested and documented.
- [ ] Realtime table invalidation and periodic sync recovery verified.
- [ ] Preview, validation, publish, audit logging, and rollback support confirmed.
- [ ] Unit tests (`DsuFoundationUnitTest`-style) and Robolectric tests (`@Config(sdk = [36])`) added.
- [ ] Native-only capabilities (permissions, SDKs, manifest declarations, anti-tamper guards) explicitly labeled as APK-release dependencies.
