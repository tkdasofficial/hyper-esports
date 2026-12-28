# Hyper eSports — Complete Application Audit & Production Documentation

> **Audit Date:** 2026-12-28  
> **Audit Mode:** Strictly read-only, evidence-based audit of the Android workspace and live Supabase project (`mkestgzcyybofaxwcteh`). No application source code, Gradle files, manifests, or database objects were modified during this audit.  
> **Security Notice:** All secrets, tokens, passwords, signing keys, and live receiver UPI IDs are intentionally excluded from this document.

---

## 1. Project Overview

**Hyper eSports** is a native Android competitive esports tournament application built with Kotlin and Jetpack Compose, initially targeting **Garena Free Fire** with an extensible multi-game backend catalog. It connects directly to a live **Supabase** PostgreSQL backend (Auth, PostgREST, RPCs, Realtime WebSockets, and Storage) and integrates:

- **Obsidian Monochrome** Material 3 design system with adaptive layouts (`Compact`, `Medium`, `Expanded`).
- **H-SPVRS** (*Hyper Secure Payment Verification & Recovery System*) for manual-assisted UPI deposits, Android Sharesheet receipt ingestion, bundled offline ML Kit OCR, 9-stage receipt image preprocessing, fraud detection, reconciliation, and audit logging.
- **Friday AI Support Assistant** (backend-driven hybrid keyword/knowledge-base matcher + live caller context + local template fallback; **no live cloud LLM** connected).
- **Dynamic Update System (DUS)** for backend-driven feature flags, UI configurations, and workflows.
- **Teams, Overall Top 100 Leaderboard, Wallet, Support Tickets, Bug Reports, Notifications, and Hyper Auto Reminders**.
- **HNCM** (`:heaven-native-cloud-messaging`) companion library module for device-side messaging (cloud backend migration **not yet applied** live).

This document supersedes the outdated 2026-12-26 snapshot (which recorded 26 tables and 31 tests) and serves as the single authoritative technical and functional reference.

---

## 2. Application Identity and Version

| Property | Value | Source |
| :--- | :--- | :--- |
| App Display Name (`app_name`) | `Hyper eSports` | `app/src/main/res/values/strings.xml` |
| Platform Name (`metadata.json`) | `Hyper eSports` | `metadata.json` |
| Application ID | `com.heaven.hyperesports` | `app/build.gradle.kts` |
| Namespace | `com.example` | `app/build.gradle.kts` |
| Version Name | `1.0.0-alpha` | `app/build.gradle.kts` |
| Version Code | `100` | `app/build.gradle.kts` |
| `minSdk` / `targetSdk` / `compileSdk` | `24` / `37` / `37.0` | `app/build.gradle.kts` |
| Java Compatibility | Java 11 | `app/build.gradle.kts` |
| Custom URI Scheme | `com.heaven.hyperesports://` | `app/src/main/AndroidManifest.xml` |
| Verified App Link Host | `YOUR_OFFICIAL_DOMAIN` (**placeholder**) | `app/src/main/AndroidManifest.xml` |
| Release Keystore (`my-upload-key.jks`) | **Absent** in workspace | Filesystem audit |

**Metadata Drift Found:** `metadata.json` still describes the design system as *"Obsidian Crimson"*, whereas the implemented theme in `ui/theme/` is **Obsidian Monochrome**.

---

## 3. Technology Stack

| Layer | Technology / Library | Version |
| :--- | :--- | :--- |
| Build Tooling | Android Gradle Plugin (AGP) | `9.1.1` |
| Language | Kotlin (built-in AGP Kotlin support) | `2.4.21` |
| Annotation Processing | KSP | `2.3.14` |
| UI Toolkit | Jetpack Compose BOM / Material 3 | `2026.06.01` |
| Navigation | Navigation Compose | `2.8.9` |
| Local DB | Room (Runtime / KTX / Compiler) | `2.7.0` |
| Preferences | Jetpack DataStore | `1.1.7` |
| Background Work | WorkManager | `2.10.0` |
| Networking / Realtime | OkHttp (REST + WebSockets) | `4.10.0` |
| Image Loading | Coil Compose | `2.7.0` |
| QR Generation | ZXing | `3.5.3` |
| Offline OCR | ML Kit Text Recognition (bundled) | `16.0.1` |
| Auth Credentials | AndroidX Credentials / GoogleID | `1.5.0` / `1.1.1` |
| Firebase BOM | Plugin applied; Auth/Firestore/AI deps **commented out** | `35.1.0` |
| Backend | Supabase PostgreSQL (`mkestgzcyybofaxwcteh`, Zurich) | Managed |
| Testing | JUnit4 + Robolectric | Configured in `:app` |

---

## 4. Android Project Architecture

The repository contains two Gradle modules:

1. **`:app`** (`com.example` namespace, `com.heaven.hyperesports` applicationId) — MVVM with manual dependency wiring inside `HyperApplication` / `HyperViewModel`, `StateFlow` UI state, and `collectAsStateWithLifecycle`.
2. **`:heaven-native-cloud-messaging`** (`org.heaven.messaging`, 16 `.kt` files) — Standalone messaging SDK module with local SQLiteOpenHelper database `hncm_local.db`.

### Primary Package Layout (`app/src/main/java/com/example/`)

| Package | Responsibility | Key Files |
| :--- | :--- | :--- |
| root | App entry, lifecycle, HNCM init | `HyperApplication.kt`, `MainActivity.kt` |
| `data/auth` | Email/OTP, Google Sign-In, nonce, encrypted session | `AuthModels.kt`, `AuthRepository.kt`, `GoogleNonceHelper.kt`, `NativeGoogleSignInHelper.kt`, `SecureSessionStore.kt`, `SupabaseAuthService.kt` |
| `data/ai` | Friday AI chat repo, models, local fallback engine | `AiChatRepository.kt`, `AiSupportEngine.kt`, `AiSupportModels.kt` |
| `data/dus` | Dynamic Update System models, validation, repo | `DusModels.kt`, `DusRepository.kt`, `DusValidator.kt` |
| `data/local` | DataStore prefs & active payment recovery state | `PreferencesStore.kt` |
| `data/model` | Domain models for tournaments, wallet, teams, users | `Models.kt`, `TeamModels.kt` |
| `data/payment` | H-SPVRS core, Room v2 DB, QR, UPI URI/detector, storage | `PaymentContinuityDatabase.kt`, `PaymentEvidenceStorage.kt`, `PaymentModels.kt`, `QrCodeGenerator.kt`, `SupabasePaymentRepository.kt`, `UpiAppDetector.kt`, `UpiUriBuilder.kt` |
| `data/payment/hspvrs` | 9-stage preprocessor, ML Kit OCR, normalizer, usage stats | `ReceiptImagePreprocessor.kt`, `TextRecognizerBackend.kt`, `ReceiptTextNormalizer`, `UsageAccessHelper` |
| `data/repository` | Repository interfaces | `Repositories.kt`, `TeamRepository.kt` |
| `data/supabase` | OkHttp REST client, Realtime WS client, mappers, repos | `SupabaseDateFormatter.kt`, `SupabaseRealtimeClient.kt`, `SupabaseRepositories.kt`, `SupabaseRestClient.kt`, `SupabaseTeamRepository.kt` |
| `navigation` | Deep-link & share-intent parsing | `DeepLinkHandler.kt` |
| `reminders` | Local reminders Room DB, scheduler, OEM power helper | `ReminderDatabase.kt`, `HyperAutoRemindersEngine.kt`, `DevicePowerSettingsHelper` |
| `ui/navigation` | `HyperRoutes` (22 routes) & `HyperApp` NavHost | `HyperApp.kt` |
| `ui/screens` | All feature screens, sheets, overlays | 22+ screen/sheet composables |
| `ui/components` | Reusable Obsidian Monochrome components & skeletons | `HyperPrimaryTopBar`, `ChamferedFrameSurface`, `PaymentProcessingOverlay`, `DynamicUiRenderer`, etc. |
| `ui/viewmodel` | Central state holders | `HyperViewModel.kt`, etc. |

---

## 5. Complete Feature Inventory

