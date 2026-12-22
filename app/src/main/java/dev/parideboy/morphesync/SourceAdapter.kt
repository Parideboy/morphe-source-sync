package dev.parideboy.morphesync

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import com.google.android.material.listitem.ListItemViewHolder
import kotlinx.coroutines.CoroutineScope

/** One source that will go into the import file. `url` is the raw bundle URL. */
data class SourceRow(
    val name: String,
    val repo: String,
    val url: String,
    val details: String,
    val avatar: String?,
    val onPhone: Boolean,
)

class SourceAdapter(
    private val scope: CoroutineScope,
    private val onCopy: (SourceRow) -> Unit,
) : ListAdapter<SourceRow, SourceAdapter.Holder>(DIFF) {

    class Holder(view: View) : ListItemViewHolder(view) {
        val initial: TextView = view.findViewById(R.id.initial)
        val avatar: ImageView = view.findViewById(R.id.avatar)
        val name: TextView = view.findViewById(R.id.name)
        val details: TextView = view.findViewById(R.id.details)
        val check: View = view.findViewById(R.id.check)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_source, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = getItem(position)
        holder.bind(position, itemCount) // rounds the outer corners of the first and last row
        holder.initial.text = row.name.take(1).uppercase()
        Avatars.load(scope, holder.avatar, row.avatar)
        holder.name.text = row.name
        holder.details.text = row.details
        holder.check.isVisible = row.onPhone
        holder.itemView.setOnClickListener { onCopy(row) }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<SourceRow>() {
            override fun areItemsTheSame(a: SourceRow, b: SourceRow) = a.url == b.url
            override fun areContentsTheSame(a: SourceRow, b: SourceRow) = a == b
        }
    }
}
