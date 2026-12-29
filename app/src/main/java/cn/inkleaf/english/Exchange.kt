package cn.inkleaf.english

import com.google.gson.*
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.time.LocalDate
import java.util.UUID

object Exchange {
    private const val BACKUP = "inkleaf-notebook"
    private val fence = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)

    // Keep the reader strict and reject ambiguous objects with repeated keys.
    private fun JsonReader.value(depth: Int = 0): JsonElement {
        require(depth < 12)
        return when (peek()) {
            JsonToken.BEGIN_OBJECT -> JsonObject().also { obj ->
                beginObject()
                while (hasNext()) {
                    val key = nextName()
                    require(!obj.has(key))
                    obj.add(key, value(depth + 1))
                }
                endObject()
            }
            JsonToken.BEGIN_ARRAY -> JsonArray().also { array ->
                beginArray()
                while (hasNext()) array.add(value(depth + 1))
                endArray()
            }
            JsonToken.STRING -> JsonPrimitive(nextString())
            JsonToken.NUMBER -> JsonPrimitive(nextString().toBigDecimal())
            JsonToken.BOOLEAN -> JsonPrimitive(nextBoolean())
            JsonToken.NULL -> { nextNull(); JsonNull.INSTANCE }
            else -> error("JSON")
        }
    }

    private fun JsonObject.string(key: String, required: Boolean = true): String {
        if (!required && !has(key)) return ""
        val p = get(key)
        require(p is JsonPrimitive && p.isString && (!required || p.asString.isNotBlank())) { "请检查 $key" }
        return p.asString.trim()
    }

    private fun JsonObject.int(key: String): Int {
        val p = get(key)
        require(p is JsonPrimitive && p.isNumber) { "$key 必须为整数" }
        return p.asString.toIntOrNull() ?: error("$key 必须为整数")
    }

    private fun JsonObject.date(): String {
        val raw = string("date")
        require(raw.length == 10 && runCatching { LocalDate.parse(raw) }.isSuccess) { "日期格式应为 YYYY-MM-DD" }
        return raw
    }

    private fun JsonObject.day() = if (has("day")) int("day") else null

    private fun readNote(obj: JsonObject, full: Boolean, date: String, day: Int?): Note = with(obj) {
        val missing = listOf("title", "meaning", "type").filter {
            !has(it) || get(it).let { p -> p !is JsonPrimitive || !p.isString || p.asString.isBlank() }
        }
        require(missing.isEmpty()) { "缺少或无效的字段 " + missing.joinToString("、") }
        val type = string("type")
        require(type in types) { "type 应为词汇、搭配、长难句或错题" }
        if (full) require(listOf("note", "example", "original").all { has(it) }) { "备份缺少笔记字段" }
        val base = Note(type, string("title"), string("meaning"), string("note", false),
            string("example", false), string("original", false), date, day)
        if (!full) return base
        val id = string("id")
        require(runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)) { "无效的 id" }
        val star = get("favorite")
        require(star is JsonPrimitive && star.isBoolean) { "收藏状态无效" }
        val history = get("history")
        require(history is JsonArray && history.all { it is JsonPrimitive && it.isString }) { "合并记录无效" }
        base.copy(id = id, favorite = star.asBoolean, history = history.map { it.asString }.toSet())
    }

    fun parse(text: String, restore: Boolean = false, today: LocalDate = LocalDate.now()): List<Note> {
        val raw = text.trim().removePrefix("\uFEFF").trim()
        val content = if (restore || raw.startsWith("{")) raw else fence.find(raw)?.groupValues?.get(1) ?: raw
        val root = try {
            JsonReader(StringReader(content)).use {
                val obj = it.value().asJsonObject
                require(it.peek() == JsonToken.END_DOCUMENT)
                obj
            }
        } catch (_: Exception) {
            error("无法解析 JSON，请检查括号、引号和逗号是否完整。")
        }
        if (restore) require(root.has("format")) { "请选择完整备份。每日积累包请用「粘贴积累包」。" }
        else require(!root.has("format")) { "这是备份文件，请使用「备份与恢复」。" }
        if (restore) require(root.string("format") == BACKUP) { "备份格式不支持" }
        require(root.int("version") == 1) { "仅支持格式版本 1" }
        val date = if (!restore && root.has("date")) root.date() else today.toString()
        val day = if (restore) null else root.day()
        val items = root.get("items")
        require(items is JsonArray) { "items 需要是数组" }
        if (!restore) require(items.size() > 0) { "积累包中没有笔记" }
        val errors = mutableListOf<String>()
        val results = items.mapIndexedNotNull { i, element ->
            try {
                require(element is JsonObject) { "条目应为对象" }
                if (restore) readNote(element, true, element.date(), element.day())
                else readNote(element, false, date, day)
            } catch (e: Exception) {
                errors.add("第 ${i + 1} 条 · ${e.message}")
                null
            }
        }
        require(errors.isEmpty()) { errors.joinToString("\n") }
        if (restore) require(results.distinctBy { it.id }.size == results.size) { "备份中存在重复的 id" }
        return results
    }

    fun encode(n: Note) = JsonObject().apply {
        addProperty("id", n.id)
        addProperty("type", n.type)
        addProperty("title", n.title)
        addProperty("meaning", n.meaning)
        addProperty("note", n.note)
        addProperty("example", n.example)
        addProperty("original", n.original)
        addProperty("date", n.date)
        n.day?.let { addProperty("day", it) }
        addProperty("favorite", n.favorite)
        add("history", JsonArray().apply { n.history.forEach { add(it) } })
    }

    fun decode(raw: String) = JsonParser.parseString(raw).asJsonObject.let { readNote(it, true, it.date(), it.day()) }

    fun backup(notes: List<Note>) = JsonObject().apply {
        addProperty("format", BACKUP)
        addProperty("version", 1)
        add("items", JsonArray().apply { notes.forEach { add(encode(it)) } })
    }.toString()
}
