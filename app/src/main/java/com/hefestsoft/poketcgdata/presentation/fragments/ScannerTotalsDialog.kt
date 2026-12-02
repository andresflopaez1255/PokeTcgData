package com.hefestsoft.poketcgdata.presentation.fragments

import android.os.Bundle
import android.content.DialogInterface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.hefestsoft.poketcgdata.R
import com.hefestsoft.poketcgdata.databinding.DialogScannerTotalsBinding
import com.hefestsoft.poketcgdata.domain.scanner.PriceSource
import com.hefestsoft.poketcgdata.domain.scanner.ScannerPriceSummary
import com.hefestsoft.poketcgdata.domain.scanner.summarizeScannerPrices
import com.hefestsoft.poketcgdata.presentation.views.lists.ScannerCardAdapter
import com.hefestsoft.poketcgdata.presentation.views.lists.ScannerCardRow
import com.hefestsoft.poketcgdata.presentation.viewsModels.CardScannerViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class ScannerTotalsDialog : DialogFragment() {
    private var _binding: DialogScannerTotalsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: CardScannerViewModel by viewModels(ownerProducer = { requireParentFragment().requireParentFragment() })

    override fun getTheme(): Int = R.style.Theme_PokeTcgData

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = DialogScannerTotalsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnTotalsClose.setOnClickListener { dismiss() }
        val adapter = ScannerCardAdapter { }
        binding.rvTotalsCards.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTotalsCards.adapter = adapter
        viewModel.scannedCards.observe(viewLifecycleOwner) { cards ->
            val prices = cards.map { it.prices }
            binding.txtTotalPriceCharting.text = line(PriceSource.PRICE_CHARTING, summarizeScannerPrices(prices, PriceSource.PRICE_CHARTING))
            binding.txtTotalTcgPlayer.text = line(PriceSource.TCG_PLAYER, summarizeScannerPrices(prices, PriceSource.TCG_PLAYER))
            binding.txtTotalCardmarket.text = line(PriceSource.CARD_MARKET, summarizeScannerPrices(prices, PriceSource.CARD_MARKET))
            binding.txtTotalsCards.text = getString(R.string.camera_scanner_queue_title, cards.size)
            adapter.submit(cards.map { card ->
                val priceLines = PriceSource.entries.joinToString("\n") { source ->
                    "${source.label}: ${card.prices[source]?.display() ?: getString(R.string.scanner_price_unavailable)}"
                }
                ScannerCardRow(card.name, card.imageUrl, card.codeText, card.rarity, priceLines)
            })
        }
    }

    private fun line(source: PriceSource, summary: ScannerPriceSummary): String {
        val amounts = summary.amounts.joinToString(" · ") { it.display() }.ifEmpty { getString(R.string.scanner_price_unavailable) }
        return "${source.label}: $amounts\n${getString(R.string.scanner_price_coverage, summary.available, summary.total)}"
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onDismiss(dialog: DialogInterface) {
        (parentFragment as? CardScannerBottomSheet)?.onTotalsClosed()
        super.onDismiss(dialog)
    }
}
