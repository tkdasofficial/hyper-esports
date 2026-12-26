# Hyper eSports — Deep Links, App Links & Google Sign-In Configuration

Package Name: `com.heaven.hyperesports`  
Supabase Project: `mkestgzcyybofaxwcteh` (`https://mkestgzcyybofaxwcteh.supabase.co`)  
Google Cloud Project ID: `hyperesports` (Project Number: `242872713837`)  
Google Web Client ID (`serverClientId`): `242872713837-6kbjj51jvehsncg5t0tpbiu4sn53rg9a.apps.googleusercontent.com`  
Google Android Client ID (`com.heaven.hyperesports`): `242872713837-h418cob5hlr9vjkh4na4jttkblc9rgp7.apps.googleusercontent.com`

---

## 1. Google Sign-In — Required External Configuration

Hyper eSports uses **Jetpack Credential Manager (`GetSignInWithGoogleOption`)** + Supabase `POST /auth/v1/token?grant_type=id_token` with SHA-256 hashed nonce verification.

### Google Cloud Console (Project `hyperesports` / `242872713837`)

Open **APIs & Services → Credentials** and verify all three items:

1. **Web application OAuth 2.0 Client ID** (keep in `SupabaseConfig.GOOGLE_WEB_CLIENT_ID` & Supabase Auth):
   - Client ID: `242872713837-6kbjj51jvehsncg5t0tpbiu4sn53rg9a.apps.googleusercontent.com`
   - Never embed the Web Client Secret in Android code (only enter it in Supabase Dashboard).
2. **Android OAuth 2.0 Client ID — Release / Registered Client**:
   - Client ID: `242872713837-h418cob5hlr9vjkh4na4jttkblc9rgp7.apps.googleusercontent.com`
   - Application type: **Android**
   - Package name: `com.heaven.hyperesports`
   - Do **not** pass this Android Client ID as `serverClientId` in Credential Manager; Google Play Services matches it automatically using package name + SHA-1 fingerprint.
3. **Android OAuth 2.0 Client ID — Debug Builds** (add every debug keystore SHA-1 you test with):
   - Application type: **Android**
   - Package name: `com.heaven.hyperesports`
   - Current AI Studio `debug.keystore` SHA-1:
     `42:BA:F0:74:17:C2:98:B8:C4:EE:B8:83:18:8A:2B:20:55:DA:A2:53`
     *(SHA-256: `D8:C1:8C:E5:49:EA:59:12:AE:CC:5C:82:1A:92:AC:02:A5:83:98:18:6D:5C:51:40:64:86:1B:6A:CC:01:F0:ED`)*
   - Previous / local `debug.keystore` SHA-1:
     `C7:17:38:E5:B5:3A:46:9B:AF:49:57:17:92:59:44:52:EB:0C:8B:5D`
4. **Android OAuth 2.0 Client ID — Permanent Release Build**:
   - Application type: **Android**
   - Package name: `com.heaven.hyperesports`
   - SHA-1 fingerprint: *(add the SHA-1 of your permanent production keystore once generated; if enrolled in Play App Signing, add the **App signing key certificate** SHA-1 as well)*
4. **OAuth Consent Screen**:
   - If publishing status is **Testing**, add every test Google email under **Test users** (or complete verification and publish to **In production**).

### Supabase Dashboard (`mkestgzcyybofaxwcteh`)

Open **Authentication → Providers → Google**:
- Enabled: **ON** *(already verified ON)*
- Client IDs: `242872713837-6kbjj51jvehsncg5t0tpbiu4sn53rg9a.apps.googleusercontent.com` *(already verified)*
- Skip nonce check: **OFF** *(recommended; app sends `sha256(rawNonce)` to Google and `rawNonce` to Supabase)*

Open **Authentication → URL Configuration**:
- **Site URL** (currently set to invalid placeholder `https://hyper-esports` — replace once your official domain is live):
  - `https://YOUR_OFFICIAL_DOMAIN`
- **Redirect URLs** (keep restricted — never use `*`):
  - `com.heaven.hyperesports://auth/callback` *(already configured)*
  - `https://YOUR_OFFICIAL_DOMAIN/auth/callback`
  - `https://YOUR_OFFICIAL_DOMAIN/auth/verify`
  - `https://YOUR_OFFICIAL_DOMAIN/auth/reset-password`

