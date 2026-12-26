# HYPER ESPORTS — Backend & Database Reference

Verified snapshot of the live **Hyper eSports** Supabase backend (`mkestgzcyybofaxwcteh`, production) and how the Android User Panel (`com.heaven.hyperesports`) integrates with it.

> **Security note**: This document contains **no** API keys, PATs, Service Role credentials, or user PII. The Android app uses only the public project URL, publishable client key, and the authenticated user's Bearer JWT.

---

## 1. Overview & Project Metadata

| Item | Value |
| :--- | :--- |
| **Platform** | Hyper eSports (Android User Panel + separate React Web Admin Panel) |
| **Backend** | Supabase (PostgreSQL + GoTrue Auth + PostgREST + Realtime) |
| **Project Name / Ref** | `Hyper eSports` / `mkestgzcyybofaxwcteh` (production) |
| **Android Package / App ID** | `com.heaven.hyperesports` (`namespace = "com.example"`) |
| **Format Model** | **One Tournament = One Match = One Gameplay Session** (`total_matches = 1`, `idx_matches_single_per_tournament`) |
| **Supported Modes / Formats** | Modes: `BR`, `CS`, `LW` · Formats: `Solo`, `Duo`, `Squad` · Special: `standard`, `6v6`, `1v1`, `2v2` · Rules: `normal`, `only_headshot` |
| **App-Owned Tables (`public`)** | **22** base tables (**22/22** RLS enabled) |
| **Views / Materialized Views / Enums (`public`)** | **0** / **0** / **0** (statuses use `text` + `CHECK` constraints) |
| **Functions (`public`)** | **51** (`SECURITY DEFINER`: 42 RPCs/helpers + 9 trigger/event_trigger functions) |
| **Non-Internal Triggers** | **19** total (`17` on `public`, `2` on `auth.users`) |
| **Indexes (`public`)** | **73** |
| **Realtime Publication (`supabase_realtime`)** | **13** `public` tables |
| **Storage Buckets** | **0** |
| **Edge Functions** | **0** |

### System Schemas (Counted Separately from App Tables)

| Schema | Objects |
| :--- | :--- |
| `auth` | 27 base tables |
| `storage` | 10 base tables (0 buckets) |
| `realtime` | 9 base tables |
| `supabase_migrations` | 1 base table |
| `vault` | 1 base table + 1 view |
| `extensions` | 2 views |

---

## 2. Android Backend Architecture

All backend access is centralized under `app/src/main/java/com/example/data/`:

| File | Responsibility |
| :--- | :--- |
| `supabase/config/SupabaseConfig` (referenced by clients) | Holds public `SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`, and `GOOGLE_WEB_CLIENT_ID`. Never contains the Service Role Key. |
| `auth/SupabaseAuthService.kt` | OkHttp REST client for GoTrue Auth (`/auth/v1/otp`, `/verify`, `/token?grant_type=id_token`, `/token?grant_type=refresh_token`, `/logout`) and direct `public.profiles` REST + `rpc/is_username_available`. |
| `auth/NativeGoogleSignInHelper.kt` & `GoogleNonceHelper.kt` | Native Google Sign-In via Credential Manager exchanging `id_token` with Supabase Auth. |
| `auth/SecureSessionStore.kt` & `AuthRepository.kt` | Stores Supabase session tokens in Android Keystore encrypted storage and manages sign-in/refresh/logout state. |
| `supabase/SupabaseRestClient.kt` | Shared authenticated PostgREST client providing `getArray`, `upsertObject`, `postObject` (pure INSERT), `rpc`, `rpcObject`, and `rpcArray`. |
| `supabase/SupabaseRealtimeClient.kt` | WebSocket listener subscribing to 13 `public` tables (RLS enforced server-side). **Never** subscribes directly to `public.matches`. |
| `supabase/SupabaseRepositories.kt` | Repositories for tournaments, slots, matches/room creds, registrations, wallet, transactions, leaderboard, player stats, notifications, FAQs, support tickets, and user preferences. |
| `supabase/SupabaseTeamRepository.kt` | Repository for teams, member search, lookup by code, creation, join requests, invitations, leadership transfer, leave, disband, and info updates. |
| `ai/AiChatRepository.kt` | Manages `ai_support_sessions` (RPCs) and `ai_support_messages` (`getArray` + `postObject`). |
| `local/PreferencesStore.kt` | Client-only local preferences cache. |

### Realtime Subscriptions (`supabase_realtime` — 13 Tables)

`tournaments`, `tournament_registrations`, `match_participants`, `wallets`, `transactions`, `notifications`, `teams`, `team_members`, `team_invitations`, `team_join_requests`, `support_tickets`, `faqs`, `tournament_activity_logs`.

*(Excluded intentionally: `matches` so room credentials remain gated behind RPCs; `console_staff` and `console_audit_logs` are Web Admin only.)*

---

## 3. Complete `public` Table Inventory (22 Tables)

