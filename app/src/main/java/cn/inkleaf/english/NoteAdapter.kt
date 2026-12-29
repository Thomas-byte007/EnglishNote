package cn.inkleaf.english

import android.annotation.SuppressLint
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

class NoteAdapter(private val a: MainActivity) : RecyclerView.Adapter<NoteAdapter.Holder>() {
    class Holder(val box: LinearLayout) : RecyclerView.ViewHolder(box)
    private var data = listOf<Note>()

    @SuppressLint("NotifyDataSetChanged")
    fun show(items: List<Note>) {
        data = items
        notifyDataSetChanged()
    }

    override fun getItemCount() = data.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(a.column().apply {
        layoutParams = RecyclerView.LayoutParams(FILL, WRAP)
    })

    override fun onBindViewHolder(holder: Holder, position: Int) = with(a) {
        val n = data[position]
        val box = holder.box
        box.removeAllViews()
        if (data.getOrNull(position - 1)?.source != n.source) {
            box.put(row().apply {
                setBackgroundColor(getColor(R.color.wash))
                pad(21, 8)
                flex(label(n.date.replace("-", "  /  "), 14, R.color.pine, true))
                n.day?.let { put(label("Day  $it", 15, R.color.pine, true, true)) }
            })
        }
        val frame = box.put(FrameLayout(a))
        val remove = label("删除", 15, R.color.paper, true).apply {
            setBackgroundColor(getColor(R.color.danger))
            gravity = Gravity.CENTER
            press { delete(n) }
        }
        frame.addView(remove, FrameLayout.LayoutParams(dp(78), FILL, Gravity.END))
        val open = n.id in expanded
        val multi = selection.isNotEmpty()
        val selected = n.id in selection
        val paper = column().apply {
            setBackgroundColor(getColor(if (selected) R.color.wash else R.color.paper))
            setPadding(dp(21), dp(10), dp(10), dp(14))
        }
        val top = paper.put(row())
        val content = top.flex(column())
        content.gap(6)
        content.put(label(n.type, 12, R.color.pine, true))
        content.gap(2)
        content.put(label(n.title, 21, R.color.ink, true, true).apply {
            if (!open) { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }
        })
        if (multi) {
            top.put(CheckBox(a).apply {
                isChecked = selected
                contentDescription = "选择 ${n.title}"
                setOnClickListener { select(n) }
            })
        } else {
            top.put(icon(if (n.favorite) R.drawable.ic_star_fill else R.drawable.ic_star,
                if (n.favorite) "取消收藏" else "收藏笔记", R.color.amber).apply {
                press { write(listOf(n.copy(favorite = !n.favorite))) }
            })
        }
        paper.put(column().apply {
            setPadding(0, 0, dp(11), 0)
            details(n, open)
            if (!open && (n.example.isNotBlank() || n.original.isNotBlank())) {
                gap(6)
                put(label("展开" + listOfNotNull("例句".takeIf { n.example.isNotBlank() },
                    "原答".takeIf { n.original.isNotBlank() }).joinToString("和") + "  ﹀", 12, R.color.quiet))
            }
            if (open && !multi) {
                gap(10)
                put(row().apply {
                    flex(button("编辑", false, R.drawable.ic_pen) { edit(n) })
                    gap(12)
                    put(button("删除", false, R.drawable.ic_trash) { delete(n) }.apply {
                        setTextColor(getColor(R.color.danger)); iconTint = textColors
                    })
                })
            }
        })
        paper.press {
            when {
                multi -> select(n)
                paper.translationX < 0 -> paper.animate().translationX(0f).start()
                else -> {
                    if (!expanded.add(n.id)) expanded.remove(n.id)
                    notifyItemChanged(position)
                }
            }
        }
        paper.setOnLongClickListener { select(n); true }
        if (!multi) swipe(paper, dp(78).toFloat())
        frame.addView(paper)
        box.rule()
        Unit
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun swipe(view: View, width: Float) {
        var start = 0f
        var y = 0f
        var base = 0f
        var moving = false
        val slop = ViewConfiguration.get(a).scaledTouchSlop
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    start = e.rawX
                    y = e.rawY
                    base = v.translationX
                    moving = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - start
                    if (!moving && abs(dx) > slop && abs(dx) > abs(e.rawY - y)) {
                        moving = true
                        v.cancelLongPress()
                        v.isPressed = false
                        v.parent.requestDisallowInterceptTouchEvent(true)
                    }
                    if (moving) v.translationX = (base + dx).coerceIn(-width, 0f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (moving) {
                    v.animate().translationX(if (v.translationX < -width / 2) -width else 0f).setDuration(140).start()
                    v.parent.requestDisallowInterceptTouchEvent(false)
                }
            }
            moving
        }
    }
}
