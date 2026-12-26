# HYPER ESPORTS — Production Backend & Database Reference

Finalized snapshot of the live **Hyper eSports** Supabase backend (`mkestgzcyybofaxwcteh`, production) and its integration with the Android User Panel (`com.heaven.hyperesports`) and separate React Web Admin Panel.

> **Security note**: Contains **no** API keys, PATs, Service Role credentials, or user PII.

---

## 1. Summary & Counts (`mkestgzcyybofaxwcteh`)

| Metric | Value |
| :--- | :--- |
| **App-Owned Tables (`public`)** | **26** base tables (**26/26** RLS enabled) |
| **Functions (`public`)** | **67** (`SECURITY DEFINER`) |
| **Non-Internal Triggers (`public`)** | **22** (+ 2 on `auth.users`) |
| **Indexes (`public`)** | **111** (**0** unindexed foreign keys) |
| **Realtime Publication (`supabase_realtime`)** | **13** `public` tables |
| **Storage Buckets** | **1** (`team-logos`, public read, **100 KB** limit, `image/png`, `image/jpeg`, `image/webp`; **no** profile avatars bucket) |
| **Edge Functions** | **0** |
| **Format Model** | **One Tournament = One Match = One Gameplay Session** (`total_matches = 1`, `idx_matches_single_per_tournament`) |

---

## 2. Final 26 `public` Tables

### Preserved & Enhanced Existing Tables (22)
1. `profiles` (+ `phone_number`)
2. `user_preferences`
3. `tournaments` (+ `game_id` FK `games`, `currency`, `registration_open`, `registration_start_at`)
4. `matches` (`stage_label` default `'Match'`; completed matches unpublished)
5. `tournament_registrations` (+ `registration_type`, `payment_status`, `currency`, `registered_by`, `confirmed_at`)
6. `match_participants` (+ `currency`, `payout_status`, `payout_transaction_id`, `paid_at`)
7. `tournament_activity_logs`
8. `teams` (+ `game_id` FK `games`)
9. `team_members` (+ `membership_status`, `created_at`, `updated_at`)
10. `team_invitations` (+ `message`, `expires_at`, `responded_at`)
11. `team_join_requests`
12. `wallets` (two-bucket `deposit_balance` + `winning_balance` preserved; + `wallet_status`, `created_at`)
13. `transactions` (authoritative ledger; + `currency`, `direction`, `description`, `reference_type`, `balance_before`, `balance_after`, `'adjustment'` type)
14. `notifications` (+ `reference_type`, `reference_id`, `read_at`)
15. `faqs`
16. `support_tickets`
17. `support_ticket_messages`
18. `ai_support_sessions`
19. `ai_support_messages` (pure INSERT via `postObject`)
20. `match_disputes`
21. `console_staff` (Owner/CEO/Manager/Employee + `TM`/`EM`/`UTM`/`CSD`/`MCD`)
22. `console_audit_logs`

### Newly Created Tables (4)
23. `games` — central game catalogue (seeded with `free_fire` / `Garena Free Fire`).
24. `user_game_profiles` — single active game identity per user (`UNIQUE(user_id)` + `UNIQUE(game_id, game_uid)`), backfilled from valid `profiles` IGN/UID.
25. `payment_transactions` — external gateway order/payment/signature/idempotency records linked to `profiles`, `wallets`, and `transactions`.
26. `legal_pages` — dynamic `PRIVACY_POLICY` & `TERMS_OF_SERVICE` (seeded unpublished; Admin publishes via `console_upsert_legal_page`).

*(Not duplicated: `roster_snapshot` covers lineups; `match_participants` covers results/ranks/prizes; `transactions` covers wallet ledger & withdrawals.)*

---

## 3. Applied Migrations (17 Remote)

Original 14 migrations preserved untouched, plus:
- `20261226000010_production_schema_completion.sql` — 4 new tables, safe column enhancements, 18 FK indexes, unpublish completed match rooms, `team-logos` Storage bucket (100 KB).
- `20261226000011_security_hardening_and_rls.sql` — `has_console_department()`, revoke `EXECUTE` on 7 trigger functions, room credential gating fixes (`get_my_registrations()` & `get_tournament_matches()`), `register_for_tournament()` auto-close & ledger metadata, `(select auth.uid())` RLS optimization.
- `20261226000012_admin_and_user_rpcs.sql` — `TM` department gating on existing tournament RPCs, `get_published_legal_page` (anon/auth), `upsert_my_game_profile`, `post_my_support_ticket_message`, and 12 department-gated Admin RPCs with `console_audit_logs` audit trail.

