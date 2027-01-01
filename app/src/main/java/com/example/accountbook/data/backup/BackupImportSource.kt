package com.example.accountbook.data.backup

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.io.Reader
import java.nio.charset.Charset

/**
 * 导入数据源（2026-12-06 性能整改）：把「解析」与「写库」分开。
 *
 * 背景：旧实现把整份备份 readBytes → String → JSONObject(text)，100k 条账单时
 * 至少同时持有字节数组、字符串、整棵 JSON 树三份数据，容易 OOM，也把整份文件压在堆上。
 *
 * 现在两条入口：
 * - [fromText]：旧调用点（importText / 既有测试）仍可按文本解析，记录留在内存（兼容路径）。
 * - [fromStream]：流式解析，**小数组**（分类 / 账户 / 目标 / 标签 / 暂存 / 旧还款）留在内存，
 *   **records 逐条落到临时文件**（一行一条 JSON），写库时按批读回；内存只保留一批。
 *
 * 临时文件由调用方在 finally 里 [close] 删除。
 */
internal class BackupImportSource(
    /** 结构识别结果：app 标记为 AccountBook 且存在 records 数组 */
    val recognized: Boolean,
    val categories: List<JSONObject> = emptyList(),
    val accounts: List<JSONObject> = emptyList(),
    val goals: List<JSONObject> = emptyList(),
    val tags: List<JSONObject> = emptyList(),
    val suspendedBills: List<JSONObject> = emptyList(),
    val repayments: List<JSONObject> = emptyList(),
    /** 旧备份里已不再支持的分期 / 出账快照条数（整段忽略但要计数告知） */
    val legacyIgnored: Int = 0,
    private val recordSpool: File? = null,
    private val inMemoryRecords: List<JSONObject> = emptyList(),
    private val spooledRecordCount: Int = 0
) {
    val recordCount: Int
        get() = if (recordSpool != null) spooledRecordCount else inMemoryRecords.size

    /**
     * 按批读记录：每批最多 [batchSize] 条，交给 [block] 写库后释放。
     * 流式来源逐行读临时文件，文本来源按下标切片。
     */
    suspend fun forEachRecordBatch(batchSize: Int, block: suspend (List<JSONObject>) -> Unit) {
        require(batchSize > 0) { "batchSize 必须大于 0" }
        if (recordSpool != null) {
            recordSpool.bufferedReader().use { reader ->
                val batch = ArrayList<JSONObject>(batchSize)
                var line = reader.readLine()
                while (line != null) {
                    if (line.isNotBlank()) {
                        batch += JSONObject(line)
                        if (batch.size >= batchSize) {
                            block(batch)
                            batch.clear()
                        }
                    }
                    line = reader.readLine()
                }
                if (batch.isNotEmpty()) block(batch)
            }
        } else {
            var index = 0
            while (index < inMemoryRecords.size) {
                val end = minOf(index + batchSize, inMemoryRecords.size)
                block(inMemoryRecords.subList(index, end))
                index = end
            }
        }
    }

    fun close() {
        recordSpool?.delete()
    }

    companion object {
        /** 文本入口：与旧实现一致，一次性解析整棵 JSON（仅兼容路径使用）。 */
        fun fromText(text: String): BackupImportSource {
            val root = JSONObject(text)
            val recognized = root.optString("app") == "AccountBook" && root.optJSONArray("records") != null
            if (!recognized) return BackupImportSource(recognized = false)
            return BackupImportSource(
                recognized = true,
                categories = root.toObjectList("categories"),
                accounts = root.toObjectList("accounts"),
                goals = root.toObjectList("goals"),
                tags = root.toObjectList("tags"),
                suspendedBills = root.toObjectList("suspendedBills"),
                repayments = root.toObjectList("repayments"),
                legacyIgnored = (root.optJSONArray("installments")?.length() ?: 0) +
                    (root.optJSONArray("statements")?.length() ?: 0),
                inMemoryRecords = root.toObjectList("records")
            )
        }

        /**
         * 流式入口：用 [JsonReader] 逐 token 读，records 每个元素序列化成一行写进 [spoolFile]。
         * 支持 UTF-8 / UTF-16（BOM 判定），与 [BackupManager.decodeText] 的口径一致。
         */
        fun fromStream(stream: InputStream, spoolFile: File): BackupImportSource {
            var app = ""
            var hasRecords = false
            var legacyIgnored = 0
            val categories = mutableListOf<JSONObject>()
            val accounts = mutableListOf<JSONObject>()
            val goals = mutableListOf<JSONObject>()
            val tags = mutableListOf<JSONObject>()
            val suspended = mutableListOf<JSONObject>()
            val repayments = mutableListOf<JSONObject>()
            var spooled = 0

            openReader(stream).use { reader ->
                val json = JsonReader(reader)
                json.beginObject()
                while (json.hasNext()) {
                    when (val name = json.nextName()) {
                        "app" -> app = if (json.peek() == JsonToken.NULL) { json.nextNull(); "" } else json.nextString()
                        "version", "exportedAt" -> json.skipValue()
                        "categories" -> categories += json.readObjectArray()
                        "accounts" -> accounts += json.readObjectArray()
                        "goals" -> goals += json.readObjectArray()
                        "tags" -> tags += json.readObjectArray()
                        "suspendedBills" -> suspended += json.readObjectArray()
                        "repayments" -> repayments += json.readObjectArray()
                        "records" -> {
                            // 2026-12-06 审查 medium：`"records": null` / 非数组时不能直接 beginArray()
                            // （会抛 IllegalStateException 让整次导入崩掉）；按文本入口同一口径视作「不认识的文件」。
                            if (json.peek() == JsonToken.BEGIN_ARRAY) {
                                hasRecords = true
                                spoolFile.bufferedWriter().use { out ->
                                    json.beginArray()
                                    while (json.hasNext()) {
                                        out.write(json.readValueAsJson())
                                        out.newLine()
                                        spooled++
                                    }
                                    json.endArray()
                                }
                            } else {
                                json.skipValue()
                            }
                        }
                        // 已退役数组：整段忽略，但按元素个数计数（硬规则⑤：不静默丢弃）
                        "installments", "statements" -> legacyIgnored += json.countArrayElements()
                        else -> json.skipValue()
                    }
                }
                json.endObject()
            }

            val recognized = app == "AccountBook" && hasRecords
            if (!recognized) {
                spoolFile.delete()
                return BackupImportSource(recognized = false)
            }
            return BackupImportSource(
                recognized = true,
                categories = categories,
                accounts = accounts,
                goals = goals,
                tags = tags,
                suspendedBills = suspended,
                repayments = repayments,
                legacyIgnored = legacyIgnored,
                recordSpool = spoolFile,
                spooledRecordCount = spooled
            )
        }

        private fun JSONObject.toObjectList(name: String): List<JSONObject> {
            val array = optJSONArray(name) ?: return emptyList()
            val out = ArrayList<JSONObject>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                out += item
            }
            return out
        }

        private fun JsonReader.readObjectArray(): List<JSONObject> {
            val out = mutableListOf<JSONObject>()
            beginArray()
            while (hasNext()) {
                when (peek()) {
                    JsonToken.BEGIN_OBJECT -> out += JSONObject(readValueAsJson())
                    JsonToken.NULL -> nextNull()
                    else -> skipValue()
                }
            }
            endArray()
            return out
        }

        private fun JsonReader.countArrayElements(): Int {
            var count = 0
            beginArray()
            while (hasNext()) {
                skipValue()
                count++
            }
            endArray()
            return count
        }

        /** 把一个 JSON 值原样序列化回文本（用于把 records 元素落盘，语义交给 org.json 复核）。 */
        private fun JsonReader.readValueAsJson(): String {
            val sb = StringBuilder()
            appendValue(sb)
            return sb.toString()
        }

        private fun JsonReader.appendValue(sb: StringBuilder) {
            when (peek()) {
                JsonToken.BEGIN_OBJECT -> {
                    sb.append('{')
                    beginObject()
                    var first = true
                    while (hasNext()) {
                        if (!first) sb.append(',')
                        first = false
                        sb.append(JSONObject.quote(nextName())).append(':')
                        appendValue(sb)
                    }
                    endObject()
                    sb.append('}')
                }
                JsonToken.BEGIN_ARRAY -> {
                    sb.append('[')
                    beginArray()
                    var first = true
                    while (hasNext()) {
                        if (!first) sb.append(',')
                        first = false
                        appendValue(sb)
                    }
                    endArray()
                    sb.append(']')
                }
                JsonToken.STRING -> sb.append(JSONObject.quote(nextString()))
                JsonToken.NUMBER -> sb.append(nextString())
                JsonToken.BOOLEAN -> sb.append(nextBoolean())
                JsonToken.NULL -> { nextNull(); sb.append("null") }
                else -> throw IllegalStateException("不支持的 JSON token: ${peek()}")
            }
        }

        /** 按 BOM 选择编码；无 BOM 走 UTF-8（严格解码由 [BackupManager.decodeText] 负责旧路径）。 */
        private fun openReader(stream: InputStream): Reader {
            val pushback = PushbackInputStream(stream, 4)
            val head = ByteArray(4)
            val read = pushback.read(head)
            if (read > 0) pushback.unread(head, 0, read)
            var offset = 0
            var charset: Charset = Charsets.UTF_8
            if (read >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) {
                offset = 3
            } else if (read >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte()) {
                offset = 2
                charset = Charsets.UTF_16LE
            } else if (read >= 2 && head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte()) {
                offset = 2
                charset = Charsets.UTF_16BE
            }
            if (offset > 0) pushback.skip(offset.toLong())
            return InputStreamReader(pushback, charset)
        }
    }
}
