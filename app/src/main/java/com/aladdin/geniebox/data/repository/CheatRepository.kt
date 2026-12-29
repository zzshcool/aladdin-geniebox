package com.aladdin.geniebox.data.repository

import android.content.Context
import com.aladdin.geniebox.data.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class CheatEntry(
    val id: String,
    val name: String,
    val code: String,
    val enabled: Boolean = false
)

internal object CheatParser {
    private val keyValuePattern = Regex("""^\s*([A-Za-z0-9_]+)\s*=\s*(.*?)\s*$""")
    private val cheatFieldPattern = Regex("""^cheat(\d+)_(desc|code|enable)$""")

    private fun unquote(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length >= 2 && trimmed.first() == '"' && trimmed.last() == '"') {
            return trimmed.substring(1, trimmed.length - 1)
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        }
        return trimmed
    }

    /**
     * 解析標準 RetroArch `.cht` 檔案內容（cheatN_desc / cheatN_code / cheatN_enable）。
     * 略過無效列或空白代碼，保留原始順序。
     */
    fun parseRetroArchCht(content: String, idProvider: () -> String = { UUID.randomUUID().toString() }): List<CheatEntry> {
        val fieldsByIndex = sortedMapOf<Int, MutableMap<String, String>>()
        for (line in content.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val match = keyValuePattern.matchEntire(trimmed) ?: continue
            val key = match.groupValues[1]
            val value = unquote(match.groupValues[2])
            val fieldMatch = cheatFieldPattern.matchEntire(key) ?: continue
            val index = fieldMatch.groupValues[1].toIntOrNull() ?: continue
            val field = fieldMatch.groupValues[2]
            fieldsByIndex.getOrPut(index) { mutableMapOf() }[field] = value
        }
        return fieldsByIndex.values.mapNotNull { map ->
            val code = map["code"]?.trim().orEmpty()
            if (code.isEmpty()) return@mapNotNull null
            val name = map["desc"]?.trim()?.takeIf { it.isNotEmpty() } ?: code.take(24)
            val enabled = map["enable"]?.equals("true", ignoreCase = true) == true
            CheatEntry(
                id = idProvider(),
                name = name,
                code = code,
                enabled = enabled
            )
        }
    }

    fun encodeJson(entries: List<CheatEntry>): String {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("name", entry.name)
                    .put("code", entry.code)
                    .put("enabled", entry.enabled)
            )
        }
        return array.toString()
    }

    fun decodeJson(raw: String): List<CheatEntry> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { idx ->
                val obj = array.optJSONObject(idx) ?: return@mapNotNull null
                val code = obj.optString("code").trim()
                if (code.isEmpty()) return@mapNotNull null
                CheatEntry(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = obj.optString("name").ifBlank { code.take(24) },
                    code = code,
                    enabled = obj.optBoolean("enabled", false)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}

class CheatRepository(
    private val context: Context,
    private val storageManager: StorageManager
) {
    private val cheatsDir: File
        get() = File(context.filesDir, "cheats").apply { mkdirs() }

    private fun cheatFile(gameId: String): File {
        val safeId = gameId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(cheatsDir, "$safeId.json")
    }

    suspend fun loadCheats(gameId: String): List<CheatEntry> = withContext(Dispatchers.IO) {
        val file = cheatFile(gameId)
        val bytes = if (file.exists() || File(file.parentFile, "${file.name}.bak").exists()) {
            storageManager.readBytes(file)
        } else {
            null
        } ?: return@withContext emptyList()
        CheatParser.decodeJson(bytes.toString(Charsets.UTF_8))
    }

    suspend fun saveCheats(gameId: String, entries: List<CheatEntry>): Boolean = withContext(Dispatchers.IO) {
        val json = CheatParser.encodeJson(entries)
        storageManager.atomicWrite(cheatFile(gameId), json.toByteArray(Charsets.UTF_8))
    }

    fun parseChtFile(content: String): List<CheatEntry> = CheatParser.parseRetroArchCht(content)
}
