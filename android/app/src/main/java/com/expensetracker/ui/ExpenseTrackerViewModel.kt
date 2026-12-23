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

val COMMON_CATEGORIES = listOf(
    "Food",
    "Shopping",
    "Transport",
    "Bills",
    "Groceries",
    "Health",
    "Entertainment",
    "Uncategorized",
)

enum class AppTab(val label: String) {
    PENDING("Pending"),
    HISTORY("History"),
}

data class ExpenseTrackerUiState(
    val selectedTab: AppTab = AppTab.PENDING,
    val config: BackendConfig = BackendConfig("", ""),
    val isLoadingPending: Boolean = false,
    val pendingTransactions: List<TransactionDto> = emptyList(),
    val pendingNextCursor: String? = null,
    val busyTransactionIds: Set<Int> = emptySet(),
    val isCreatingTransaction: Boolean = false,
    val selectedPeriod: SummaryPeriod = SummaryPeriod.THIS_MONTH,
    val isLoadingHistory: Boolean = false,
    val summary: SummaryDto? = null,
    val historyTransactions: List<TransactionDto> = emptyList(),
    val historyNextCursor: String? = null,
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
        if (tab == AppTab.HISTORY && state.summary == null && !state.isLoadingHistory && state.config.isConfigured) {
            refreshHistory()
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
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
                _uiState.update { it.copy(isCreatingTransaction = false) }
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

    fun selectPeriod(period: SummaryPeriod) {
        if (_uiState.value.selectedPeriod == period) return
        _uiState.update { it.copy(selectedPeriod = period) }
        refreshHistory()
    }

    fun refreshHistory() {
        val client = createClientOrNull() ?: return
        val range = monthRange(_uiState.value.selectedPeriod)
        _uiState.update { it.copy(isLoadingHistory = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                val (summary, page) = withContext(Dispatchers.IO) {
                    val fetchedSummary = client.getSummary(range.fromIso, range.toIso)
                    val fetchedPage = client.listTransactions(
                        fromIso = range.fromIso,
                        toIso = range.toIso,
                        limit = 30,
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
        val range = monthRange(_uiState.value.selectedPeriod)
        _uiState.update { it.copy(isLoadingHistory = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    client.listTransactions(
                        fromIso = range.fromIso,
                        toIso = range.toIso,
                        limit = 30,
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
