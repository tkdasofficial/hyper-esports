# Hyper eSports — Production Readiness Audit Report

**Audit Date:** 2026-12-26  
**Project Name:** Hyper eSports  
**Package / Application ID:** `com.heaven.hyperesports` (`namespace = "com.example"`)  
**Version:** `1.0.0-alpha` (versionCode `100`)  
**Supabase Project:** `mkestgzcyybofaxwcteh` (`https://mkestgzcyybofaxwcteh.supabase.co`, Central Europe - Zurich)  
**Google Cloud Project:** `hyperesports` (Number: `242872713837`)

---

## Executive Summary & Verdict

**Overall Verdict: CONDITIONALLY READY (Android Alpha) / BLOCKED for Full Public Launch**

The **Android User Application** and **live Supabase PostgreSQL backend** are solidly architected, compile cleanly, pass all **31 unit/Robolectric tests**, and enforce strict Row Level Security (RLS), 1:1 tournament-to-match integrity, gated room credentials, and atomic RPC-backed mutations. Seven verified bugs across Android and one RLS performance issue in Supabase were fixed and re-verified during this audit.

**Why full public production launch is currently `BLOCKED`:**
1. **React Web Admin Panel is NOT in this repository** (`BACKEND.md` references it as an external repo), so Admin Panel UI workflows could not be audited or tested end-to-end. Only the 18 backend `console_*` RPCs were inspected.
2. **Legal pages are unpublished** (`TERMS_OF_SERVICE` and `PRIVACY_POLICY` both have `is_published = false` in `public.legal_pages`).
3. **No payment gateway / Edge Functions** (`0` Edge Functions deployed); deposits and withdrawals are manual pending-review requests.
4. **Placeholder production domains** remain in `app/src/main/AndroidManifest.xml` (`YOUR_OFFICIAL_DOMAIN`) and Supabase Auth `site_url` (`https://hyper-esports`).
5. **16 of 18 live tournaments have empty/null `scoring_system` JSONB**, leaving scoring tables incomplete on those tournaments.
6. **Release signing is not configured in this environment** (only debug APK verified).

---

## Status Legend

| Status | Meaning |
| --- | --- |
| `VERIFIED` | Inspected and confirmed working against code and/or live backend |
| `FIXED AND RE-VERIFIED` | Bug identified, fixed, and re-verified via build, unit tests, or live query |
| `PARTIALLY VERIFIED` | Backend/UI partially complete or untested on physical device/emulator |
| `BLOCKED` | Requires external repo, owner content, dashboard action, or payment integration |
| `NOT IMPLEMENTED` | Backend or UI capability does not exist in this codebase |

---

## Phase 1 — Complete Project Inventory

### 1.1 Android Application Screens (`HyperRoutes` in `HyperApp.kt`)

Total: **19 route constants / 20 distinct screen composables** (reusable modal sheets and tab helper files excluded: `TeamSheets.kt`, `TournamentDetailsTabContent.kt`).

