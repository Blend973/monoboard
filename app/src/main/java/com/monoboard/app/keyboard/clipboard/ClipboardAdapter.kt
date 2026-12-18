// SPDX-License-Identifier: GPL-3.0-only

package com.monoboard.app.keyboard.clipboard

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.monoboard.app.latin.ClipboardHistoryEntry
import com.monoboard.app.latin.ClipboardHistoryManager
import com.monoboard.app.R
import com.monoboard.app.latin.common.ColorType
import com.monoboard.app.latin.settings.Settings

class ClipboardAdapter(
       val clipboardLayoutParams: ClipboardLayoutParams,
       val keyEventListener: OnKeyEventListener
) : RecyclerView.Adapter<ClipboardAdapter.ViewHolder>() {

    interface SelectionListener {
        fun onSelectionChanged()
    }

    var clipboardHistoryManager: ClipboardHistoryManager? = null
    var selectionListener: SelectionListener? = null

    var pinnedIconResId = 0
    var itemBackgroundId = 0
    var itemTypeFace: Typeface? = null
    var itemTextColor = 0
    var itemTextSize = 0f

    private val selectedIds = mutableSetOf<Long>()

    var isSelectionMode = false
        private set

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.clipboard_entry_key, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.setContent(getItem(position))
    }

    private fun getItem(position: Int) = clipboardHistoryManager?.getHistoryEntry(position)

    override fun getItemCount() = clipboardHistoryManager?.getHistorySize() ?: 0

    fun enterSelectionMode(id: Long) {
        isSelectionMode = true
        selectedIds.clear()
        selectedIds.add(id)
        notifyDataSetChanged()
        selectionListener?.onSelectionChanged()
    }

    fun toggleSelection(id: Long) {
        if (!selectedIds.remove(id)) selectedIds.add(id)
        if (selectedIds.isEmpty()) {
            exitSelectionMode()
        } else {
            notifyDataSetChanged()
            selectionListener?.onSelectionChanged()
        }
    }

    fun exitSelectionMode() {
        if (!isSelectionMode) return
        isSelectionMode = false
        selectedIds.clear()
        notifyDataSetChanged()
        selectionListener?.onSelectionChanged()
    }

    fun getSelectedIds(): Set<Long> = selectedIds.toSet()

    fun areAllSelectedPinned() = selectedIds.all {
        clipboardHistoryManager?.getHistoryEntryContent(it)?.isPinned == true
    }

    inner class ViewHolder(
            view: View
    ) : RecyclerView.ViewHolder(view), View.OnClickListener, View.OnTouchListener, View.OnLongClickListener {

        private val pinnedIconView: ImageView
        private val selectedIconView: ImageView
        private val contentTextView: TextView
        private val contentImageView: ImageView

        init {
            view.apply {
                setOnClickListener(this@ViewHolder)
                setOnTouchListener(this@ViewHolder)
                setOnLongClickListener(this@ViewHolder)
                setBackgroundResource(itemBackgroundId)
                isHapticFeedbackEnabled = false
            }
            Settings.getValues().mColors.setBackground(view, ColorType.KEY_BACKGROUND)
            pinnedIconView = view.findViewById<ImageView>(R.id.clipboard_entry_pinned_icon).apply {
                visibility = View.GONE
                setImageResource(pinnedIconResId)
            }
            selectedIconView = view.findViewById<ImageView>(R.id.clipboard_entry_selected_icon).apply {
                visibility = View.GONE
                setImageResource(R.drawable.ic_check)
            }
            contentTextView = view.findViewById<TextView>(R.id.clipboard_entry_text_content).apply {
                typeface = itemTypeFace
                setTextColor(itemTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, itemTextSize)
            }
            contentImageView = view.findViewById(R.id.clipboard_entry_image_content)
            clipboardLayoutParams.setItemProperties(view)
            val colors = Settings.getValues().mColors
            colors.setColor(pinnedIconView, ColorType.CLIPBOARD_PIN)
            colors.setColor(selectedIconView, ColorType.CLIPBOARD_PIN)
        }

        fun setContent(historyEntry: ClipboardHistoryEntry?) {
            if (historyEntry == null) return
            itemView.tag = historyEntry.id
            if (historyEntry.filename != null) {
                historyEntry.setImageAndDescription(contentImageView, contentTextView)
            } else {
                contentTextView.text = historyEntry.text?.take(1000) // truncate displayed text for performance reasons
            }
            pinnedIconView.visibility = if (historyEntry.isPinned) View.VISIBLE else View.GONE
            contentImageView.visibility = if (historyEntry.filename != null) View.VISIBLE else View.GONE
            contentTextView.visibility = if (contentTextView.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            val selected = historyEntry.id in selectedIds
            selectedIconView.visibility = if (selected) View.VISIBLE else View.GONE
            itemView.isSelected = selected
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                keyEventListener.onKeyDown(view.tag as Long)
            }
            return false
        }

        override fun onClick(view: View) {
            val id = view.tag as Long
            if (isSelectionMode) toggleSelection(id)
            else keyEventListener.onKeyUp(id)
        }

        override fun onLongClick(view: View): Boolean {
            val id = view.tag as Long
            if (isSelectionMode) toggleSelection(id)
            else enterSelectionMode(id)
            return true
        }
    }
}