Row counts reflect the live database at audit time (no PII).

### 3.1 `profiles` — 14 cols · 2 rows · RLS ON
User identity, Free Fire IGN/UID, and onboarding progress.
- **Columns**: `id uuid NOT NULL` (PK, FK `auth.users(id) CASCADE`), `email text NOT NULL` (UNIQUE), `auth_provider text NOT NULL DEFAULT 'email'`, `legal_name text NOT NULL DEFAULT ''`, `username text` (partial UNIQUE `lower(username)`, `^[A-Za-z0-9_]{3,16}$`), `date_of_birth text`, `ign text`, `game_uid text`, `avatar_url text`, `is_verified boolean NOT NULL DEFAULT false`, `registration_step smallint NOT NULL DEFAULT 1` (`1..3`), `account_status text NOT NULL DEFAULT 'active'`, `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (own or `is_console_staff()`), INSERT (own, `is_verified = false`, email matches JWT), UPDATE (own; protected columns enforced by `trg_protect_profile_columns`).
- **Triggers**: `trg_profiles_init_wallet_and_prefs` (creates wallet + prefs on insert), `trg_protect_profile_columns`.

### 3.2 `user_preferences` — 9 cols · 2 rows · RLS ON
Per-user appearance, notification toggles, and withdrawal confirmation preference.
- **Columns**: `user_id uuid NOT NULL` (PK, FK `profiles(id) CASCADE`), `appearance_mode text NOT NULL DEFAULT 'system'`, `match_reminders boolean NOT NULL DEFAULT true`, `room_credentials boolean NOT NULL DEFAULT true`, `wallet_alerts boolean NOT NULL DEFAULT true`, `team_invites boolean NOT NULL DEFAULT true`, `login_alerts boolean NOT NULL DEFAULT true`, `confirm_withdrawals boolean NOT NULL DEFAULT true`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT / INSERT / UPDATE own (`auth.uid() = user_id`).

### 3.3 `tournaments` — 41 cols · 18 rows · RLS ON · Realtime
Single-match tournament catalog and configuration.
- **Columns**: `id uuid NOT NULL DEFAULT gen_random_uuid()` (PK), `slug text NOT NULL` (UNIQUE), `title text NOT NULL` (len >= 3), `game_name text NOT NULL DEFAULT 'Garena Free Fire'`, `game_code text NOT NULL DEFAULT 'free_fire'` (`free_fire`/`free_fire_max`/`both`), `game_mode text NOT NULL` (`BR`/`CS`/`LW`), `tournament_type text NOT NULL` (`Solo`/`Duo`/`Squad`), `team_format text` (len 2..16), `status text NOT NULL DEFAULT 'draft'` (`draft`/`upcoming`/`live`/`completed`/`cancelled`), `entry_fee numeric(12,2)` (>=0), `prize_pool numeric(12,2)` (>=0), `max_slots integer` (>0), `filled_slots integer NOT NULL DEFAULT 0` (>=0), `starts_at timestamptz`, `registration_deadline timestamptz`, `check_in_opens_at timestamptz`, `created_by uuid` (FK `auth.users(id) SET NULL`), `category text`, `special_format text NOT NULL DEFAULT 'standard'` (`standard`/`6v6`/`1v1`/`2v2`), `match_rule text NOT NULL DEFAULT 'normal'` (`normal`/`only_headshot`), `map_name text`, `description text`, `rules jsonb NOT NULL DEFAULT '[]'`, `prize_distribution jsonb NOT NULL DEFAULT '[]'`, `scoring_system jsonb NOT NULL DEFAULT '{}'`, `is_test_data boolean NOT NULL DEFAULT false`, `is_featured boolean NOT NULL DEFAULT false`, `is_recommended boolean NOT NULL DEFAULT false`, `image_key text`, `banner_url text`, `game_version text NOT NULL DEFAULT 'free_fire_max'`, `region text NOT NULL DEFAULT 'IND'`, `perspective text NOT NULL DEFAULT 'TPP'`, `device_policy text NOT NULL DEFAULT 'Mobile Only (No Emulators)'`, `min_players_required integer NOT NULL DEFAULT 1`, `max_team_size integer NOT NULL DEFAULT 4` (`1..6`), `organizer_name text NOT NULL DEFAULT 'Hyper eSports'`, `host_contact text`, `total_matches integer NOT NULL DEFAULT 1` (`CHECK total_matches = 1`), `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **Constraints**: `tournaments_publish_complete_chk` requires `entry_fee`, `prize_pool`, `max_slots`, `starts_at`, `registration_deadline` when status is not `draft`/`cancelled`.
- **RLS**: SELECT (`is_console_staff()` OR `status IN ('upcoming','live','completed')`). Writes via RPC only.
- **Breakdown**: 18 rows = 4 completed, 2 live, 12 upcoming. **16/18** currently have empty `scoring_system`.

