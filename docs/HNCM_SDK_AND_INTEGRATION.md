# HEAVEN Native Cloud Messaging SDK (HNCM) & Hyper Auto Reminders

## 1. Overview

Hyper eSports ships two independent, complementary native Android notification systems with **zero FCM, Firebase push, OneSignal, or third-party/paid push dependencies**:

1. **System A — HEAVEN Native Cloud Messaging SDK (`:heaven-native-cloud-messaging`, package `org.heaven.messaging`)**
   - Reusable Android library module owned by HEAVEN.
   - Backed by the existing Supabase project (`PostgREST` + `RLS` + `Realtime` + `WorkManager`).
   - Uses a lightweight internal `SQLiteOpenHelper` store (`hncm_local.db`) so future HEAVEN apps can integrate it without Room/KSP coupling.
2. **System B — Hyper Auto Reminders (`com.example.reminders` in `:app`)**
   - Fully local, event-driven reminder engine backed by **Room Database** (`hyper_auto_reminders.db`), **AlarmManager** (with `canScheduleExactAlarms()` fallback to `setAndAllowWhileIdle` — no restricted `USE_EXACT_ALARM`), **WorkManager**, **BroadcastReceiver**, and Android's native **NotificationManager**.

---

## 2. HNCM SDK Architecture (10 Components)

| Component | Class | Responsibility |
| --- | --- | --- |
| 1. HNCM Client | `HNCM` | Thread-safe public singleton entry point exposing lifecycle, sync, preferences, read state, and `StateFlow` streams. |
| 2. Device Registration Manager | `HNCMDeviceRegistrationManager` | Generates a random installation UUID (never IMEI/MAC/ANDROID_ID) and registers/deactivates device records via Supabase RPCs. |
| 3. Message Inbox Manager | `HNCMMessageInboxManager` | SQLite-backed user-scoped inbox with ID + SHA-256 content-key deduplication, expiration pruning, and monotonic permanent read state. |
| 4. Message Synchronization Manager | `HNCMMessageSyncManager` | Mutex-guarded incremental sync via `hncm_sync_messages`; only renders new, unread, unexpired messages matching user preferences. |
| 5. Realtime Connection Manager | `HNCMRealtimeConnectionManager` | Authenticated Supabase Phoenix WebSocket subscribed strictly to `user_id=eq.<uid>` on `hncm_deliveries` and `notifications`. Realtime acts solely as a sync signal; content is fetched via authenticated RPCs. |
| 6. Network Connectivity Manager | `HNCMNetworkConnectivityManager` | Uses `ConnectivityManager.NetworkCallback` to trigger reconnect + sync when connectivity returns. |
| 7. Notification Renderer | `HNCMNotificationRenderer` | Posts minimal plain-text native Android notifications (`VISIBILITY_PRIVATE`, app icon left, title top-right, description beneath, stable IDs, validated deep links). |
| 8. Delivery Acknowledgement Manager | `HNCMAcknowledgementManager` | Persistent offline queue of `delivered` and `read` acknowledgements flushed via `hncm_ack_delivery` / `hncm_mark_read`. |
| 9. Retry and Recovery Manager | `HNCMRetryRecoveryManager` + `HNCMSyncWorker` | Schedules unique network-constrained `WorkManager` periodic & one-time sync jobs with bounded exponential backoff. |
| 10. Notification Preferences Manager | `HNCMPreferencesManager` | Stores & syncs cloud notification toggles locally and via `hncm_update_preferences`. |

---

## 3. Public Kotlin API & Integration Guide (For Future HEAVEN Apps)

1. Add the library dependency in `app/build.gradle.kts`:
   ```kotlin
   implementation(project(":heaven-native-cloud-messaging"))
   ```