1. **Authentication & Account Management:** Email/password signup & login, email OTP verification & resend, Google Sign-In via Jetpack `CredentialManager`, nonce helper, encrypted session storage (`SecureSessionStore`), logout confirmation, profile editing (legal name, username, IGN, Free Fire UID). **Not implemented:** Guest login / anonymous access and in-app self-service account deletion.
2. **Home, Discovery & Search:** Home dashboard with featured/upcoming/live/completed tournaments, embedded `SearchScreen` (`search_discoverable_matches`, `search_public_players`), announcements/notifications badge, skeleton/empty/error states.
3. **Games Management:** Live catalog backed by `games`, `game_maps`, `game_match_types`, `game_match_configurations`, `game_scoring_configs`. Currently 1 active game (`Garena Free Fire`).
4. **Tournaments & Matches:** Single-tournament-single-match invariant (`18` tournaments = `18` matches), Solo/Duo/Squad registration (`register_for_tournament`), slot counters, activity logs, match result verification, disputes (`submit_match_dispute`).
5. **Wallet & Economy:** Atomic `wallets` + `transactions` ledger split into Deposit and Winnings balances, transaction type filters, Add Funds (H-SPVRS), Withdrawals (₹50–₹50,000, admin-reviewed).
6. **H-SPVRS Payment Verification:** Backend-driven `payment_config`, exact 6-app official `payment_app_registry` (`registry_version = 2`), 120s payment orders, UPI intent launch & QR code, Android Sharesheet ingestion (image/PDF/text), 9-stage image preprocessing + bundled ML Kit OCR (`16.0.1`), non-dismissible processing overlay, Room v2 continuity DB, DataStore active-order persistence, fraud recovery, reconciliation records, strict status-based actions.
7. **Teams:** Browse teams, search by code (`find_team_by_code`), create team, join/request, invitations, leadership transfer, leave/remove, disband, team logo upload to `team-logos`.
8. **Leaderboard:** Single combined Overall **Top 100** leaderboard using horizontal capsule cards (`rank`, `avatar`, `Display Name`, right-aligned `PTS  N`), fixed personal standing card above bottom nav (`N/A` / `PTS  0` when unranked). No category tabs or monetary amounts.
9. **Support & Friday AI:** Support hub, ticket creation & replies (`support_tickets`, `support_ticket_messages`), bug reports (`bug_reports`) with private attachment upload (`support-attachments`), Friday AI chat (`ai_support_sessions`, `ai_support_messages`, `match_support_assistant`, thumbs feedback, clear chat) with local template fallback.
10. **Notifications & Reminders:** Live `notifications` center with permanent read-state triggers, batch read RPCs, and local **Hyper Auto Reminders** (`ReminderDatabase` v1 + WorkManager/power settings helper).
11. **Settings & Legal:** Theme selector (`System`, `Light`, `Dark`), notification & security toggles, system notification/battery settings links, Terms & Privacy viewer (`get_published_legal_page`), logout dialog.
12. **Dynamic Update System (DUS):** Client config validation (`DusValidator`), 7 feature flags, 5 workflows, realtime updates.
13. **HNCM Library:** `:heaven-native-cloud-messaging` initialized with `enableRealtimeSignal = false` and `enableLegacyNotificationsFallback = true`.

---

## 6. Screen-by-Screen Documentation

All **22 route constants** in `HyperRoutes` (`ui/navigation/HyperApp.kt`) plus the embedded `SearchScreen` and modal H-SPVRS surfaces are documented below using the 18-field audit matrix: *(1) Route, (2) File/Composable, (3) Purpose, (4) Entry Points, (5) Header, (6) Bottom Nav, (7) Key UI Elements, (8) User Actions, (9) ViewModel/State, (10) Repo/Service, (11) Local Storage, (12) Backend Tables, (13) RPCs, (14) Realtime, (15) Permissions, (16) Loading/Empty/Error States, (17) TestTags/A11y, (18) Verified Status & Gaps.*