### 3.4 `matches` — 23 cols · 18 rows · RLS ON (Staff Only)
1:1 gameplay session record holding protected room credentials.
- **Columns**: `id uuid NOT NULL DEFAULT gen_random_uuid()` (PK), `tournament_id uuid NOT NULL` (FK `tournaments(id) CASCADE`, UNIQUE via `idx_matches_single_per_tournament`), `round_number integer NOT NULL DEFAULT 1`, `match_number integer NOT NULL DEFAULT 1` (UNIQUE `(tournament_id, round_number, match_number)`), `stage_label text NOT NULL DEFAULT 'Qualifier'` (all 18 live rows hold `'Match'`), `title text NOT NULL`, `map_name text`, `scheduled_at timestamptz`, `status text NOT NULL DEFAULT 'scheduled'`, `room_id text`, `room_password text`, `is_room_published boolean NOT NULL DEFAULT false`, `room_published_at timestamptz`, `game_version text DEFAULT 'free_fire_max'`, `room_type text NOT NULL DEFAULT 'Custom Room'`, `perspective text NOT NULL DEFAULT 'TPP'`, `max_players integer`, `winner_registration_id uuid` (FK `tournament_registrations(id) SET NULL`), `winner_team_name text`, `started_at timestamptz`, `completed_at timestamptz`, `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (`is_console_staff()` only). Players access non-sensitive match info and gated room creds exclusively through `get_tournament_matches()` and `get_my_registrations()`.

### 3.5 `tournament_registrations` — 32 cols · 13 rows · RLS ON · Realtime
Unified Solo/Duo/Squad registration, slot allocation, payment breakdown, and lineup snapshot.
- **Columns**: `id uuid NOT NULL DEFAULT gen_random_uuid()` (PK), `tournament_id uuid NOT NULL` (FK `tournaments(id) CASCADE`), `user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `team_id uuid` (FK `teams(id) SET NULL`), `slot_number integer NOT NULL` (>0), `status text NOT NULL DEFAULT 'confirmed'` (`confirmed`/`checked_in`/`live`/`completed`/`cancelled`/`disqualified`), `entry_fee_paid numeric(12,2) NOT NULL DEFAULT 0`, `paid_from_deposit numeric(12,2) NOT NULL DEFAULT 0.00`, `paid_from_winning numeric(12,2) NOT NULL DEFAULT 0.00`, `wallet_balance_before numeric(12,2)`, `wallet_balance_after numeric(12,2)`, `transaction_id uuid` (FK `transactions(id) SET NULL`), `transaction_reference text`, `player_username text`, `player_ign text`, `player_game_uid text`, `player_email text`, `team_name text`, `team_code text`, `tournament_title text`, `game_mode text`, `tournament_type text`, `team_format text`, `roster_snapshot jsonb NOT NULL DEFAULT '[]'`, `checked_in_at timestamptz`, `device_platform text NOT NULL DEFAULT 'android'`, `registration_source text NOT NULL DEFAULT 'android_app'`, `cancelled_at timestamptz`, `refund_amount numeric(12,2) NOT NULL DEFAULT 0.00`, `notes text`, `registered_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **Constraints**: `UNIQUE(tournament_id, user_id)`.
- **Triggers**: `trg_sync_tournament_filled_slots` recalculates `tournaments.filled_slots` from distinct `slot_number` across `confirmed`/`checked_in`/`live`/`completed`.
- **RLS**: SELECT (`is_console_staff()` OR `user_id = auth.uid()`).

### 3.6 `match_participants` — 29 cols · 6 rows · RLS ON · Realtime
Per-registration match scores, rankings, stats, verification, and prize earned.
- **Columns**: `id uuid NOT NULL DEFAULT gen_random_uuid()` (PK), `match_id uuid NOT NULL` (FK `matches(id) CASCADE`), `registration_id uuid NOT NULL` (FK `tournament_registrations(id) CASCADE`), `user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `team_id uuid` (FK `teams(id) SET NULL`), `final_rank integer`, `kills integer`, `placement_points integer`, `kill_points integer`, `total_points integer`, `prize_earned numeric(12,2) NOT NULL DEFAULT 0`, `final_score text`, `match_result_label text`, `is_result_verified boolean NOT NULL DEFAULT false`, `verified_at timestamptz`, `player_ign text`, `player_game_uid text`, `team_name text`, `slot_number integer`, `damage_dealt integer`, `headshots integer`, `assists integer`, `survival_seconds integer`, `is_mvp boolean NOT NULL DEFAULT false`, `is_booyah boolean NOT NULL DEFAULT false`, `screenshot_proof_url text`, `disqualification_reason text`, `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **Constraints**: `UNIQUE(match_id, registration_id)`.
- **RLS**: SELECT (`is_console_staff()` OR (`user_id = auth.uid()` AND `is_result_verified = true`)).
- **Note**: 4 rows verified with rank & prize; 2 rows currently `is_result_verified = false`, `final_rank = NULL`, with `prize_earned` populated.

### 3.7 `tournament_activity_logs` — 14 cols · 2 rows · RLS ON · Realtime
Event history per tournament (12 event types: `user_joined`, `user_checked_in`, `user_cancelled`, `refund_issued`, `room_published`, `match_started`, `match_completed`, `result_verified`, `prize_credited`, `tournament_updated`, `dispute_filed`, `disqualification`).
- **Columns**: `id uuid NOT NULL` (PK), `tournament_id`, `match_id`, `registration_id`, `user_id`, `team_id` (all nullable FKs `SET NULL`), `event_type text NOT NULL`, `slot_number integer`, `amount numeric(12,2) NOT NULL DEFAULT 0.00`, `currency text NOT NULL DEFAULT 'INR'`, `transaction_reference text`, `summary text NOT NULL`, `metadata jsonb NOT NULL DEFAULT '{}'`, `created_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (`is_console_staff()` OR `user_id = auth.uid()`).

