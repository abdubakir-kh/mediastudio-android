package uz.mediastudio.converter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import uz.mediastudio.converter.databinding.ItemHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter(
    private val items: MutableList<HistoryItem>,
    private val onOpen: (HistoryItem) -> Unit,
    private val onShare: (HistoryItem) -> Unit,
    private val onDelete: (HistoryItem) -> Unit,
) : RecyclerView.Adapter<HistoryAdapter.HistoryViewHolder>() {

    private val timeFormat = SimpleDateFormat("dd.MM HH:mm", Locale.US)

    inner class HistoryViewHolder(val binding: ItemHistoryBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val binding = ItemHistoryBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return HistoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        val item = items[position]
        with(holder.binding) {
            tvFileName.text = item.displayName
            val meta = "${item.toolTitle} • ${MediaConverterEngine.formatBytes(item.sizeBytes)} • ${timeFormat.format(Date(item.createdAt))}"
            tvFileMeta.text = meta

            btnOpen.setOnClickListener { onOpen(item) }
            btnShare.setOnClickListener { onShare(item) }
            btnDelete.setOnClickListener { onDelete(item) }
        }
    }

    override fun getItemCount(): Int = items.size

    fun replaceAll(newItems: List<HistoryItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }
}