| # | Route / Surface | File / Entry | UI, Actions & Navigation | Data / Tables / RPCs / Local | States, Tags & Status / Gaps |
| :- | :--- | :--- | :--- | :--- | :--- |
| 1 | `auth` | `AuthScreen.kt` / App launch (unauth) | No bottom nav; email/password sign-in & signup, Google Sign-In button, OTP entry + resend, Terms & Privacy links. | `AuthRepository`, `SupabaseAuthService`, `NativeGoogleSignInHelper`, `SecureSessionStore`; Supabase Auth (`auth.users`, `profiles`). | Loading spinner, inline errors; `auth_terms_link`, `auth_privacy_link`, `auth_resend_otp_button`. **PARTIALLY WORKING** (no guest mode; device email/Google test pending). |
| 2 | `onboarding` | `OnboardingScreen.kt` / Post-auth incomplete profile | No bottom nav; legal name, username, IGN, Free Fire UID inputs, submit button. | `HyperViewModel`, `SupabaseRepositories`; `profiles`, `user_game_profiles`; `is_username_available`, `upsert_my_game_profile`. | Field validation + error banner; `testTag` inputs. **WORKING**. |
| 3 | `home` (+ embedded `SearchScreen`) | `HomeScreen.kt`, `SearchScreen.kt` / Bottom nav Tab 1 | Primary top bar (profile avatar, notifications bell, search icon); Bottom Nav **Yes**; banners, live/upcoming/completed tournament cards, embedded search sheet/view with filters. | `games`, `tournaments`, `matches`, `notifications`, DUS tables; `search_discoverable_matches`, `search_public_players`, `get_dus_client_config`; RT subscribed. | Skeletons, empty state, retry; `48.dp` touch targets. **WORKING**. |
| 4 | `matches` | `MatchesScreen.kt` / Bottom nav Tab 2 | Primary top bar; Bottom Nav **Yes**; tabs/sections for registered matches (Confirmed / Live / Completed), room credentials (only when active/allowed), dispute trigger. | `tournament_registrations`, `matches`, `match_participants`; `get_my_registrations`, `get_tournament_matches`, `submit_match_dispute`; RT subscribed. | Empty state, loading skeleton. **PARTIALLY WORKING** (`completed_room_exposed = 4` backend bug!). |
| 5 | `wallet` | `WalletScreen.kt` / Bottom nav Tab 3 or Profile | Primary top bar; Bottom Nav **Yes**; chamfered Total Balance card, `Add Funds` & `Withdraw` buttons, Deposit/Winnings strip, restriction notice card, Payment Orders list, Add Funds preset carousel sheet, Withdraw sheet + confirm dialog, Usage Access dialog, Transaction History with filter chips. | `wallets`, `transactions`, `payment_orders`, `payment_config`; `create_payment_order`, `get_my_payment_orders`, `get_my_wallet_restrictions`, `request_wallet_withdrawal`; RT `wallets`, `transactions`, `payment_orders`; `PACKAGE_USAGE_STATS` check. | `TransactionListSkeleton`, empty state, snackbar; `wallet_add_money_button`, `wallet_withdraw_button`, `wallet_restriction_notice_card`, `add_funds_amount_carousel`, `add_funds_preset_*`, `wallet_withdraw_amount_input`, `wallet_confirm_withdraw_button`, `payment_order_row_*`. **WORKING** (core) / **PARTIALLY WORKING** (manual payouts). |
| 6 | `leaderboard` | `LeaderboardScreen.kt` / Bottom nav Tab 4 | Primary top bar (`showSearch = false`); Bottom Nav **Yes**; **NO tabs/filters**; horizontal capsule cards (`rank`, `avatar`, `Display Name`, `PTS  N`), footer `"Showing Top 100 Players"`, fixed personal rank capsule above bottom nav (`N/A` / `PTS  0` fallback). | `get_leaderboard` RPC; `profiles`, `match_participants`. | `LeaderboardSkeleton`, `HyperEmptyState`; `leaderboard_list`, `leaderboard_row_{n}`, `leaderboard_footer_caption`, `leaderboard_personal_card`. **WORKING**. |
| 7 | `tournament_details/{tournamentId}` | `TournamentDetailsScreen.kt` + `TournamentDetailsTabContent.kt` / Home, Search, Matches, deep link | Back top bar; Bottom Nav **No**; banner, prize/entry/slots strip, overview/rules/scoring/participants tabs, Join CTA (Solo/Duo/Squad). | `tournaments`, `matches`, `tournament_registrations`, `tournament_activity_logs`; `get_tournament_matches`, `get_tournament_slots`, `get_tournament_occupied_counts`, `register_for_tournament`; RT subscribed. | Skeleton, full-slots disabled state, error snackbar. **PARTIALLY WORKING** (device paid join test pending; `game_scoring_configs = 0`). |
| 8 | `profile` | `ProfileScreen.kt` / Top bar avatar | Back top bar; Bottom Nav **No**; beveled hero card (monogram, IGN, verified icon, `@username`, copyable UID pill, member since, 4-col stats strip: Rank/Matches/Wins/Earnings), Account & Tools list (Player Details, Teams, Wallet, Support Assistant, Settings), Terms & Privacy footer links. | `profiles`, `wallets`, `teams`; `get_my_player_stats`; clipboard copy. | Snackbar on copy; `profile_player_details_link`, `profile_my_team_row`, `profile_wallet_link`, `profile_support_link`, `profile_settings_link`, `profile_terms_link`, `profile_privacy_link`. **WORKING**. |
| 9 | `player_details` | `PlayerDetailsScreen.kt` / Profile, Settings | Back top bar; Bottom Nav **No**; edit legal name, username, IGN, Free Fire UID, save button. | `profiles`, `user_game_profiles`; `is_username_available`, `upsert_my_game_profile`. | Validation & save feedback. **WORKING**. |
| 10 | `notifications` | `NotificationsScreen.kt` / Top bar bell, deep link | Back top bar; Bottom Nav **No**; notification list, mark single/all read actions, deep-link routing. | `notifications`; `mark_notification_read`, `mark_all_notifications_read`, `mark_notifications_read_batch`; RT subscribed. | Empty state, unread indicator. **WORKING**. |
| 11 | `settings` | `SettingsScreen.kt` / Profile | Back top bar; Bottom Nav **No**; beveled Appearance selector (`System`/`Light`/`Dark`), Notification toggles (5), System Notifications & Battery/Autostart setup links, Security toggles (2), Account & Legal links, `LOG OUT` pill + confirm dialog. | DataStore (`PreferencesStore`), `user_preferences`; `DevicePowerSettingsHelper`. | Lifecycle `ON_RESUME` system notification refresh; `theme_mode_*`, `settings_logout_button`. **WORKING**. |
| 12 | `support` | `SupportScreen.kt` + `SupportInlineForms.kt` / Profile, Settings, deep link | Back top bar; Bottom Nav **No**; FAQs, dynamic support channels, ticket list & create form, bug report form with attachment picker, link to Friday AI chat. | `faqs`, `support_channels`, `support_tickets`, `support_ticket_messages`, `bug_reports`, bucket `support-attachments`; `submit_support_ticket`, `post_my_support_ticket_message`, `submit_bug_report`; RT subscribed. | Empty states (`support_channels = 0` live). **PARTIALLY WORKING**. |
| 13 | `ai_support_chat` | `AiSupportChatScreen.kt` / Support, Profile, Transaction Details | Back top bar; Bottom Nav **No**; Friday AI chat thread, starter prompts, image attachment `(+)`, Markdown replies + action cards + inline forms, thumbs up/down feedback, clear/new session. | `AiChatRepository`, `AiSupportEngine` (local fallback), `support-attachments`; `get_or_create_ai_chat_session`, `get_support_bootstrap`, `match_support_assistant`, `submit_ai_feedback`, `clear_ai_chat_session`, `submit_bug_report`. | Local fallback banner when offline/unauth. **PARTIALLY WORKING** (no live LLM; `ai_support_messages = 0` live). |
| 14 | `terms` | `LegalScreen.kt` / Auth, Profile, Settings, deep link | Back top bar; Bottom Nav **No**; Markdown/text viewer for Terms & Conditions. | `legal_pages`; `get_published_legal_page('TERMS_OF_SERVICE')`. | Empty/unavailable state (**live row `is_published = false`**). **BLOCKED**. |
| 15 | `privacy` | `LegalScreen.kt` / Auth, Profile, Settings, deep link | Back top bar; Bottom Nav **No**; Markdown/text viewer for Privacy Policy. | `legal_pages`; `get_published_legal_page('PRIVACY_POLICY')`. | Empty/unavailable state (**live row `is_published = false`**). **BLOCKED**. |
| 16 | `teams` | `TeamsScreen.kt` + `TeamSheets.kt` / Profile, deep link | Back top bar; Bottom Nav **No**; browse teams, join-by-code sheet, invitations/requests, create CTA. | `SupabaseTeamRepository`; `teams`, `team_members`, `team_invitations`, `team_join_requests`; `get_teams_snapshot`, `find_team_by_code`, `join_or_request_team`, `respond_team_invitation`; RT subscribed. | Empty state (`teams = 0` live). **PARTIALLY WORKING**. |
| 17 | `create_team` | `TeamsScreen.kt` (`CreateTeamScreen`) / Teams | Back top bar; Bottom Nav **No**; name, tag, description, logo picker (`team-logos`). | `create_team` RPC, storage `team-logos`. | Validation + error banner. **PARTIALLY WORKING** (0 live teams). |
| 18 | `team_details/{teamId}` | `TeamsScreen.kt` (`TeamDetailsScreen`) / Teams, deep link | Back top bar; Bottom Nav **No**; roster, stats, join/request action. | `teams`, `team_members`; `join_or_request_team`. | Empty/error states. **PARTIALLY WORKING**. |
| 19 | `my_team` | `TeamsScreen.kt` (`MyTeamScreen`) / Profile, Teams | Back top bar; Bottom Nav **No**; active roster, invite member, accept/reject requests, leave team, settings link. | `invite_team_member`, `respond_team_join_request`, `remove_team_member`, `leave_team`. | Confirmation dialogs. **PARTIALLY WORKING**. |
| 20 | `team_settings` | `TeamsScreen.kt` (`TeamSettingsScreen`) / My Team | Back top bar; Bottom Nav **No**; update info, transfer leadership, disband team. | `update_team_info`, `transfer_team_leadership`, `disband_team`. | Destructive confirm dialogs. **PARTIALLY WORKING**. |
| 21 | `payment_order` | `PaymentOrderScreen.kt` / Wallet Add Funds, Tx Resume | Back top bar; Bottom Nav **No**; live 120s countdown, QR code, copy UPI/Order ID, official 6 UPI app launcher buttons (`BHIM`, `Google Pay`, `PhonePe`, `Paytm`, `Airtel Thanks`, `MyJio`), More apps sheet, expired state recovery. | `PaymentContinuityDatabase` v2, `PreferencesStore`, `UpiUriBuilder`, `QrCodeGenerator`, `UpiAppDetector`; `payment_orders`, `payment_attempts`, `payment_app_registry`, `payment_config`; `get_payment_entry_config`, `get_authorized_payment_apps`, `record_payment_attempt_upi_app`, `restart_payment_order`. | Timer expiry transition, offline continuity. **PARTIALLY WORKING** (real-device UPI handoff unverified). |
| 22 | `transaction_details/{orderId}` | `TransactionDetailsScreen.kt` / Wallet orders list | Back top bar; Bottom Nav **No**; hero status card, rejection reason box, SLA notice, wallet restriction alert, status-strict buttons (`Resume`, `Restart` + `Submit Payment Evidence` share-guide sheet w/ NO gallery picker, `Contact Support Assistant`), KV metadata (`Reconciliation`, `Time Check`), attempt & evidence histories. | `get_payment_order_details` RPC, `restart_payment_order`, `UpiAppDetector`. | `tx_details_status_label`, `tx_details_rejection_reason`, `tx_details_resume_button`, `tx_details_restart_button`, `tx_details_submit_evidence_button`, `tx_details_contact_support_button`, `expired_evidence_open_support_button`. **WORKING** (UI/logic) / **PARTIALLY WORKING** (live reconciliation rows = 0). |
| Sheet | `PaymentEvidenceReceiverSheet` | Modal sheet from Android Sharesheet (`ACTION_SEND`) | Displays shared image/PDF/text preview, selects target active/expired order, triggers **non-dismissible** `PaymentProcessingOverlay` while running 9-stage preprocessing + offline ML Kit OCR + evidence upload + backend evaluation. | `PaymentEvidenceStorage`, `ReceiptImagePreprocessor`, `TextRecognizerBackend`, `ReceiptTextNormalizer`, Room v2 `pending_evidence_uploads`; `payment-evidence` bucket; `submit_payment_evidence`, `record_payment_evidence_analysis`, `evaluate_and_finalize_payment_evidence`. | Strictly blocks gallery upload on expired orders; process-restart safe via DataStore. **PARTIALLY WORKING** (real-device OCR/share untested). |
| Overlay | `PaymentProcessingOverlay` | Full-screen lock overlay | Blocks back press/tap dismissal while OCR, upload, and backend evaluation run; surfaces restart *"Open `<UPI App>` to Share Receipt"* guidance when needed. | Driven by H-SPVRS submission state. | Robolectric tested (`HspvrsOcrAndOverlayRobolectricTest`). **WORKING** (unit/Robolectric). |

---

## 7. Complete User Workflows

