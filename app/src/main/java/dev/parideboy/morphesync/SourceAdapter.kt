package dev.parideboy.morphesync

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

/** One line of the catalog diff. `source` is the raw bundle URL, copied on tap. */
data class SourceRow(
    val name: String,
    val repo: String,
    val source: String,
    val gone: Boolean,
)

class SourceAdapter(private val onCopy: (SourceRow) -> Unit) :
    ListAdapter<SourceRow, SourceAdapter.Holder>(DIFF) {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val initial: TextView = view.findViewById(R.id.initial)
        val name: TextView = view.findViewById(R.id.name)
        val repo: TextView = view.findViewById(R.id.repo)
        val badge: TextView = view.findViewById(R.id.badge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_source, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = getItem(position)
        holder.initial.text = row.name.take(1).uppercase()
        holder.name.text = row.name
        holder.repo.text = row.repo
        if (row.gone) {
            holder.badge.setBackgroundResource(R.drawable.bg_badge_gone)
            holder.badge.setTextColor(MaterialColors.getColor(holder.itemView, com.google.android.material.R.attr.colorOnErrorContainer))
            holder.badge.setText(R.string.badge_removed)
        } else {
            holder.badge.setBackgroundResource(R.drawable.bg_badge_new)
            holder.badge.setTextColor(MaterialColors.getColor(holder.itemView, com.google.android.material.R.attr.colorOnPrimaryContainer))
            holder.badge.setText(R.string.badge_new)
        }
        holder.itemView.setOnClickListener { onCopy(row) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<SourceRow>() {
            override fun areItemsTheSame(a: SourceRow, b: SourceRow) = a.source == b.source
            override fun areContentsTheSame(a: SourceRow, b: SourceRow) = a == b
        }
    }
}