| # | Route / Screen | Area | Entry Point | Primary Backend Dependencies | Status |
| --- | --- | --- | --- | --- | --- |
| 1 | `AUTH` (`AuthScreen`) | Auth | Unauthenticated launch | `SupabaseAuthRepository` (Google Sign-In via Credential Manager + Email OTP), `get_published_legal_page` | `VERIFIED` |
| 2 | `ONBOARDING` (`OnboardingScreen`) | Onboarding | Post-auth incomplete profile | `profiles`, `user_game_profiles` (note: game card hardcoded to Garena Free Fire) | `PARTIALLY VERIFIED` |
| 3 | `HOME` (`HomeScreen`) | Discovery | Bottom nav tab 1 | `tournaments`, `tournament_registrations` | `FIXED AND RE-VERIFIED` |
| 4 | `HOME` embedded `SearchScreen` | Discovery | Header Search button (inline header transform) | `tournaments` (client-side filter over live catalog) | `VERIFIED` |
| 5 | `MATCHES` (`MatchesScreen`) | Matches | Bottom nav tab 2 | `get_my_registrations`, `get_tournament_matches` | `VERIFIED` |
| 6 | `WALLET` (`WalletScreen`) | Wallet | Bottom nav tab 3 | `wallets`, `transactions`, `request_wallet_deposit`, `request_wallet_withdrawal` | `FIXED AND RE-VERIFIED` |
| 7 | `LEADERBOARD` (`LeaderboardScreen`) | Rankings | Bottom nav tab 4 | `get_leaderboard` RPC | `VERIFIED` |
| 8 | `TOURNAMENT_DETAILS` (`TournamentDetailsScreen`) | Tournaments | Card tap / deep link | `tournaments`, `get_tournament_slots`, `register_for_tournament`, `get_tournament_matches` | `FIXED AND RE-VERIFIED` |
| 9 | `PROFILE` (`ProfileScreen`) | Account | Top bar profile icon | `profiles`, `wallets`, `tournament_registrations`, `teams` | `VERIFIED` |
| 10 | `PLAYER_DETAILS` (`PlayerDetailsScreen`) | Account | Profile menu | `profiles`, `user_game_profiles` | `VERIFIED` |
| 11 | `NOTIFICATIONS` (`NotificationsScreen`) | Notifications | Top bar bell icon | `notifications`, `mark_notification_read`, `mark_all_notifications_read` + permanent local read cache | `VERIFIED` |
| 12 | `SETTINGS` (`SettingsScreen`) | Settings | Profile menu | `user_preferences` + `PreferencesStore` (theme defaults to `SYSTEM` / System Default) | `VERIFIED` |
| 13 | `SUPPORT` (`SupportScreen`) | Support | Profile / Settings | `faqs`, `support_tickets` | `PARTIALLY VERIFIED` |
| 14 | `AI_SUPPORT_CHAT` (`AiSupportChatScreen`) | Support | Support screen | `LocalTemplateSupportEngine` (keyword matcher + FAQs, **not** cloud LLM) + `ai_support_sessions` / `ai_support_messages` | `FIXED AND RE-VERIFIED` |
| 15 | `TERMS` (`LegalScreens.kt`) | Legal | Auth / Settings | `get_published_legal_page('TERMS_OF_SERVICE')` (shows pending banner while unpublished) | `BLOCKED` |
| 16 | `PRIVACY` (`LegalScreens.kt`) | Legal | Auth / Settings | `get_published_legal_page('PRIVACY_POLICY')` (shows pending banner while unpublished) | `BLOCKED` |
| 17 | `TEAMS` (`TeamsScreen`) | Teams | Profile menu | `get_teams_snapshot`, invitations, join requests | `VERIFIED` |
| 18 | `CREATE_TEAM` (`CreateTeamScreen`) | Teams | Teams screen | `SupabaseTeamRepository.uploadTeamLogo` (`team-logos` bucket) + `create_team` RPC | `FIXED AND RE-VERIFIED` |
| 19 | `TEAM_DETAILS` (`TeamDetailsScreen`) | Teams | Teams discovery | `get_teams_snapshot`, `join_or_request_team` | `VERIFIED` |
| 20 | `MY_TEAM` (`MyTeamDashboardScreen`) | Teams | Teams / Profile | `get_teams_snapshot`, member/invite/request RPCs | `VERIFIED` |
| 21 | `TEAM_SETTINGS` (`TeamSettingsScreen`) | Teams | My Team Dashboard | `SupabaseTeamRepository.uploadTeamLogo` + `update_team_info`, `disband_team` | `FIXED AND RE-VERIFIED` |

*(Note: `LegalScreens.kt` houses both `TERMS` and `PRIVACY` routes; `HOME` embeds the inline transformed `SearchScreen`.)*

### 1.2 React Web Admin Panel

- **Status:** `BLOCKED` — **Not present in this repository.** `BACKEND.md` documents it as a separate repository.
- **Backend readiness:** 18 `console_*` SECURITY DEFINER RPCs exist on live Supabase (`console_create_tournament`, `console_credit_match_prize`, `console_invite_staff`, `console_moderate_team`, `console_publish_room_credentials`, `console_refund_registration`, `console_reply_support_ticket`, `console_resolve_match_dispute`, `console_review_wallet_transaction`, `console_set_registration_open`, `console_update_staff_status`, `console_update_tournament_details`, `console_update_tournament_status`, `console_update_user_details`, `console_update_user_status`, `console_upsert_faq`, `console_upsert_legal_page`, `console_verify_match_result`).

### 1.3 Live Supabase Database Inventory (`mkestgzcyybofaxwcteh`)

