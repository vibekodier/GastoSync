package com.expensetracker.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.ApiException
import com.expensetracker.data.AppConfig
import com.expensetracker.data.BackendConfig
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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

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
    val showSettings: Boolean = false,
    val isLoadingPending: Boolean = false,
    val pendingTransactions: List<TransactionDto> = emptyList(),
    val pendingNextCursor: String? = null,
    val busyTransactionIds: Set<Int> = emptySet(),
    val selectedPeriod: SummaryPeriod = SummaryPeriod.THIS_MONTH,
    val isLoadingHistory: Boolean = false,
    val summary: SummaryDto? = null,
    val historyTransactions: List<TransactionDto> = emptyList(),
    val historyNextCursor: String? = null,
    val errorMessage: String? = null,
)

class ExpenseTrackerViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(
        ExpenseTrackerUiState(config = AppConfig.read(application)),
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

    fun openSettings() {
        _uiState.update { it.copy(showSettings = true) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(showSettings = false) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun saveConfig(backendUrl: String, apiKey: String): String? {
        val trimmedUrl = backendUrl.trim().trimEnd('/')
        if (trimmedUrl.isNotEmpty() && !trimmedUrl.startsWith("https://")) {
            return "Backend URL must start with https://"
        }

        val previousHost = _uiState.value.config.backendUrl.toHttpUrlOrNull()?.host
        val newHost = trimmedUrl.toHttpUrlOrNull()?.host
        val trimmedKey = apiKey.trim()
        if (
            previousHost != null &&
            newHost != null &&
            !previousHost.equals(newHost, ignoreCase = true) &&
            trimmedKey.isNotEmpty() &&
            trimmedKey == _uiState.value.config.apiKey
        ) {
            return "Backend host changed — re-enter your API key for the new host"
        }

        val app = getApplication<Application>()
        AppConfig.save(app, trimmedUrl, trimmedKey)
        val updated = AppConfig.read(app)
        _uiState.update {
            it.copy(
                config = updated,
                showSettings = false,
                errorMessage = null,
            )
        }
        if (updated.isConfigured) {
            refreshAll()
        }
        return null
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

    fun reviewTransaction(
        id: Int,
        merchant: String? = null,
        category: String? = null,
        reviewStatus: ReviewStatus,
    ) {
        val client = createClientOrNull() ?: run {
            _uiState.update { it.copy(errorMessage = "Configure Backend URL and API Key first") }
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
        AppConfig.createApiClient(getApplication())
    } catch (e: IllegalArgumentException) {
        _uiState.update { it.copy(errorMessage = e.message) }
        null
    }
}
