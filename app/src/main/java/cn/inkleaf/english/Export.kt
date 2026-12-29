package cn.inkleaf.english

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.*
import android.print.*
import android.text.InputFilter
import android.view.Gravity
import android.widget.*
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

private const val DEFAULT_TITLE = "英语积累笔记"

fun MainActivity.export(selected: Set<String>? = null) {
    val prefs = getSharedPreferences("print", Context.MODE_PRIVATE)
    val page = page("导出 PDF")
    val body = form(page)
    val scopeLabels = listOf("全部笔记", "仅收藏", "手动选择")
    var scope = if (selected != null) 2 else if (favorites) 1 else 0
    val picked = selected.orEmpty().toMutableSet()
    val active = types.toMutableSet()
    var dates = 0
    var start = recent(7).first
    var end = LocalDate.now().toString()
    var byDate = prefs.getBoolean("byDate", false)
    var density = prefs.getInt("density", Density.NORMAL.ordinal)
    val count = label("", 15, R.color.pine, true)
    var matches = listOf<Note>()
    body.caption("标题")
    val title = body.put(field(DEFAULT_TITLE, prefs.getString("title", DEFAULT_TITLE).orEmpty()).apply {
        filters = arrayOf(InputFilter.LengthFilter(80))
        isSingleLine = true
    })
    val action = button("预览", true, R.drawable.ic_pdf) {
        val heading = title.text.toString().trim().ifBlank { DEFAULT_TITLE }
        prefs.edit().putString("title", heading).putInt("density", density).putBoolean("byDate", byDate).apply()
        val folder = File(cacheDir, "prints").apply { mkdirs() }
        val file = File.createTempFile("notes-", ".pdf", folder)
        hideKeyboard()
        work({
            folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }
                ?.forEach { it.delete() }
            PrintLayout(Density.entries[density], byDate).create(file, heading, matches)
        }) { previewPdf(file, heading, matches.size) }
    }
    fun update() {
        val period = when (dates) {
            1 -> recent(7)
            2 -> recent(30)
            3 -> start to end
            else -> null
        }
        matches = Filter(scope == 1, if (scope == 2) picked else null, active,
            period?.first, period?.second).apply(notes)
        count.text = when {
            dates == 3 && start > end -> "起始日期应早于或等于结束日期"
            matches.isEmpty() -> "无匹配笔记，请调整条件"
            else -> "共 ${matches.size} 条   ·   A4 纵向"
        }
        action.isEnabled = matches.isNotEmpty()
        action.alpha = if (action.isEnabled) 1f else .5f
    }
    fun options(section: String, labels: List<String>, current: Int, onPick: (Int) -> Unit) {
        body.caption(section)
        val field = body.put(label("", 16).apply {
            background = shape(R.color.wash)
            pad(12, 12)
            minimumHeight = dp(48)
        })
        fun display(i: Int) { field.text = labels[i] + "    ▾" }
        display(current)
        field.press {
            menu(section, *labels.mapIndexed { i, option ->
                option to { display(i); onPick(i); update() }
            }.toTypedArray())
        }
    }
    val manual = button("") {}
    fun showManual() {
        manual.isVisible = scope == 2
        manual.text = "选择笔记（已选 ${picked.size} 条）"
    }
    manual.setOnClickListener {
        val temp = picked.toMutableSet()
        MaterialAlertDialogBuilder(this).setTitle("手动选择")
            .setMultiChoiceItems(notes.map { "${it.title}\n${it.meaning} · ${it.date}" }.toTypedArray(),
                BooleanArray(notes.size) { notes[it].id in temp }) { _, i, on ->
                if (on) temp.add(notes[i].id) else temp.remove(notes[i].id)
            }.setPositiveButton("确定") { _, _ ->
                picked.clear(); picked.addAll(temp); showManual(); update()
            }.setNegativeButton("取消", null).show()
    }
    options("范围", scopeLabels, scope) { scope = it; showManual() }
    body.put(manual)
    showManual()
    body.caption("分类（可多选）")
    types.chunked(2).forEach { pair ->
        val r = body.put(row())
        pair.forEach { type ->
            r.flex(CheckBox(this).apply {
                text = type
                isChecked = true
                setOnCheckedChangeListener { _, on -> if (on) active.add(type) else active.remove(type); update() }
            })
        }
    }
    val custom = column()
    options("日期", listOf("全部时间", "近 7 天", "近 30 天", "自定义起止日期"), dates) {
        dates = it
        custom.isVisible = dates == 3
    }
    body.put(custom)
    custom.isVisible = false
    custom.caption("起始日期")
    custom.put(dateField(start) { start = it; update() })
    custom.caption("结束日期")
    custom.put(dateField(end) { end = it; update() })
    options("排列", listOf("按分类", "按日期"), if (byDate) 1 else 0) { byDate = it == 1 }
    options("排版密度", Density.entries.map { it.title }, density) { density = it }
    body.gap(16)
    page.rule()
    page.put(row().apply {
        pad(16, 6)
        flex(count)
        put(action)
    })
    update()
}