1. **Email Signup & OTP Verification:** `AuthScreen` → submit email/password → Supabase sends OTP/confirmation → enter OTP (or tap resend) → session saved in `SecureSessionStore` → routes to `onboarding` (if profile incomplete) or `home`.
2. **Google Sign-In:** Tap Google button → `GoogleNonceHelper` generates nonce → `NativeGoogleSignInHelper` calls `CredentialManager` → Supabase exchanges ID token → triggers `on_auth_user_created` → provisions `profiles`, `wallets`, `user_preferences` → routes to `onboarding` or `home`.
3. **Guest Access:** **Not implemented.** Unauthenticated users cannot browse past `auth` screen (`signInAnonymously()` intentionally omitted).
4. **Onboarding / Profile Completion:** Enter legal name, username (checked via `is_username_available`), IGN, Free Fire UID → `upsert_my_game_profile` → `home`.
5. **Tournament Discovery & Search:** `home` loads `games` + `tournaments` (realtime) → search icon opens embedded `SearchScreen` → filter by query/mode/format/entry fee/prize → `search_discoverable_matches` → `tournament_details/{id}`.
6. **Solo / Duo / Squad Registration:** `tournament_details/{id}` → tap Join → validates balance & slots → `register_for_tournament` atomically debits wallet, inserts `tournament_registrations`, fires `trg_sync_tournament_filled_slots` → tournament appears on `matches`.
7. **Match Completion & Scoring:** Staff verifies results via `console_verify_match_result` / `console_calculate_and_save_br_score` → prizes credited via `console_credit_match_prize` → player stats & leaderboard update. *(Discrepancy: 4 live completed matches still expose non-empty `room_id`/`room_password`.)*
8. **Match Dispute:** Player opens completed/live match in `matches` → submits dispute (`submit_match_dispute`) → staff resolves via `console_resolve_match_dispute`.
9. **Add Money Order Creation:** `wallet` → tap `Add Funds` → Usage Access check dialog (if not granted) → select preset amount (`₹20`–`₹1,000`) or custom (`₹10`–`₹10,000`) → `create_payment_order` returns Order ID + 120s expiry → `payment_order` screen renders QR + UPI app buttons.
10. **UPI Payment & Sharesheet Evidence Submission:** User pays in official UPI app (`record_payment_attempt_upi_app`) → shares receipt to Hyper eSports via Android Sharesheet (`ACTION_SEND`) → `DeepLinkHandler` opens `PaymentEvidenceReceiverSheet` → `PaymentProcessingOverlay` locks UI → 9-stage preprocessor + bundled ML Kit OCR extracts UTR/amount/receiver/timestamp → uploads file to private `payment-evidence` bucket → calls `submit_payment_evidence`, `record_payment_evidence_analysis`, and `evaluate_and_finalize_payment_evidence`.
11. **Auto-Verification vs Manual Review:** Backend evaluates exact amount, receiver match, UTR, duplicate hash/UTR, app registry cert pin, and `auto_verification_enabled`. Currently `auto_verification_enabled = false` and `signing_cert_sha256` is empty on all 6 apps, so all submissions safely route to `MANUAL_REVIEW_PENDING` (`24–48 hours` SLA).
12. **Expired Order Recovery:** In `transaction_details/{orderId}`, expired orders allow either `Restart Payment` (same Order ID, fresh 120s attempt via `restart_payment_order`) OR `Submit Payment Evidence` (launches installed UPI app to share receipt back; **gallery picker intentionally blocked**). Rejected orders block both and show `Contact Support Assistant`.
13. **Wallet Withdrawal:** `wallet` → tap `Withdraw` (disabled if wallet restricted) → enter amount (`₹50`–`₹50,000`) & payout details → confirm dialog → `request_wallet_withdrawal` creates pending transaction → staff reviews/pays manually via `console_review_wallet_transaction`.
14. **Team Create & Management:** `profile` → `Teams` → `create_team` (optional logo to `team-logos`) → invite players / accept join requests / transfer leadership / disband via `my_team` & `team_settings`.
15. **Overall Top 100 Leaderboard:** `leaderboard` → `get_leaderboard` → displays up to 100 horizontal capsule cards sorted by points DESC (`PTS  N`) + fixed personal card (`N/A` / `PTS  0` if unranked).
16. **Support Ticket & Friday AI:** `support` → browse FAQs / open ticket / submit bug report (optional image ≤1 MB to `support-attachments`) OR open `ai_support_chat` → `match_support_assistant` searches `ai_knowledge_articles` + caller context (falls back to `LocalTemplateSupportEngine` when offline/unauth) → rate response (`submit_ai_feedback`) or clear session (`clear_ai_chat_session`).

---

## 8. Authentication and Account System

- **Providers Configured:** Supabase Auth Email/Password + OTP, and Google Sign-In via Jetpack `CredentialManager` (`GetSignInWithGoogleOption` / `GoogleNonceHelper`).
- **Session Storage:** `SecureSessionStore` stores tokens securely on device; `AuthRepository` manages sign-in, OTP verification, refresh, and logout.
- **Database Triggers on `auth.users`:**
  - `on_auth_user_created` (`AFTER INSERT`) → `handle_new_auth_user()` creates `profiles`, which fires `trg_profiles_init_wallet_and_prefs` → `ensure_wallet_for_profile()` (live check: `4` profiles, `4` wallets, `4` preferences — **0 orphans**).
  - `on_auth_user_updated` (`AFTER UPDATE`) → `handle_auth_user_updated()`.
- **Column Protection:** `profiles.trg_protect_profile_columns` (`BEFORE UPDATE`) prevents clients from mutating privileged columns (roles, verification, stats).
- **Gaps:** No Guest Login; no in-app Account Deletion UI/RPC (Google Play policy requirement for apps supporting account creation).

---

## 9. Games and Tournament Architecture

- **1-Tournament-1-Match Invariant:** Verified **live** — `18` tournaments, `18` matches, `0` tournaments without a match, `0` tournaments with multiple matches.
- **Live Status Breakdown:**
  - `tournaments`: `upcoming = 12`, `live = 2`, `completed = 4`
  - `matches`: `scheduled = 12`, `live = 2`, `completed = 4`
  - `tournament_registrations`: `confirmed = 8`, `live = 2`, `completed = 4`
- **Catalog:** `1` active game (`Garena Free Fire`, slug `free_fire`), `4` `game_maps`, `3` `game_match_types`, `8` `game_match_configurations`, **`0` `game_scoring_configs`**.
- **Slot Integrity:** `trg_sync_tournament_filled_slots` recalculates `filled_slots` automatically on `INSERT`/`UPDATE`/`DELETE` on `tournament_registrations`.
- **Critical Defect Found:** Live query confirms **`completed_room_exposed = 4`** — all 4 completed matches still retain non-empty `room_id` or `room_password`. Room credentials should be cleared/masked upon match completion.

---

## 10. Wallet and Economy Architecture

- **Dual Balance Model:** `wallets` tracks `deposit_balance` and `winning_balance` (computed total displayed in Wallet and Profile). Withdrawals validate against configured bounds; tournament entries debit atomically via server-side `register_for_tournament`.
- **Live `payment_config` (non-secret values):**
  - `config_key = "default"`, `is_active = true`
  - `has_upi_id = true`, `has_receiver_name = true`, `has_receiver_number = false` *(raw values intentionally omitted)*
  - Deposit range: `₹10.00` – `₹10,000.00`; presets: `[20, 50, 100, 200, 500, 1000]`; `order_timeout_seconds = 120`
  - Allowed methods: `["bhim", "gpay", "phonepe", "paytm", "more"]`
  - Withdrawals: `withdrawals_enabled = true`, range `₹50.00` – `₹50,000.00`
  - Verification rules: `auto_verification_enabled = false`, `require_exact_amount = true`, `require_receiver_match = true`, `require_utr = true`, `allowed_settlement_grace_seconds = 300`
- **Wallet Restrictions:** Enforced and surfaced via `get_my_wallet_restrictions` and `wallet_restriction_notice_card` (disables `Add Funds` & `Withdraw`).
- **Live Counts:** `4` wallets, `6` transactions.

---

## 11. H-SPVRS Payment Verification Architecture

**Strict Separation of Responsibilities:**
- **Android Client:** Image normalization (`ReceiptImagePreprocessor`, 9 stages), offline OCR (`TextRecognizerBackend`, bundled ML Kit `16.0.1`), `ReceiptTextNormalizer`, source app detection (`UsageAccessHelper` / package check), private evidence upload, non-dismissible `PaymentProcessingOverlay`, Room v2 offline continuity (`PaymentContinuityDatabase`), DataStore active-order persistence.
- **Supabase Backend:** Receiver config (`payment_config`), official app registry (`payment_app_registry`), order/attempt validation, receipt matching, duplicate detection, final verification decision (`evaluate_and_finalize_payment_evidence`), fraud recovery (`execute_fraud_recovery`), reconciliation (`reconcile_payment_order`), wallet settlement, audit logs.

### Official 6-App Registry (`public.payment_app_registry` — Verified Live, `registry_version = 2`)

| Display Name | Package Name | App Key | Active | Tier | Share Receipt | Pinned Certs |
| :--- | :--- | :--- | :---: | :--- | :---: | :---: |
| Airtel Thanks / Payments | `com.myairtelapp` | `airtel_payments` | Yes | `secondary` | Yes | **0** |
| BHIM | `in.org.npci.upiapp` | `bhim` | Yes | `primary` | Yes | **0** |
| Google Pay | `com.google.android.apps.nbu.paisa.user` | `gpay` | Yes | `primary` | Yes | **0** |
| MyJio / JioPay | `com.jio.myjio` | `jiopay` | Yes | `secondary` | Yes | **0** |
| Paytm | `net.one97.paytm` | `paytm` | Yes | `primary` | Yes | **0** |
| PhonePe | `com.phonepe.app` | `phonepe` | Yes | `primary` | Yes | **0** |

*Note:* The previously invented `com.jiopay` package is completely removed; JioPay maps strictly to `com.jio.myjio`. Because `auto_verification_enabled = false` and `signing_cert_sha256` has `0` entries for all 6 apps, Case C auto-crediting is safely disabled until real SHA-256 signing certificates are pinned and auto-verification is intentionally enabled.

