package com.hefestsoft.poketcgdata.presentation.viewsModels

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hefestsoft.poketcgdata.data.dtos.CardDetailDTO
import com.hefestsoft.poketcgdata.data.dtos.CardQuery
import com.hefestsoft.poketcgdata.data.dtos.CardResumeDto
import com.hefestsoft.poketcgdata.domain.scanner.SetCodeMapper
import com.hefestsoft.poketcgdata.domain.scanner.lookupCodeFirst
import com.hefestsoft.poketcgdata.domain.scanner.rankScannerCandidates
import com.hefestsoft.poketcgdata.data.scanner.ScannerPriceMapper
import com.hefestsoft.poketcgdata.domain.scanner.PriceSource
import com.hefestsoft.poketcgdata.domain.scanner.ScannerMoney
import com.hefestsoft.poketcgdata.data.dtos.PriceChartingDto
import com.hefestsoft.poketcgdata.data.repositories.CardsRepository
import com.hefestsoft.poketcgdata.domain.GetCardByIdUseCase
import com.hefestsoft.poketcgdata.domain.GetPriceChartingDataUseCase
import com.hefestsoft.poketcgdata.utils.ScannedCardInfo
import com.hefestsoft.poketcgdata.utils.normalizeLocalId
import com.hefestsoft.poketcgdata.utils.slugify
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ScannedCardDetailUi(
    val id: String,
    val name: String,
    val imageUrl: String,
    val codeText: String,
    val pricesText: String,
    val searchQuery: String,
    val rarity: String = "",
    val prices: Map<PriceSource, ScannerMoney> = emptyMap()
)

sealed class CardScannerLookupState {
    data object Idle : CardScannerLookupState()
    data class Loading(val detectedLabel: String, val searchQuery: String) : CardScannerLookupState()
    data class Candidates(val cards: List<CardResumeDto>, val searchQuery: String) : CardScannerLookupState()
    data class Error(val searchQuery: String) : CardScannerLookupState()
    data class Found(val card: ScannedCardDetailUi) : CardScannerLookupState()
    data class NotFound(val detectedLabel: String, val searchQuery: String) : CardScannerLookupState()
}