### 3.8 `teams` — 12 cols · 0 rows · RLS ON · Realtime
- **Columns**: `id uuid NOT NULL` (PK), `name text NOT NULL` (len 3..24, partial UNIQUE active lower), `code text NOT NULL` (UNIQUE, `^#[A-Z]{3}[0-9]{4}$`), `description text NOT NULL DEFAULT ''` (<=120), `logo_url text`, `visibility text NOT NULL DEFAULT 'public'` (`public`/`private`), `requires_approval boolean NOT NULL DEFAULT false`, `leader_id uuid NOT NULL` (FK `profiles(id) RESTRICT`), `is_verified boolean NOT NULL DEFAULT false`, `status text NOT NULL DEFAULT 'active'` (`active`/`disbanded`/`suspended`), `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (staff, OR active + public/leader/member/pending invitee).

### 3.9 `team_members` — 5 cols · 0 rows · RLS ON · Realtime
- **Columns**: `id uuid NOT NULL` (PK), `team_id uuid NOT NULL` (FK `teams(id) CASCADE`), `user_id uuid NOT NULL` (UNIQUE, FK `profiles(id) CASCADE`), `role text NOT NULL DEFAULT 'member'` (`leader`/`member`), `joined_at timestamptz NOT NULL DEFAULT now()`.
- **Rules**: 1 team per user globally (`UNIQUE(user_id)`), max **5** members per team enforced in RPCs, leader must transfer leadership before leaving (unless sole member).
- **RLS**: SELECT (staff, self, active public team, leader, or teammate).

### 3.10 `team_invitations` — 7 cols · 0 rows · RLS ON · Realtime
- **Columns**: `id uuid NOT NULL` (PK), `team_id uuid NOT NULL` (FK `teams(id) CASCADE`), `invitee_user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `invited_by uuid NOT NULL` (FK `profiles(id) CASCADE`), `status text NOT NULL DEFAULT 'pending'` (`pending`/`accepted`/`declined`/`cancelled`), `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **Constraints**: partial `UNIQUE(team_id, invitee_user_id)` where `status = 'pending'`.
- **RLS**: SELECT (staff, invitee, or team leader).

### 3.11 `team_join_requests` — 6 cols · 0 rows · RLS ON · Realtime
- **Columns**: `id uuid NOT NULL` (PK), `team_id uuid NOT NULL` (FK `teams(id) CASCADE`), `applicant_user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `status text NOT NULL DEFAULT 'pending'`, `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **Constraints**: partial `UNIQUE(team_id, applicant_user_id)` where `status = 'pending'`.
- **RLS**: SELECT (staff, applicant, or team leader).

### 3.12 `wallets` — 5 cols · 2 rows · RLS ON · Realtime
Two-bucket INR wallet (`deposit_balance` non-withdrawable, `winning_balance` withdrawable).
- **Columns**: `user_id uuid NOT NULL` (PK, FK `profiles(id) CASCADE`), `deposit_balance numeric(12,2) NOT NULL DEFAULT 0.00` (>=0), `winning_balance numeric(12,2) NOT NULL DEFAULT 0.00` (>=0), `currency text NOT NULL DEFAULT 'INR'`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (`is_console_staff()` OR `user_id = auth.uid()`). No direct client INSERT/UPDATE/DELETE.
- **Integrity**: Total `winning_balance` = ₹3,900.00; matches net `success` transactions on 2/2 wallets.

### 3.13 `transactions` — 11 cols · 4 rows · RLS ON · Realtime
- **Columns**: `id uuid NOT NULL` (PK), `user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `type text NOT NULL` (`deposit`/`withdrawal`/`entry_fee`/`winnings`/`refund`), `status text NOT NULL DEFAULT 'pending'` (`pending`/`success`/`failed`/`cancelled`), `amount numeric(12,2) NOT NULL` (>0), `title text NOT NULL`, `reference_id text NOT NULL` (UNIQUE), `payment_reference text`, `tournament_id uuid` (FK `tournaments(id) SET NULL`), `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (`is_console_staff()` OR `user_id = auth.uid()`). Writes via RPC only.

### 3.14 `notifications` — 7 cols · 3 rows · RLS ON · Realtime
- **Columns**: `id uuid NOT NULL` (PK), `user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `category text NOT NULL DEFAULT 'system'` (`matches`/`team`/`wallet`/`system`), `title text NOT NULL`, `description text NOT NULL DEFAULT ''`, `is_read boolean NOT NULL DEFAULT false`, `created_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (`is_console_staff()` OR `user_id = auth.uid()`). Read state updated via `mark_notification_read` / `mark_all_notifications_read`.

### 3.15 `faqs` — 8 cols · 6 rows · RLS ON · Realtime
- **Columns**: `id uuid NOT NULL` (PK), `slug text NOT NULL` (UNIQUE), `category text NOT NULL`, `question text NOT NULL`, `answer text NOT NULL`, `sort_order integer NOT NULL DEFAULT 0`, `is_active boolean NOT NULL DEFAULT true`, `created_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (`is_active = true` OR `is_console_staff()`).

