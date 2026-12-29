package cn.inkleaf.english

import android.app.DatePickerDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.view.setPadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate

const val FILL = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
fun Context.dp(n: Int) = (resources.displayMetrics.density * n + .5f).toInt()
fun View.pad(x: Int, y: Int) = setPadding(context.dp(x), context.dp(y), context.dp(x), context.dp(y))
fun Context.shape(color: Int, radius: Int = 12) = GradientDrawable().apply {
    setColor(getColor(color))
    cornerRadius = dp(radius).toFloat()
}
fun View.press(action: () -> Unit) {
    foreground = RippleDrawable(ColorStateList.valueOf(0x19386653), null, context.shape(R.color.ink, 4))
    setOnClickListener { action() }
}

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
fun <T: View> LinearLayout.put(v: T, width: Int = if (orientation == LinearLayout.VERTICAL) FILL else WRAP,
                               height: Int = WRAP, weight: Float = 0f): T {
    addView(v, LinearLayout.LayoutParams(width, height, weight))
    return v
}
fun <T: View> LinearLayout.flex(v: T): T =
    if (orientation == LinearLayout.HORIZONTAL) put(v, 0, WRAP, 1f) else put(v, FILL, 0, 1f)
fun LinearLayout.gap(size: Int) = put(Space(context), context.dp(size), context.dp(size))
fun LinearLayout.rule() = put(View(context).apply { setBackgroundColor(context.getColor(R.color.rule)) }, FILL, 1)

fun Context.label(value: String, size: Int = 15, color: Int = R.color.ink, bold: Boolean = false,
                  serif: Boolean = false) = TextView(this).apply {
    text = value
    textSize = size.toFloat()
    setTextColor(getColor(color))
    typeface = Typeface.create(if (serif) "serif" else if (bold) "sans-serif-medium" else "sans-serif",
        if (bold) Typeface.BOLD else Typeface.NORMAL)
    setLineSpacing(dp(1).toFloat(), 1.07f)
}
fun LinearLayout.caption(value: String) {
    gap(14)
    put(context.label(value, 13, R.color.pine, true))
    gap(5)
}
fun Context.icon(res: Int, desc: String, color: Int = R.color.pine, size: Int = 22) =
    ImageView(this).apply {
        contentDescription = desc.ifEmpty { null }
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(getColor(color))
        setPadding(dp((48 - size) / 2))
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

fun Context.button(title: String, main: Boolean = false, res: Int = 0, action: () -> Unit) =
    MaterialButton(this).apply {
        text = title
        textSize = 15f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(54)
        pad(14, 10)
        cornerRadius = dp(13)
        elevation = 0f
        stateListAnimator = null
        backgroundTintList = ColorStateList.valueOf(getColor(if (main) R.color.pine else R.color.wash))
        setTextColor(getColor(if (main) R.color.onPine else R.color.pine))
        if (res != 0) {
            setIconResource(res)
            iconTint = textColors
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            iconSize = dp(20)
        }
        setOnClickListener { action() }
    }

fun Context.field(placeholder: String, value: String = "", lines: Int = 1) = EditText(this).apply {
    hint = placeholder
    setText(value)
    textSize = 16f
    setTextColor(getColor(R.color.ink))
    setHintTextColor(getColor(R.color.quiet))
    background = shape(R.color.wash)
    pad(14, 12)
    minHeight = dp(48)
    minLines = lines
    gravity = Gravity.TOP or Gravity.START
    setHorizontallyScrolling(false)
}

fun Context.pickDate(value: String, done: (String) -> Unit) {
    val date = LocalDate.parse(value)
    DatePickerDialog(this, { _, y, m, d -> done(LocalDate.of(y, m + 1, d).toString()) },
        date.year, date.monthValue - 1, date.dayOfMonth).show()
}
fun Context.dateField(start: String, update: (String) -> Unit = {}) = label(start, 16, R.color.pine, true).apply {
    background = shape(R.color.wash)
    pad(12, 12)
    minimumHeight = dp(48)
    gravity = Gravity.CENTER
    press { pickDate(text.toString()) { text = it; update(it) } }
}
fun Context.menu(title: String, vararg options: Pair<String, () -> Unit>) {
    MaterialAlertDialogBuilder(this).setTitle(title).setItems(options.map { it.first }.toTypedArray()) { _, i ->
        options[i].second()
    }.setNegativeButton("取消", null).show()
}

fun LinearLayout.option(name: String, res: Int, action: () -> Unit) {
    put(context.row().apply {
        pad(0, 7)
        put(context.icon(res, ""))
        flex(context.label(name, 16))
        put(context.icon(R.drawable.ic_next, "", R.color.quiet, 18))
        press(action)
    })
    rule()
}

fun LinearLayout.details(n: Note, open: Boolean = true) {
    val c = context
    fun text(s: String, color: Int, size: Int = 15, lines: Int = 3) {
        if (s.isBlank()) return
        gap(5)
        put(c.label(s, size, color).apply {
            if (!open) {
                maxLines = lines
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        })
    }
    text(n.meaning, R.color.body, 16)
    text(n.note, R.color.pine, 14, 2)
    if (open) {
        if (n.example.isNotBlank()) text("例句  " + n.example, R.color.body)
        if (n.original.isNotBlank()) text("原答  " + n.original, R.color.body)
    }
}