2. Initialize once in `Application.onCreate()`:
   ```kotlin
   HNCM.initialize(
       context = applicationContext,
       configuration = HNCMConfiguration(
           supabaseUrl = BuildConfig.SUPABASE_URL,
           supabasePublishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
           applicationId = BuildConfig.APPLICATION_ID,
           appVersion = BuildConfig.VERSION_NAME,
           smallIconRes = R.mipmap.ic_launcher,
           deepLinkIntentFactory = HNCMDeepLinkIntentFactory { ctx, message ->
               // Validate scheme/host before launching your host Activity.
               buildValidatedIntent(ctx, message.deepLink)
           }
       ),
       authProvider = mySupabaseAuthProvider
   )
   ```
3. Hook lifecycle and user actions:
   - `HNCM.startForegroundSession()` on foreground resume when authenticated.
   - `HNCM.stopForegroundSession()` when app moves to background.
   - `HNCM.registerDevice()` / `HNCM.syncMessages()` for explicit refresh.
   - `HNCM.updateNotificationPreferences(prefs)` when user toggles preferences.
   - `HNCM.markAsRead(messageId)` when user reads a message.
   - `HNCM.enqueueBackgroundSync()` to request a best-effort WorkManager sync.
   - `HNCM.onUserSignedOut()` during logout to disconnect Realtime, cancel jobs, deactivate the device remotely, and clear in-memory inbox state.

---

## 4. Supabase Backend Migrations (Run Manually in SQL Editor)

This workspace contains only the Android project and SQL migration files (no live database write credentials or React Management Console source files are present). Apply the following additive, backward-compatible migrations in order inside the **Supabase SQL Editor**:

1. `supabase/migrations/20261227000001_tournament_tagline.sql` — adds the tournament tagline slot (max 40 chars).
2. `supabase/migrations/20261227000002_hncm_cloud_messaging.sql` — adds:
   - Additive `cloud_announcements` column on existing `public.user_preferences`.
   - New RLS-protected tables: `public.hncm_devices`, `public.hncm_messages`, `public.hncm_deliveries`.
   - Monotonic read trigger (`hncm_deliveries_preserve_read`) preventing read messages from reverting to unread.
   - Safe Realtime publication setup (`hncm_deliveries` and `notifications`).
   - Client RPCs (authenticated users only, validated via `auth.uid()`):
     - `hncm_register_device(p_app_id, p_installation_id, p_platform, p_sdk_version, p_app_version, p_notifications_enabled)`
     - `hncm_deactivate_device(p_device_id)`
     - `hncm_update_preferences(p_device_id, p_cloud_enabled, p_match_reminders, p_room_credentials, p_wallet_alerts, p_team_invites, p_cloud_announcements)`
     - `hncm_sync_messages(p_device_id, p_since, p_limit)`
     - `hncm_ack_delivery(p_message_id, p_device_id)`
     - `hncm_mark_read(p_message_id, p_device_id)`
   - Staff / Management Console RPCs (verified server-side against staff roles; never trust client-supplied sender ID):
     - `console_publish_hncm_message(...)`
     - `console_archive_hncm_message(p_message_id)`
     - `console_get_hncm_delivery_stats(p_message_id)`
     - `hncm_expire_stale_messages()`

---

## 5. Management Console Integration Contract

> Note: The React Management Console repository is **not included** in this workspace. Wire its existing Notifications screen directly to the RPCs above using the staff session JWT (never a service-role key in browser code).

Supported audiences: `all_users`, `specific_user`, `specific_device`, and extensible `group`.

Truthful delivery status lifecycle returned by `console_get_hncm_delivery_stats(p_message_id)`:
- **Created** — draft row saved.
- **Published** — active message eligible for client sync.
- **Pending Sync** — delivery record created or eligible device has not synced yet.
- **Synced** — device retrieved the message and recorded `hncm_ack_delivery`.
- **Read** — user read the message (`hncm_mark_read`). Never reverts to unread.
- **Expired** — past `expires_at` before device synced.

---

## 6. Hyper Auto Reminders (`com.example.reminders`)