### 3.16 `support_tickets` — 10 cols · 0 rows · RLS ON · Realtime
- **Columns**: `id uuid NOT NULL` (PK), `ticket_code text NOT NULL` (UNIQUE), `user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `subject text NOT NULL` (3..120), `category text NOT NULL` (2..60), `message text NOT NULL` (5..2000), `status text NOT NULL DEFAULT 'open'` (`open`/`in_review`/`resolved`/`closed`), `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`, `resolved_at timestamptz`.
- **RLS**: SELECT (`is_console_staff()` OR `user_id = auth.uid()`).

### 3.17 `support_ticket_messages` — 6 cols · 0 rows · RLS ON
- **Columns**: `id uuid NOT NULL` (PK), `ticket_id uuid NOT NULL` (FK `support_tickets(id) CASCADE`), `sender_user_id uuid` (FK `profiles(id) SET NULL`), `body text NOT NULL`, `is_staff_reply boolean NOT NULL DEFAULT false`, `created_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (staff or owner of parent ticket). Currently **not wired** in Android.

### 3.18 `ai_support_sessions` — 8 cols · 0 rows · RLS ON
- **Columns**: `id uuid NOT NULL` (PK), `user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `title text NOT NULL DEFAULT 'Support Chat'`, `status text NOT NULL DEFAULT 'active'`, `message_count integer NOT NULL DEFAULT 0`, `last_message_at timestamptz`, `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT / INSERT / UPDATE / DELETE own.

### 3.19 `ai_support_messages` — 9 cols · 0 rows · RLS ON
- **Columns**: `id uuid NOT NULL` (PK), `session_id uuid NOT NULL` (FK `ai_support_sessions(id) CASCADE`), `user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `role text NOT NULL`, `content text NOT NULL`, `response_source text NOT NULL DEFAULT 'template'`, `latency_ms integer`, `metadata jsonb NOT NULL DEFAULT '{}'`, `created_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT / INSERT (verifies session ownership) / DELETE own. **No UPDATE policy** — Android uses `postObject()` (pure INSERT).
- **Triggers**: `trg_ai_support_messages_sync_session` updates parent `message_count` and `last_message_at`.

### 3.20 `match_disputes` — 13 cols · 0 rows · RLS ON
- **Columns**: `id uuid NOT NULL` (PK), `tournament_id uuid NOT NULL` (FK `tournaments(id) CASCADE`), `match_id uuid` (FK `matches(id) SET NULL`), `registration_id uuid` (FK `tournament_registrations(id) SET NULL`), `reporter_user_id uuid NOT NULL` (FK `profiles(id) CASCADE`), `reason_category text NOT NULL` (`emulator`/`hacking`/`teaming`/`wrong_result`/`room_issue`/`other`), `description text NOT NULL`, `evidence_url text`, `status text NOT NULL DEFAULT 'open'` (`open`/`investigating`/`resolved`/`rejected`), `resolution_note text`, `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`, `resolved_at timestamptz`.
- **RLS**: SELECT (staff or reporter). RPC `submit_match_dispute` exists but is **not wired** in Android.

### 3.21 `console_staff` — 12 cols · 1 row · RLS ON (Web Admin Only)
- **Columns**: `id uuid NOT NULL` (PK), `user_id uuid NOT NULL` (UNIQUE, FK `auth.users(id) CASCADE`), `email text NOT NULL` (UNIQUE), `power_level text NOT NULL` (`owner`/`ceo`/`manager`/`employee`), `department_code text` (`TM`/`EM`/`UTM`/`CSD`/`MCD`; NULL for `owner`/`ceo`, NOT NULL for `manager`/`employee`), `position_title text NOT NULL`, `status text NOT NULL DEFAULT 'pending'` (`pending`/`active`/`suspended`/`revoked`), `reports_to_staff_id uuid` (FK `console_staff(id) SET NULL`), `approved_by uuid` (FK `auth.users(id) SET NULL`), `approved_at timestamptz`, `created_at timestamptz NOT NULL DEFAULT now()`, `updated_at timestamptz NOT NULL DEFAULT now()`.
- **Constraints**: partial `UNIQUE(power_level)` where `power_level = 'owner' AND status = 'active'` (single active owner).
- **RLS**: SELECT (`user_id = auth.uid()` OR `is_console_executive()`).

