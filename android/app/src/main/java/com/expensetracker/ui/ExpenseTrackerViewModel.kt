package com.expensetracker.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.ApiException
import com.expensetracker.data.AppConfig
import com.expensetracker.data.BackendConfig
import com.expensetracker.data.CreateTransactionRequest
import com.expensetracker.data.ReviewStatus
import com.expensetracker.data.SummaryDto
import com.expensetracker.data.TransactionDto
import com.expensetracker.data.TransactionPatchRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

val COMMON_CATEGORIES = listOf(
    "Food",
    "Shopping",
    "Transport",
    "Bills",
    "Groceries",
    "Health",
    "Entertainment",
    "Other",
)

val COMMON_PAYMENT_METHODS = listOf("Cash", "GCash", "Card")

enum class AppTab(val label: String) {
    LOG("Log"),
    REVIEW("Review"),
    SPENDING("Spending"),
}

data class ExpenseTrackerUiState(
    val selectedTab: AppTab = AppTab.LOG,
    val config: BackendConfig = BackendConfig("", ""),
    val isLoadingPending: Boolean = false,
    val pendingTransactions: List<TransactionDto> = emptyList(),
    val pendingNextCursor: String? = null,
    val busyTransactionIds: Set<Int> = emptySet(),
    val isCreatingTransaction: Boolean = false,
    val selectedMonth: YearMonth = YearMonth.now(),
    val selectedCategoryFilter: String? = null,
    val isLoadingHistory: Boolean = false,
    val summary: SummaryDto? = null,
    val historyTransactions: List<TransactionDto> = emptyList(),
    val historyNextCursor: String? = null,
    val toastMessage: String? = null,
    val errorMessage: String? = null,
)

class ExpenseTrackerViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(
        ExpenseTrackerUiState(config = AppConfig.read()),
    )
    val uiState: StateFlow<ExpenseTrackerUiState> = _uiState.asStateFlow()

    init {
        if (_uiState.value.config.isConfigured) {
            refreshAll()
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        val state = _uiState.value
        if (!state.config.isConfigured) return
        if (tab == AppTab.SPENDING && state.summary == null && !state.isLoadingHistory) {
            refreshHistory()
        } else if (tab == AppTab.REVIEW && state.pendingTransactions.isEmpty() && !state.isLoadingPending) {
            refreshPending()
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun stepMonth(deltaMonths: Long) {
        val currentMonth = YearMonth.now()
        val target = _uiState.value.selectedMonth.plusMonths(deltaMonths)
        val clamped = if (target.isAfter(currentMonth)) currentMonth else target
        if (clamped == _uiState.value.selectedMonth) return
        _uiState.update { it.copy(selectedMonth = clamped, selectedCategoryFilter = null) }
        refreshHistory()
    }

    fun jumpToCurrentMonth() {
        val currentMonth = YearMonth.now()
        if (_uiState.value.selectedMonth == currentMonth) return
        _uiState.update { it.copy(selectedMonth = currentMonth, selectedCategoryFilter = null) }
        refreshHistory()
    }

    fun toggleCategoryFilter(category: String) {
        _uiState.update { state ->
            val next = if (state.selectedCategoryFilter.equals(category, ignoreCase = true)) {
                null
            } else {
                category
            }
            state.copy(selectedCategoryFilter = next)
        }
    }

    fun clearCategoryFilter() {
        _uiState.update { it.copy(selectedCategoryFilter = null) }
    }

    fun refreshAll() {
        refreshPending()
        refreshHistory()
    }

    fun refreshPending() {
        loadPending(cursor = null, append = false)
    }

    fun loadMorePending() {
        val cursor = _uiState.value.pendingNextCursor ?: return
        loadPending(cursor = cursor, append = true)
    }

    private fun loadPending(cursor: String?, append: Boolean) {
        val client = createClientOrNull() ?: return
        _uiState.update { it.copy(isLoadingPending = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    client.listTransactions(
                        status = ReviewStatus.PENDING_REVIEW,
                        limit = 30,
                        cursor = cursor,
                    )
                }
                _uiState.update { state ->
                    state.copy(
                        isLoadingPending = false,
                        pendingTransactions = if (append) state.pendingTransactions + page.data else page.data,
                        pendingNextCursor = page.nextCursor,
                    )
                }
            } catch (e: ApiException) {
                _uiState.update { it.copy(isLoadingPending = false, errorMessage = e.message) }
            } catch (e: IllegalArgumentException) {
                _uiState.update { it.copy(isLoadingPending = false, errorMessage = e.message) }
            }
        }
    }

    fun createManualTransaction(
        amountCentavos: Long,
        merchant: String,
        category: String,
        paymentMethod: String?,
        occurredAtIso: String?,
        onSuccess: () -> Unit,
    ) {
        val client = createClientOrNull() ?: run {
            _uiState.update { it.copy(errorMessage = "Missing BACKEND_URL or API_KEY in android/local.properties") }
            return
        }
        val body = try {
            CreateTransactionRequest(
                amountCentavos = amountCentavos,
                merchant = merchant,
                category = category,
                paymentMethod = paymentMethod,
                occurredAtIso = occurredAtIso,
            )
        } catch (e: IllegalArgumentException) {
            _uiState.update { it.copy(errorMessage = e.message) }
            return
        }

        _uiState.update { it.copy(isCreatingTransaction = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.createTransaction(body)
                }
                _uiState.update {
                    it.copy(
                        isCreatingTransaction = false,
                        toastMessage = "Saved ${formatPhp(amountCentavos)} · ${merchant.trim()}",
                    )
                }
                onSuccess()
                refreshHistory()
            } catch (e: ApiException) {
                _uiState.update { it.copy(isCreatingTransaction = false, errorMessage = e.message) }
            } catch (e: IllegalArgumentException) {
                _uiState.update { it.copy(isCreatingTransaction = false, errorMessage = e.message) }
            }
        }
    }

    fun reviewTransaction(
        id: Int,
        merchant: String? = null,
        category: String? = null,
        reviewStatus: ReviewStatus,
    ) {
        val client = createClientOrNull() ?: run {
            _uiState.update { it.copy(errorMessage = "Missing BACKEND_URL or API_KEY in android/local.properties") }
            return
        }
        val patch = try {
            TransactionPatchRequest(
                merchant = merchant,
                category = category,
                reviewStatus = reviewStatus,
            )
        } catch (e: IllegalArgumentException) {
            _uiState.update { it.copy(errorMessage = e.message) }
            return
        }

        _uiState.update { it.copy(busyTransactionIds = it.busyTransactionIds + id, errorMessage = null) }

        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.patchTransaction(id, patch)
                }
                _uiState.update { state ->
                    state.copy(
                        pendingTransactions = state.pendingTransactions.filterNot { it.id == id },
                        busyTransactionIds = state.busyTransactionIds - id,
                        toastMessage = if (reviewStatus == ReviewStatus.CONFIRMED) "Confirmed" else null,
                    )
                }
                refreshHistory()
            } catch (e: ApiException) {
                _uiState.update { state ->
                    state.copy(
                        busyTransactionIds = state.busyTransactionIds - id,
                        errorMessage = e.message,
                    )
                }
            }
        }
    }

    fun editHistoryTransaction(
        id: Int,
        merchant: String,
        category: String,
    ) {
        val client = createClientOrNull() ?: run {
            _uiState.update { it.copy(errorMessage = "Missing BACKEND_URL or API_KEY in android/local.properties") }
            return
        }
        val patch = try {
            TransactionPatchRequest(merchant = merchant, category = category)
        } catch (e: IllegalArgumentException) {
            _uiState.update { it.copy(errorMessage = e.message) }
            return
        }

        _uiState.update { it.copy(busyTransactionIds = it.busyTransactionIds + id, errorMessage = null) }

        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.patchTransaction(id, patch)
                }
                _uiState.update { state ->
                    state.copy(
                        busyTransactionIds = state.busyTransactionIds - id,
                        toastMessage = "Updated transaction",
                    )
                }
                refreshHistory()
            } catch (e: ApiException) {
                _uiState.update { state ->
                    state.copy(
                        busyTransactionIds = state.busyTransactionIds - id,
                        errorMessage = e.message,
                    )
                }
            }
        }
    }

    fun refreshHistory() {
        val client = createClientOrNull() ?: return
        val range = monthRange(_uiState.value.selectedMonth)
        _uiState.update { it.copy(isLoadingHistory = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                val (summary, page) = withContext(Dispatchers.IO) {
                    val fetchedSummary = client.getSummary(range.fromIso, range.toIso)
                    val fetchedPage = client.listTransactions(
                        fromIso = range.fromIso,
                        toIso = range.toIso,
                        limit = 50,
                    )
                    fetchedSummary to fetchedPage
                }
                _uiState.update { state ->
                    state.copy(
                        isLoadingHistory = false,
                        summary = summary,
                        historyTransactions = page.data,
                        historyNextCursor = page.nextCursor,
                    )
                }
            } catch (e: ApiException) {
                _uiState.update { it.copy(isLoadingHistory = false, errorMessage = e.message) }
            } catch (e: IllegalArgumentException) {
                _uiState.update { it.copy(isLoadingHistory = false, errorMessage = e.message) }
            }
        }
    }

    fun loadMoreHistory() {
        val cursor = _uiState.value.historyNextCursor ?: return
        val client = createClientOrNull() ?: return
        val range = monthRange(_uiState.value.selectedMonth)
        _uiState.update { it.copy(isLoadingHistory = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    client.listTransactions(
                        fromIso = range.fromIso,
                        toIso = range.toIso,
                        limit = 50,
                        cursor = cursor,
                    )
                }
                _uiState.update { state ->
                    state.copy(
                        isLoadingHistory = false,
                        historyTransactions = state.historyTransactions + page.data,
                        historyNextCursor = page.nextCursor,
                    )
                }
            } catch (e: ApiException) {
                _uiState.update { it.copy(isLoadingHistory = false, errorMessage = e.message) }
            } catch (e: IllegalArgumentException) {
                _uiState.update { it.copy(isLoadingHistory = false, errorMessage = e.message) }
            }
        }
    }

    private fun createClientOrNull() = try {
        AppConfig.createApiClient()
    } catch (e: IllegalArgumentException) {
        _uiState.update { it.copy(errorMessage = e.message) }
        null
    }
}