- **Tournament Match Reminders:** When a user is registered (`CONFIRMED` / `CHECKED_IN`) for an `UPCOMING` tournament with a valid `startsAtEpochMillis`, schedules `TOURNAMENT_JOIN_30M` and `TOURNAMENT_JOIN_10M` reminders. Deduplicates by deterministic ID (`tour_<id>_<eventType>`). Reschedules if start time changes; cancels if tournament is cancelled/completed/live, user unregisters, or **Match Reminders** is turned off.
- **Withdrawal Follow-Up:** Submitting a withdrawal (or observing a `PENDING` withdrawal) schedules one `WITHDRAWAL_FOLLOWUP` check (+2h). When the worker runs, it queries Supabase `transactions` with the user's encrypted session; if already settled (`SUCCESS` / `FAILED`), it cancels the follow-up and posts a single status update. If still `PENDING`, it notifies once and marks `TRIGGERED` to prevent spam.
- **Wallet Updates:** Credits (`DEPOSIT`, `WINNINGS`, `REFUND`) and settled withdrawals trigger one `WALLET_UPDATE` notification only **after** initial historical baseline seeding so first-time logins never spam old transactions.
- **Reboot & Update Recovery:** `HyperBootAndPackageReceiver` handles `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` to reschedule future reminders, fire near-due (< 15 min overdue) ones once, expire stale ones, and enqueue an HNCM background sync.
- **Logout Cleanup:** Cancels all scheduled alarms/WorkManager jobs and clears Room reminder rows.

---

## 7. Android Delivery Limitations & Device Compatibility

Because HNCM is a **custom Supabase-backed cloud messaging transport** (not an OS-level push service like FCM), Android operating-system restrictions apply truthfully:

| App State | HNCM Cloud Messages | Hyper Auto Reminders |
| --- | --- | --- |
| **Foreground** | Near real-time via authenticated Supabase Realtime signal + incremental RPC sync. | Immediate event-driven scheduling and live status cancellation. |
| **Background / Idle** | Best-effort via network-constrained `WorkManager` periodic & connectivity-triggered syncs. May be delayed by Doze/App Standby. | Scheduled via `AlarmManager` (`setExactAndAllowWhileIdle` if permitted, else `setAndAllowWhileIdle`) + `WorkManager` fallback. |
| **Device Reboot / App Update** | `BOOT_COMPLETED` / `MY_PACKAGE_REPLACED` enqueues a best-effort `WorkManager` sync. | Restores all future `SCHEDULED` reminders from Room; expires stale (>15 min overdue) alerts. |
| **Force-Stopped by User** | **Blocked by Android OS.** No cloud sync runs until the user explicitly opens the app again. | **Blocked by Android OS** until the user explicitly opens the app again. |

**Optional OEM Power / Autostart Setup:** On Xiaomi/Redmi/POCO, Oppo/Realme/OnePlus, Vivo/iQOO, Huawei/Honor, Samsung, and Asus devices, aggressive background battery limits can delay WorkManager syncs and alarms. Users can optionally open **Settings → Notifications → Battery & Autostart Setup** (one-tap user-initiated only; never auto-opened).

No always-on background foreground service is enabled silently.

---

## 8. Security Safeguards

- **Zero service-role credentials** in Android or React code; only public Supabase URL + publishable key + user JWT Bearer tokens stored in Android Keystore AES-256-GCM (`EncryptedSessionStore`).
- **Row-Level Security (RLS)** on `hncm_devices`, `hncm_messages`, and `hncm_deliveries` using `(select auth.uid())` so users can only access their own device registrations, messages, and acknowledgements.
- **Server-side authorization** in all `console_*` RPCs (never trusting client-supplied sender IDs or audiences).
- **Minimal device telemetry** (random installation UUID, app/SDK version, platform — no IMEI, MAC, or `ANDROID_ID`).
- **Private lockscreen notifications** (`VISIBILITY_PRIVATE`), validated deep links restricted to `com.heaven.hyperesports://`, and monotonic read state on both client and server.