### 3.22 `console_audit_logs` — 8 cols · 5 rows · RLS ON (Web Admin Only)
- **Columns**: `id uuid NOT NULL` (PK), `category text NOT NULL` (`admin`/`employee`/`tournament`/`economy`/`user_team`/`support`/`system`), `actor_user_id uuid` (FK `auth.users(id) SET NULL`), `action text NOT NULL`, `target_type text`, `target_id text`, `details jsonb NOT NULL DEFAULT '{}'`, `created_at timestamptz NOT NULL DEFAULT now()`.
- **RLS**: SELECT (`is_console_executive()` only).

---

## 4. Database Relationship Map

```text
auth.users
 ├── profiles (1:1)
 │    ├── user_preferences (1:1)
 │    ├── wallets (1:1 — deposit_balance + winning_balance)
 │    ├── transactions (1:N)
 │    ├── notifications (1:N)
 │    ├── support_tickets (1:N) ── support_ticket_messages (1:N)
 │    ├── ai_support_sessions (1:N) ── ai_support_messages (1:N)
 │    ├── teams.leader_id (RESTRICT)
 │    ├── team_members (UNIQUE user_id — 1 team per user)
 │    ├── team_invitations (invitee / invited_by)
 │    ├── team_join_requests (applicant)
 │    ├── tournament_registrations (1:N)
 │    ├── match_participants (1:N)
 │    └── match_disputes (reporter)
 ├── console_staff (1:1, self-ref reports_to_staff_id)
 ├── console_audit_logs (actor_user_id)
 └── tournaments (created_by)

tournaments
 ├── matches (1:1 enforced via idx_matches_single_per_tournament)
 │    ├── match_participants (1:N)
 │    ├── match_disputes (1:N, SET NULL)
 │    └── winner_registration_id → tournament_registrations (SET NULL)
 ├── tournament_registrations (1:N, UNIQUE tournament_id + user_id)
 │    ├── team_id → teams (SET NULL)
 │    ├── transaction_id → transactions (SET NULL)
 │    └── match_participants (1:1 per match, UNIQUE match_id + registration_id)
 ├── transactions.tournament_id (SET NULL)
 └── tournament_activity_logs (nullable FKs to tournament/match/registration/user/team)
```

---

## 5. Complete RPC & Trigger Inventory (`public` Schema — 51 `SECURITY DEFINER` Functions)

### 5.1 Player / User RPCs (`auth=True`, `anon=False`)

