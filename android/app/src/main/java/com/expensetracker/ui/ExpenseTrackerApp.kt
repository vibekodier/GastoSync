package com.expensetracker.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expensetracker.R
import com.expensetracker.data.ReviewStatus
import com.expensetracker.data.SummaryDto
import com.expensetracker.data.TransactionDto

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseTrackerApp(
    uiState: ExpenseTrackerUiState,
    smsPermissionGranted: Boolean,
    onRequestSmsPermission: () -> Unit,
    onSelectTab: (AppTab) -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onConfirm: (TransactionDto) -> Unit,
    onDismiss: (TransactionDto) -> Unit,
    onEditAndConfirm: (id: Int, merchant: String, category: String) -> Unit,
    onLoadMorePending: () -> Unit,
    onSelectPeriod: (SummaryPeriod) -> Unit,
    onLoadMoreHistory: () -> Unit,
    onAddExpense: (
        amountCentavos: Long,
        merchant: String,
        category: String,
        paymentMethod: String?,
        onSuccess: () -> Unit,
    ) -> Unit,
) {
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    TextButton(onClick = onRefresh) { Text("Refresh") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Text("+", style = MaterialTheme.typography.headlineSmall)
            }
        },
        bottomBar = {
            NavigationBar {
                val pendingCount = uiState.pendingTransactions.size
                val pendingLabel = if (pendingCount > 0) "Pending ($pendingCount)" else "Pending"
                NavigationBarItem(
                    selected = uiState.selectedTab == AppTab.PENDING,
                    onClick = { onSelectTab(AppTab.PENDING) },
                    icon = { Text("●") },
                    label = { Text(pendingLabel) },
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == AppTab.HISTORY,
                    onClick = { onSelectTab(AppTab.HISTORY) },
                    icon = { Text("≡") },
                    label = { Text(AppTab.HISTORY.label) },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!smsPermissionGranted) {
                StatusBanner(
                    text = "SMS auto-capture needs RECEIVE_SMS permission",
                    actionLabel = "Grant",
                    onAction = onRequestSmsPermission,
                )
            }
            if (!uiState.config.isConfigured) {
                StatusBanner(
                    text = "Missing BACKEND_URL or API_KEY in android/local.properties — rebuild APK",
                )
            }
            uiState.errorMessage?.let { message ->
                StatusBanner(
                    text = message,
                    actionLabel = "Dismiss",
                    onAction = onClearError,
                    isError = true,
                )
            }

            when (uiState.selectedTab) {
                AppTab.PENDING -> PendingReviewScreen(
                    transactions = uiState.pendingTransactions,
                    busyIds = uiState.busyTransactionIds,
                    isLoading = uiState.isLoadingPending,
                    hasMore = uiState.pendingNextCursor != null,
                    onConfirm = onConfirm,
                    onDismiss = onDismiss,
                    onEditAndConfirm = onEditAndConfirm,
                    onLoadMore = onLoadMorePending,
                )

                AppTab.HISTORY -> HistorySummaryScreen(
                    selectedPeriod = uiState.selectedPeriod,
                    summary = uiState.summary,
                    transactions = uiState.historyTransactions,
                    isLoading = uiState.isLoadingHistory,
                    hasMore = uiState.historyNextCursor != null,
                    onSelectPeriod = onSelectPeriod,
                    onLoadMore = onLoadMoreHistory,
                )
            }
        }
    }

    if (showAddDialog) {
        AddExpenseDialog(
            isSaving = uiState.isCreatingTransaction,
            onDismiss = { showAddDialog = false },
            onSave = { amountCentavos, merchant, category, paymentMethod ->
                onAddExpense(amountCentavos, merchant, category, paymentMethod) {
                    showAddDialog = false
                }
            },
        )
    }
}

private val COMMON_PAYMENT_METHODS = listOf("Cash", "GCash", "Card")