**Live H-SPVRS Table Counts:** `payment_orders = 1` (`active`), `payment_attempts = 1`, `payment_evidence = 0`, `payment_evidence_analyses = 0`, `payment_verification_records = 1`, `payment_recovery_records = 0`, `payment_transactions = 1`, `payment_reconciliations = 0`.

---

## 12. Teams and Leaderboard

- **Teams:** Backed by `teams`, `team_members`, `team_invitations`, `team_join_requests` (all 4 realtime-enabled). Private/public logos stored in `team-logos` (public read, owner write, 100 KB limit). Full RPC lifecycle (`create_team`, `find_team_by_code`, `join_or_request_team`, `invite_team_member`, `respond_team_invitation`, `respond_team_join_request`, `remove_team_member`, `leave_team`, `transfer_team_leadership`, `update_team_info`, `disband_team`). Live count: `0` teams, `0` members.
- **Leaderboard:** Enforces strict single Overall Top 100 list (`normalizeTop100OverallLeaderboard`), horizontal pill/capsule rows (`52.dp` height, `CircleShape`), exact left-to-right order (`Rank`, `Avatar`, `Display Name` — never username, right-aligned `PTS  N` with tabular numerals), subtle `"Showing Top 100 Players"` footer, fixed personal rank card anchored above bottom nav (`N/A` and `PTS  0` if unranked). Zero tabs, filters, badges, or currency amounts.

---

## 13. Support and Friday AI

- **Ticketing & Bug Reports:** `support_tickets`, `support_ticket_messages`, `support_channels`, `support_kb_rules`, `faqs`, `bug_reports`. Attachments upload strictly to private `support-attachments` (`PNG`/`JPEG`, `≤ 1 MB`). Live counts: `faqs = 6`, `support_channels = 0`, `support_tickets = 0`, `bug_reports = 0`.
- **Friday AI:**
  - Backend: `ai_system_configuration` (`1` row: `rate_limit_per_minute = 25`, `max_context_turns = 10`, `min_relevance_score = 1.50`, `supported_languages = ["en", "hi", "hinglish"]`, `escalation_sla_standard = "24 hours"`, `escalation_sla_assisted = "24–48 hours"`), `ai_knowledge_articles = 14`, `ai_support_sessions = 1`, `ai_support_messages = 0`.
  - Android: `SupabaseAiChatRepository` invokes `match_support_assistant` (hybrid retrieval + caller context + Markdown action cards + DUS envelope). When offline or unauthenticated, falls back to `LocalTemplateSupportEngine` (`isLiveAiEnabled = false`).
  - **Clarification:** No cloud LLM (Gemini/OpenAI/etc.) is wired into Friday AI in either Android or Supabase.

---

## 14. Notifications and Settings

- **In-App Notifications:** `32` live rows in `notifications`. Protected by `trg_notifications_dedupe_read` (prevents duplicate already-read alerts) and `trg_notifications_preserve_read` (prevents accidental reversion of read state).
- **Hyper Auto Reminders:** Local Room v1 (`ReminderDatabase`, `hyper_auto_reminders.db`, entity `ReminderEntity`) + `HyperAutoRemindersEngine` + `DevicePowerSettingsHelper` for OEM battery/autostart settings. **Reliability Risk:** Uses `.fallbackToDestructiveMigration(dropAllTables = true)`.
- **HNCM Companion Module:** `:heaven-native-cloud-messaging` is initialized in `HyperApplication.kt` with `enableRealtimeSignal = false` and `enableLegacyNotificationsFallback = true`. **Live Backend Gap:** Tables `hncm_devices`, `hncm_messages`, and `hncm_deliveries` do **not** exist on live Supabase (`20261227000002_hncm_cloud_messaging.sql` has not been applied).
- **Settings:** Theme (`System`/`Light`/`Dark`), 5 notification toggles, 2 security toggles, system notification & battery setup links, legal links, and logout dialog. `4/4` profiles have `user_preferences` rows.

---

## 15. Supabase Backend Architecture

- **Project Ref:** `mkestgzcyybofaxwcteh` (Central Europe — Zurich)
- **Live Totals:** **63** public tables (**63/63** RLS-enabled) · **85** public RLS policies · **126** foreign keys · **210** indexes · **124** public functions (`46` `console_*` + `78` non-console) · **37** distinct triggers (`35` `public` + `2` `auth.users`) · **5** Storage buckets · **16** Storage policies · **27** Realtime publication tables · **25** tracked migrations (`20261224000001` – `20261228000006`).
- **Migration Drift:** SQL objects from migrations `20261228000007`–`20261228000009` (including `evaluate_and_finalize_payment_evidence`, `registry_version = 2`, and `payment_config` auto-verification rule columns) **exist live**, but are **not recorded** in `supabase_migrations.schema_migrations` (which stops at `20261228000006`).
- **Unapplied Migration:** `20261227000002_hncm_cloud_messaging.sql` (`hncm_*` tables) is **not applied** live.

### Storage Buckets & Policies (5 Buckets / 16 Policies)

| Bucket | Public | Size Limit | Allowed MIME Types | Policies |
| :--- | :---: | :---: | :--- | :--- |
| `game-icons` | Yes | 100 KB | PNG, JPEG, WebP, AVIF | `public_read`, `admin_insert/update/delete` (4) |
| `map-thumbnails` | Yes | 100 KB | PNG, JPEG, WebP, AVIF | `public_read`, `admin_insert/update/delete` (4) |
| `team-logos` | Yes | 100 KB | PNG, JPEG, WebP | `public_read`, `owner_insert/update/delete` (4) |
| `payment-evidence` | **No** | 5 MB | JPEG, PNG, WebP, PDF | `owner_insert`, `owner_or_staff_select` (2) |
| `support-attachments` | **No** | 1 MB | JPEG, PNG | `owner_insert`, `owner_or_staff_select` (2) |

---

## 16. Database Schema and Relationships

All **63** live `public` tables (100% RLS-enabled; 126 FKs; 210 indexes):

| Domain | Tables |
| :--- | :--- |
| **Auth, Users & Profiles (3)** | `profiles` (4), `user_game_profiles`, `user_preferences` (4) |
| **Console / RBAC (2)** | `console_staff` (1), `console_audit_logs` (35) |
| **Games Catalog (5)** | `games` (1), `game_maps` (4), `game_match_types` (3), `game_match_configurations` (8), `game_scoring_configs` (0) |
| **Tournaments & Matches (6)** | `tournaments` (18), `matches` (18), `tournament_registrations` (14), `match_participants`, `tournament_activity_logs`, `match_disputes` |
| **Wallet & Economy (2)** | `wallets` (4), `transactions` (6) |
| **H-SPVRS Payments (10)** | `payment_config` (1), `payment_app_registry` (6), `payment_orders` (1), `payment_attempts` (1), `payment_evidence` (0), `payment_evidence_analyses` (0), `payment_verification_records` (1), `payment_recovery_records` (0), `payment_transactions` (1), `payment_reconciliations` (0) |
| **Teams (4)** | `teams` (0), `team_members` (0), `team_invitations`, `team_join_requests` |
| **Support & Legal (7)** | `legal_pages` (2, 0 published), `faqs` (6), `support_channels` (0), `support_kb_rules`, `support_tickets` (0), `support_ticket_messages`, `bug_reports` (0) |
| **Friday AI Platform (15)** | `ai_system_configuration` (1), `ai_knowledge_categories`, `ai_knowledge_sources`, `ai_knowledge_articles` (14), `ai_knowledge_chunks`, `ai_knowledge_versions`, `ai_support_sessions` (1), `ai_support_messages` (0), `ai_conversation_context`, `ai_response_logs`, `ai_feedback`, `ai_escalations`, `ai_evaluation_cases`, `ai_safety_events`, `ai_tool_registry` |
| **Dynamic Update System (7)** | `dynamic_ui_configurations` (1), `dynamic_ui_versions`, `dynamic_component_registry`, `dynamic_action_registry`, `dynamic_feature_flags` (7), `dynamic_workflows` (5), `dynamic_execution_logs` |
| **Notifications & Push (2)** | `notifications` (32), `user_push_tokens` |

*(Count check: 3 + 2 + 5 + 6 + 2 + 10 + 4 + 7 + 15 + 7 + 2 = **63** public tables.)*

### Distinct Triggers (37 Total: 35 `public` + 2 `auth.users`)

- **`auth.users` (2):** `on_auth_user_created` (`handle_new_auth_user`), `on_auth_user_updated` (`handle_auth_user_updated`).
- **Domain/Integrity Triggers in `public` (9):** `ai_knowledge_articles.trg_ai_kb_articles_tsv`, `ai_support_messages.trg_ai_support_messages_sync_session`, `games.trg_games_sync_status_flags`, `notifications.trg_notifications_dedupe_read`, `notifications.trg_notifications_preserve_read`, `profiles.trg_profiles_init_wallet_and_prefs`, `profiles.trg_protect_profile_columns`, `tournament_registrations.trg_sync_tournament_filled_slots`, `console_staff.trg_touch_console_staff_updated_at`.
- **`touch_row_updated_at` (`BEFORE UPDATE`, 26):** `bug_reports`, `game_maps`, `game_match_configurations`, `game_match_types`, `game_scoring_configs`, `games`, `legal_pages`, `match_disputes`, `match_participants`, `matches`, `payment_config`, `payment_orders`, `payment_transactions`, `support_channels`, `support_kb_rules`, `support_tickets`, `team_invitations`, `team_join_requests`, `team_members`, `teams`, `tournament_registrations`, `tournaments`, `transactions`, `user_game_profiles`, `user_preferences`, `wallets`.

