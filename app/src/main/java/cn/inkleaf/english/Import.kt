package cn.inkleaf.english

import android.content.ClipboardManager
import android.text.InputType
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.view.ViewGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate

fun MainActivity.edit(current: Note? = null) {
    val page = page(if (current == null) "手动添加" else "编辑笔记")
    val body = form(page)
    var type = current?.type ?: types.first()
    val tabs = body.put(row())
    fun tabs() {
        tabs.removeAllViews()
        types.forEach { name ->
            tabs.flex(label(name, 15, if (name == type) R.color.onPine else R.color.pine, true).apply {
                pad(2, 12)
                gravity = Gravity.CENTER
                background = shape(if (name == type) R.color.pine else R.color.wash)
                press { type = name; tabs() }
            })
            if (name != types.last()) tabs.gap(5)
        }
    }
    tabs()
    body.caption("英文或关键句式")
    val title = body.put(field("输入标题", current?.title.orEmpty()))
    body.caption("中文")
    val meaning = body.put(field("简明释义或译法", current?.meaning.orEmpty()))
    body.caption("学习日期与编号")
    val source = body.put(row())
    val date = source.flex(dateField(current?.date ?: LocalDate.now().toString()))
    source.gap(10)
    val day = source.flex(field("Day（选填）", current?.day?.toString().orEmpty()).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
    })
    body.caption("备注")
    val note = body.put(field("易错点或手写补充", current?.note.orEmpty(), 2))
    body.caption("例句")
    val example = body.put(field("选填", current?.example.orEmpty(), 2))
    body.caption("原答")
    val original = body.put(field("选填", current?.original.orEmpty(), 2))
    page.put(button("保存笔记", true) {
        val dayNum = day.text.toString().toIntOrNull()
        when {
            title.text.isBlank() -> { title.error = "请输入标题"; title.requestFocus() }
            meaning.text.isBlank() -> { meaning.error = "请输入中文"; meaning.requestFocus() }
            dayNum == null && day.text.isNotBlank() -> day.error = "请输入有效整数"
            else -> {
                val updated = (current ?: Note(type, "", "")).copy(type = type, title = title.text.toString().trim(),
                    meaning = meaning.text.toString().trim(), note = note.text.toString().trim(),
                    example = example.text.toString().trim(), original = original.text.toString().trim(),
                    date = date.text.toString(), day = dayNum)
                if (current == null && notes.any { it.key == updated.key }) previewImport(listOf(updated))
                else write(listOf(updated), reset = current == null) {
                    if (current != null) pop()
                    message("笔记已保存")
                }
            }
        }
    })
}

fun MainActivity.paste() {
    val page = page("粘贴积累包")
    val body = form(page)
    body.put(label("粘贴 JSON 或带代码围栏的积累包，核对后再导入。", 14, R.color.body))
    body.gap(12)
    val input = body.put(field("在这里粘贴积累包", lines = 9))
    val error = body.put(label("", 14, R.color.danger))
    val preview = Runnable {
        if (page.isShown && input.text.isNotBlank()) {
            runCatching { Exchange.parse(input.text.toString()) }
                .onFailure { error.text = it.message }.onSuccess { previewImport(it) }
        }
    }
    input.doAfterTextChanged {
        error.text = ""
        input.removeCallbacks(preview)
        input.postDelayed(preview, 400)
    }
    body.gap(12)
    body.put(button("从剪贴板粘贴", false, R.drawable.ic_paste) {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text else null
        if (text.isNullOrBlank()) message("剪贴板中没有文字") else input.setText(text)
    })
    page.put(button("查看预览", true) {
        input.removeCallbacks(preview)
        if (input.text.isBlank()) error.text = "请先粘贴积累包" else preview.run()
    })
}

fun MainActivity.backupPage() {
    val body = form(page("备份与恢复"))
    body.caption("本机共 ${notes.size} 条笔记")
    body.put(label("完整备份会保存笔记内容、来源、收藏和手写修改。换机或卸载前，请把 JSON 文件另存到安全的位置。", 15, R.color.body))
    body.gap(18)
    body.option("导出完整备份", R.drawable.ic_backup) {
        saveBackup.launch("英语笔记-${LocalDate.now()}.json")
    }
    body.option("恢复备份", R.drawable.ic_journal) { openBackup.launch(arrayOf("*/*")) }
    body.gap(14)
    body.put(label("恢复时会先校验文件并预览。完全相同的笔记默认跳过，同名笔记可逐条处理。", 14, R.color.body))
}