| Function | Signature & Return | Used by Android |
| :--- | :--- | :--- |
| `is_username_available` | `(p_username text) -> boolean` | `SupabaseAuthService.kt` |
| `get_tournament_occupied_counts` | `() -> TABLE(tournament_id uuid, occupied_slots integer)` | `SupabaseRepositories.kt` |
| `get_tournament_slots` | `(p_tournament_id uuid) -> jsonb` | `SupabaseRepositories.kt` |
| `get_tournament_matches` | `(p_tournament_id uuid) -> jsonb` (gates room creds by registration status) | `SupabaseRepositories.kt` |
| `get_my_registrations` | `() -> jsonb` (**see Section 7 bug**) | `SupabaseRepositories.kt` |
| `register_for_tournament` | `(p_tournament_id uuid, p_team_id uuid) -> jsonb` (atomic `FOR UPDATE`, duplicate/slot/wallet checks, logs activity) | `SupabaseRepositories.kt` |
| `request_wallet_deposit` | `(p_amount numeric, p_payment_reference text) -> jsonb` (₹10–₹50,000, pending txn + notification) | `SupabaseRepositories.kt` |
| `request_wallet_withdrawal` | `(p_amount numeric, p_payout_note text) -> jsonb` (₹50–₹50,000, winning balance only, `FOR UPDATE`) | `SupabaseRepositories.kt` |
| `get_leaderboard` | `(p_category text) -> jsonb` | `SupabaseRepositories.kt` |
| `get_my_player_stats` | `() -> jsonb` | `SupabaseRepositories.kt` |
| `mark_notification_read` | `(p_notification_id uuid) -> void` | `SupabaseRepositories.kt` |
| `mark_all_notifications_read` | `() -> void` | `SupabaseRepositories.kt` |
| `submit_support_ticket` | `(p_subject text, p_category text, p_message text) -> jsonb` | `SupabaseRepositories.kt` |
| `submit_match_dispute` | `(p_tournament_id uuid, p_match_id uuid, p_reason_category text, p_description text, p_evidence_url text) -> jsonb` | Not wired yet |
| `get_teams_snapshot` | `() -> jsonb` | `SupabaseTeamRepository.kt` |
| `search_public_players` | `(p_query text) -> jsonb` | `SupabaseTeamRepository.kt` |
| `find_team_by_code` | `(p_code text) -> jsonb` | `SupabaseTeamRepository.kt` |
| `create_team` | `(p_name, p_description, p_logo_url, p_visibility, p_requires_approval) -> jsonb` | `SupabaseTeamRepository.kt` |
| `update_team_info` | `(p_team_id, p_name, p_description, p_logo_url, p_visibility, p_requires_approval) -> jsonb` | `SupabaseTeamRepository.kt` |
| `join_or_request_team` | `(p_team_id uuid) -> jsonb` (enforces max 5/5) | `SupabaseTeamRepository.kt` |
| `invite_team_member` | `(p_team_id uuid, p_username text) -> jsonb` | `SupabaseTeamRepository.kt` |
| `respond_team_invitation` | `(p_invitation_id uuid, p_accept boolean) -> jsonb` (enforces max 5/5) | `SupabaseTeamRepository.kt` |
| `respond_team_join_request` | `(p_request_id uuid, p_accept boolean) -> jsonb` (leader-only, max 5/5) | `SupabaseTeamRepository.kt` |
| `remove_team_member` | `(p_team_id uuid, p_username text) -> jsonb` | `SupabaseTeamRepository.kt` |
| `transfer_team_leadership` | `(p_team_id uuid, p_new_leader_username text) -> jsonb` | `SupabaseTeamRepository.kt` |
| `leave_team` | `(p_team_id uuid) -> jsonb` (requires leader transfer if >1 member) | `SupabaseTeamRepository.kt` |
| `disband_team` | `(p_team_id uuid) -> jsonb` | `SupabaseTeamRepository.kt` |
| `get_or_create_ai_chat_session` | `() -> ai_support_sessions` | `AiChatRepository.kt` |
| `clear_ai_chat_session` | `(p_session_id uuid) -> ai_support_sessions` | `AiChatRepository.kt` |

### 5.2 Internal Helpers (`auth=False`, `anon=False`)
- `internal_push_notification(p_user_id uuid, p_category text, p_title text, p_description text) -> void`
- `recalculate_tournament_filled_slots(p_tournament_id uuid) -> integer`

### 5.3 Web Admin Console RPCs (`auth=True`, `anon=False`)
- `is_console_staff() -> boolean`
- `is_console_executive() -> boolean`
- `get_my_console_access() -> TABLE(...)`
- `get_console_dashboard_stats() -> TABLE(...)` (requires `is_console_staff()`)
- `get_owner_dashboard_metrics(p_range text, p_timezone text) -> jsonb`
- `console_create_tournament(p_title, p_game_mode, p_tournament_type, p_team_format) -> tournaments` (checks `is_console_staff()` only)
- `console_update_tournament_status(p_tournament_id, p_status) -> tournaments` (checks `is_console_staff()` only)
- `console_invite_staff(p_email, p_power_level, p_department_code, p_position_title) -> console_staff` (checks `is_console_executive()`)
- `console_update_staff_status(p_staff_id, p_status) -> console_staff` (checks `is_console_executive()`)
- `console_update_user_details(p_user_id, p_legal_name, p_username, p_ign, p_game_uid) -> profiles` (checks `is_console_executive()`)
- `console_update_user_status(p_user_id, p_status, p_reason) -> profiles` (checks `is_console_executive()`)

### 5.4 Trigger Functions (9)
- Revoked (`anon=False, auth=False`): `trg_sync_ai_support_session_stats()`, `trg_sync_tournament_filled_slots()`
- Still executable by `anon` & `authenticated`: `ensure_wallet_for_profile()`, `handle_auth_user_updated()`, `handle_new_auth_user()`, `protect_profile_columns()`, `rls_auto_enable()` (`event_trigger`), `touch_console_staff_updated_at()`, `touch_row_updated_at()`

---

## 6. Android Screen-to-Backend Mapping