---

## 17. RPC and Database Function Reference (124 Public Functions)

- **Player / Client & Discovery (25):** `create_payment_order`, `create_team`, `disband_team`, `find_team_by_code`, `get_authorized_payment_apps`, `get_dus_client_config`, `get_leaderboard`, `get_my_payment_orders`, `get_my_payment_reconciliations`, `get_my_player_stats`, `get_my_registrations`, `get_my_wallet_restrictions`, `get_payment_entry_config`, `get_payment_order_details`, `get_published_legal_page`, `get_teams_snapshot`, `get_tournament_matches`, `get_tournament_occupied_counts`, `get_tournament_slots`, `is_username_available`, `join_or_request_team`, `leave_team`, `register_for_tournament`, `search_discoverable_matches`, `search_public_players`.
- **Player Actions, Teams, Wallet & Notifications (16):** `invite_team_member`, `mark_all_notifications_read`, `mark_notification_read`, `mark_notifications_read_batch`, `post_my_support_ticket_message`, `remove_team_member`, `request_wallet_deposit`, `request_wallet_withdrawal`, `respond_team_invitation`, `respond_team_join_request`, `submit_bug_report`, `submit_match_dispute`, `submit_support_ticket`, `transfer_team_leadership`, `update_team_info`, `upsert_my_game_profile`.
- **H-SPVRS Verification & Recovery (7):** `evaluate_and_finalize_payment_evidence`, `execute_fraud_recovery`, `reconcile_payment_order`, `record_payment_attempt_upi_app`, `record_payment_evidence_analysis`, `restart_payment_order`, `submit_payment_evidence`.
- **Friday AI Support (5):** `clear_ai_chat_session`, `get_or_create_ai_chat_session`, `get_support_bootstrap`, `match_support_assistant`, `submit_ai_feedback`.
- **Console Auth & Dashboard Helpers (6):** `get_console_dashboard_stats`, `get_my_console_access`, `get_owner_dashboard_metrics`, `has_console_department`, `is_console_executive`, `is_console_staff`.
- **Internal & Trigger Functions (19):** `ensure_wallet_for_profile`, `handle_auth_user_updated`, `handle_new_auth_user`, `internal_detect_language`, `internal_normalize_friday_query`, `internal_push_notification`, `internal_rebuild_article_chunks`, `internal_sync_expired_payment_orders`, `notifications_dedupe_already_read`, `notifications_preserve_read_state`, `protect_profile_columns`, `recalculate_tournament_filled_slots`, `rls_auto_enable`, `sync_games_status_flags`, `touch_console_staff_updated_at`, `touch_row_updated_at`, `trg_sync_ai_kb_article_tsv`, `trg_sync_ai_support_session_stats`, `trg_sync_tournament_filled_slots`.
- **Management Console RPCs (`console_*`, 46):** `console_calculate_and_save_br_score`, `console_create_game`, `console_create_tournament`, `console_create_tournament_from_config`, `console_credit_match_prize`, `console_delete_game_map`, `console_delete_match_configuration`, `console_delete_match_type`, `console_get_ai_analytics`, `console_get_dus_overview`, `console_invite_staff`, `console_list_payment_orders`, `console_moderate_team`, `console_publish_dus_configuration`, `console_publish_room_credentials`, `console_refund_registration`, `console_reply_support_ticket`, `console_resolve_match_dispute`, `console_review_payment_order`, `console_review_wallet_transaction`, `console_rollback_dus_configuration`, `console_run_friday_evaluations`, `console_save_scoring_config`, `console_send_notification`, `console_set_registration_open`, `console_set_tournament_flags`, `console_set_tournament_tagline`, `console_toggle_dus_feature_flag`, `console_toggle_game_status`, `console_update_game`, `console_update_staff_status`, `console_update_tournament_details`, `console_update_tournament_status`, `console_update_user_details`, `console_update_user_status`, `console_update_withdrawal_config`, `console_upsert_ai_knowledge_article`, `console_upsert_faq`, `console_upsert_game_map`, `console_upsert_legal_page`, `console_upsert_match_configuration`, `console_upsert_match_type`, `console_upsert_payment_config`, `console_upsert_support_channel`, `console_upsert_support_kb_rule`, `console_verify_match_result`.

*(Count check: 25 + 16 + 7 + 5 + 6 + 19 + 46 = **124** public functions.)*

---

## 18. RLS and Security Architecture

- **RLS Coverage:** **63 / 63** public tables have Row Level Security enabled, backed by **85** public policies + **16** Storage policies.
- **Anonymous (`anon`) Executable Functions (5):**
  1. `get_dus_client_config(text)` — intentional (pre-auth config)
  2. `get_published_legal_page(text)` — intentional (pre-auth Terms/Privacy)
  3. `search_discoverable_matches(...)` — intentional (public catalog)
  4. `sync_games_status_flags()` — trigger function (**advisor note:** revoke `EXECUTE` from `anon`)
  5. `trg_sync_ai_kb_article_tsv()` — trigger function (**advisor note:** revoke `EXECUTE` from `anon`)
- **Profile Protection:** `trg_protect_profile_columns` blocks client-side privilege escalation.
- **Storage Security:** `payment-evidence` and `support-attachments` are **private** with owner-scoped `INSERT` and owner-or-staff `SELECT`.
- **Android Hardening:** Zero broad storage permissions (`READ_MEDIA_*`, `READ_EXTERNAL_STORAGE`), zero Accessibility/Overlay/Notification Listener permissions, encrypted session tokens via `SecureSessionStore`.
- **Security Findings to Remediate:**
  1. **HIGH:** `4` completed matches still contain non-empty `room_id`/`room_password`.
  2. **MEDIUM:** `payment_app_registry.signing_cert_sha256` has `0` pinned certs across all 6 apps (safe today only because `auto_verification_enabled = false`).
  3. **LOW:** Revoke `anon` `EXECUTE` privilege on trigger functions `sync_games_status_flags` and `trg_sync_ai_kb_article_tsv`.
  4. **POLICY:** No in-app account deletion workflow (required by Google Play for apps with account creation).

---

## 19. Android Permissions and Integrations

| Permission / Declaration | Purpose | Play Compliance Status |
| :--- | :--- | :--- |
| `INTERNET` | Supabase REST, Realtime WS, Auth, Coil | Normal (install-time) |
| `ACCESS_NETWORK_STATE` | Connectivity checks & retry | Normal (install-time) |
| `POST_NOTIFICATIONS` | Match reminders & alerts (API 33+) | Runtime prompt required |
| `RECEIVE_BOOT_COMPLETED` | Reschedule local reminders on reboot | Normal |
| `PACKAGE_USAGE_STATS` (`tools:ignore="ProtectedPermissions"`) | Optional H-SPVRS source UPI app detection | **Review carefully** for Play Store policy justification |
| `<queries>` (`upi` + 6 exact packages) | Discover installed official UPI apps | Compliant, minimal |
| Intent Filter (`ACTION_SEND` / `image/*`, `application/pdf`, `text/plain`) | Receive receipt shares for H-SPVRS | Compliant |
| Intent Filters (`com.heaven.hyperesports://`) | Auth callback + 6 app hosts | Working |
| Intent Filter (`https://YOUR_OFFICIAL_DOMAIN`, `autoVerify="true"`) | Verified App Links | **Placeholder — blocked** |

Zero dangerous storage, Accessibility, Notification Listener, or `MANAGE_EXTERNAL_STORAGE` permissions are declared.

---

## 20. Room Database and Offline Architecture

| Database | File Name | Version | Entities / Tables | Migration Strategy |
| :--- | :--- | :---: | :--- | :--- |
| `PaymentContinuityDatabase` | `hyper_hspvrs_continuity.db` | `2` | `cached_payment_orders`, `cached_payment_attempts`, `pending_evidence_uploads`, `cached_payment_app_registry`, `cached_reconciliation_records` (5) | Explicit non-destructive `MIGRATION_1_2` |
| `ReminderDatabase` | `hyper_auto_reminders.db` | `1` | `ReminderEntity` (1) | **`.fallbackToDestructiveMigration(dropAllTables = true)`** *(reliability risk on future schema bump)* |
| `hncm_local.db` (`:heaven-native-cloud-messaging`) | `hncm_local.db` | Module-internal | SQLiteOpenHelper tables | Module-managed |

