package com.catholicstudio.bibleverseposter.data.local.backup

import android.content.Context
import com.catholicstudio.bibleverseposter.domain.model.BackupDraftRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupPosterRecord
import com.catholicstudio.bibleverseposter.domain.model.BackupRestoreException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal enum class RestoreJournalState {
    PLANNED,
    STAGING_ASSETS,
    INSTALLING_ASSETS,
    ASSETS_INSTALLED,
    ROOM_COMMITTING,
    ROOM_COMMITTED,
    APPLYING_PREFERENCES,
    VERIFYING,
    COMPLETED,
    ROLLED_BACK,
    FAILED
}

internal enum class RestorePlannedAssetAction {
    INSTALL_NEW,
    REUSE_EXISTING,
    INSTALL_REMAPPED
}

internal data class RestorePlannedAsset(
    val originalAssetId: String,
    val targetAssetId: String,
    val action: RestorePlannedAssetAction,
    val archivePath: String,
    val mimeType: String,
    val fileFormat: String,
    val widthPx: Int,
    val heightPx: Int,
    val byteLength: Long,
    val expectedSha256: String,
    val displayName: String,
    val category: String,
    val importedAtEpochMs: Long,
    val attribution: String,
    val licenseInfo: String,
    val targetMainFilePath: String,
    val targetThumbnailPath: String,
    val createdByOperation: Boolean,
    val installedVerified: Boolean = false
)

internal enum class RestorePlannedDraftAction {
    INSERT_AS_IS,
    INSERT_REMAPPED,
    SKIP_DUPLICATE
}

internal data class RestorePlannedDraft(
    val originalDraftId: String,
    val targetDraftId: String,
    val action: RestorePlannedDraftAction,
    val selectedBackgroundId: String?,
    val selectedBackgroundType: String?,
    val record: BackupDraftRecord,
    val insertedVerified: Boolean = false
)

internal enum class RestorePlannedPosterAction {
    INSERT_KEEP_ID,
    INSERT_NEW_ID,
    SKIP_DUPLICATE
}

internal data class RestorePlannedPoster(
    val originalPosterId: Long,
    val targetPosterId: Long,
    val action: RestorePlannedPosterAction,
    val backgroundKey: String,
    val backgroundType: String?,
    val sourceDraftId: String?,
    val record: BackupPosterRecord,
    val insertedVerified: Boolean = false
)

internal data class RestorePreferencesPlan(
    val restoreRequested: Boolean,
    val themeModeToApply: String?,
    val defaultAspectRatioToApply: String?,
    val defaultLanguageToApply: String?,
    val priorThemeMode: String?,
    val priorDefaultAspectRatio: String?,
    val priorDefaultLanguage: String?,
    val preferencesApplied: Boolean = false
) {
    val hasAnyToApply: Boolean
        get() = restoreRequested &&
            (themeModeToApply != null || defaultAspectRatioToApply != null || defaultLanguageToApply != null)
}

internal data class RestoreJournal(
    val operationId: String,
    val sourceUri: String,
    val archiveSha256: String,
    val manifestCreatedAtEpochMs: Long,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val state: RestoreJournalState,
    val assetIdMap: Map<String, String>,
    val draftIdMap: Map<String, String>,
    val posterIdMap: Map<Long, Long>,
    val plannedAssets: List<RestorePlannedAsset>,
    val plannedDrafts: List<RestorePlannedDraft>,
    val plannedPosters: List<RestorePlannedPoster>,
    val preferencesPlan: RestorePreferencesPlan,
    val warnings: List<String>,
    val skippedItems: List<String>,
    val failureReason: String? = null
)

/**
 * Persists and verifies crash-recovery journals inside app-private `filesDir` (outside `cacheDir`)
 * using fsync + atomic move and an explicit SHA-256 envelope over exact UTF-8 payload JSON.
 */