private fun LinearLayout.previewNote(n: Note) {
    put(context.label(n.type + "   ·   " + n.source + if (n.favorite) "   ★" else "", 13, R.color.pine))
    gap(4)
    put(context.label(n.title, 19, R.color.ink, true, true))
    details(n)
}

fun MainActivity.previewImport(items: List<Note>, restore: Boolean = false) {
    val page = page(if (restore) "恢复预览" else "导入预览")
    val body = page.put(column().apply { pad(20, 10) })
    val list = page.flex(RecyclerView(this).apply {
        layoutManager = LinearLayoutManager(this@previewImport)
        itemAnimator = null
    })
    var data = items
    val choices = mutableMapOf<Int, Choice>()
    val summary = body.put(label("", 14, R.color.pine, true))
    var result = plan(notes, emptyList())
    val submit = page.put(button(if (restore) "确认恢复" else "确认导入", true) {
        val checked = result
        if (checked.changes.isEmpty()) message("请选择需要导入的笔记")
        else write(checked.changes.reversed(), reset = true) { message(checked.summary) }
    })
    @Suppress("NotifyDataSetChanged")
    fun render() {
        // An empty library must retain even deliberately duplicated backup entries and their IDs.
        result = if (restore && notes.isEmpty()) {
            val decisions = data.mapIndexed { i, n ->
                Decision(n, emptyList(), false, choices[i] ?: Choice(Action.ADD))
            }
            val adds = decisions.filter { it.choice.action == Action.ADD }.map { it.incoming }
            Plan(adds, decisions, adds.size, 0)
        } else plan(notes, data, choices)
        submit.isEnabled = result.changes.isNotEmpty()
        submit.alpha = if (submit.isEnabled) 1f else .55f
        summary.text = "共 ${data.size} 条  ·  ${result.summary}"
        list.adapter?.notifyDataSetChanged()
    }
    class Holder(val box: LinearLayout) : RecyclerView.ViewHolder(box)
    list.adapter = object : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = result.decisions.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(column().apply {
            layoutParams = RecyclerView.LayoutParams(FILL, WRAP)
            pad(16, 6)
        })
        override fun onBindViewHolder(holder: Holder, index: Int) {
            val rows = holder.box
            rows.removeAllViews()
            val d = result.decisions[index]
            rows.rule()
            rows.gap(12)
            val row = rows.put(row().apply { gravity = Gravity.TOP })
            val box = CheckBox(this@previewImport).apply {
                isChecked = d.choice.action != Action.SKIP
                contentDescription = "导入第 ${index + 1} 条"
                isEnabled = !d.exact || (d.incoming.favorite && d.candidates.any { !it.favorite })
                setOnClickListener {
                    choices[index] = Choice(if (!isChecked) Action.SKIP else if (d.exact) Action.MERGE else Action.ADD)
                    render()
                }
            }
            row.put(box)
            val detail = row.flex(column())
            detail.previewNote(d.incoming)
            if (d.exact) {
                detail.caption(if (box.isChecked) "内容重复，仅补充收藏" else "已重复 · 跳过")
            } else if (d.candidates.isNotEmpty()) {
                detail.caption("同名或同一来源 · 已有内容")
                d.candidates.forEachIndexed { j, old ->
                    detail.gap(6)
                    detail.put(column().apply {
                        background = shape(R.color.wash)
                        pad(12, 10)
                        if (d.candidates.size > 1) put(label("第 ${j + 1} 项", 13, R.color.quiet))
                        previewNote(old)
                    })
                }
                val target = d.candidates.indexOfFirst { it.id == d.choice.target } + 1
                val status = when (d.choice.action) {
                    Action.SKIP -> "跳过"
                    Action.ADD -> "另存为新笔记"
                    Action.MERGE -> "合并至第 $target 项"
                }
                detail.put(button("$status  ▾") {
                    val options = listOf("跳过", "另存为新笔记") +
                        d.candidates.indices.map { "合并至第 ${it + 1} 项 · ${d.candidates[it].meaning.take(28)}" }
                    MaterialAlertDialogBuilder(this@previewImport).setTitle("选择处理方式")
                        .setItems(options.toTypedArray()) { _, i ->
                            choices[index] = when (i) {
                                0 -> Choice(Action.SKIP)
                                1 -> Choice(Action.ADD)
                                else -> Choice(Action.MERGE, d.candidates[i - 2].id)
                            }
                            render()
                        }.show()
                })
            }
        }
    }
    if (!restore) {
        body.caption("学习日期")
        body.put(dateField(data.first().date) { date -> data = data.map { it.copy(date = date) }; render() })
    }
    render()
}
