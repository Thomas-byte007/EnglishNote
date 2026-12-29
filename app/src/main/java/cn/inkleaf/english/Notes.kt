package cn.inkleaf.english

import java.time.LocalDate
import java.util.UUID

val types = listOf("词汇", "搭配", "长难句", "错题")

data class Note(
    val type: String, val title: String, val meaning: String,
    val note: String = "", val example: String = "", val original: String = "",
    val date: String = LocalDate.now().toString(), val day: Int? = null,
    val favorite: Boolean = false, val id: String = UUID.randomUUID().toString(),
    val history: Set<String> = emptySet()
) {
    val fields get() = listOf(type, title, meaning, note, example, original)
    val key get() = title.trim().lowercase().replace(Regex("\\s+"), " ")
    val fingerprint get() = fields.joinToString("") { "${it.length}:$it" }
    val source get() = date + (day?.let { "   ·   Day $it" } ?: "")
    fun contains(query: String) = fields.drop(1).any { it.contains(query.trim(), true) }

    fun merge(other: Note): Note {
        fun append(a: String, b: String): String {
            if (a.isEmpty()) return b
            val existing = a.lines().toSet()
            val extra = b.lines().filterNot { it in existing }.joinToString("\n")
            return if (extra.isBlank()) a else "$a\n$extra"
        }
        val newNote = if (type == other.type && title == other.title) other.note else
            append("另见${other.type} · ${other.title}", other.note)
        return copy(
            meaning = append(meaning, other.meaning), note = append(note, newNote),
            original = append(original, other.original), example = append(example, other.example),
            favorite = favorite || other.favorite,
            history = history + fingerprint + other.fingerprint + other.history
        )
    }
}

enum class Action { ADD, MERGE, SKIP }
data class Choice(val action: Action, val target: String? = null)
data class Decision(val incoming: Note, val candidates: List<Note>, val exact: Boolean, val choice: Choice)
data class Plan(val changes: List<Note>, val decisions: List<Decision>, val added: Int, val merged: Int) {
    val skipped get() = decisions.size - added - merged
    val summary get() = "新增 $added 条，合并 $merged 条，跳过 $skipped 条"
}

// Resolve against the previous choices as well as the stored notes, without touching SQLite.
fun plan(existing: List<Note>, items: List<Note>, choices: Map<Int, Choice> = emptyMap()): Plan {
    val byId = existing.associateByTo(linkedMapOf()) { it.id }
    val byTitle = existing.groupByTo(mutableMapOf()) { it.key }
    val changed = linkedMapOf<String, Note>()
    var added = 0
    var merged = 0
    val decisions = items.mapIndexed { index, n ->
        val candidates = (byTitle[n.key].orEmpty() + listOfNotNull(byId[n.id]))
            .distinctBy { it.id }.map { byId.getValue(it.id) }
        val same = candidates.firstOrNull { n.fingerprint == it.fingerprint || n.fingerprint in it.history }
        val requested = choices[index]
        val target = same ?: candidates.find { it.id == requested?.target } ?: candidates.firstOrNull()
        val action = when {
            requested?.action == Action.SKIP -> Action.SKIP
            same != null -> if (n.favorite && !same.favorite) Action.MERGE else Action.SKIP
            target == null -> Action.ADD
            requested?.action == Action.MERGE && requested.target != target.id -> Action.SKIP
            else -> requested?.action ?: Action.SKIP
        }
        when (action) {
            Action.ADD -> {
                val fresh = if (n.id in byId) n.copy(id = UUID.randomUUID().toString()) else n
                byId[fresh.id] = fresh
                byTitle.getOrPut(n.key) { mutableListOf() }.add(fresh)
                changed[fresh.id] = fresh
                added++
            }
            Action.MERGE -> {
                requireNotNull(target)
                val result = if (same != null) target.copy(favorite = true) else target.merge(n)
                byId[target.id] = result
                changed[target.id] = result
                merged++
            }
            Action.SKIP -> Unit
        }
        Decision(n, candidates, same != null, Choice(action, target?.id))
    }
    return Plan(changed.values.toList(), decisions, added, merged)
}

data class Filter(
    val favorites: Boolean = false, val ids: Set<String>? = null, val categories: Set<String> = types.toSet(),
    val start: String? = null, val end: String? = null
) {
    fun apply(notes: List<Note>) = notes.filter {
        (!favorites || it.favorite) && (ids == null || it.id in ids) && it.type in categories &&
            (start == null || it.date >= start) && (end == null || it.date <= end)
    }.sortedByDescending { it.date }
}

fun recent(days: Int, today: LocalDate = LocalDate.now()) =
    today.minusDays(days - 1L).toString() to today.toString()
