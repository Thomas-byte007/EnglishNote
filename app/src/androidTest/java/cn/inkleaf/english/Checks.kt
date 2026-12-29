package cn.inkleaf.english

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import java.io.File
import java.time.LocalDate

/** Run with am instrument -w [-e ui true] cn.inkleaf.english.test/cn.inkleaf.english.Checks. */
class Checks : Instrumentation() {
    private var ui = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        ui = arguments?.getString("ui") == "true"
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            val notes = listOf(
                Note("搭配", "complain about sth.", "抱怨某事", "用 about 引出抱怨的事情。", day = 8, favorite = true),
                Note("词汇", "account", "叙述，说明", example = "She gave a detailed account of the trip.", day = 8),
                Note("长难句", "What matters is how we respond to the unexpected.", "重要的是我们如何应对意料之外的事。", "What 引导主语从句。", day = 8),
                Note("错题", "I have lived here for three years.", "我在这里住了三年。", "一段时间前用 for。", original = "I have lived here since three years.", date = LocalDate.now().minusDays(1).toString())
            )
            val db = Notebook(targetContext, "checks.db")
            db.use {
                it.write(notes.reversed())
                check(it.read() == notes)
                val backup = Exchange.backup(it.read())
                check(runCatching { Exchange.parse(backup.dropLast(2), true) }.isFailure)
                check(it.read() == notes)
                it.write(remove = notes.map { n -> n.id })
                check(it.read().isEmpty())
                it.write(Exchange.parse(backup, true).reversed())
                check(it.read() == notes)
                it.write(remove = notes.map { n -> n.id })
            }
            val long = notes.last().copy(note = "超长笔记跨页中文排版测试。\n".repeat(125) + "结束")
            for (density in Density.entries) {
                val file = File(targetContext.cacheDir, "${density.name}.pdf")
                val size = PrintLayout(density, false).create(file, "英语积累笔记", notes + long)
                PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
                    check(pdf.pageCount == size && size >= 3)
                    for (i in 0 until size) pdf.openPage(i).use { check(it.width == 595 && it.height == 842) }
                }
                result.putInt(density.name, size)
            }
            if (ui) exercise(notes)
            result.putString("stream", "OK - SQLite, backup, PDF, ui=$ui")
            finish(Activity.RESULT_OK, result)
        } catch (t: Throwable) {
            result.putString("stream", t.stackTraceToString())
            finish(Activity.RESULT_CANCELED, result)
        }
    }

    private fun exercise(items: List<Note>) {
        val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun all(v: View): List<View> = if (v is ViewGroup)
            listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
        fun waitFor(label: String, test: () -> Boolean) {
            repeat(100) {
                var passed = false
                runOnMainSync { passed = test() }
                if (passed) return
                Thread.sleep(100)
            }
            error("Timed out waiting for $label")
        }
        fun views() = all(activity.window.decorView).filter { it.isShown }
        fun click(text: String) {
            waitFor(text) {
                views().firstOrNull { it is TextView && it.text.toString() == text && it.isEnabled }?.performClick() == true
            }
        }
        click("粘贴积累包")
        val raw = """{"version":1,"day":8,"items":[{"type":"搭配","title":"complain about sth.","meaning":"抱怨某事","note":"用 about 引出抱怨的事情。"}]}"""
        runOnMainSync { views().filterIsInstance<EditText>().single().setText(raw) }
        click("确认导入")
        waitFor("home") { activity.notes.size == 1 }
        runOnMainSync { activity.write(listOf(activity.notes.single().copy(favorite = true)) + items.drop(1).reversed(), reset = true) }
        waitFor("four notes") { activity.notes.size == 4 }
        runOnMainSync { activity.export(activity.notes.take(3).map { it.id }.toSet()) }
        click("预览")
        waitFor("actual PDF") { views().filterIsInstance<TextView>().any { it.text.startsWith("3 条   ·   第 1 / 1 页") } }
    }
}