@HiltViewModel
class CardScannerViewModel @Inject constructor(
    private val cardsRepository: CardsRepository,
    private val getCardByIdUseCase: GetCardByIdUseCase,
    private val getPriceChartingDataUseCase: GetPriceChartingDataUseCase
) : ViewModel() {

    private val _lookupState = MutableLiveData<CardScannerLookupState>(CardScannerLookupState.Idle)
    val lookupState: LiveData<CardScannerLookupState> = _lookupState
    private val _scannedCards = MutableLiveData<List<ScannedCardDetailUi>>(emptyList())
    val scannedCards: LiveData<List<ScannedCardDetailUi>> = _scannedCards

    fun clearScannedCards() {
        _scannedCards.value = emptyList()
    }

    private fun publishFound(card: ScannedCardDetailUi) {
        _scannedCards.value = _scannedCards.value.orEmpty() + card
        _lookupState.value = CardScannerLookupState.Found(card)
    }

    private var lookupJob: Job? = null
    private var activeOrResolvedQueryKey: String? = null
    private var lastFailedQueryKey: String? = null
    private var lastFailedTimestampMs: Long = 0L

    private val searchCache = object : LinkedHashMap<String, List<CardResumeDto>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<CardResumeDto>>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val detailCache = object : LinkedHashMap<String, CardDetailDTO>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CardDetailDTO>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    fun resetLookup() {
        lookupJob?.cancel()
        lookupJob = null
        activeOrResolvedQueryKey = null
        lastFailedQueryKey = null
        lastFailedTimestampMs = 0L
        _lookupState.value = CardScannerLookupState.Idle
    }

    fun lookupCard(scanned: ScannedCardInfo, force: Boolean = false) {
        val label = scanned.displayLabel()
        if (label.isBlank()) return

        val queryKey = "${scanned.name.orEmpty().lowercase()}|${scanned.localId.orEmpty()}|${scanned.setTotal.orEmpty()}|${scanned.setCode.orEmpty()}"
        val now = System.currentTimeMillis()
        if (!force) {
            if (queryKey == activeOrResolvedQueryKey) return
            if (queryKey == lastFailedQueryKey && (now - lastFailedTimestampMs) < RETRY_COOLDOWN_MS) return
        }

        activeOrResolvedQueryKey = queryKey
        val fallbackSearchQuery = scanned.fullCode ?: scanned.localId ?: scanned.name.orEmpty()

        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            _lookupState.value = CardScannerLookupState.Loading(
                detectedLabel = label,
                searchQuery = fallbackSearchQuery
            )

            try {
                val matches = findCardMatches(scanned)
                if (matches.isEmpty()) {
                    activeOrResolvedQueryKey = null
                    lastFailedQueryKey = queryKey
                    lastFailedTimestampMs = System.currentTimeMillis()
                    _lookupState.value = CardScannerLookupState.NotFound(
                        detectedLabel = label,
                        searchQuery = fallbackSearchQuery
                    )
                    return@launch
                }

                lastFailedQueryKey = null
                showMatches(matches, scanned, fallbackSearchQuery)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Card search failed")
                activeOrResolvedQueryKey = null
                lastFailedQueryKey = queryKey
                lastFailedTimestampMs = System.currentTimeMillis()
                _lookupState.value = CardScannerLookupState.Error(fallbackSearchQuery)
            }
        }
    }

    fun selectCandidate(card: CardResumeDto, searchQuery: String) {
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            _lookupState.value = CardScannerLookupState.Loading(card.name, searchQuery)
            try {
                publishFound(loadCardWithPrices(card, searchQuery))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _lookupState.value = CardScannerLookupState.Error(searchQuery)
            }
        }
    }

    private suspend fun showMatches(cards: List<CardResumeDto>, scanned: ScannedCardInfo, query: String) {
        if (SetCodeMapper.isExactSingleMatch(cards, scanned)) {
            publishFound(loadCardWithPrices(cards.first(), query))
        } else {
            _lookupState.value = CardScannerLookupState.Candidates(cards, query)
        }
    }

    private suspend fun getCardByIdCached(cardId: String): CardDetailDTO? {
        synchronized(detailCache) {
            detailCache[cardId]?.let { return it }
        }
        return try {
            val response = getCardByIdUseCase(cardId)
            if (response.status == "200") {
                synchronized(detailCache) { detailCache[cardId] = response.data }
                response.data
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun findCardMatches(scanned: ScannedCardInfo): List<CardResumeDto> {
        val results = lookupCodeFirst(scanned) { query -> safeSearchWithRetry(query, pageSize = SCANNER_SEARCH_PAGE_SIZE) }
        return rankScannerCandidates(results, scanned)
    }

    private suspend fun safeSearchWithRetry(query: String, pageSize: Int): List<CardResumeDto> {
        val cacheKey = "${query.trim().lowercase()}|$pageSize"
        synchronized(searchCache) {
            searchCache[cacheKey]?.let { return it }
        }
        repeat(2) { attempt ->
            try {
                val response = cardsRepository.searchCards(
                    CardQuery(
                        name = query,
                        type = null,
                        category = null,
                        set = null,
                        rarity = null,
                        page = 1,
                        pageSize = pageSize
                    )
                )
                synchronized(searchCache) { searchCache[cacheKey] = response.data }
                return response.data
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == 1) throw e
                Log.w(TAG, "Card search attempt ${attempt + 1} failed")
                kotlinx.coroutines.delay(400)
            }
        }
        return emptyList()
    }

    private suspend fun loadCardWithPrices(
        matched: CardResumeDto,
        fallbackSearchQuery: String
    ): ScannedCardDetailUi = coroutineScope {
        val detailDeferred = async { getCardByIdCached(matched.id) }

        val priceChartingDeferred = async {
            try {
                val cardSlug = slugify("${matched.name}-${normalizeLocalId(matched.localID)}")
                val setSlug = slugify("pokemon-${matched.set.name}")
                getPriceChartingDataUseCase(cardSlug, setSlug)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "PriceCharting lookup failed for ${matched.id}: ${e.message}")
                null
            }
        }

        val detail = detailDeferred.await()
        val priceCharting = priceChartingDeferred.await()
        buildScannedCardDetailUi(detail, matched, priceCharting, fallbackSearchQuery)
    }

    private fun buildScannedCardDetailUi(
        detail: CardDetailDTO?,
        matched: CardResumeDto,
        priceCharting: PriceChartingDto?,
        fallbackSearchQuery: String
    ): ScannedCardDetailUi {
        val imageUrl = when {
            detail != null && detail.image.isNotBlank() && !detail.image.startsWith("undefined") -> {
                if (detail.image.endsWith(".webp") || detail.image.endsWith(".png")) detail.image
                else "${detail.image}/high.webp"
            }
            else -> matched.image
        }

        val officialTotal = detail?.set?.cardCount?.official?.takeIf { it > 0 }?.toString()
            ?: matched.set.total.toString()
        val localId = detail?.localId ?: matched.localID
        val setName = detail?.set?.name ?: matched.set.name
        val displayCode = matched.code?.takeIf { it.isNotBlank() } ?: "$localId/$officialTotal"
        val codeText = "# $displayCode • $setName"

        val prices = ScannerPriceMapper.map(detail?.pricing, priceCharting)
        val pricesText = if (prices.isEmpty()) "N/A" else prices.entries.joinToString("\n") { "${it.key.label}: ${it.value.display()}" }

        return ScannedCardDetailUi(
            id = matched.id,
            name = detail?.name ?: matched.name,
            imageUrl = imageUrl,
            codeText = codeText,
            pricesText = pricesText,
            searchQuery = fallbackSearchQuery,
            rarity = detail?.rarity ?: matched.rarity.orEmpty(),
            prices = prices
        )
    }

    companion object {
        private const val TAG = "CardScannerViewModel"
        private const val RETRY_COOLDOWN_MS = 2500L
        private const val SCANNER_SEARCH_PAGE_SIZE = 25
        private const val MAX_CACHE_ENTRIES = 40
    }
}
