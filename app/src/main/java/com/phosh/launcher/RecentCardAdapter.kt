package com.phosh.launcher

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class RecentCardAdapter(
    private var items: List<AppItem>,
    private val onOpen: (AppItem) -> Unit,
    private val onDismiss: (AppItem) -> Unit
) : RecyclerView.Adapter<RecentCardAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val smallIcon: ImageView = v.findViewById(R.id.ivCardSmallIcon)
        val title: TextView = v.findViewById(R.id.tvCardTitle)
        val closeBtn: TextView = v.findViewById(R.id.btnCardClose)
        val bigIcon: ImageView = v.findViewById(R.id.ivCardBigIcon)
        val badge: TextView = v.findViewById(R.id.tvCardBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_recent_card, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val app = items[position]
        holder.smallIcon.setImageDrawable(app.icon)
        holder.bigIcon.setImageDrawable(app.icon)
        holder.title.text = app.label
        holder.badge.visibility = if (app.isWorkProfile) View.VISIBLE else View.GONE
        holder.itemView.setOnClickListener { onOpen(app) }
        holder.closeBtn.setOnClickListener { onDismiss(app) }
    }

    override fun getItemCount(): Int = items.size

    fun update(newItems: List<AppItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
