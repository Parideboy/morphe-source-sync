package dev.parideboy.morphesync

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors

enum class TargetState { INSTALLED, UNKNOWN, MISSING }

/** One source that will go into the import file. `source` is the raw bundle URL. */
data class SourceRow(
    val name: String,
    val repo: String,
    val url: String,
    val target: TargetState,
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
        holder.badge.isVisible = row.target != TargetState.MISSING
        when (row.target) {
            TargetState.INSTALLED -> {
                holder.badge.setBackgroundResource(R.drawable.bg_badge_installed)
                holder.badge.setTextColor(
                    MaterialColors.getColor(holder.itemView, com.google.android.material.R.attr.colorOnPrimaryContainer)
                )
                holder.badge.setText(R.string.badge_installed)
            }
            TargetState.UNKNOWN -> {
                holder.badge.setBackgroundResource(R.drawable.bg_badge_unknown)
                holder.badge.setTextColor(
                    MaterialColors.getColor(holder.itemView, com.google.android.material.R.attr.colorOnSurfaceVariant)
                )
                holder.badge.setText(R.string.badge_unknown)
            }
            TargetState.MISSING -> holder.badge.text = ""
        }
        holder.itemView.setOnClickListener { onCopy(row) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<SourceRow>() {
            override fun areItemsTheSame(a: SourceRow, b: SourceRow) = a.url == b.url
            override fun areContentsTheSame(a: SourceRow, b: SourceRow) = a == b
        }
    }
}
