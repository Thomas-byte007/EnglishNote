package cn.inkleaf.english

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File

enum class Density(val title: String, val pt: Float, val gap: Int) {
    COMPACT("紧凑 · 10.5 pt", 10.5f, 5),
    NORMAL("标准 · 11.5 pt", 11.5f, 9),
    ANNOTATE("批注 · 12 pt，预留手写空间", 12f, 44)
}

class PrintLayout(private val density: Density, private val byDate: Boolean) {
    // Coordinates use half points to retain fractional font sizes in StaticLayout.
    private val pages = mutableListOf<MutableList<(Canvas) -> Unit>>()
    private var y = 0
    private val top = 80
    private val bottom = 1564
    private val width = 1014

    private fun newPage() {
        pages.add(mutableListOf())
        y = top
    }

    private fun layout(s: String, pt: Float, bold: Boolean = false, serif: Boolean = false): StaticLayout {
        val style = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = pt * 2
            typeface = Typeface.create(if (serif) "serif" else "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        return StaticLayout.Builder.obtain(s, 0, s.length, style, width)
            .setIncludePad(true).setLineSpacing(1f, 1.06f).build()
    }

    private fun paragraph(block: StaticLayout) {
        if (block.height <= bottom - top && y + block.height > bottom) newPage()
        var line = 0
        while (line < block.lineCount) {
            val start = block.getLineTop(line)
            var end = line
            while (end < block.lineCount && y + block.getLineBottom(end) - start <= bottom) end++
            if (end == line) {
                newPage()
                continue
            }
            val height = block.getLineBottom(end - 1) - start
            val at = y
            pages.last().add { canvas ->
                canvas.save()
                canvas.translate(0f, at.toFloat())
                canvas.clipRect(-4, 0, width + 4, height)
                canvas.translate(0f, -start.toFloat())
                block.draw(canvas)
                canvas.restore()
            }
            y += height
            line = end
            if (line < block.lineCount) newPage()
        }
    }

    private fun line(offset: Int) {
        val at = (y + offset).toFloat()
        if (at > bottom) return
        pages.last().add { canvas ->
            canvas.drawLine(0f, at, width.toFloat(), at, Paint().apply { color = 0xffbdbdbd.toInt(); strokeWidth = 1f })
        }
    }

    fun create(file: File, title: String, notes: List<Note>): Int {
        require(notes.isNotEmpty())
        pages.clear()
        newPage()
        paragraph(layout(title, 19f, true))
        y += 18
        val groups = if (byDate) notes.sortedByDescending { it.date }.groupBy { it.date }
            else notes.sortedBy { types.indexOf(it.type) }.groupBy { it.type }
        for ((key, group) in groups) {
            group.forEachIndexed { i, n ->
                val header = if (i == 0) layout(key, 14f, true) else null
                val blocks = buildList {
                    val source = if (byDate) n.type + (n.day?.let { "   ·   Day $it" } ?: "") else n.source
                    add(layout(source, 9f))
                    add(layout((if (n.original.isBlank()) "" else "修正  ") + n.title, density.pt + 1, true, true))
                    add(layout(n.meaning, density.pt))
                    if (n.original.isNotBlank()) add(layout("原答  " + n.original, density.pt))
                    if (n.note.isNotBlank()) add(layout("解析  " + n.note, density.pt))
                    if (n.example.isNotBlank()) add(layout("例句  " + n.example, density.pt))
                }
                val heading = header?.let { it.height + 10 } ?: 0
                val space = density.gap * 2
                val height = blocks.sumOf { it.height } + space + 10
                if (y + height + heading > bottom && y > top &&
                    (height + heading <= bottom - top || y + heading + blocks[0].height + 100 > bottom)) newPage()
                if (header != null) {
                    paragraph(header)
                    y += 10
                }
                for (block in blocks) paragraph(block)
                if (density == Density.ANNOTATE) {
                    line(40)
                    line(80)
                } else line(space)
                y += space + 10
            }
        }
        val doc = PdfDocument()
        try {
            pages.forEachIndexed { index, commands ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                val canvas = page.canvas
                canvas.scale(.5f, .5f)
                canvas.translate(88f, 0f)
                for (draw in commands) draw(canvas)
                canvas.drawText("${index + 1}   /   ${pages.size}", width / 2f, 1624f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f; textAlign = Paint.Align.CENTER })
                doc.finishPage(page)
            }
            file.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        return pages.size
    }
}