---

## 2. Supported Deep Link Routes

Replace `YOUR_OFFICIAL_DOMAIN` consistently in:
1. `app/src/main/AndroidManifest.xml`
2. `app/src/main/java/com/example/navigation/DeepLinkHandler.kt` (`OFFICIAL_HOST_PLACEHOLDER`)
3. `public/.well-known/assetlinks.json`
4. Supabase Dashboard URL Configuration

| Purpose | HTTPS App Link | Custom Scheme | Auth Required | Notes |
|---|---|---|---|---|
| Auth callback | `https://YOUR_OFFICIAL_DOMAIN/auth/callback` | `com.heaven.hyperesports://auth/callback` | No | Ignores external token injection |
| Email verification | `https://YOUR_OFFICIAL_DOMAIN/auth/verify` | `com.heaven.hyperesports://auth/verify` | No | Prompts user to finish Email OTP sign-in |
| Password reset | `https://YOUR_OFFICIAL_DOMAIN/auth/reset-password` | `com.heaven.hyperesports://auth/reset-password` | No | Notes passwordless Email OTP / Google auth |
| Tournament details | `https://YOUR_OFFICIAL_DOMAIN/tournament/{id}` | `com.heaven.hyperesports://tournament/{id}` | Yes | Never exposes room creds |
| Tournament registration | `https://YOUR_OFFICIAL_DOMAIN/tournament/{id}/register` | `com.heaven.hyperesports://tournament/{id}/register` | Yes | Opens details; never auto-registers |
| Team invitation | `https://YOUR_OFFICIAL_DOMAIN/team/invite/{invitationId}` | `com.heaven.hyperesports://team/invite/{invitationId}` | Yes | Opens Invitations sheet; never auto-accepts |
| Team join request | `https://YOUR_OFFICIAL_DOMAIN/team/join/{teamId}` | `com.heaven.hyperesports://team/join/{teamId}` | Yes | Opens Team Details; never auto-joins |
| Team details | `https://YOUR_OFFICIAL_DOMAIN/team/{teamId}` | `com.heaven.hyperesports://team/{teamId}` | Yes | Opens Team Details |
| User profile | `https://YOUR_OFFICIAL_DOMAIN/profile` | `com.heaven.hyperesports://profile` | Yes | Opens signed-in profile |
| Support / tickets | `https://YOUR_OFFICIAL_DOMAIN/support` | `com.heaven.hyperesports://support` | Yes | Opens Support screen |
| Notifications | `https://YOUR_OFFICIAL_DOMAIN/notifications` | `com.heaven.hyperesports://notifications` | Yes | Opens Notifications screen |
| Terms / Privacy | `https://YOUR_OFFICIAL_DOMAIN/terms` or `/legal/terms` | `com.heaven.hyperesports://legal/terms` | No | Same for `privacy` |

Security protections enforced by `DeepLinkParser`:
- Rejects malformed paths, path traversal (`..`, `/`, `\`), and IDs outside `^[A-Za-z0-9_-]{1,64}$`.
- Blocks external links carrying `room_id`, `room_password`, or `password` query/fragment parameters.
- Ignores external `access_token` / `refresh_token` / `id_token` payloads (prevents token injection).
- Deduplicates rapid repeated intents (`DeepLinkDeduplicator`) and clears `intent.data` after handling.
- Clears pending protected deep links on logout.

---

## 3. Hosting & Verifying `assetlinks.json`

1. Replace `REPLACE_WITH_PERMANENT_RELEASE_SHA256_FINGERPRINT` in `public/.well-known/assetlinks.json` with your **permanent release keystore** SHA-256 fingerprint (do **not** use the debug SHA-256 fingerprint in production).
2. Host it over HTTPS with **no redirects** and header `Content-Type: application/json` at:
   `https://YOUR_OFFICIAL_DOMAIN/.well-known/assetlinks.json`
3. Verify on a connected device (locally, outside this cloud container):
   ```bash
   adb shell pm verify-app-links --re-verify com.heaven.hyperesports
   adb shell pm get-app-links com.heaven.hyperesports
   adb shell am start -a android.intent.action.VIEW -d "com.heaven.hyperesports://tournament/test_123"
   ```