@Composable
private fun AddExpenseDialog(
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (amountCentavos: Long, merchant: String, category: String, paymentMethod: String?) -> Unit,
) {
    var amountText by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Food") }
    var paymentMethod by remember { mutableStateOf("Cash") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("Add Expense") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (₱)") },
                    placeholder = { Text("250.00") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("Merchant") },
                    placeholder = { Text("Jollibee, Jeepney, etc.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (preset in COMMON_CATEGORIES) {
                        FilterChip(
                            selected = category.trim().equals(preset, ignoreCase = true),
                            onClick = { category = preset },
                            label = { Text(preset) },
                        )
                    }
                }
                OutlinedTextField(
                    value = paymentMethod,
                    onValueChange = { paymentMethod = it },
                    label = { Text("Payment Method") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (method in COMMON_PAYMENT_METHODS) {
                        FilterChip(
                            selected = paymentMethod.trim().equals(method, ignoreCase = true),
                            onClick = { paymentMethod = method },
                            label = { Text(method) },
                        )
                    }
                }
                validationError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving,
                onClick = {
                    val centavos = parsePhpToCentavos(amountText)
                    val m = merchant.trim()
                    val c = category.trim()
                    val pm = paymentMethod.trim().ifEmpty { null }
                    when {
                        centavos == null -> validationError = "Enter a valid positive amount (e.g. 250.50)"
                        m.isEmpty() || c.isEmpty() -> validationError = "Merchant and category cannot be blank"
                        else -> {
                            validationError = null
                            onSave(centavos, m, c, pm)
                        }
                    }
                },
            ) {
                Text(if (isSaving) "Saving..." else "Save")
            }
        },
        dismissButton = {
            TextButton(enabled = !isSaving, onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun StatusBanner(
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    isError: Boolean = false,
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun PendingReviewScreen(
    transactions: List<TransactionDto>,
    busyIds: Set<Int>,
    isLoading: Boolean,
    hasMore: Boolean,
    onConfirm: (TransactionDto) -> Unit,
    onDismiss: (TransactionDto) -> Unit,
    onEditAndConfirm: (id: Int, merchant: String, category: String) -> Unit,
    onLoadMore: () -> Unit,
) {
    var editingTx by remember { mutableStateOf<TransactionDto?>(null) }

    when {
        isLoading && transactions.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        transactions.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = "No transactions waiting for review.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(transactions, key = { it.id }) { tx ->
                    PendingTransactionCard(
                        tx = tx,
                        isBusy = tx.id in busyIds,
                        onConfirm = { onConfirm(tx) },
                        onEdit = { editingTx = tx },
                        onDismiss = { onDismiss(tx) },
                    )
                }
                if (hasMore) {
                    item {
                        OutlinedButton(
                            onClick = onLoadMore,
                            enabled = !isLoading,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(if (isLoading) "Loading..." else "Load more")
                        }
                    }
                }
            }
        }
    }

    editingTx?.let { tx ->
        EditTransactionDialog(
            tx = tx,
            onDismiss = { editingTx = null },
            onSaveAndConfirm = { merchant, category ->
                editingTx = null
                onEditAndConfirm(tx.id, merchant, category)
            },
        )
    }
}

@Composable
private fun PendingTransactionCard(
    tx: TransactionDto,
    isBusy: Boolean,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = tx.merchant,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = formatPhp(tx.amountCentavos),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            val meta = buildList {
                add(tx.category)
                tx.paymentMethod?.let { add(it) }
                add(formatShortDate(tx.occurredAt))
            }.joinToString(" · ")

            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (tx.items.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                for (item in tx.items) {
                    Text(
                        text = "${item.quantity}x ${item.name} — ${formatPhp(item.priceCentavos)}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onConfirm, enabled = !isBusy) {
                    Text("Confirm")
                }
                OutlinedButton(onClick = onEdit, enabled = !isBusy) {
                    Text("Edit")
                }
                TextButton(onClick = onDismiss, enabled = !isBusy) {
                    Text("Dismiss")
                }
            }
        }
    }
}

@Composable
private fun EditTransactionDialog(
    tx: TransactionDto,
    onDismiss: () -> Unit,
    onSaveAndConfirm: (merchant: String, category: String) -> Unit,
) {
    var merchant by remember(tx.id) { mutableStateOf(tx.merchant) }
    var category by remember(tx.id) { mutableStateOf(tx.category) }
    var validationError by remember(tx.id) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Transaction") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = formatPhp(tx.amountCentavos),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("Merchant") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (preset in COMMON_CATEGORIES) {
                        FilterChip(
                            selected = category.trim().equals(preset, ignoreCase = true),
                            onClick = { category = preset },
                            label = { Text(preset) },
                        )
                    }
                }
                validationError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val m = merchant.trim()
                    val c = category.trim()
                    if (m.isEmpty() || c.isEmpty()) {
                        validationError = "Merchant and category cannot be blank"
                    } else {
                        onSaveAndConfirm(m, c)
                    }
                },
            ) {
                Text("Save & Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun HistorySummaryScreen(
    selectedPeriod: SummaryPeriod,
    summary: SummaryDto?,
    transactions: List<TransactionDto>,
    isLoading: Boolean,
    hasMore: Boolean,
    onSelectPeriod: (SummaryPeriod) -> Unit,
    onLoadMore: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (period in SummaryPeriod.entries) {
                    FilterChip(
                        selected = period == selectedPeriod,
                        onClick = { onSelectPeriod(period) },
                        label = { Text(period.label) },
                    )
                }
            }
        }

        if (summary != null) {
            item {
                SummaryCard(summary)
            }
        }

        if (isLoading && summary == null && transactions.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (!isLoading && transactions.isEmpty()) {
            item {
                Text(
                    text = "No transactions for ${selectedPeriod.label.lowercase()}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
        }

        items(transactions, key = { it.id }) { tx ->
            HistoryTransactionCard(tx)
        }

        if (hasMore) {
            item {
                OutlinedButton(
                    onClick = onLoadMore,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (isLoading) "Loading..." else "Load more")
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(summary: SummaryDto) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Total Spent",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatPhp(summary.totalCentavos),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${summary.count} expenses · ${summary.pendingReviewCount} pending",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (summary.byCategory.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                for (entry in summary.byCategory) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${entry.category} (${entry.count})",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = formatPhp(entry.totalCentavos),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTransactionCard(tx: TransactionDto) {
    val statusLabel = when (tx.reviewStatus) {
        ReviewStatus.CONFIRMED -> "Confirmed"
        ReviewStatus.PENDING_REVIEW -> "Pending"
        ReviewStatus.DISMISSED -> "Dismissed"
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tx.merchant,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = formatPhp(tx.amountCentavos),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }

            val meta = buildList {
                add(tx.category)
                add(statusLabel)
                tx.paymentMethod?.let { add(it) }
                add(formatShortDate(tx.occurredAt))
            }.joinToString(" · ")

            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (tx.items.isNotEmpty()) {
                for (item in tx.items) {
                    Text(
                        text = "${item.quantity}x ${item.name} — ${formatPhp(item.priceCentavos)}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
