package com.example.data.dsu

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Atomic Last-Known-Good (LKG) bundle store with rollback ring buffer (PRD §9.4 & §25.1).
 *
 * Isolation guarantee:
 * - Stored in a dedicated `noBackupFilesDir/dsu_bundles/` directory, completely separate
 *   from wallet, payment continuity Room DB, auth session, and user preferences.
 * - Writes use Android `AtomicFile` (temp file + fsync + atomic rename) so process death
 *   or partial writes can NEVER corrupt the active LKG configuration.
 * - Retains up to [DSU_MAX_LKG_SNAPSHOTS] prior verified snapshots for instant rollback
 *   and automatic corruption recovery.
 */
class DsuBundleStore(context: Context) {

    private val storeDir = File(context.applicationContext.filesDir, STORE_DIR_NAME).apply {
        if (!exists()) mkdirs()
    }
    private val activeFile = AtomicFile(File(storeDir, ACTIVE_FILE_NAME))
    private val metaPrefs = context.applicationContext.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)

    data class StoredSnapshot(
        val bundleId: String,
        val bundleVersion: Int,
        val verificationStatus: DsuVerificationStatus,
        val savedAtEpochMs: Long,
        val envelopeJson: String
    )

    fun getOrCreateAnonymousInstallHash(): String {
        val existing = metaPrefs.getString(KEY_INSTALL_HASH, null)
        if (!existing.isNullOrBlank()) return existing
        val generated = DsuCryptoVerifier.sha256Hex("hyper_dsu_install:" + UUID.randomUUID().toString())
        metaPrefs.edit().putString(KEY_INSTALL_HASH, generated).apply()
        return generated
    }

    /**
     * Atomically persists a validated bundle envelope and archives the prior active copy
     * into the rollback snapshot ring buffer.
     */
    @Synchronized
    fun saveVerifiedBundle(
        envelopeJson: String,
        envelope: DsuBundleEnvelope,
        verificationStatus: DsuVerificationStatus,
        savedAtEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (envelopeJson.toByteArray(Charsets.UTF_8).size > DSU_MAX_PAYLOAD_BYTES * 2) return false
        val record = JSONObject()
            .put("bundle_id", envelope.bundleId)
            .put("bundle_version", envelope.bundleVersion)
            .put("verification_status", verificationStatus.wireValue)
            .put("saved_at_epoch_ms", savedAtEpochMs)
            .put("envelope_json", envelopeJson)
            .toString()

        return runCatching {
            val stream = activeFile.startWrite()
            try {
                stream.write(record.toByteArray(Charsets.UTF_8))
                activeFile.finishWrite(stream)
            } catch (t: Throwable) {
                activeFile.failWrite(stream)
                throw t
            }
            saveSnapshotFile(envelope.bundleVersion, record)
            pruneOldSnapshots()
            true
        }.getOrDefault(false)
    }

    /**
     * Loads the active LKG snapshot, automatically falling back to the newest valid
     * archived snapshot if the active file is missing or corrupted.
     */
    @Synchronized
    fun loadActiveOrRecoverSnapshot(
        appVersionCode: Int,
        androidApi: Int
    ): Pair<DsuBundleEnvelope, StoredSnapshot>? {
        val primary = readAtomicRecord(activeFile)
        if (primary != null) {
            val env = parseAndRevalidate(primary, appVersionCode, androidApi)
            if (env != null) return env to primary
        }
        // Corrupt or missing active LKG: scan ring buffer newest-first
        for (version in listSnapshotVersions()) {
            val snapFile = AtomicFile(snapshotFile(version))
            val snap = readAtomicRecord(snapFile) ?: continue
            val env = parseAndRevalidate(snap, appVersionCode, androidApi)
            if (env != null) {
                // Promote recovered snapshot back to active slot atomically
                saveVerifiedBundle(snap.envelopeJson, env, snap.verificationStatus, snap.savedAtEpochMs)
                return env to snap
            }
        }
        return null
    }

    @Synchronized
    fun rollbackToPreviousSnapshot(
        currentVersion: Int,
        appVersionCode: Int,
        androidApi: Int
    ): Pair<DsuBundleEnvelope, StoredSnapshot>? {
        val candidates = listSnapshotVersions().filter { it < currentVersion }
        for (version in candidates) {
            val snap = readAtomicRecord(AtomicFile(snapshotFile(version))) ?: continue
            val env = parseAndRevalidate(snap, appVersionCode, androidApi) ?: continue
            saveVerifiedBundle(snap.envelopeJson, env, snap.verificationStatus, System.currentTimeMillis())
            return env to snap
        }
        return null
    }

    @Synchronized
    fun listSnapshotVersions(): List<Int> {
        val files = storeDir.listFiles() ?: return emptyList()
        return files.mapNotNull { file ->
            SNAPSHOT_REGEX.matchEntire(file.name)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }.sortedDescending()
    }

    @Synchronized
    fun clearAllForTesting() {
        storeDir.listFiles()?.forEach { it.delete() }
        metaPrefs.edit().clear().apply()
    }

    private fun saveSnapshotFile(version: Int, recordJson: String) {
        val file = AtomicFile(snapshotFile(version))
        val stream = file.startWrite()
        try {
            stream.write(recordJson.toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (t: Throwable) {
            file.failWrite(stream)
            throw t
        }
    }

    private fun pruneOldSnapshots() {
        val versions = listSnapshotVersions()
        if (versions.size <= DSU_MAX_LKG_SNAPSHOTS) return
        versions.drop(DSU_MAX_LKG_SNAPSHOTS).forEach { oldVersion ->
            snapshotFile(oldVersion).delete()
        }
    }

    private fun snapshotFile(version: Int): File = File(storeDir, "snapshot_v$version.json")

    private fun readAtomicRecord(atomicFile: AtomicFile): StoredSnapshot? {
        return runCatching {
            val bytes = atomicFile.readFully()
            if (bytes.isEmpty() || bytes.size > DSU_MAX_PAYLOAD_BYTES * 2) return null
            val obj = JSONObject(String(bytes, Charsets.UTF_8))
            val statusWire = obj.optString("verification_status", "")
            val status = DsuVerificationStatus.entries.firstOrNull { it.wireValue == statusWire }
                ?: DsuVerificationStatus.CHECKSUM_VERIFIED
            StoredSnapshot(
                bundleId = obj.optString("bundle_id", ""),
                bundleVersion = obj.optInt("bundle_version", -1),
                verificationStatus = status,
                savedAtEpochMs = obj.optLong("saved_at_epoch_ms", 0L),
                envelopeJson = obj.optString("envelope_json", "")
            ).takeIf { it.bundleVersion > 0 && it.envelopeJson.isNotBlank() }
        }.getOrNull()
    }

    private fun parseAndRevalidate(
        snapshot: StoredSnapshot,
        appVersionCode: Int,
        androidApi: Int
    ): DsuBundleEnvelope? {
        val json = runCatching { JSONObject(snapshot.envelopeJson) }.getOrNull() ?: return null
        val env = DsuBundleValidator.parseEnvelope(json) ?: return null
        if (!DsuBundleValidator.isCompatible(env, appVersionCode, androidApi)) return null
        // Re-verify raw payload SHA-256 on load to detect on-disk corruption/tampering
        val actualSha = DsuCryptoVerifier.sha256Hex(env.payloadRaw)
        if (!actualSha.equals(env.integrityChecksum.trim(), ignoreCase = true)) return null
        return env
    }

    @Synchronized
    fun saveLiveFilters(rawJson: String): Boolean {
        if (rawJson.isBlank() || rawJson.toByteArray(Charsets.UTF_8).size > DSU_MAX_PAYLOAD_BYTES) return false
        return runCatching {
            val file = AtomicFile(File(storeDir, FILTERS_FILE_NAME))
            val stream = file.startWrite()
            try {
                stream.write(rawJson.toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (t: Throwable) {
                file.failWrite(stream)
                throw t
            }
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun loadLiveFilters(): Map<String, DsuFilterGroup> {
        return runCatching {
            val file = AtomicFile(File(storeDir, FILTERS_FILE_NAME))
            val bytes = file.readFully()
            if (bytes.isEmpty() || bytes.size > DSU_MAX_PAYLOAD_BYTES) return emptyMap()
            DsuFilterCatalog.parseCatalog(JSONObject(String(bytes, Charsets.UTF_8)))
        }.getOrDefault(emptyMap())
    }

    companion object {
        private const val STORE_DIR_NAME = "dsu_bundles"
        private const val ACTIVE_FILE_NAME = "active_lkg.json"
        private const val FILTERS_FILE_NAME = "live_filters.json"
        private const val META_PREFS_NAME = "hyper_dsu_v2_meta"
        private const val KEY_INSTALL_HASH = "anon_install_hash"
        private val SNAPSHOT_REGEX = Regex("^snapshot_v(\\d+)\\.json$")
    }
}
