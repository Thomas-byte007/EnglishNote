package cn.inkleaf.english

import android.graphics.Color
import android.os.Bundle
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.*
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.*
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var stack: FrameLayout
    private lateinit var header: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var categories: LinearLayout
    private lateinit var search: EditText
    private lateinit var list: RecyclerView
    private lateinit var empty: LinearLayout
    private val db by lazy { Notebook(applicationContext) }
    private val adapter = NoteAdapter(this)
    val expanded = mutableSetOf<String>()
    val selection = linkedSetOf<String>()
    var favorites = false
    private var category = "全部"
    var notes = listOf<Note>()
        private set
    private var busy = false
    private var snackbar: Snackbar? = null
    private val updates = Updates(this)

    override fun onResume() {
        super.onResume()
        updates.resume()
    }

    var pendingPdf: File? = null
    val savePdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val file = pendingPdf
        if (uri != null && file != null) work({
            file.inputStream().use { input -> checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { input.copyTo(it) } }
        }) { message("PDF 已保存") }
    }
    val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) work({
            val data = Exchange.backup(notes)
            checkNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(data) }
        }) { message("已备份 ${notes.size} 条笔记") }
    }
    val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work({
            val data = checkNotNull(contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
            Exchange.parse(data, true)
        }) { previewImport(it, true) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val light = !resources.configuration.isNightModeActiveCompat()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        stack = FrameLayout(this)
        setContentView(stack)
        ViewCompat.setOnApplyWindowInsetsListener(stack) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime() or
                WindowInsetsCompat.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            insets
        }
        val home = column()
        stack.addView(home)
        header = home.put(row().apply { pad(10, 6) })
        search = home.put(field("搜索英文、中文、例句或备注").apply {
            isSingleLine = true
            isVisible = false
            doAfterTextChanged { refresh(true) }
        })
        search.updateLayoutParams<ViewGroup.MarginLayoutParams> { setMargins(dp(20), 0, dp(20), dp(6)) }
        categories = home.put(row().apply { pad(12, 0) })
        home.rule()
        val body = home.flex(FrameLayout(this))
        list = RecyclerView(this).also {
            it.layoutManager = LinearLayoutManager(this)
            it.adapter = adapter
            it.itemAnimator = null
            it.setPadding(0, 0, 0, dp(18))
            it.clipToPadding = false
            body.addView(it)
        }
        empty = column().apply { gravity = Gravity.CENTER; pad(28, 14) }
        body.addView(ScrollView(this).apply { isFillViewport = true; addView(empty) })
        home.rule()
        footer = home.put(row().apply { pad(22, 8) })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    busy -> Unit
                    stack.childCount > 1 -> pop()
                    selection.isNotEmpty() -> clearSelection()
                    search.isVisible -> toggleSearch()
                    favorites -> switchTab(false)
                    else -> finish()
                }
            }
        })
        bars()
        work({ db.read() }) { notes = it; refresh() }
    }

    private fun android.content.res.Configuration.isNightModeActiveCompat() =
        uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

    fun message(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(stack.windowToken, 0)
        currentFocus?.clearFocus()
    }

    fun <T> work(task: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        val blocker = FrameLayout(this).apply {
            isClickable = true
            addView(ProgressBar(context), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }
        stack.addView(blocker)
        lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { task() } }
            stack.removeView(blocker)
            busy = false
            result.onSuccess(done).onFailure {
                MaterialAlertDialogBuilder(this@MainActivity).setTitle("操作未完成")
                    .setMessage(it.message ?: "请检查文件和可用空间").setPositiveButton("知道了", null).show()
            }
        }
    }

    fun write(changes: List<Note> = emptyList(), remove: Collection<String> = emptyList(),
              reset: Boolean = false, done: () -> Unit = {}) {
        snackbar?.dismiss()
        work({ db.write(changes, remove); db.read() }) {
            notes = it
            if (reset) {
                while (stack.childCount > 1) pop()
                if (search.isVisible) toggleSearch()
                selection.clear()
                switchTab(false)
            } else refresh()
            done()
        }
    }

    fun page(title: String): LinearLayout {
        hideKeyboard()
        snackbar?.dismiss()
        val page = column()
        page.put(row().apply {
            pad(8, 6)
            put(icon(R.drawable.ic_back, "返回").apply { press { pop() } })
            flex(label(title, 20, R.color.ink, true))
        })
        page.rule()
        stack.getChildAt(stack.childCount - 1).isVisible = false
        stack.addView(page)
        return page
    }

    fun form(page: LinearLayout): LinearLayout {
        val body = column().apply { pad(20, 12) }
        page.flex(ScrollView(this).apply { addView(body) })
        return body
    }

    fun pop() {
        if (busy || stack.childCount <= 1) return
        hideKeyboard()
        stack.removeViewAt(stack.childCount - 1)
        stack.getChildAt(stack.childCount - 1).isVisible = true
    }

    private fun toggleSearch() {
        search.isVisible = !search.isVisible
        if (search.isVisible) {
            search.requestFocus()
            search.post { getSystemService(InputMethodManager::class.java).showSoftInput(search, 0) }
        } else {
            hideKeyboard()
            search.setText("")
        }
        bars()
    }

    private fun switchTab(star: Boolean) {
        favorites = star
        category = "全部"
        bars()
        refresh(true)
    }

    private fun bars() {
        val multi = selection.isNotEmpty()
        header.removeAllViews()
        footer.removeAllViews()
        categories.removeAllViews()
        categories.isVisible = !multi
        if (multi) {
            header.put(icon(R.drawable.ic_close, "退出多选").apply { press { clearSelection() } })
            header.flex(label("已选 ${selection.size} 条", 18, R.color.pine, true))
            footer.flex(button("导出 PDF", true, R.drawable.ic_pdf) { export(selection.toSet()) })
            footer.gap(14)
            footer.put(button("删除", false, R.drawable.ic_trash) {
                val ids = selection.toList()
                MaterialAlertDialogBuilder(this).setTitle("删除 ${ids.size} 条笔记？")
                    .setMessage("确认后将从笔记和收藏中移除，无法撤销。")
                    .setNegativeButton("取消", null).setPositiveButton("删除") { _, _ ->
                        write(remove = ids) { clearSelection(); message("已删除 ${ids.size} 条笔记") }
                    }.show()
            }.apply { setTextColor(getColor(R.color.danger)); iconTint = textColors })
            return
        }
        header.put(icon(R.drawable.ic_bookmark, "", R.color.pine, 32), dp(38), dp(48))
        header.flex(label("英语笔记", 24, R.color.ink, true))
        header.put(icon(if (search.isVisible) R.drawable.ic_close else R.drawable.ic_search,
            if (search.isVisible) "关闭搜索" else "搜索", R.color.ink).apply { press { toggleSearch() } })
        header.put(icon(R.drawable.ic_more, "更多", R.color.ink).apply { press { sheet(false) } })
        for (name in listOf("全部") + types) {
            val selected = category == name
            val tab = column().apply {
                gravity = Gravity.CENTER
                put(label(name, 15, if (selected) R.color.pine else R.color.body, selected).apply {
                    gravity = Gravity.CENTER
                    minimumHeight = dp(46)
                })
                put(View(context).apply { if (selected) background = shape(R.color.pine) }, dp(26), dp(3))
                isSelected = selected
                press { category = name; bars(); refresh(true) }
            }
            categories.flex(tab)
        }
        for (star in listOf(false, true)) {
            val selected = favorites == star
            val color = if (selected) R.color.pine else R.color.quiet
            footer.flex(row().apply {
                gravity = Gravity.CENTER
                val res = if (star) R.drawable.ic_star else R.drawable.ic_journal
                put(icon(res, "", color, 30), dp(40), dp(48))
                put(label(if (star) "收藏" else "笔记", 15, color, selected))
                isSelected = selected
                press { switchTab(star) }
            })
        }
        footer.gap(18)
        footer.put(icon(R.drawable.ic_add, "添加", R.color.onPine, 28).apply {
            background = shape(R.color.pine, 26)
            press { sheet(true) }
        }, dp(52), dp(52))
    }

    private fun sheet(add: Boolean) {
        val dialog = BottomSheetDialog(this)
        val body = column().apply { pad(20, 20) }
        body.put(label(if (add) "添加笔记" else "更多", 19, R.color.ink, true))
        body.gap(10)
        if (add) {
            body.option("粘贴积累包", R.drawable.ic_paste) { dialog.dismiss(); paste() }
            body.option("手动添加", R.drawable.ic_pen) { dialog.dismiss(); edit() }
        } else {
            body.option("导出 PDF", R.drawable.ic_pdf) { dialog.dismiss(); export() }
            body.option("备份与恢复", R.drawable.ic_backup) { dialog.dismiss(); backupPage() }
            body.option("检查更新", R.drawable.ic_backup) { dialog.dismiss(); updates.check(true) }
            body.gap(16)
            body.put(label("英语笔记   ${updates.version}", 13, R.color.quiet))
        }
        dialog.setContentView(body)
        dialog.show()
    }

    private fun refresh(top: Boolean = false) {
        val data = notes.filter { (!favorites || it.favorite) && (category == "全部" || category == it.type)
            && it.contains(search.text.toString()) }
        adapter.show(data)
        if (top) list.scrollToPosition(0)
        empty.parent.let { (it as View).isVisible = data.isEmpty() }
        if (data.isNotEmpty()) return
        empty.removeAllViews()
        val first = notes.isEmpty() && !favorites && search.text.isBlank() && category == "全部"
        val star = favorites && notes.none { it.favorite }
        empty.put(ImageView(this).apply {
            setImageResource(R.drawable.notebook)
        }, dp(168), dp(132))
        empty.gap(20)
        empty.put(label(when { first -> "写下第一条笔记"; star -> "还没有收藏"; else -> "没有匹配的笔记" },
            20, R.color.ink, true), WRAP)
        empty.gap(7)
        empty.put(label(when {
            first -> "从积累包导入，或手动记录一个表达。"
            star -> "点亮笔记右侧的星标，就能在这里找到它。"
            else -> "试试其他关键词或分类。"
        }, 14, R.color.body).apply { gravity = Gravity.CENTER }, WRAP)
        empty.gap(22)
        if (first) {
            empty.put(button("粘贴积累包", true, R.drawable.ic_paste) { paste() }, dp(226))
            empty.gap(4)
            empty.put(button("手动添加", false, R.drawable.ic_pen) { edit() }, dp(226))
        } else empty.put(button(if (star) "查看笔记" else "查看全部") {
            if (search.isVisible) toggleSearch()
            switchTab(false)
        }, WRAP)
    }

    fun clearSelection() {
        selection.clear()
        bars()
        refresh()
    }

    fun select(n: Note) {
        if (!selection.add(n.id)) selection.remove(n.id)
        bars()
        refresh()
    }

    fun delete(n: Note) {
        write(remove = listOf(n.id)) {
            snackbar = Snackbar.make(stack, "已删除 1 条笔记", 5000)
                .setAnchorView(footer).setAction("撤销") { write(listOf(n)) }.also { it.show() }
        }
    }

    override fun onDestroy() {
        db.close()
        super.onDestroy()
    }
}
