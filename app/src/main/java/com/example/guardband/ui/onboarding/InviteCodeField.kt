package com.example.guardband.ui.onboarding

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText

/**
 * The join step's invite code field (Stitch join_as_guardian, 2026-12-12):
 * eight boxes, four on each side of a hyphen, with this one real field laid
 * invisibly over them. Typing, backspace, a pasted `ABCD-EFGH` and a `/join`
 * link's code all go through it, so the Activity and the ViewModel see one
 * text field as before; the boxes only show its text ([InviteCodeCells]).
 *
 * The layout makes its text, hint, cursor and selection handles transparent.
 * A tap may land anywhere over the boxes, so a plain cursor is kept at the
 * end: characters always go in the next empty box. A selected range (to
 * select all and paste over it) is left alone.
 */
class InviteCodeField @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.editTextStyle
) : AppCompatEditText(context, attrs, defStyleAttr) {

    private var boxes: List<TextView> = emptyList()

    /** The eight boxes, in order; drawn now and after every change. */
    fun bindBoxes(boxes: List<TextView>) {
        this.boxes = boxes
        renderBoxes()
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        renderBoxes()
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        renderBoxes()
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        val end = text?.length ?: 0
        if (selStart == selEnd && selStart != end) setSelection(end)
    }

    private fun renderBoxes() {
        // Called from the super constructor's setText, before the field is set.
        @Suppress("UNNECESSARY_SAFE_CALL", "SENSELESS_COMPARISON")
        if (boxes == null || boxes.isEmpty()) return
        val cells = InviteCodeCells.of(text?.toString().orEmpty(), hasFocus())
        boxes.forEachIndexed { index, box ->
            box.text = cells.chars.getOrNull(index)?.toString().orEmpty()
            box.isActivated = index == cells.current
        }
    }
}
