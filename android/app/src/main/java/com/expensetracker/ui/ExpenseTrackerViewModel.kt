package com.expensetracker.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expensetracker.data.ApiException
import com.expensetracker.data.AppConfig
import com.expensetracker.data.BackendConfig
import com.expensetracker.data.CreateTransactionRequest
import com.expensetracker.data.EmailBackfillConfig
import com.expensetracker.data.ReviewStatus
import com.expensetracker.data.SummaryDto
import com.expensetracker.data.TransactionDto
import com.expensetracker.data.TransactionPatchRequest
import com.expensetracker.sms.SmsBackfillScanner
import com.expensetracker.sms.SmsScanSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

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

enum class BackfillSource(val label: String) {
    SMS("GCash SMS"),
    GMAIL("Gmail"),
}

data class SmsScanUiState(
    val isScanning: Boolean = false,
    val rangeLabel: String? = null,
    val current: Int = 0,
    val total: Int = 0,
    val summary: SmsScanSummary? = null,
    val errorMessage: String? = null,
)

data class ExpenseTrackerUiState(
    val selectedTab: AppTab = AppTab.LOG,
    val config: BackendConfig = BackendConfig("", ""),
    val emailBackfillConfig: EmailBackfillConfig = EmailBackfillConfig("", ""),
    val isLoadingPending: Boolean = false,
    val pendingTransactions: List<TransactionDto> = emptyList(),
    val pendingNextCursor: String? = null,
    val busyTransactionIds: Set<Int> = emptySet(),
    val isConfirmingAll: Boolean = false,
    val isCreatingTransaction: Boolean = false,
    val selectedMonth: YearMonth = YearMonth.now(),
    val selectedCategoryFilter: String? = null,
    val isLoadingHistory: Boolean = false,
    val summary: SummaryDto? = null,
    val historyTransactions: List<TransactionDto> = emptyList(),
    val historyNextCursor: String? = null,
    val smsScan: SmsScanUiState = SmsScanUiState(),
    val emailScan: SmsScanUiState = SmsScanUiState(),
    val lastGmailScanAtEpochMs: Long? = null,
    val toastMessage: String? = null,
    val errorMessage: String? = null,
)

class ExpenseTrackerViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(
        ExpenseTrackerUiState(
            config = AppConfig.read(),
            emailBackfillConfig = AppConfig.readEmailBackfill(),
        ),
    )
    val uiState: StateFlow<ExpenseTrackerUiState> = _uiState.asStateFlow()
    private var smsScanJob: Job? = null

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

    fun confirmAllPending(categoryOverrides: Map<Int, String> = emptyMap()) {
        val state = _uiState.value
        if (state.isConfirmingAll || state.pendingTransactions.isEmpty()) return
        val client = createClientOrNull() ?: run {
            _uiState.update { it.copy(errorMessage = "Missing BACKEND_URL or API_KEY in android/local.properties") }
            return
        }

        val snapshot = state.pendingTransactions
        val snapshotIds = snapshot.map { it.id }.toSet()
        _uiState.update {
            it.copy(
                isConfirmingAll = true,
                busyTransactionIds = it.busyTransactionIds + snapshotIds,
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            val confirmedIds = mutableSetOf<Int>()
            var firstError: String? = null

            withContext(Dispatchers.IO) {
                for (tx in snapshot) {
                    try {
                        val patch = TransactionPatchRequest(
                            category = categoryOverrides[tx.id],
                            reviewStatus = ReviewStatus.CONFIRMED,
                        )
                        client.patchTransaction(tx.id, patch)
                        confirmedIds.add(tx.id)
                    } catch (e: ApiException) {
                        if (firstError == null) firstError = e.message
                    } catch (e: IllegalArgumentException) {
                        if (firstError == null) firstError = e.message
                    }
                }
            }

            _uiState.update { current ->
                current.copy(
                    isConfirmingAll = false,
                    pendingTransactions = current.pendingTransactions.filterNot { it.id in confirmedIds },
                    busyTransactionIds = current.busyTransactionIds - snapshotIds,
                    toastMessage = if (confirmedIds.isNotEmpty()) {
                        val count = confirmedIds.size
                        "Confirmed $count expense${if (count == 1) "" else "s"}"
                    } else {
                        current.toastMessage
                    },
                    errorMessage = firstError,
                )
            }
            refreshAll()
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

    fun deleteTransaction(id: Int) {
        val client = createClientOrNull() ?: run {
            _uiState.update { it.copy(errorMessage = "Missing BACKEND_URL or API_KEY in android/local.properties") }
            return
        }

        _uiState.update { it.copy(busyTransactionIds = it.busyTransactionIds + id, errorMessage = null) }

        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.deleteTransaction(id)
                }
                _uiState.update { state ->
                    state.copy(
                        pendingTransactions = state.pendingTransactions.filterNot { it.id == id },
                        historyTransactions = state.historyTransactions.filterNot { it.id == id },
                        busyTransactionIds = state.busyTransactionIds - id,
                        toastMessage = "Deleted transaction",
                    )
                }
                refreshAll()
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

    fun startSmsScan(startDate: LocalDate, endDateInclusive: LocalDate) {
        if (_uiState.value.smsScan.isScanning) return

        val client = createClientOrNull() ?: run {
            _uiState.update {
                it.copy(
                    smsScan = SmsScanUiState(
                        errorMessage = "Missing BACKEND_URL or API_KEY in android/local.properties",
                    ),
                )
            }
            return
        }

        val range = try {
            SmsBackfillScanner.toMillisRange(startDate, endDateInclusive)
        } catch (e: IllegalArgumentException) {
            _uiState.update { it.copy(smsScan = SmsScanUiState(errorMessage = e.message)) }
            return
        }

        val label = formatScanRangeLabel(startDate, endDateInclusive)

        _uiState.update {
            it.copy(
                smsScan = SmsScanUiState(
                    isScanning = true,
                    rangeLabel = label,
                ),
            )
        }

        smsScanJob = viewModelScope.launch {
            var latestSummary: SmsScanSummary? = null
            try {
                val candidates = withContext(Dispatchers.IO) {
                    SmsBackfillScanner.queryMatchingSms(
                        contentResolver = getApplication<Application>().contentResolver,
                        fromMillis = range.fromMillis,
                        toMillis = range.toMillis,
                    )
                }

                if (candidates.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            smsScan = SmsScanUiState(
                                isScanning = false,
                                rangeLabel = label,
                                summary = SmsScanSummary(totalMatched = 0),
                            ),
                        )
                    }
                    return@launch
                }

                latestSummary = SmsScanSummary(totalMatched = candidates.size)
                _uiState.update {
                    it.copy(
                        smsScan = it.smsScan.copy(
                            current = 0,
                            total = candidates.size,
                            summary = latestSummary,
                        ),
                    )
                }

                val finalSummary = SmsBackfillScanner.runBackfill(
                    candidates = candidates,
                    onProgress = { progress ->
                        latestSummary = progress.summary
                        _uiState.update {
                            it.copy(
                                smsScan = it.smsScan.copy(
                                    current = progress.current,
                                    total = progress.total,
                                    summary = progress.summary,
                                ),
                            )
                        }
                    },
                    upload = { rawSms, receivedAtIso, idempotencyKey ->
                        withContext(Dispatchers.IO) {
                            val res = client.ingestSms(rawSms, receivedAtIso, idempotencyKey)
                            res.outcome to res.reason
                        }
                    },
                )
                latestSummary = finalSummary
                _uiState.update {
                    it.copy(
                        smsScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = label,
                            current = finalSummary.totalMatched,
                            total = finalSummary.totalMatched,
                            summary = finalSummary,
                        ),
                    )
                }
                if (finalSummary.added > 0 || finalSummary.matched > 0) {
                    refreshAll()
                }
            } catch (_: CancellationException) {
                val partial = latestSummary?.copy(cancelled = true)
                _uiState.update {
                    it.copy(
                        smsScan = it.smsScan.copy(
                            isScanning = false,
                            summary = partial,
                        ),
                    )
                }
                if (partial != null && (partial.added > 0 || partial.matched > 0)) {
                    refreshAll()
                }
            } catch (_: SecurityException) {
                _uiState.update {
                    it.copy(
                        smsScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = label,
                            errorMessage = "READ_SMS permission is required to scan past SMS.",
                        ),
                    )
                }
            } catch (e: IllegalArgumentException) {
                _uiState.update {
                    it.copy(
                        smsScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = label,
                            errorMessage = e.message,
                        ),
                    )
                }
            }
        }
    }

    fun cancelSmsScan() {
        smsScanJob?.cancel()
    }

    fun clearSmsScanResult() {
        if (_uiState.value.smsScan.isScanning) return
        _uiState.update { it.copy(smsScan = SmsScanUiState()) }
    }

    fun startEmailScan(startDate: LocalDate, endDateInclusive: LocalDate) {
        if (_uiState.value.emailScan.isScanning) return

        val client = try {
            AppConfig.createEmailBackfillClient()
        } catch (e: IllegalArgumentException) {
            _uiState.update { it.copy(emailScan = SmsScanUiState(errorMessage = e.message)) }
            return
        } ?: run {
            _uiState.update {
                it.copy(
                    emailScan = SmsScanUiState(
                        errorMessage = "Missing EMAIL_BACKFILL_URL or EMAIL_BACKFILL_SECRET in android/local.properties",
                    ),
                )
            }
            return
        }

        try {
            SmsBackfillScanner.validateDateRange(startDate, endDateInclusive)
        } catch (e: IllegalArgumentException) {
            _uiState.update { it.copy(emailScan = SmsScanUiState(errorMessage = e.message)) }
            return
        }

        val label = formatScanRangeLabel(startDate, endDateInclusive)
        _uiState.update {
            it.copy(
                emailScan = SmsScanUiState(
                    isScanning = true,
                    rangeLabel = label,
                ),
            )
        }

        viewModelScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    client.backfill(startDate, endDateInclusive)
                }
                if (!response.ok) {
                    _uiState.update {
                        it.copy(
                            emailScan = SmsScanUiState(
                                isScanning = false,
                                rangeLabel = label,
                                errorMessage = response.error ?: "Gmail backfill failed.",
                            ),
                        )
                    }
                    return@launch
                }

                val summary = response.toScanSummary()
                val nowMs = System.currentTimeMillis()
                _uiState.update {
                    it.copy(
                        emailScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = label,
                            current = summary.totalMatched,
                            total = summary.totalMatched,
                            summary = summary,
                        ),
                        lastGmailScanAtEpochMs = nowMs,
                    )
                }
                if (summary.added > 0 || summary.matched > 0) {
                    refreshAll()
                }
            } catch (e: ApiException) {
                _uiState.update {
                    it.copy(
                        emailScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = label,
                            errorMessage = e.message,
                        ),
                    )
                }
            } catch (e: IllegalArgumentException) {
                _uiState.update {
                    it.copy(
                        emailScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = label,
                            errorMessage = e.message,
                        ),
                    )
                }
            }
        }
    }

    fun scanGmailNow() {
        if (_uiState.value.emailScan.isScanning) return

        val client = try {
            AppConfig.createEmailBackfillClient()
        } catch (e: IllegalArgumentException) {
            _uiState.update { it.copy(errorMessage = e.message) }
            return
        } ?: run {
            _uiState.update {
                it.copy(
                    errorMessage = "Missing EMAIL_BACKFILL_URL or EMAIL_BACKFILL_SECRET in android/local.properties",
                )
            }
            return
        }

        val today = LocalDate.now()
        val startDate = today.minusDays(1)
        _uiState.update {
            it.copy(
                emailScan = SmsScanUiState(
                    isScanning = true,
                    rangeLabel = "Last 2 days",
                ),
                errorMessage = null,
            )
        }

        viewModelScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    client.backfill(startDate, today)
                }
                if (!response.ok) {
                    val err = response.error ?: "Gmail scan failed."
                    _uiState.update {
                        it.copy(
                            emailScan = SmsScanUiState(
                                isScanning = false,
                                rangeLabel = "Last 2 days",
                                errorMessage = err,
                            ),
                            errorMessage = err,
                        )
                    }
                    return@launch
                }

                val summary = response.toScanSummary()
                val nowMs = System.currentTimeMillis()
                val toast = if (summary.added > 0 || summary.matched > 0) {
                    "Gmail: +${summary.added} added" +
                        (if (summary.matched > 0) ", ${summary.matched} matched" else "")
                } else {
                    "Gmail: all caught up"
                }
                _uiState.update {
                    it.copy(
                        emailScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = "Last 2 days",
                            current = summary.totalMatched,
                            total = summary.totalMatched,
                            summary = summary,
                        ),
                        lastGmailScanAtEpochMs = nowMs,
                        toastMessage = toast,
                    )
                }
                refreshAll()
            } catch (e: ApiException) {
                _uiState.update {
                    it.copy(
                        emailScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = "Last 2 days",
                            errorMessage = e.message,
                        ),
                        errorMessage = e.message,
                    )
                }
            } catch (e: IllegalArgumentException) {
                _uiState.update {
                    it.copy(
                        emailScan = SmsScanUiState(
                            isScanning = false,
                            rangeLabel = "Last 2 days",
                            errorMessage = e.message,
                        ),
                        errorMessage = e.message,
                    )
                }
            }
        }
    }

    fun clearEmailScanResult() {
        if (_uiState.value.emailScan.isScanning) return
        _uiState.update { it.copy(emailScan = SmsScanUiState()) }
    }

    private fun formatScanRangeLabel(startDate: LocalDate, endDateInclusive: LocalDate): String {
        val fmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
        return if (startDate == endDateInclusive) {
            fmt.format(startDate)
        } else {
            "${fmt.format(startDate)} – ${fmt.format(endDateInclusive)}"
        }
    }

    private fun createClientOrNull() = try {
        AppConfig.createApiClient()
    } catch (e: IllegalArgumentException) {
        _uiState.update { it.copy(errorMessage = e.message) }
        null
    }
}