**DataStore (`PreferencesStore`):** Stores theme mode, notification/security preferences, and active H-SPVRS payment order/attempt IDs for recovery across process death.

---

## 21. Realtime and Synchronization

- **Transport:** `SupabaseRealtimeClient` uses OkHttp WebSocket (`realtime:public`, 25s heartbeat, exponential backoff capped at 30s).
- **Live Publication Count:** **27** tables in `supabase_realtime`.
- **Android Subscribed Count:** **22** tables in `SupabaseRealtimeClient.SUBSCRIBED_TABLES`.
- **Exact 5 Published Tables Not Subscribed by Android:** `ai_escalations`, `game_maps`, `game_match_configurations`, `game_match_types`, `game_scoring_configs` (consumed by Management Console or fetched on demand).

---

## 22. Feature Status Matrix

*Every audited feature carries **exactly ONE** primary status: `WORKING` | `PARTIALLY WORKING` | `NOT WORKING` | `NOT IMPLEMENTED` | `BLOCKED` | `UNVERIFIED`.*

| # | Feature | Primary Status | Evidence / Current Behavior / Gap |
| :- | :--- | :--- | :--- |
| 1 | Project Build (`:app` + `:heaven-native-cloud-messaging`) | `WORKING` | `compile_applet` succeeded cleanly. |
| 2 | Unit & Robolectric Test Suite | `WORKING` | 16 suites / 106 tests passed (0 fail, 0 err, 0 skip). |
| 3 | Email / Password & OTP Auth | `PARTIALLY WORKING` | UI, `SupabaseAuthService`, 9 unit tests pass; live SMTP/OTP delivery unverified on device. |
| 4 | Google Sign-In (`CredentialManager`) | `UNVERIFIED` | Implemented in `NativeGoogleSignInHelper`; requires real device + OAuth SHA-1 verification. |
| 5 | Identity Linking / Duplicate-Account UX | `PARTIALLY WORKING` | Supabase error handling exists; no explicit in-app account-linking UI. |
| 6 | Guest Login & Restrictions | `NOT IMPLEMENTED` | No guest button or anonymous session flow (`signInAnonymously()` omitted). |
| 7 | Onboarding & Player Profile Details | `WORKING` | Live `profiles` / `user_game_profiles`, `upsert_my_game_profile`, validation active. |
| 8 | Session Persistence & Logout | `WORKING` | `SecureSessionStore` + confirm dialog + tests pass. |
| 9 | Home Screen & Tournament Feed | `WORKING` | Live `games` / `tournaments` / `matches`, skeletons, empty/error states. |
| 10 | Global Search (`SearchScreen`) | `WORKING` | Embedded in Home; `search_discoverable_matches` & `search_public_players` live. |
| 11 | Games Management & Scoring Configs | `PARTIALLY WORKING` | 1 game, 4 maps, 3 types, 8 configs live; `game_scoring_configs = 0`. |
| 12 | Tournament Catalog & 1:1 Match Invariant | `WORKING` | 18 tournaments = 18 matches, 0 missing, 0 multi-match, slot trigger live. |
| 13 | Solo / Duo / Squad Registration | `PARTIALLY WORKING` | 14 live registrations + RPC; real-device paid concurrency test pending. |
| 14 | Completed Match Room Credential Hygiene | `NOT WORKING` | **4 completed matches** still expose non-empty `room_id`/`room_password`. |
| 15 | Match Scoring, Results & Disputes | `PARTIALLY WORKING` | RPCs live; `game_scoring_configs = 0`, end-to-end dispute flow unverified on device. |
| 16 | Wallet Balances & Atomic Ledger | `WORKING` | 4/4 wallets provisioned, 0 orphans, audit tests pass. |
| 17 | Add Money Order Creation (QR & 120s Timer) | `WORKING` | Live `payment_config = 1`, `create_payment_order` verified, 1 active order. |
| 18 | Wallet Withdrawals | `PARTIALLY WORKING` | Enabled (`₹50–₹50,000`), RPC & confirm dialog live; manual payouts unverified end-to-end. |
| 19 | H-SPVRS Official 6-App Registry (`v2`) | `WORKING` | Exact 6 official apps live; `com.jiopay` removed; Room v2 non-destructive migration. |
| 20 | H-SPVRS Offline OCR & 9-Stage Preprocessor | `PARTIALLY WORKING` | Bundled ML Kit `16.0.1` + Robolectric tests pass; real-device receipt OCR untested. |
| 21 | H-SPVRS Sharesheet & Processing Overlay | `PARTIALLY WORKING` | Intent filters, overlay, DataStore recovery tested; real-device UPI share untested. |
| 22 | H-SPVRS Auto-Credit Verification (Case C) | `BLOCKED` | `auto_verification_enabled = false`; all 6 `signing_cert_sha256` arrays empty. |
| 23 | H-SPVRS Manual Review, Fraud & Reconciliation | `PARTIALLY WORKING` | RPCs & tables live; `0` live evidence/reconciliation records processed yet. |
| 24 | Teams Management | `PARTIALLY WORKING` | Full UI + 11 RPCs live; `0` teams exist live, multi-user test pending. |
| 25 | Overall Top 100 Leaderboard | `WORKING` | Capsule UI, `Display Name`, `PTS  N`, fixed personal card, 20 tests pass. |
| 26 | Support Hub, Tickets & Bug Reports | `PARTIALLY WORKING` | UI + RPCs + `support-attachments` live; `support_channels = 0`, `tickets = 0`. |
| 27 | Friday AI Support Assistant | `PARTIALLY WORKING` | 14 KB articles + `match_support_assistant` live; no live LLM, local template fallback. |
| 28 | In-App Notifications & Permanent Read State | `WORKING` | 32 live rows, dedupe/preserve-read triggers, batch read RPCs, RT synced. |
| 29 | Hyper Auto Reminders | `PARTIALLY WORKING` | 6 unit tests pass; uses destructive Room fallback; OEM Doze unverified. |
| 30 | HNCM Cloud Messaging Backend | `BLOCKED` | `20261227000002_hncm_cloud_messaging.sql` not applied live (`hncm_*` missing). |
| 31 | Settings & Theme Mode | `WORKING` | System/Light/Dark + DataStore + `user_preferences` (4/4 profiles). |
| 32 | Legal Pages (Terms & Privacy) | `BLOCKED` | Both rows exist in `legal_pages` with `is_published = false`. |
| 33 | Dynamic Update System (DUS) | `WORKING` | 1 config, 7 flags, 5 workflows live; `DusValidatorTest` 7/7 pass. |
| 34 | Supabase Realtime Sync (22/27 tables) | `WORKING` | WebSocket client, backoff, heartbeat; 5 console/lookup tables intentionally excluded. |
| 35 | Verified HTTPS App Links | `BLOCKED` | `AndroidManifest.xml` host is placeholder `YOUR_OFFICIAL_DOMAIN`. |
| 36 | Custom Scheme Deep Links | `WORKING` | `com.heaven.hyperesports://` + 13 `DeepLinkAndAuthTest` tests pass. |
| 37 | Private Storage Buckets & Policies | `WORKING` | 5 buckets, 16 policies verified live. |
| 38 | Release APK/AAB Signing Pipeline | `BLOCKED` | `my-upload-key.jks` absent from workspace. |
| 39 | Supabase Migration Tracking Sync | `NOT WORKING` | Migrations `20261228000007..000009` applied live without `schema_migrations` entries. |
| 40 | Account Deletion / Self-Service Recovery UI | `NOT IMPLEMENTED` | No in-app account deletion UI or RPC found (Play Store requirement). |

**Exact Status Tally (40 Features Audited):** `WORKING`: **17** · `PARTIALLY WORKING`: **13** · `NOT WORKING`: **2** · `NOT IMPLEMENTED`: **2** · `BLOCKED`: **5** · `UNVERIFIED`: **1**.

---

## 23. Known Bugs and Incomplete Features

1. **HIGH — Completed Match Room Exposure:** 4 live completed matches still contain non-empty `room_id` or `room_password`.
2. **MEDIUM — Migration Tracking Drift:** `20261228000007`–`20261228000009` are active on live PostgreSQL but missing from `supabase_migrations.schema_migrations`.
3. **MEDIUM — Unapplied HNCM Backend:** `hncm_devices`, `hncm_messages`, `hncm_deliveries` do not exist on live Supabase.
4. **MEDIUM — Empty Signing Cert Pins:** All 6 `payment_app_registry.signing_cert_sha256` arrays are empty (safe only while `auto_verification_enabled = false`).
5. **MEDIUM — Unpublished Legal Pages:** `PRIVACY_POLICY` and `TERMS_OF_SERVICE` are `is_published = false`.
6. **MEDIUM — Placeholder App Link Domain:** `AndroidManifest.xml` still uses `YOUR_OFFICIAL_DOMAIN`.
7. **MEDIUM — Missing Account Deletion Flow:** Required by Google Play for apps with account creation.
8. **MEDIUM — Destructive Migration on Reminders DB:** `ReminderDatabase` calls `.fallbackToDestructiveMigration(dropAllTables = true)`.
9. **LOW — Metadata Drift:** `metadata.json` mentions *"Obsidian Crimson"* instead of *"Obsidian Monochrome"*.
10. **LOW — Empty Operational Seeds:** `game_scoring_configs = 0`, `support_channels = 0`, `teams = 0`, `payment_evidence = 0`.
11. **LOW — Over-Permissive Trigger Grants:** `anon` has `EXECUTE` on trigger functions `sync_games_status_flags` and `trg_sync_ai_kb_article_tsv`.
12. **LOW — Play Policy Review Needed:** Justify `PACKAGE_USAGE_STATS` clearly in Google Play Console Data Safety / permission declaration (or provide graceful fallback without requiring it).