| Category | Exact Count | Details |
| --- | ---: | --- |
| `public` Tables | **26** | **26 / 26** have RLS enabled |
| Views / Materialized Views | **0 / 0** | None |
| Enums | **0** | Text checks used |
| Foreign Keys | **54** | Verified in `information_schema.table_constraints` |
| Indexes | **112** | Verified in `pg_indexes` |
| `public` RLS Policies | **35** | 4 team `SELECT` policies optimized in migration `20261226000014` |
| `storage.objects` RLS Policies | **4** | `team-logos`: public read, authenticated owner insert/update/delete |
| `public` Functions / RPCs | **70** | 18 `console_*` admin RPCs; only **1** `anon`-executable (`get_published_legal_page`) |
| Triggers (`public` + `auth`) | **29** | Trigger event rows in `information_schema.triggers` (26 `pg_trigger` entries) |
| Storage Buckets | **1** | `team-logos` (public, `102400` bytes / 100 KB, `image/png`, `image/jpeg`, `image/webp`) |
| Realtime Tables | **13** | `faqs`, `match_participants`, `notifications`, `support_tickets`, `team_invitations`, `team_join_requests`, `team_members`, `teams`, `tournament_activity_logs`, `tournament_registrations`, `tournaments`, `transactions`, `wallets` |
| Edge Functions | **0** | None deployed |
| Applied Migrations | **19** | `20261224000001..000002`, `20261225000001..000010`, `20261226000004..000005`, `20261226000010..000014` (local seeds `20261226000001..000003` intentionally unapplied) |

**Exact `public` table list (26):**  
`ai_support_messages`, `ai_support_sessions`, `console_audit_logs`, `console_staff`, `faqs`, `games`, `legal_pages`, `match_disputes`, `match_participants`, `matches`, `notifications`, `payment_transactions`, `profiles`, `support_ticket_messages`, `support_tickets`, `team_invitations`, `team_join_requests`, `team_members`, `teams`, `tournament_activity_logs`, `tournament_registrations`, `tournaments`, `transactions`, `user_game_profiles`, `user_preferences`, `wallets`.

---

## Phase 2 — Frontend-to-Backend Feature Mapping

| Android Feature | Live Supabase Resource / RPC | Operation | Status |
| --- | --- | --- | --- |
| Auth (Google & Email OTP) | `auth.users`, `profiles`, `wallets`, `user_preferences` | OAuth / OTP / Auto-provision | `VERIFIED` |
| Tournament Discovery & Search | `tournaments` (filtered by `status`, `registration_open`, `!isFull`) | `SELECT` + Realtime | `FIXED AND RE-VERIFIED` |
| Tournament Slot Roster | `get_tournament_slots(p_tournament_id)` | `RPC` | `FIXED AND RE-VERIFIED` |
| Tournament Registration | `register_for_tournament` | `RPC` (atomic fee + slot) | `VERIFIED` |
| My Matches & Room Creds | `get_my_registrations`, `get_tournament_matches` | `RPC` | `VERIFIED` |
| Wallet Balance & Ledger | `wallets`, `transactions` | `SELECT` + Realtime | `VERIFIED` |
| Deposit Request (manual) | `request_wallet_deposit` (min 6-char ref) | `RPC` | `FIXED AND RE-VERIFIED` |
| Withdrawal Request (manual) | `request_wallet_withdrawal` (min 5-char ref) | `RPC` | `VERIFIED` |
| Leaderboard | `get_leaderboard` | `RPC` | `VERIFIED` |
| Notifications + Read State | `notifications`, `mark_notification_read`, `mark_all_notifications_read` + `PreferencesStore` | `SELECT` / `RPC` / Local | `VERIFIED` |
| Teams CRUD & Membership | `get_teams_snapshot`, `create_team`, `update_team_info`, invite/request/kick/transfer/leave/disband RPCs | `RPC` + Realtime | `VERIFIED` |
| Team Logo Upload | `storage.objects` (`team-logos` bucket, ≤100 KB, PNG/JPEG/WebP) | `POST` + Public URL | `FIXED AND RE-VERIFIED` |
| Support FAQs & Tickets | `faqs`, `support_tickets` | `SELECT` / `INSERT` | `PARTIALLY VERIFIED` |
| Support Ticket Replies & Match Disputes | `support_ticket_messages`, `match_disputes` | Repo methods exist, no UI | `NOT IMPLEMENTED` |
| Support Chat Assistant | `LocalTemplateSupportEngine` + `ai_support_sessions`, `ai_support_messages` | Keyword engine + DB log | `FIXED AND RE-VERIFIED` |
| Game Catalog | `games` (`SupabaseGameRepository`) | Repo exists, unused by UI | `NOT IMPLEMENTED` |
| Legal Pages | `get_published_legal_page(p_page_type)` | `RPC` (anon-allowed) | `BLOCKED` (unpublished) |
| Preferences Sync | `user_preferences` + `PreferencesStore` | `SELECT` / `UPSERT` | `VERIFIED` |