private fun MainActivity.previewPdf(file: File, title: String, count: Int) {
    val page = page("打印预览")
    val image = page.flex(ImageView(this).apply {
        setBackgroundColor(0xffd5d8d6.toInt())
        pad(10, 12)
        scaleType = ImageView.ScaleType.FIT_CENTER
    })
    val nav = page.put(row().apply { pad(14, 2) })
    val prev = nav.put(icon(R.drawable.ic_back, "上一页"))
    val state = nav.flex(label("", 15).apply { gravity = Gravity.CENTER })
    val next = nav.put(icon(R.drawable.ic_back, "下一页").apply { rotation = 180f })
    var index = 0
    fun show(number: Int) {
        work({
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    renderer.openPage(number).use { pdf ->
                        val w = resources.displayMetrics.widthPixels.coerceIn(900, 1700)
                        val bitmap = Bitmap.createBitmap(w, w * pdf.height / pdf.width, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        pdf.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap to renderer.pageCount
                    }
                }
            }
        }) { (bitmap, total) ->
            image.setImageBitmap(bitmap)
            index = number
            state.text = "$count 条   ·   第 ${index + 1} / $total 页"
            prev.isEnabled = index > 0
            next.isEnabled = index < total - 1
            prev.alpha = if (prev.isEnabled) 1f else .3f
            next.alpha = if (next.isEnabled) 1f else .3f
        }
    }
    prev.press { if (index > 0) show(index - 1) }
    next.press { show(index + 1) }
    val actions = page.put(row().apply { pad(12, 4) })
    actions.flex(button("保存", true) {
        pendingPdf = file
        savePdf.launch(title.replace('/', '-') + ".pdf")
    })
    actions.gap(8)
    actions.flex(button("分享") {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "分享 PDF"))
    })
    actions.gap(8)
    actions.flex(button("打印") {
        val attributes = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME).build()
        getSystemService(PrintManager::class.java).print(title, PdfAdapter(file, title), attributes)
    })
    show(0)
}

private class PdfAdapter(val file: File, val title: String) : PrintDocumentAdapter() {
    override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, signal: CancellationSignal,
                          callback: LayoutResultCallback, extras: Bundle?) {
        if (signal.isCanceled) callback.onLayoutCancelled()
        else callback.onLayoutFinished(PrintDocumentInfo.Builder("$title.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(), false)
    }

    override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, signal: CancellationSignal,
                         callback: WriteResultCallback) {
        Thread {
            try {
                FileOutputStream(dest.fileDescriptor).use { out -> file.inputStream().use { it.copyTo(out) } }
                if (signal.isCanceled) callback.onWriteCancelled()
                else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) { callback.onWriteFailed(e.message) }
        }.start()
    }
}