---

## 24. External Dependencies and Configuration

- **Supabase Project:** `mkestgzcyybofaxwcteh` (Auth, PostgREST, Realtime, Storage, RPCs).
- **Google Play Services / ML Kit:** Bundled `com.google.mlkit:text-recognition:16.0.1` (offline, no runtime model download).
- **Google Identity:** AndroidX `CredentialManager` + GoogleID (`1.1.1`) — requires real SHA-1/SHA-256 registered in Google Cloud / Supabase Auth.
- **Release Signing:** Requires `my-upload-key.jks` and signing env vars (never commit to Git).
- **Verified Web Domain:** Required for `assetlinks.json` and `autoVerify="true"` HTTPS App Links.
- **Firebase:** `google-services` plugin applied with BOM `35.1.0`, though Firebase Auth/Firestore/AI Logic dependencies are commented out and unused.

---

## 25. Automated Testing Results

Executed on **2026-12-28** during this audit:

- **Command:** `./gradlew :app:testDebugUnitTest --no-daemon` → **`BUILD SUCCESSFUL`**, **16 suites / 106 tests / 0 failures / 0 errors / 0 skipped**.
- **Compilation:** `compile_applet` → **`Build succeeded - the applet is compiled`**.

| Test Suite | Tests | Failures | Errors | Skipped |
| :--- | :---: | :---: | :---: | :---: |
| `AuditFixesUnitTest` | 3 | 0 | 0 | 0 |
| `DeepLinkAndAuthTest` | 13 | 0 | 0 | 0 |
| `DusValidatorTest` | 7 | 0 | 0 | 0 |
| `ExampleRobolectricTest` | 1 | 0 | 0 | 0 |
| `ExampleUnitTest` | 1 | 0 | 0 | 0 |
| `HspvrsAndSupportUnitTest` | 9 | 0 | 0 | 0 |
| `HspvrsFinalRulesUnitTest` | 9 | 0 | 0 | 0 |
| `HspvrsMigrationAndIntegrityRobolectricTest` | 3 | 0 | 0 | 0 |
| `HspvrsOcrAndOverlayRobolectricTest` | 6 | 0 | 0 | 0 |
| `HspvrsVerificationEnginesUnitTest` | 9 | 0 | 0 | 0 |
| `HyperAutoRemindersTest` | 6 | 0 | 0 | 0 |
| `LeaderboardAndWalletAuditUnitTest` | 12 | 0 | 0 | 0 |
| `PaymentContinuityAndLeaderboardRobolectricTest` | 8 | 0 | 0 | 0 |
| `SafeMarkdownParserTest` | 6 | 0 | 0 | 0 |
| `SlotsAndSupportUnitTest` | 4 | 0 | 0 | 0 |
| `SupabaseAuthUnitTest` | 9 | 0 | 0 | 0 |
| **Total** | **106** | **0** | **0** | **0** |

*Note:* Instrumented tests (`androidTest/`), emulator runs, and `adb` commands are unavailable in this cloud environment. Release APK/AAB compilation is blocked pending `my-upload-key.jks`.

---

## 26. Manual Testing Requirements

Before public release, run these tests on **physical Android devices** (API 26–35+ across OEM skins):

1. End-to-end Email/OTP signup, login, password/session expiry, and logout.
2. Google Sign-In via `CredentialManager` with production SHA-1/SHA-256 fingerprint.
3. Real-money (₹10–₹20) UPI deposit from **all 6 official apps** (BHIM, Google Pay, PhonePe, Paytm, Airtel Thanks, MyJio) → share receipt via Sharesheet → verify ML Kit OCR extraction accuracy, duplicate rejection, and process-kill recovery.
4. Expired order recovery: verify `Restart Payment` reuses Order ID and `Submit Payment Evidence` blocks Gallery picker.
5. Wallet withdrawal request → Management Console review → ledger update & notification.
6. Multi-user Team create, logo upload, invite, join request, transfer leadership, disband.
7. Paid Solo/Duo/Squad tournament registration concurrency & slot fill verification.
8. Completed match room credential redaction & dispute submission/resolution.
9. Friday AI chat online (`match_support_assistant`), offline fallback, image upload (`≤ 1 MB`), feedback, and clear chat.
10. Hyper Auto Reminders delivery under Android Doze / Xiaomi / Samsung / OnePlus battery savers.
11. Custom deep links + verified HTTPS App Links (`assetlinks.json`).

---

## 27. Production Readiness Assessment

**Overall Status: `NOT READY FOR PUBLIC PRODUCTION RELEASE` (Alpha / Internal QA Ready)**

**Strengths:** Clean modular Kotlin/Compose architecture, 100% RLS coverage (63/63 tables), strong H-SPVRS fraud/safety posture (`auto_verification_enabled = false`, zero hardcoded receiver IDs, exact 6-app official registry), 100% 1-tournament-1-match invariant, zero orphaned wallets/prefs, polished Top 100 Leaderboard capsule UI, and 106/106 passing unit & Robolectric tests.

**Hard Release Blockers:**
1. 4 completed matches still expose room credentials (`room_id`/`room_password`).
2. `TERMS_OF_SERVICE` and `PRIVACY_POLICY` are unpublished (`is_published = false`).
3. No in-app account deletion workflow (Google Play requirement).
4. Placeholder `YOUR_OFFICIAL_DOMAIN` in `AndroidManifest.xml` App Links.
5. Missing release keystore (`my-upload-key.jks`) / CI signing verification.
6. Real-device QA not yet performed for Google Sign-In, UPI Sharesheet OCR, and Doze reminders.

---

## 28. Remaining Implementation Roadmap

| Priority | Action Item | Owner / Layer |
| :---: | :--- | :--- |
| **P0** | Clear/mask `room_id` & `room_password` on completed matches and add server trigger/guard | Supabase |
| **P0** | Publish final `TERMS_OF_SERVICE` and `PRIVACY_POLICY` (`is_published = true`) | Legal / Supabase |
| **P0** | Implement Play-compliant in-app Account Deletion flow + RPC | Android + Supabase |
| **P0** | Replace `YOUR_OFFICIAL_DOMAIN` and host `.well-known/assetlinks.json` | Android + Infra |
| **P0** | Provision `my-upload-key.jks` + CI secrets and validate signed Release AAB | DevOps / Release |
| **P1** | Reconcile `supabase_migrations.schema_migrations` entries for `20261228000007..000009` | Supabase |
| **P1** | Apply `20261227000002_hncm_cloud_messaging.sql` (or formally retire HNCM cloud mode) | Supabase + Android |
| **P1** | Pin real SHA-256 signing certs on all 6 `payment_app_registry` apps before considering auto-credit | Security / Supabase |
| **P1** | Seed `game_scoring_configs` and active `support_channels`; run real-device QA checklist (Sec. 26) | Ops + QA |
| **P2** | Replace `.fallbackToDestructiveMigration` on `ReminderDatabase` with explicit migrations | Android |
| **P2** | Revoke `anon` `EXECUTE` on `sync_games_status_flags` & `trg_sync_ai_kb_article_tsv` | Supabase |
| **P2** | Update `metadata.json` description from *"Obsidian Crimson"* to *"Obsidian Monochrome"* | Repo Hygiene |
| **P2** | Document `PACKAGE_USAGE_STATS` justification for Play Console review | Play Release |

---

## 29. Important Technical Notes

- **Audit Integrity:** Every table count, RPC name, trigger count, storage policy, test result, and `payment_config` flag in this file was queried live on 2026-12-28 with zero source modifications.
- **No Duplicate Documentation:** Existing `/PRODUCTION.md` was updated in place. Existing companion docs (`BACKEND.md`, `DEEP_LINKS.md`, `docs/HNCM_SDK_AND_INTEGRATION.md`) were left untouched; defer to `/PRODUCTION.md` as the current unified baseline where older docs differ.
- **Changelog Summary (vs. 2026-12-26 snapshot):** Public tables grew from `26` → `63`; unit/Robolectric tests grew from `31` → `106` (16 suites); H-SPVRS v2 (6 official apps, bundled ML Kit `16.0.1`, 9-stage preprocessor, processing overlay, Room v2 migration), Top 100 Overall capsule leaderboard, Friday AI KB platform, and DUS were all added and verified.
