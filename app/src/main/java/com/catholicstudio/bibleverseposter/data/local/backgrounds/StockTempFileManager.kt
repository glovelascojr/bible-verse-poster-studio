package com.catholicstudio.bibleverseposter.data.local.backgrounds

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Manages ephemeral, app-private temporary files under `cacheDir/stock_temp` for
 * stock providers whose policies permit short-lived local processing caches (e.g. Pixabay, Pexels).
 *
 * Strictly enforced rules:
 * - Uses `cacheDir/stock_temp` only (never `filesDir/imported_backgrounds` or `saved_posters`).
 * - Stores unpredictable UUID filenames mapped internally via an index file.
 * - Never used for providers with `maxTempRetentionMs <= 0L` (e.g. Unsplash).
 * - Automatically enforces TTL expiration and total disk budget caps.
 */
class StockTempFileManager(
    context: Context,
    private val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class TempFileEntry(
        val stableId: String,
        val fileName: String,
        val expiresAtEpochMs: Long,
        val lastAccessedEpochMs: Long,
        val sizeBytes: Long
    )

    private val tempDir: File = File(context.applicationContext.cacheDir, TEMP_DIR_NAME)
    private val indexFile: File = File(tempDir, INDEX_FILE_NAME)
    private val lock = Any()

    fun writeTempFile(
        stableId: String,
        bytes: ByteArray,
        extension: String,
        ttlMs: Long
    ): File? {
        if (ttlMs <= 0L || bytes.isEmpty()) {
            deleteTempFile(stableId)
            return null
        }

        val cleanExtension = extension.trim().lowercase().takeIf {
            it in ALLOWED_EXTENSIONS
        } ?: "jpg"

        return synchronized(lock) {
            tempDir.mkdirs()
            val now = clockMs()
            val entries = loadIndexLocked(now)

            // Replace any prior temp file for the same stock item
            entries.remove(stableId)?.let { existing ->
                resolveManagedTempFile(existing.fileName)?.let { existingFile ->
                    runCatching { existingFile.delete() }
                }
            }

            evictToFitBudgetLocked(entries, incomingSizeBytes = bytes.size.toLong())

            val fileName = "${UUID.randomUUID()}.$cleanExtension"
            val targetFile = resolveManagedTempFile(fileName)
                ?: throw IllegalStateException("Resolved stock temp file escaped sandbox.")
            targetFile.writeBytes(bytes)

            entries[stableId] = TempFileEntry(
                stableId = stableId,
                fileName = fileName,
                expiresAtEpochMs = now + ttlMs,
                lastAccessedEpochMs = now,
                sizeBytes = bytes.size.toLong()
            )
            saveIndexLocked(entries)
            targetFile
        }
    }

    fun getTempFileIfFresh(stableId: String): File? {
        return synchronized(lock) {
            if (!tempDir.exists()) return@synchronized null
            val now = clockMs()
            val entries = loadIndexLocked(now)
            val entry = entries[stableId] ?: run {
                saveIndexLocked(entries)
                return@synchronized null
            }

            val file = resolveManagedTempFile(entry.fileName)
            if (file == null || !file.exists() || now > entry.expiresAtEpochMs) {
                if (file != null) runCatching { file.delete() }
                entries.remove(stableId)
                saveIndexLocked(entries)
                return@synchronized null
            }

            entries[stableId] = entry.copy(lastAccessedEpochMs = now)
            saveIndexLocked(entries)
            file
        }
    }

    fun deleteTempFile(stableId: String) {
        synchronized(lock) {
            if (!tempDir.exists()) return
            val entries = loadIndexLocked(clockMs())
            entries.remove(stableId)?.let { removed ->
                resolveManagedTempFile(removed.fileName)?.let { file ->
                    runCatching { file.delete() }
                }
            }
            saveIndexLocked(entries)
        }
    }

    fun pruneExpiredAndUnreferenced(referencedStockIds: Set<String>) {
        synchronized(lock) {
            if (!tempDir.exists()) return
            val now = clockMs()
            val entries = loadIndexLocked(now)
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val (stableId, entry) = iterator.next()
                val file = resolveManagedTempFile(entry.fileName)
                if (file == null || !file.exists() || now > entry.expiresAtEpochMs || stableId !in referencedStockIds) {
                    if (file != null) runCatching { file.delete() }
                    iterator.remove()
                }
            }
            // Delete any orphaned files not present in index
            val indexedNames = entries.values.map { it.fileName }.toSet()
            tempDir.listFiles()?.forEach { candidate ->
                if (candidate.name != INDEX_FILE_NAME && candidate.name !in indexedNames) {
                    runCatching { candidate.delete() }
                }
            }
            saveIndexLocked(entries)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            if (!tempDir.exists()) return
            tempDir.listFiles()?.forEach { file ->
                runCatching { file.delete() }
            }
        }
    }

    fun listStoredFileCount(): Int {
        return synchronized(lock) {
            if (!tempDir.exists()) return@synchronized 0
            tempDir.listFiles()?.count { it.isFile && it.name != INDEX_FILE_NAME } ?: 0
        }
    }

    private fun resolveManagedTempFile(fileName: String): File? {
        val cleanName = fileName.trim()
        if (cleanName.isEmpty() ||
            cleanName == INDEX_FILE_NAME ||
            cleanName == "." ||
            cleanName == ".." ||
            '/' in cleanName ||
            '\\' in cleanName ||
            ".." in cleanName
        ) {
            return null
        }
        return runCatching {
            val baseCanonical = tempDir.canonicalPath
            val candidate = File(tempDir, cleanName)
            val candidateCanonical = candidate.canonicalPath
            if (candidateCanonical.startsWith("$baseCanonical${File.separator}")) {
                candidate
            } else {
                null
            }
        }.getOrNull()
    }

    private fun evictToFitBudgetLocked(
        entries: LinkedHashMap<String, TempFileEntry>,
        incomingSizeBytes: Long
    ) {
        var currentTotal = entries.values.sumOf { it.sizeBytes }
        if (currentTotal + incomingSizeBytes <= maxTotalBytes) return

        val orderedByLeastRecent = entries.values.sortedBy { it.lastAccessedEpochMs }
        for (candidate in orderedByLeastRecent) {
            if (currentTotal + incomingSizeBytes <= maxTotalBytes) break
            resolveManagedTempFile(candidate.fileName)?.let { file ->
                runCatching { file.delete() }
            }
            entries.remove(candidate.stableId)
            currentTotal -= candidate.sizeBytes
        }
    }

    private fun loadIndexLocked(nowEpochMs: Long): LinkedHashMap<String, TempFileEntry> {
        val result = linkedMapOf<String, TempFileEntry>()
        if (!indexFile.exists()) return result

        val raw = runCatching { indexFile.readText() }.getOrNull() ?: return result
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return result

        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val stableId = obj.optString("stableId").trim()
            val fileName = obj.optString("fileName").trim()
            val expiresAt = obj.optLong("expiresAtEpochMs", 0L)
            val lastAccessed = obj.optLong("lastAccessedEpochMs", 0L)
            val sizeBytes = obj.optLong("sizeBytes", 0L)
            if (stableId.isEmpty() || fileName.isEmpty()) continue

            val file = resolveManagedTempFile(fileName) ?: continue
            if (!file.exists() || nowEpochMs > expiresAt) {
                runCatching { file.delete() }
                continue
            }

            result[stableId] = TempFileEntry(
                stableId = stableId,
                fileName = fileName,
                expiresAtEpochMs = expiresAt,
                lastAccessedEpochMs = lastAccessed,
                sizeBytes = sizeBytes
            )
        }
        return result
    }

    private fun saveIndexLocked(entries: Map<String, TempFileEntry>) {
        if (entries.isEmpty()) {
            runCatching { indexFile.delete() }
            return
        }
        val array = JSONArray()
        entries.values.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("stableId", entry.stableId)
                    put("fileName", entry.fileName)
                    put("expiresAtEpochMs", entry.expiresAtEpochMs)
                    put("lastAccessedEpochMs", entry.lastAccessedEpochMs)
                    put("sizeBytes", entry.sizeBytes)
                }
            )
        }
        runCatching {
            tempDir.mkdirs()
            indexFile.writeText(array.toString())
        }
    }

    companion object {
        const val TEMP_DIR_NAME = "stock_temp"
        private const val INDEX_FILE_NAME = "stock_temp_index.json"
        const val DEFAULT_MAX_TOTAL_BYTES = 24L * 1024L * 1024L
        private val ALLOWED_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    }
}
