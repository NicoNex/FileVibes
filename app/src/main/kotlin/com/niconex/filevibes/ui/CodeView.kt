package com.niconex.filevibes.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.Selection
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.TabStopSpan
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.OverScroller
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.toArgb
import com.niconex.filevibes.data.Prefs
import com.niconex.filevibes.ops.TAB
import com.niconex.filevibes.ops.columns
import com.niconex.filevibes.ops.edited
import com.niconex.filevibes.ops.lineStarts
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Text with its line numbers. Android's own field, because it lays out again only the line that changes:
 * Compose's does the whole text at every key, which takes seconds from a megabyte on.
 */
@SuppressLint("AppCompatCustomView", "ViewConstructor")
class CodeView(context: Context, private val prefs: Prefs, private val scope: CoroutineScope, private val onEdit: (CodeView) -> Unit) : EditText(context) {
    private val dp = resources.displayMetrics.density
    private val numbers = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textAlign = Paint.Align.RIGHT }
    private val shade = Paint()
    private val path = Path()
    private var scheme: ColorScheme? = null

    /** Where each line starts. */
    private var starts = intArrayOf(0)
    var matches = emptyList<IntRange>()
        private set
    private var chosen: IntRange? = null
    private var digits = 0
    /** The most characters in a line. */
    private var longest = 0

    /** While true the text is only partly there: neither to be changed nor saved. */
    var loading by mutableStateOf(false)
        private set

    init {
        background = null
        // The text is not for the saved state: a big one wouldn't fit there.
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        typeface = Typeface.MONOSPACE
        gravity = android.view.Gravity.TOP
        breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        setLineSpacing(0f, 1.25f)
        setHorizontallyScrolling(!prefs.wrapLines)
        size(prefs.textSize)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (loading) return
                starts = starts.edited(start, before, s.subSequence(start, start + count))
                val first = starts.binarySearch(start).let { if (it < 0) -it - 2 else it }
                for (i in first until starts.size) {
                    if (starts[i] > start + count) break
                    longest = maxOf(longest, columns(s, starts[i], starts.getOrElse(i + 1) { s.length + 1 } - 1))
                }
            }

            override fun afterTextChanged(s: Editable) {
                if (loading) return
                forget()
                margin()
                onEdit(this@CodeView)
            }
        })
    }

    /** Puts [content] in bit by bit: laid out at once, a few megabytes would freeze the screen for seconds. */
    suspend fun fill(content: String) {
        loading = true
        isFocusable = false
        forget()
        starts = lineStarts(content)
        longest = starts.indices.maxOf { columns(content, starts[it], starts.getOrElse(it + 1) { content.length + 1 } - 1) }
        // Another digit later on would lay out everything at once.
        digits = "${starts.size}".length + if (content.length > AT_ONCE) 1 else 0
        margin()
        // Text that comes before the layout is laid out in one go.
        repeat(2) { withFrameNanos {} }
        while (layout == null) withFrameNanos {}
        val into = text
        // They cost time at every line, so only for who needs them.
        if ('\t' in content) for (n in 1..TABS) into.setSpan(Tab(n), 0, 0, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        // Without a cursor the view stays where the finger takes it.
        Selection.removeSelection(into)
        // Among the filters is the one that remembers what to undo.
        val filters = into.filters
        var at = 0
        while (at < content.length) {
            into.filters = emptyArray()
            val until = SystemClock.uptimeMillis() + 16
            do {
                val end = content.indexOf('\n', at + 4000).let { if (it < 0) content.length else it + 1 }
                into.append(content, at, end)
                at = end
            } while (at < content.length && SystemClock.uptimeMillis() < until)
            into.filters = filters
            withFrameNanos {}
        }
        still()
        setSelection(0)
        isFocusable = true
        isFocusableInTouchMode = true
        loading = false
    }

    /** Android's own stops are twenty pixels apart. */
    private inner class Tab(private val n: Int) : TabStopSpan {
        override fun getTabStop() = (n * TAB * numbers.measureText("0")).toInt()
    }

    fun wrap(on: Boolean) {
        if (on != isHorizontallyScrollable) return
        reshape(0f) { setHorizontallyScrolling(!on) }
    }

    /** What to put back at which height once the text is laid out again: a place in it, and how far across. */
    private var anchor: Triple<Int, Float, Int>? = null
    private var still = false

    /** Keeps Android from going back to the cursor, which may be far from what is being read. */
    private fun still() {
        still = true
        postDelayed({ still = false }, 100)
    }

    override fun bringPointIntoView(offset: Int) = !still && super.bringPointIntoView(offset)

    /** Lays the text out anew after [change], with what is at [y] staying there. */
    private fun reshape(y: Float, change: () -> Unit) {
        val l = layout ?: return change()
        if (loading) return
        val before = numbers.textSize
        val line = l.getLineForVertical((scrollY + y - totalPaddingTop).toInt())
        val at = l.getLineStart(line)
        val above = y - (l.getLineTop(line) + totalPaddingTop - scrollY)
        val across = scrollX
        fun place() = (numbers.textSize / before).let { Triple(at, y - above * it, (across * it).toInt()) }
        if (length() <= AT_ONCE) {
            still()
            change()
            anchor = place()
            requestLayout()
            return
        }
        scope.launch {
            val all = text.toString()
            val from = selectionStart
            val to = selectionEnd
            val filters = text.filters
            loading = true
            text.filters = emptyArray()
            text.clear()
            text.filters = filters
            change()
            fill(all)
            if (from >= 0) setSelection(from, to)
            anchor = place()
            restore()
            onEdit(this@CodeView)
        }
    }

    private fun restore() {
        val l = layout ?: return
        val (at, y, x) = anchor ?: return
        anchor = null
        val top = l.getLineTop(l.getLineForOffset(at.coerceAtMost(length()))) + totalPaddingTop - y.toInt()
        scrollTo(x.coerceIn(0, sideScroll()), top.coerceIn(0, bottomScroll()))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!loading) restore()
    }

    fun paint(colors: ColorScheme) {
        if (colors == scheme) return
        scheme = colors
        setTextColor(colors.onSurface.toArgb())
        highlightColor = colors.primary.copy(alpha = 0.3f).toArgb()
        textCursorDrawable?.setTint(colors.primary.toArgb())
        for (handle in listOf(textSelectHandle, textSelectHandleLeft, textSelectHandleRight)) handle?.setTint(colors.primary.toArgb())
        invalidate()
    }

    fun undo() = !loading && onTextContextMenuItem(android.R.id.undo)
    fun redo() = !loading && onTextContextMenuItem(android.R.id.redo)

    fun forget() {
        matches = emptyList()
        chosen = null
        invalidate()
    }

    /** Marks every [query] in the text, unless that changes meanwhile. */
    suspend fun find(query: String) {
        forget()
        if (query.isEmpty() || loading) return
        val was = starts
        val all = text.toString()
        val found = withContext(Dispatchers.Default) {
            buildList {
                var at = all.indexOf(query, 0, true)
                while (at >= 0) {
                    ensureActive()
                    add(at until at + query.length)
                    at = all.indexOf(query, at + query.length, true)
                }
            }
        }
        if (starts !== was) return
        matches = found
        invalidate()
    }

    fun choose(match: IntRange) {
        if (loading) return
        chosen = match
        val l = layout ?: return
        val line = l.getLineForOffset(match.first)
        // Only lines that don't wrap reach past the edge.
        val x = l.getPrimaryHorizontal(match.last + 1).toInt() + totalPaddingLeft + totalPaddingRight - width
        scrollTo(x.coerceAtLeast(0), (l.getLineTop(line) - height / 3).coerceIn(0, bottomScroll()))
        invalidate()
    }

    // Android lays out the whole text again each time it measures lines that don't wrap, even for the keyboard coming up.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val exact = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY
        val wide = MeasureSpec.getSize(widthMeasureSpec)
        val same = isHorizontallyScrollable || wide == measuredWidth
        if (exact && layout != null && (same || length() > AT_ONCE)) {
            setMeasuredDimension(wide, MeasureSpec.getSize(heightMeasureSpec))
            if (!same) scope.launch {
                snapshotFlow { loading }.first { !it }
                reshape(0f) { requestLayout() }
            }
        } else super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (isFocused && h < oldh) post { bringPointIntoView(selectionStart) }
    }

    private fun size(sp: Float) {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        margin()
    }

    /** Leaves room for the numbers. */
    private fun margin() {
        numbers.textSize = textSize
        val left = (numbers.measureText("0") * maxOf(2, digits, "${starts.size}".length) + 24 * dp).toInt()
        if (left != paddingLeft) setPadding(left, (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        // Laid out only when the fingers are done: until then it is just drawn larger or smaller.
        if (zoom != 1f) canvas.scale(zoom, zoom, scrollX.toFloat(), scrollY + zoomY)
        val l = layout
        val colors = scheme
        if (l == null || colors == null) return super.onDraw(canvas)
        val top = totalPaddingTop
        val first = l.getLineForVertical(scrollY - top)
        val last = l.getLineForVertical(scrollY + height - top)
        val cursor = l.getLineForOffset(selectionStart.coerceAtLeast(0))
        shade.color = colors.surfaceContainerHigh.toArgb()
        canvas.drawRect(scrollX.toFloat(), (l.getLineTop(cursor) + top).toFloat(), (scrollX + width).toFloat(), (l.getLineBottom(cursor) + top).toFloat(), shade)
        if (matches.isNotEmpty()) {
            val from = l.getLineStart(first)
            val to = l.getLineEnd(last)
            canvas.save()
            canvas.translate(totalPaddingLeft.toFloat(), top.toFloat())
            val next = matches.binarySearch { it.last.compareTo(from) }.let { if (it < 0) -it - 1 else it }
            for (i in next until matches.size) {
                val m = matches[i]
                if (m.first > to) break
                l.getSelectionPath(m.first, m.last + 1, path)
                shade.color = (if (m == chosen) colors.tertiaryContainer else colors.secondaryContainer).toArgb()
                canvas.drawPath(path, shade)
            }
            canvas.restore()
        }
        super.onDraw(canvas)
        // The numbers stay while a long line moves under them.
        if (scrollX > 0) {
            shade.color = colors.surface.toArgb()
            canvas.drawRect(scrollX.toFloat(), scrollY.toFloat(), scrollX + paddingLeft - 6 * dp, (scrollY + height).toFloat(), shade)
        }
        for (line in first..last) {
            // A long line goes on below without a number of its own.
            val number = starts.binarySearch(l.getLineStart(line))
            if (number < 0) continue
            numbers.color = (if (line == cursor) colors.primary else colors.outline).toArgb()
            canvas.drawText("${number + 1}", scrollX + paddingLeft - 12 * dp, (l.getLineBaseline(line) + top).toFloat(), numbers)
        }
    }

    private var zoom = 1f
    private var zoomY = 0f
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            zoomY = detector.focusY
            return !loading
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom = (zoom * detector.scaleFactor).coerceIn(SIZES.start / prefs.textSize, SIZES.endInclusive / prefs.textSize)
            invalidate()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            val next = Math.round(prefs.textSize * zoom).toFloat()
            zoom = 1f
            invalidate()
            if (next == prefs.textSize) return
            prefs.textSize = next
            reshape(zoomY) { size(next) }
        }
    }).apply { isQuickScaleEnabled = false }

    // A field of its own scrolls sideways only as far as the lines in sight, stops when the finger lifts,
    // and takes a sideways finger for one that drags the cursor.
    private val throws = OverScroller(context)
    private var scrolling = false
    private var sideways = true
    private var upright = true
    private val drag = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onScroll(first: MotionEvent?, now: MotionEvent, x: Float, y: Float): Boolean {
            if (!scrolling) {
                scrolling = true
                // A finger that goes nearly straight means straight.
                sideways = abs(x) * 2 > abs(y)
                upright = abs(y) * 2 > abs(x)
            }
            scrollTo(
                if (sideways) (scrollX + x.toInt()).coerceIn(0, maxOf(sideScroll(), scrollX)) else scrollX,
                if (upright) (scrollY + y.toInt()).coerceIn(0, bottomScroll()) else scrollY,
            )
            return true
        }

        override fun onFling(first: MotionEvent?, last: MotionEvent, x: Float, y: Float): Boolean {
            if (!scrolling) return false
            throws.fling(scrollX, scrollY, if (sideways) -x.toInt() else 0, if (upright) -y.toInt() else 0, 0, maxOf(sideScroll(), scrollX), 0, bottomScroll())
            postInvalidateOnAnimation()
            return true
        }
    })

    private fun bottomScroll() = ((layout?.height ?: 0) + totalPaddingTop + totalPaddingBottom - height).coerceAtLeast(0)

    private fun sideScroll(): Int {
        val l = layout
        if (l == null || !isHorizontallyScrollable) return 0
        // Not every letter is as wide as the others, so what is in sight counts too.
        val seen = (l.getLineForVertical(scrollY)..l.getLineForVertical(scrollY + height)).maxOf { l.getLineMax(it) }
        return (maxOf(longest * numbers.measureText("0"), seen) + totalPaddingLeft + totalPaddingRight - width).toInt().coerceAtLeast(0)
    }

    private var fingers = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            throws.forceFinished(true)
            scrolling = false
            fingers = false
        }
        pinch.onTouchEvent(event)
        val mine = scrolling || fingers
        if (event.pointerCount > 1) fingers = true
        // What is left of a pinch is no scroll.
        if (!fingers) drag.onTouchEvent(event)
        if (!scrolling && !fingers) return super.onTouchEvent(event)
        if (!mine) MotionEvent.obtain(event).run {
            action = MotionEvent.ACTION_CANCEL
            super.onTouchEvent(this)
            if (fingers) drag.onTouchEvent(this)
            recycle()
        }
        return true
    }

    override fun computeScroll() {
        super.computeScroll()
        if (throws.computeScrollOffset()) {
            scrollTo(throws.currX, throws.currY)
            postInvalidateOnAnimation()
        }
    }

    companion object {
        /** In sp. */
        val SIZES = 6f..40f

        private const val TABS = 24

        /** More than this is laid out bit by bit. */
        private const val AT_ONCE = 200_000
    }
}