internal class BackupRestoreJournalStore(
    private val context: Context
) {
    sealed interface JournalReadResult {
        data object None : JournalReadResult
        data class Loaded(val journal: RestoreJournal) : JournalReadResult
        data class Corrupt(val reason: String, val rawFile: File) : JournalReadResult
    }

    val journalDir: File
        get() = File(context.filesDir, JOURNAL_DIR_NAME).apply { mkdirs() }

    val activeJournalFile: File
        get() = File(journalDir, ACTIVE_JOURNAL_FILENAME)

    val stageRootDir: File
        get() = File(context.filesDir, STAGE_DIR_NAME).apply { mkdirs() }

    fun stageDirForOperation(operationId: String): File {
        val safeId = operationId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(stageRootDir, safeId)
    }

    fun hasPendingJournal(): Boolean = activeJournalFile.exists() && activeJournalFile.isFile

    fun writeJournal(journal: RestoreJournal) {
        try {
            journalDir.mkdirs()
            val payloadJsonString = encodeJournal(journal)
            val payloadBytes = payloadJsonString.toByteArray(Charsets.UTF_8)
            val sha256 = BackupArchiveCodec.sha256Hex(payloadBytes)

            val envelope = JSONObject().apply {
                put("journalFormatVersion", JOURNAL_FORMAT_VERSION)
                put("journalSha256", sha256)
                put("payloadJsonString", payloadJsonString)
            }.toString()

            val tempFile = File(journalDir, "$ACTIVE_JOURNAL_FILENAME.tmp")
            FileOutputStream(tempFile).use { fos ->
                fos.write(envelope.toByteArray(Charsets.UTF_8))
                fos.flush()
                runCatching { fos.fd.sync() }
            }

            try {
                Files.move(
                    tempFile.toPath(),
                    activeJournalFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempFile.toPath(),
                    activeJournalFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (t: Throwable) {
            throw BackupRestoreException.JournalPersistenceFailed(t)
        }
    }

    fun readActiveJournal(): JournalReadResult {
        val file = activeJournalFile
        if (!file.exists()) return JournalReadResult.None
        if (!file.isFile) {
            return JournalReadResult.Corrupt("Active journal path is not a regular file.", file)
        }
        return try {
            val bytes = file.readBytes()
            if (bytes.isEmpty()) {
                return JournalReadResult.Corrupt("Restore journal file is empty.", file)
            }
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val rawEnvelope = decoder.decode(ByteBuffer.wrap(bytes)).toString()
            val envelope = JSONObject(rawEnvelope)
            val formatVersion = envelope.requireStrictInt("journalFormatVersion")
            if (formatVersion != JOURNAL_FORMAT_VERSION) {
                return JournalReadResult.Corrupt("Unsupported journal format version $formatVersion.", file)
            }
            val expectedSha = envelope.requireStrictString("journalSha256")
            val payloadJsonString = envelope.requireStrictString("payloadJsonString")
            val actualSha = BackupArchiveCodec.sha256Hex(payloadJsonString.toByteArray(Charsets.UTF_8))
            if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                return JournalReadResult.Corrupt("Restore journal SHA-256 checksum verification failed.", file)
            }
            val journal = decodeJournal(payloadJsonString)
            JournalReadResult.Loaded(journal)
        } catch (t: Throwable) {
            JournalReadResult.Corrupt(
                reason = t.message ?: "Restore journal JSON could not be parsed.",
                rawFile = file
            )
        }
    }

    fun deleteActiveJournal() {
        runCatching { File(journalDir, "$ACTIVE_JOURNAL_FILENAME.tmp").delete() }
        runCatching { activeJournalFile.delete() }
    }

    fun quarantineCorruptJournal(nowMs: Long = System.currentTimeMillis()): File? {
        val file = activeJournalFile
        if (!file.exists()) return null
        val quarantineDir = File(journalDir, "corrupt_journals").apply { mkdirs() }
        val target = File(quarantineDir, "corrupt_journal_$nowMs.json")
        return runCatching {
            Files.move(
                file.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
            target
        }.getOrElse {
            runCatching { file.delete() }
            null
        }
    }

    fun cleanupAllStageDirs() {
        runCatching {
            stageRootDir.listFiles()?.forEach { child ->
                child.deleteRecursively()
            }
        }
    }

    fun cleanupStageDir(operationId: String) {
        runCatching {
            stageDirForOperation(operationId).deleteRecursively()
        }
    }

    private fun encodeJournal(journal: RestoreJournal): String {
        return JSONObject().apply {
            put("operationId", journal.operationId)
            put("sourceUri", journal.sourceUri)
            put("archiveSha256", journal.archiveSha256)
            put("manifestCreatedAtEpochMs", journal.manifestCreatedAtEpochMs)
            put("createdAtEpochMs", journal.createdAtEpochMs)
            put("updatedAtEpochMs", journal.updatedAtEpochMs)
            put("state", journal.state.name)
            put("assetIdMap", JSONObject().apply {
                journal.assetIdMap.forEach { (k, v) -> put(k, v) }
            })
            put("draftIdMap", JSONObject().apply {
                journal.draftIdMap.forEach { (k, v) -> put(k, v) }
            })
            put("posterIdMap", JSONObject().apply {
                journal.posterIdMap.forEach { (k, v) -> put(k.toString(), v) }
            })
            put("plannedAssets", JSONArray().apply {
                journal.plannedAssets.forEach { a ->
                    put(JSONObject().apply {
                        put("originalAssetId", a.originalAssetId)
                        put("targetAssetId", a.targetAssetId)
                        put("action", a.action.name)
                        put("archivePath", a.archivePath)
                        put("mimeType", a.mimeType)
                        put("fileFormat", a.fileFormat)
                        put("widthPx", a.widthPx)
                        put("heightPx", a.heightPx)
                        put("byteLength", a.byteLength)
                        put("expectedSha256", a.expectedSha256)
                        put("displayName", a.displayName)
                        put("category", a.category)
                        put("importedAtEpochMs", a.importedAtEpochMs)
                        put("attribution", a.attribution)
                        put("licenseInfo", a.licenseInfo)
                        put("targetMainFilePath", a.targetMainFilePath)
                        put("targetThumbnailPath", a.targetThumbnailPath)
                        put("createdByOperation", a.createdByOperation)
                        put("installedVerified", a.installedVerified)
                    })
                }
            })
            put("plannedDrafts", JSONArray().apply {
                journal.plannedDrafts.forEach { d ->
                    put(JSONObject().apply {
                        put("originalDraftId", d.originalDraftId)
                        put("targetDraftId", d.targetDraftId)
                        put("action", d.action.name)
                        put("selectedBackgroundId", d.selectedBackgroundId ?: JSONObject.NULL)
                        put("selectedBackgroundType", d.selectedBackgroundType ?: JSONObject.NULL)
                        put("insertedVerified", d.insertedVerified)
                        put("record", JSONObject().apply {
                            put("id", d.record.id)
                            put("verseText", d.record.verseText)
                            put("reference", d.record.reference)
                            put("language", d.record.language)
                            put("reflection", d.record.reflection)
                            put("signature", d.record.signature)
                            put("createdAtEpochMs", d.record.createdAtEpochMs)
                            put("updatedAtEpochMs", d.record.updatedAtEpochMs)
                            put("isActive", d.record.isActive)
                            put("selectedBackgroundId", d.record.selectedBackgroundId ?: JSONObject.NULL)
                            put("selectedBackgroundType", d.record.selectedBackgroundType ?: JSONObject.NULL)
                            put("editorStateJson", d.record.editorStateJson)
                        })
                    })
                }
            })
            put("plannedPosters", JSONArray().apply {
                journal.plannedPosters.forEach { p ->
                    put(JSONObject().apply {
                        put("originalPosterId", p.originalPosterId)
                        put("targetPosterId", p.targetPosterId)
                        put("action", p.action.name)
                        put("backgroundKey", p.backgroundKey)
                        put("backgroundType", p.backgroundType ?: JSONObject.NULL)
                        put("sourceDraftId", p.sourceDraftId ?: JSONObject.NULL)
                        put("insertedVerified", p.insertedVerified)
                        put("record", JSONObject().apply {
                            put("sourcePosterId", p.record.sourcePosterId)
                            put("title", p.record.title)
                            put("verseText", p.record.verseText)
                            put("reference", p.record.reference)
                            put("language", p.record.language)
                            put("reflection", p.record.reflection)
                            put("signature", p.record.signature)
                            put("backgroundKey", p.record.backgroundKey)
                            put("backgroundType", p.record.backgroundType ?: JSONObject.NULL)
                            put("layoutPreset", p.record.layoutPreset)
                            put("aspectRatio", p.record.aspectRatio)
                            put("editorStateJson", p.record.editorStateJson)
                            put("isFavorite", p.record.isFavorite)
                            put("sourceDraftId", p.record.sourceDraftId ?: JSONObject.NULL)
                            put("createdAtEpochMs", p.record.createdAtEpochMs)
                            put("updatedAtEpochMs", p.record.updatedAtEpochMs)
                        })
                    })
                }
            })
            put("preferencesPlan", JSONObject().apply {
                val pref = journal.preferencesPlan
                put("restoreRequested", pref.restoreRequested)
                put("themeModeToApply", pref.themeModeToApply ?: JSONObject.NULL)
                put("defaultAspectRatioToApply", pref.defaultAspectRatioToApply ?: JSONObject.NULL)
                put("defaultLanguageToApply", pref.defaultLanguageToApply ?: JSONObject.NULL)
                put("priorThemeMode", pref.priorThemeMode ?: JSONObject.NULL)
                put("priorDefaultAspectRatio", pref.priorDefaultAspectRatio ?: JSONObject.NULL)
                put("priorDefaultLanguage", pref.priorDefaultLanguage ?: JSONObject.NULL)
                put("preferencesApplied", pref.preferencesApplied)
            })
            put("warnings", JSONArray(journal.warnings))
            put("skippedItems", JSONArray(journal.skippedItems))
            put("failureReason", journal.failureReason ?: JSONObject.NULL)
        }.toString()
    }

    private fun decodeJournal(json: String): RestoreJournal {
        val root = JSONObject(json)
        val assetMapObj = root.getJSONObject("assetIdMap")
        val assetIdMap = buildMap<String, String> {
            val keys = assetMapObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, assetMapObj.requireStrictString(key))
            }
        }
        val draftMapObj = root.getJSONObject("draftIdMap")
        val draftIdMap = buildMap<String, String> {
            val keys = draftMapObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, draftMapObj.requireStrictString(key))
            }
        }
        val posterMapObj = root.getJSONObject("posterIdMap")
        val posterIdMap = buildMap<Long, Long> {
            val keys = posterMapObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key.toLong(), posterMapObj.requireStrictLong(key))
            }
        }

        val assetsArray = root.getJSONArray("plannedAssets")
        val plannedAssets = buildList(assetsArray.length()) {
            for (i in 0 until assetsArray.length()) {
                val a = assetsArray.getJSONObject(i)
                add(
                    RestorePlannedAsset(
                        originalAssetId = a.requireStrictString("originalAssetId"),
                        targetAssetId = a.requireStrictString("targetAssetId"),
                        action = RestorePlannedAssetAction.valueOf(a.requireStrictString("action")),
                        archivePath = a.requireStrictString("archivePath"),
                        mimeType = a.requireStrictString("mimeType"),
                        fileFormat = a.requireStrictString("fileFormat"),
                        widthPx = a.requireStrictInt("widthPx"),
                        heightPx = a.requireStrictInt("heightPx"),
                        byteLength = a.requireStrictLong("byteLength"),
                        expectedSha256 = a.requireStrictString("expectedSha256"),
                        displayName = a.requireStrictString("displayName"),
                        category = a.requireStrictString("category"),
                        importedAtEpochMs = a.requireStrictLong("importedAtEpochMs"),
                        attribution = a.requireStrictString("attribution"),
                        licenseInfo = a.requireStrictString("licenseInfo"),
                        targetMainFilePath = a.requireStrictString("targetMainFilePath"),
                        targetThumbnailPath = a.requireStrictString("targetThumbnailPath"),
                        createdByOperation = a.requireStrictBoolean("createdByOperation"),
                        installedVerified = a.requireStrictBoolean("installedVerified")
                    )
                )
            }
        }

        val draftsArray = root.getJSONArray("plannedDrafts")
        val plannedDrafts = buildList(draftsArray.length()) {
            for (i in 0 until draftsArray.length()) {
                val d = draftsArray.getJSONObject(i)
                val r = d.getJSONObject("record")
                add(
                    RestorePlannedDraft(
                        originalDraftId = d.requireStrictString("originalDraftId"),
                        targetDraftId = d.requireStrictString("targetDraftId"),
                        action = RestorePlannedDraftAction.valueOf(d.requireStrictString("action")),
                        selectedBackgroundId = d.optNullableStrictString("selectedBackgroundId"),
                        selectedBackgroundType = d.optNullableStrictString("selectedBackgroundType"),
                        insertedVerified = d.requireStrictBoolean("insertedVerified"),
                        record = BackupDraftRecord(
                            id = r.requireStrictString("id"),
                            verseText = r.requireStrictString("verseText"),
                            reference = r.requireStrictString("reference"),
                            language = r.requireStrictString("language"),
                            reflection = r.requireStrictString("reflection"),
                            signature = r.requireStrictString("signature"),
                            createdAtEpochMs = r.requireStrictLong("createdAtEpochMs"),
                            updatedAtEpochMs = r.requireStrictLong("updatedAtEpochMs"),
                            isActive = r.requireStrictBoolean("isActive"),
                            selectedBackgroundId = r.optNullableStrictString("selectedBackgroundId"),
                            selectedBackgroundType = r.optNullableStrictString("selectedBackgroundType"),
                            editorStateJson = r.requireStrictString("editorStateJson")
                        )
                    )
                )
            }
        }

        val postersArray = root.getJSONArray("plannedPosters")
        val plannedPosters = buildList(postersArray.length()) {
            for (i in 0 until postersArray.length()) {
                val p = postersArray.getJSONObject(i)
                val r = p.getJSONObject("record")
                add(
                    RestorePlannedPoster(
                        originalPosterId = p.requireStrictLong("originalPosterId"),
                        targetPosterId = p.requireStrictLong("targetPosterId"),
                        action = RestorePlannedPosterAction.valueOf(p.requireStrictString("action")),
                        backgroundKey = p.requireStrictString("backgroundKey"),
                        backgroundType = p.optNullableStrictString("backgroundType"),
                        sourceDraftId = p.optNullableStrictString("sourceDraftId"),
                        insertedVerified = p.requireStrictBoolean("insertedVerified"),
                        record = BackupPosterRecord(
                            sourcePosterId = r.requireStrictLong("sourcePosterId"),
                            title = r.requireStrictString("title"),
                            verseText = r.requireStrictString("verseText"),
                            reference = r.requireStrictString("reference"),
                            language = r.requireStrictString("language"),
                            reflection = r.requireStrictString("reflection"),
                            signature = r.requireStrictString("signature"),
                            backgroundKey = r.requireStrictString("backgroundKey"),
                            backgroundType = r.optNullableStrictString("backgroundType"),
                            layoutPreset = r.requireStrictString("layoutPreset"),
                            aspectRatio = r.requireStrictString("aspectRatio"),
                            editorStateJson = r.requireStrictString("editorStateJson"),
                            isFavorite = r.requireStrictBoolean("isFavorite"),
                            sourceDraftId = r.optNullableStrictString("sourceDraftId"),
                            createdAtEpochMs = r.requireStrictLong("createdAtEpochMs"),
                            updatedAtEpochMs = r.requireStrictLong("updatedAtEpochMs")
                        )
                    )
                )
            }
        }

        val prefObj = root.getJSONObject("preferencesPlan")
        val preferencesPlan = RestorePreferencesPlan(
            restoreRequested = prefObj.requireStrictBoolean("restoreRequested"),
            themeModeToApply = prefObj.optNullableStrictString("themeModeToApply"),
            defaultAspectRatioToApply = prefObj.optNullableStrictString("defaultAspectRatioToApply"),
            defaultLanguageToApply = prefObj.optNullableStrictString("defaultLanguageToApply"),
            priorThemeMode = prefObj.optNullableStrictString("priorThemeMode"),
            priorDefaultAspectRatio = prefObj.optNullableStrictString("priorDefaultAspectRatio"),
            priorDefaultLanguage = prefObj.optNullableStrictString("priorDefaultLanguage"),
            preferencesApplied = prefObj.requireStrictBoolean("preferencesApplied")
        )

        val warningsArray = root.getJSONArray("warnings")
        val warnings = buildList(warningsArray.length()) {
            for (i in 0 until warningsArray.length()) {
                add(warningsArray.getString(i))
            }
        }
        val skippedArray = root.getJSONArray("skippedItems")
        val skippedItems = buildList(skippedArray.length()) {
            for (i in 0 until skippedArray.length()) {
                add(skippedArray.getString(i))
            }
        }

        return RestoreJournal(
            operationId = root.requireStrictString("operationId"),
            sourceUri = root.requireStrictString("sourceUri"),
            archiveSha256 = root.requireStrictString("archiveSha256"),
            manifestCreatedAtEpochMs = root.requireStrictLong("manifestCreatedAtEpochMs"),
            createdAtEpochMs = root.requireStrictLong("createdAtEpochMs"),
            updatedAtEpochMs = root.requireStrictLong("updatedAtEpochMs"),
            state = RestoreJournalState.valueOf(root.requireStrictString("state")),
            assetIdMap = assetIdMap,
            draftIdMap = draftIdMap,
            posterIdMap = posterIdMap,
            plannedAssets = plannedAssets,
            plannedDrafts = plannedDrafts,
            plannedPosters = plannedPosters,
            preferencesPlan = preferencesPlan,
            warnings = warnings,
            skippedItems = skippedItems,
            failureReason = root.optNullableStrictString("failureReason")
        )
    }

    private fun JSONObject.requireStrictString(key: String): String {
        if (!has(key) || isNull(key)) throw JSONException("Missing '$key'")
        val v = get(key)
        if (v !is String) throw JSONException("Invalid string '$key'")
        return v
    }

    private fun JSONObject.optNullableStrictString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = get(key)
        if (v !is String) throw JSONException("Invalid nullable string '$key'")
        return v
    }

    private fun JSONObject.requireStrictInt(key: String): Int {
        if (!has(key) || isNull(key)) throw JSONException("Missing '$key'")
        val v = get(key)
        if (v !is Number || v is Double || v is Float) throw JSONException("Invalid int '$key'")
        return v.toInt()
    }

    private fun JSONObject.requireStrictLong(key: String): Long {
        if (!has(key) || isNull(key)) throw JSONException("Missing '$key'")
        val v = get(key)
        if (v !is Number || v is Double || v is Float) throw JSONException("Invalid long '$key'")
        return v.toLong()
    }

    private fun JSONObject.requireStrictBoolean(key: String): Boolean {
        if (!has(key) || isNull(key)) throw JSONException("Missing '$key'")
        val v = get(key)
        if (v !is Boolean) throw JSONException("Invalid boolean '$key'")
        return v
    }

    companion object {
        private const val JOURNAL_DIR_NAME = "backup_restore_journal"
        private const val ACTIVE_JOURNAL_FILENAME = "active_restore_journal.json"
        private const val STAGE_DIR_NAME = "backup_restore_stage"
        private const val JOURNAL_FORMAT_VERSION = 1
    }
}