---

## Phase 3 — Live Data & Tournament Invariant Validation

| Check | Live Result | Status |
| --- | --- | --- |
| 1 Tournament = 1 Match (`tournaments_without_match`) | **0** missing matches out of **18** tournaments | `VERIFIED` |
| Duplicate matches per tournament (`tournaments_multiple_matches`) | **0** | `VERIFIED` |
| Duplicate active registrations | **0** | `VERIFIED` |
| Profiles missing wallet / preferences | **0 / 0** | `VERIFIED` |
| Registration breakdown | `13` total (`confirmed: 7`, `live: 2`, `completed: 4`) | `VERIFIED` |
| Completed matches room credentials hidden | `4 / 4` completed matches have `is_room_published = false` | `VERIFIED` |
| Direct `SELECT` on `matches` table | Restricted by RLS to `is_console_staff()` only | `VERIFIED` |
| Notifications permanent read-state | `3` total, `0` unread, `0` missing `read_at` | `VERIFIED` |
| Solo / Duo participant display rule | `showTeamView = (matchType == SQUAD)`; Solo & Duo never show team section or team name header | `FIXED AND RE-VERIFIED` |
| Registration Open/Closed state | Android parses `registration_open`, hides closed matches on Home, shows `CLOSED` badge and disables Join CTA | `FIXED AND RE-VERIFIED` |
| Scoring system completeness | **16 / 18** tournaments have empty/null `scoring_system` | `BLOCKED` (data authoring) |
| Legal pages publication | `TERMS_OF_SERVICE` & `PRIVACY_POLICY` both `is_published = false` | `BLOCKED` (legal content) |
| Team logo storage objects | `0` objects currently stored (`team-logos` bucket ready) | `VERIFIED` |
| Theme configuration | Light & Dark monochrome palettes implemented; `AppearanceMode.SYSTEM` is initial default | `VERIFIED` |

*(Note: An initial slot SQL check only counted `confirmed`/`checked_in` rows and therefore flagged the 6 `live`/`completed` tournaments as mismatches. Accounting for `live` and `completed` confirmed all 18 tournaments match their active registration counts.)*

---

## Phase 4 — Bugs Found & Fixed

1. **Team logo size limit mismatch (`5 MB` vs `100 KB`)** — `FIXED AND RE-VERIFIED`
   - `TeamModels.kt`: aligned `MAX_TEAM_LOGO_BYTES` from `5L * 1024L * 1024L` to `102400L` (matching Supabase bucket `team-logos` and `SupabaseRestClient.MAX_TEAM_LOGO_BYTES`).
   - `TeamComponents.kt`: updated picker docstring, validation error (`"Image must be 100 KB or smaller."`), and helper label (`"Optional • JPG, PNG, or WEBP up to 100 KB"`).
2. **`uploadTeamLogo()` was never called (local `content://` URIs sent to DB)** — `FIXED AND RE-VERIFIED`
   - `HyperViewModel.kt`: added `resolveTeamLogoUrl()` with bounded streaming read (≤ `102400` bytes), MIME check (`image/jpeg`, `image/png`, `image/webp`), and upload via `SupabaseTeamRepository.uploadTeamLogo()`; wired into both `createTeam()` and `updateCurrentTeamInfo()`.
3. **Deposit reference validation mismatch (`5` vs `6` characters)** — `FIXED AND RE-VERIFIED`
   - `WalletScreen.kt`: enforced minimum **6** characters for deposits (matching `request_wallet_deposit` RPC `6..64` rule) and **5** characters for withdrawals (`request_wallet_withdrawal` `5..80`).
4. **`registration_open` ignored by Android UI** — `FIXED AND RE-VERIFIED`
   - `Models.kt` & `SupabaseRepositories.kt`: added and parsed `registrationOpen: Boolean`.
   - `HomeScreen.kt`: filters out closed registrations from the open matches feed.
   - `TournamentCard.kt` & `TournamentDetailsScreen.kt`: show `CLOSED` badge/button and disable joining when `!registrationOpen` or tournament is not `UPCOMING`.
5. **Duo participant slot header could leak `teamName`** — `FIXED AND RE-VERIFIED`
   - `TournamentDetailsTabContent.kt`: changed non-Squad slot header to `"Player Slot ${slot.slotNumber}"` so Solo and Duo strictly show players only.
