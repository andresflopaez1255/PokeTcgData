package com.hefestsoft.poketcgdata.presentation.views.lists

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.hefestsoft.poketcgdata.R
import com.hefestsoft.poketcgdata.databinding.ItemScannerCardBinding

data class ScannerCardRow(
    val name: String, val image: String, val code: String, val rarity: String,
    val prices: String? = null
)

class ScannerCardAdapter(
    private val onClick: (Int) -> Unit
) : RecyclerView.Adapter<ScannerCardAdapter.Holder>() {
    private var rows: List<ScannerCardRow> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(items: List<ScannerCardRow>) {
        rows = items.toList()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder = Holder(
        ItemScannerCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        val binding = holder.binding
        val image = row.image.trim()
        binding.imgScannerItem.setImageDrawable(null)
        binding.imgScannerItem.load(if (image.isNotBlank() && !image.endsWith(".webp") && !image.endsWith(".png") && !image.endsWith(".jpg")) "$image/low.webp" else image)
        binding.txtScannerItemName.text = row.name
        binding.txtScannerItemCode.text = row.code
        binding.txtScannerItemRarity.text = row.rarity.ifBlank { binding.root.context.getString(R.string.camera_scanner_rarity_unknown) }
        binding.txtScannerItemPrices.isVisible = !row.prices.isNullOrBlank()
        binding.txtScannerItemPrices.text = row.prices
        binding.root.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (index != RecyclerView.NO_POSITION) onClick(index)
        }
    }

    override fun getItemCount(): Int = rows.size
    class Holder(val binding: ItemScannerCardBinding) : RecyclerView.ViewHolder(binding.root)
}