*(3 local-only temp/seed files `20261226000001..000003` remain untouched and unapplied.)*

---

## 4. Security & RBAC Highlights

- **Room credentials**: `matches` is staff-only under RLS and excluded from Realtime. Both `get_my_registrations()` and `get_tournament_matches()` require active registration status (`confirmed`/`checked_in`/`live`), `is_room_published = true`, and non-completed match/tournament status.
- **Trigger hardening**: All 9 trigger/event_trigger functions have `anon = false` and `authenticated = false` `EXECUTE`.
- **Department RBAC (`has_console_department`)**: `owner`/`ceo` retain full access; `manager`/`employee` are restricted to their assigned department (`TM`, `EM`, `UTM`, `CSD`, `MCD`) on all admin write RPCs:
  - `TM`: `console_create_tournament`, `console_update_tournament_status`, `console_update_tournament_details`, `console_set_registration_open`, `console_publish_room_credentials`, `console_verify_match_result`
  - `TM`/`EM`: `console_credit_match_prize` (idempotent, requires `is_result_verified = true`), `console_refund_registration`
  - `EM`: `console_review_wallet_transaction` (atomic deposit credit / withdrawal reject refund)
  - `CSD`: `console_reply_support_ticket`, `console_resolve_match_dispute` (`CSD`/`TM`), `console_upsert_faq` (`CSD`/`MCD`)
  - `MCD`: `console_upsert_legal_page`
  - `UTM`: `console_moderate_team`
  - `owner`/`ceo` (`is_console_executive()`): `console_invite_staff`, `console_update_staff_status`, `console_update_user_details`, `console_update_user_status`
- **New user/public RPCs**: `get_published_legal_page` (`anon` + `authenticated`), `upsert_my_game_profile` (`authenticated`), `post_my_support_ticket_message` (`authenticated`).

---

## 5. Android Integration Updates

- `Models.kt`: added `SpecialFormat.ONE_VS_ONE` / `TWO_VS_TWO`, `LegalPage`, `GameCatalogItem`, `UserGameProfile`, `SupportTicketMessage`.
- `SupabaseRestClient.kt`: added `rpcPublicObject()` (publishable key for logged-out legal docs) and `uploadStorageObject()` (100 KB + PNG/JPEG/WebP guard).
- `SupabaseRepositories.kt`: mapped `1v1`/`2v2`, updated slot capacity & filters, added `SupabaseLegalRepository`, `SupabaseGameRepository`, and `fetchTicketMessages` / `postTicketMessage` / `submitMatchDispute`.
- `SupabaseTeamRepository.kt`: added `uploadTeamLogo()` for `team-logos/${userId}/...`.
- `LegalScreens.kt`: removed hardcoded legal text; dynamically loads `TERMS_OF_SERVICE` & `PRIVACY_POLICY` with loading, pending publication, error+retry, and versioned published states.
- `HyperViewModel.kt`, `SearchScreen.kt`, `TournamentCard.kt`, `TournamentDetailsScreen.kt`: supported `1v1`/`2v2` filtering and format badges (while keeping `6v6` scoped to `CS`).

---

## 6. Remaining Items

- **Dashboard toggle**: Supabase **Leaked Password Protection** warning remains (enable in Auth Dashboard settings if supported by plan).
- **Content**: Publish official Terms & Privacy text via `console_upsert_legal_page`; populate `scoring_system` on the 16 upcoming/live/completed tournaments missing it.
- **Payment gateway**: `payment_transactions` is ready for backend Edge Function / webhook signature verification once a specific payment gateway is selected.
- **Android UI**: Wire `submitMatchDispute`, threaded `support_ticket_messages`, `SupabaseGameRepository`, and `uploadTeamLogo` image picker UI into screens as needed.
- **Advisor info**: 4 minor `auth.uid()` RLS init-plan warnings remain on complex `teams`/`team_members` policies.
- **Release APK signing**: Upload keystore/credentials are not present in this environment.