6. **Outdated Room Details response in Support Chat** — `FIXED AND RE-VERIFIED`
   - `AiSupportEngine.kt`: replaced obsolete message claiming Room Details was removed with accurate guidance describing gated room credentials in My Matches / Tournament Details (hidden until published and removed after completion).
7. **Supabase RLS `auth_rls_initplan` performance warnings (4 team policies)** — `FIXED AND RE-VERIFIED`
   - Applied and recorded forward migration `supabase/migrations/20261226000014_optimize_team_rls_initplan.sql` wrapping `auth.uid()` as `(select auth.uid())` on `teams_select_policy`, `team_members_select_policy`, `team_invitations_select_policy`, and `team_join_requests_select_policy` with identical access semantics.
   - Re-ran `supabase issues --remote`: `Auth RLS Initialization Plan` warning count dropped to **0**.

---

## Phase 5 — Remaining Supabase Advisor Warnings & Notes

| Severity | Advisor Rule | Assessment |
| --- | --- | --- |
| `WARNING` | Public Can Execute SECURITY DEFINER Function (`get_published_legal_page`) | **Intentional** — required so signed-out users on Auth screen can read published legal documents; SQL filters `is_published = true`. |
| `WARNING` | Leaked Password Protection Disabled | Dashboard setting; app uses passwordless Email OTP + Google Sign-In. Enable in Supabase Auth settings if password auth is ever turned on. |
| `WARNING` | Signed-In Users Can Execute SECURITY DEFINER Function | Expected for RPC-backed architecture; functions enforce internal auth/RBAC checks. |
| `INFO` | Unused Index | Normal for early low-traffic database (`2` users, `18` tournaments). |

---

## Phase 6 — Build & Test Verification

- **`compile_applet`:** `Build succeeded - the applet is compiled`
- **Unit & Robolectric Tests (`./gradlew :app:testDebugUnitTest`):** `BUILD SUCCESSFUL` — **31 / 31 passed, 0 failed, 0 errors, 0 skipped**
  - `AuditFixesUnitTest`: 3 passed
  - `DeepLinkAndAuthTest`: 13 passed
  - `ExampleRobolectricTest`: 1 passed
  - `ExampleUnitTest`: 1 passed
  - `SlotsAndSupportUnitTest`: 4 passed
  - `SupabaseAuthUnitTest`: 9 passed
- **Debug APK copied to:** `artifacts/debug/app-debug.apk` (**27 MB**, built cleanly after all edits)
- **App identity verified:** `metadata.json` (`Hyper eSports`) matches `app/src/main/res/values/strings.xml` (`Hyper eSports`); `applicationId = "com.heaven.hyperesports"`, `versionName = "1.0.0-alpha"`, `versionCode = 100`.
- **Not verified in this container:** Physical device / Android Emulator UI walkthrough and live Google Sign-In / Photo Picker upload interaction (no emulator/ADB available in environment).

---

## Pre-Launch Checklist (Owner Actions)

1. **Audit the external React Web Admin Panel repo** against the 18 `console_*` RPCs and verify end-to-end admin workflows.
2. **Publish `TERMS_OF_SERVICE` and `PRIVACY_POLICY`** via `console_upsert_legal_page` with finalized legal copy.
3. **Populate `scoring_system`** on the 16 remaining tournaments (or enforce non-null defaults when creating tournaments in Admin Panel).
4. **Replace placeholder domains**: update `YOUR_OFFICIAL_DOMAIN` in `app/src/main/AndroidManifest.xml`, host `.well-known/assetlinks.json`, and update Supabase Auth `site_url` from `https://hyper-esports` to your real domain.
5. **Integrate payment gateway + Edge Functions** (if automated UPI/payment verification is required instead of manual pending deposit/withdrawal review).
6. **Wire remaining UI gaps if desired for GA:** ticket message threads (`support_ticket_messages`), match disputes (`match_disputes`), dynamic `games` catalog (`SupabaseGameRepository`), and explicit Squad/Duo team selector during registration.
7. **Configure Release signing keystore** outside source control, verify on physical Android devices (light/dark themes, Google Auth, photo picker team logo upload ≤100 KB, real-time room credential reveal/hide lifecycle), and enable leaked password protection if password login is ever enabled.
8. **Optional security note:** Keep `LocalTemplateSupportEngine` transparently labeled as keyword assistance, or replace with a server-side AI integration if conversational AI support is wanted later.