| Route / Screen (`HyperRoutes`) | Data Source (Tables / RPCs / Endpoints) |
| :--- | :--- |
| `auth` / `onboarding` | `/auth/v1/*`, `profiles` (`GET`/`UPSERT`/`PATCH`), `rpc/is_username_available` |
| `home` | `tournaments`, `rpc/get_tournament_occupied_counts`, `rpc/get_my_registrations`, `notifications` |
| `matches` | `tournaments`, `rpc/get_my_registrations`, `match_participants` (via RPC + Realtime) |
| `tournament_details/{tournamentId}` | `tournaments`, `rpc/get_tournament_slots`, `rpc/get_tournament_matches`, `rpc/register_for_tournament`, `rpc/get_my_registrations` |
| `wallet` | `wallets`, `transactions`, `rpc/request_wallet_deposit`, `rpc/request_wallet_withdrawal` |
| `leaderboard` | `rpc/get_leaderboard` |
| `profile` / `player_details` | `profiles`, `rpc/get_my_player_stats` |
| `notifications` | `notifications`, `rpc/mark_notification_read`, `rpc/mark_all_notifications_read` |
| `settings` | `user_preferences` (`GET` + `UPSERT` on `user_id`) |
| `support` | `faqs`, `support_tickets`, `rpc/submit_support_ticket` |
| `ai_support_chat` | `rpc/get_or_create_ai_chat_session`, `ai_support_sessions`, `ai_support_messages` (`GET` + `postObject`), `rpc/clear_ai_chat_session` |
| `teams` / `team_details/{teamId}` / `create_team` / `my_team` / `team_settings` | `rpc/get_teams_snapshot`, `rpc/search_public_players`, `rpc/find_team_by_code`, `rpc/create_team`, `rpc/update_team_info`, `rpc/join_or_request_team`, `rpc/invite_team_member`, `rpc/respond_team_invitation`, `rpc/respond_team_join_request`, `rpc/remove_team_member`, `rpc/transfer_team_leadership`, `rpc/leave_team`, `rpc/disband_team` |
| `terms` / `privacy` | Static text in `LegalScreens.kt` (no `legal_pages` table in DB yet) |

---

## 7. Security Findings, Gaps & Known Differences

1. **Room credential filter bug**: `get_my_registrations()` does not check `r.status IN ('confirmed','checked_in','live','completed')` before returning `room_id`/`room_password` (unlike `get_tournament_matches()`). Cancelled/disqualified registrations could receive credentials while `is_room_published = true`.
2. **Completed-match credentials**: All 4 `completed` matches still have `is_room_published = true` with non-empty `room_id`/`room_password`.
3. **Trigger `EXECUTE` grants**: 7 of 9 trigger/event_trigger functions still grant `EXECUTE` to `anon` and `authenticated`.
4. **Admin department gating**: `console_create_tournament` and `console_update_tournament_status` check `is_console_staff()` only, not `department_code = 'TM'` or `power_level`.
5. **Data anomalies**:
   - **16/18** tournaments have empty/null `scoring_system`.
   - **2/6** `match_participants` rows have `is_result_verified = false` and `final_rank = NULL` while carrying `prize_earned`.
   - `matches.stage_label` still defaults to `'Qualifier'` (existing 18 rows use `'Match'`).
6. **Android mapping gap**: Live `tournaments` contains `special_format` values `'1v1'` and `'2v2'`, whereas `SupabaseRepositories.kt` maps only `"6v6"` to `SIX_VS_SIX` and falls back to `STANDARD` for `1v1`/`2v2`.
7. **Unwired tables / missing features**: `match_disputes` and `support_ticket_messages` are not wired in Android; **0** Storage buckets exist for `teams.logo_url`; `legal_pages`, `games`, `user_game_profiles`, `tournament_registration_players`, `payment_transactions`, and `tournament_results` do not exist yet.
8. **Missing Web Admin RPCs**: Tournament full edit/manual registration toggle, room publish/unpublish/clear, result entry/verification/payout, wallet deposit/withdrawal approval & refunds, dispute resolution, support ticket reply/status update, FAQ CRUD, and legal page publishing.
9. **Advisor warnings**: 18 unindexed foreign keys, 18 `auth.uid()` RLS init-plan warnings, and leaked password protection disabled.

---

## 8. Migrations Inventory

- **Applied remotely (14)**: `20261224000001_auth_profiles`, `20261224000002_harden_profiles_grants`, `20261225000001_console_rbac_owner`, `20261225000002_strict_hemc_isolation`, `20261225000003_console_live_data_rpcs`, `20261225000004_owner_dashboard_metrics_rpc`, `20261225000005_tournaments_and_admin_actions`, `20261225000006_user_app_schema_and_rpcs`, `20261225000007_seed_test_tournaments`, `20261225000008_publish_two_test_tournaments`, `20261225000009_freefire_full_details_and_realtime`, `20261225000010_single_match_and_remove_room_details`, `20261226000004_sync_real_tournament_slots`, `20261226000005_ai_support_chat`.
- **Local only — NOT applied remotely (3 temp/seed files)**: `20261226000001_seed_10_temp_matches_tushar.sql`, `20261226000002_seed_open_upcoming_matches.sql`, `20261226000003_sync_tushar_wallet_winnings.sql`.

---

## 9. Admin Panel Separation

- **Roles**: `owner` (single active), `ceo`, `manager`, `employee`.
- **Departments** (required for `manager`/`employee`, NULL for `owner`/`ceo`): `TM`, `EM`, `UTM`, `CSD`, `MCD`.
- **Android boundary**: The Android application is strictly the User Panel and contains no Admin Panel screens, routes, or management controls. Both apps share the same Supabase project, Auth, and RLS-enforced database.
