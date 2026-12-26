package com.example.data.supabase.config

/**
 * Centralized public Supabase configuration for Hyper eSports.
 *
 * Contains ONLY client-safe public URLs and publishable keys (protected by Supabase RLS
 * and Google OAuth Android SHA-1 verification).
 * Never store service_role keys, database passwords, PATs, or OAuth client secrets here.
 */
object SupabaseConfig {
    const val PROJECT_REF: String = "mkestgzcyybofaxwcteh"
    const val SUPABASE_URL: String = "https://mkestgzcyybofaxwcteh.supabase.co"
    const val SUPABASE_PUBLISHABLE_KEY: String = "sb_publishable_5mXPFFqqDSNf0p01sSx7xg_jGwrwqvj"
    const val GOOGLE_WEB_CLIENT_ID: String =
        "242872713837-6kbjj51jvehsncg5t0tpbiu4sn53rg9a.apps.googleusercontent.com"

    // Public Supabase API endpoints
    const val AUTH_BASE_URL: String = "$SUPABASE_URL/auth/v1"
    const val REST_BASE_URL: String = "$SUPABASE_URL/rest/v1"
    const val RPC_BASE_URL: String = "$REST_BASE_URL/rpc"
    const val REALTIME_WS_URL: String =
        "wss://mkestgzcyybofaxwcteh.supabase.co/realtime/v1/websocket"
    const val STORAGE_BASE_URL: String = "$SUPABASE_URL/storage/v1"

    // Deep-link redirect URI registered in AndroidManifest.xml
    const val AUTH_REDIRECT_URI: String = "com.heaven.hyperesports://auth/callback"
}
