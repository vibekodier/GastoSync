package com.expensetracker.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.expensetracker.data.SummaryDto
import com.expensetracker.data.TransactionDto
import com.expensetracker.sms.SmsBackfillScanner
import com.expensetracker.sms.SmsScanPreset
import com.expensetracker.sms.SmsScanSummary
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseTrackerApp(
    uiState: ExpenseTrackerUiState,
    smsPermissionGranted: Boolean,
    readSmsPermissionGranted: Boolean,
    onRequestSmsPermission: () -> Unit,
    onRequestReadSmsPermission: () -> Unit,
    onStartSmsScan: (startDate: LocalDate, endDateInclusive: LocalDate) -> Unit,
    onCancelSmsScan: () -> Unit,
    onClearSmsScanResult: () -> Unit,
    onStartEmailScan: (startDate: LocalDate, endDateInclusive: LocalDate) -> Unit,
    onScanGmailNow: () -> Unit,
    onClearEmailScanResult: () -> Unit,
    onSelectTab: (AppTab) -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onClearToast: () -> Unit,
    onConfirmWithCategory: (TransactionDto, String?) -> Unit,
    onConfirmAll: (Map<Int, String>) -> Unit,
    onDismiss: (TransactionDto) -> Unit,
    onEditAndConfirm: (id: Int, merchant: String, category: String) -> Unit,
    onEditHistory: (id: Int, merchant: String, category: String) -> Unit,
    onDeleteTransaction: (Int) -> Unit,
    onLoadMorePending: () -> Unit,
    onStepMonth: (Long) -> Unit,
    onSelectMonth: (YearMonth) -> Unit,
    onJumpToCurrentMonth: () -> Unit,
    onToggleCategoryFilter: (String) -> Unit,
    onClearCategoryFilter: () -> Unit,
    onLoadMoreHistory: () -> Unit,
    onAddExpense: (
        amountCentavos: Long,
        merchant: String,
        category: String,
        paymentMethod: String?,
        occurredAtIso: String?,
        onSuccess: () -> Unit,
    ) -> Unit,
) {
    var showLiveSheet by remember { mutableStateOf(false) }
    var showScanSmsSheet by remember { mutableStateOf(false) }
    var showSpendingSearch by remember { mutableStateOf(false) }
    var spendingSearchQuery by remember { mutableStateOf("") }

    LaunchedEffect(uiState.toastMessage) {
        if (uiState.toastMessage != null) {
            delay(3200)
            onClearToast()
        }
    }

    val headerTitle = when (uiState.selectedTab) {
        AppTab.LOG -> "Log"
        AppTab.REVIEW -> "Review"
        AppTab.SPENDING -> "Spending"
    }
    val headerSubtitle = when (uiState.selectedTab) {
        AppTab.LOG -> "Quick manual expense entry"
        AppTab.REVIEW -> "Auto-captured from SMS & Gmail"
        AppTab.SPENDING -> "${formatMonthTitle(uiState.selectedMonth)} · Confirmed"
    }

    val isLiveHealthy = smsPermissionGranted && uiState.config.isConfigured
    val isScanningAny = uiState.smsScan.isScanning || uiState.emailScan.isScanning

    Scaffold(
        containerColor = PaperBg,
        topBar = {
            if (uiState.selectedTab == AppTab.SPENDING) {
                SpendingHeader(
                    selectedMonth = uiState.selectedMonth,
                    searchActive = showSpendingSearch,
                    onStepMonth = onStepMonth,
                    onSelectMonth = onSelectMonth,
                    onToggleSearch = {
                        showSpendingSearch = !showSpendingSearch
                        if (!showSpendingSearch) spendingSearchQuery = ""
                    },
                )
            } else {
                WarmPaperHeader(
                    title = headerTitle,
                    subtitle = headerSubtitle,
                    showLivePill = uiState.selectedTab == AppTab.REVIEW,
                    isLiveHealthy = isLiveHealthy,
                    onRefresh = onRefresh,
                    onLiveClick = { showLiveSheet = true },
                )
            }
        },
        bottomBar = {
            WarmPaperBottomBar(
                selectedTab = uiState.selectedTab,
                pendingCount = uiState.pendingTransactions.size,
                onSelectTab = onSelectTab,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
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
                    AppTab.LOG -> LogScreen(
                        isSaving = uiState.isCreatingTransaction,
                        onSave = onAddExpense,
                    )

                    AppTab.REVIEW -> ReviewScreen(
                        transactions = uiState.pendingTransactions,
                        busyIds = uiState.busyTransactionIds,
                        isConfirmingAll = uiState.isConfirmingAll,
                        isLoading = uiState.isLoadingPending,
                        hasMore = uiState.pendingNextCursor != null,
                        smsHealthy = smsPermissionGranted && uiState.config.isConfigured,
                        gmailConfigured = uiState.emailBackfillConfig.isConfigured,
                        isScanningGmail = uiState.emailScan.isScanning,
                        lastGmailScanAtEpochMs = uiState.lastGmailScanAtEpochMs,
                        onRefresh = onRefresh,
                        onOpenScanPast = { showScanSmsSheet = true },
                        onScanGmailNow = onScanGmailNow,
                        onConfirmWithCategory = onConfirmWithCategory,
                        onConfirmAll = onConfirmAll,
                        onDismiss = onDismiss,
                        onEditAndConfirm = onEditAndConfirm,
                        onDeleteTransaction = onDeleteTransaction,
                        onLoadMore = onLoadMorePending,
                    )

                    AppTab.SPENDING -> SpendingScreen(
                        selectedMonth = uiState.selectedMonth,
                        selectedCategoryFilter = uiState.selectedCategoryFilter,
                        searchQuery = spendingSearchQuery,
                        showSearch = showSpendingSearch,
                        onSearchQueryChange = { spendingSearchQuery = it },
                        onClearSearch = {
                            spendingSearchQuery = ""
                            showSpendingSearch = false
                        },
                        summary = uiState.summary,
                        transactions = uiState.historyTransactions,
                        isLoading = uiState.isLoadingHistory,
                        hasMore = uiState.historyNextCursor != null,
                        onRefresh = onRefresh,
                        onToggleCategoryFilter = onToggleCategoryFilter,
                        onClearCategoryFilter = onClearCategoryFilter,
                        onEditTransaction = onEditHistory,
                        onDeleteTransaction = onDeleteTransaction,
                        onLoadMore = onLoadMoreHistory,
                    )
                }
            }

            uiState.toastMessage?.let { msg ->
                ToastBanner(
                    message = msg,
                    showViewAction = uiState.selectedTab == AppTab.LOG,
                    onView = {
                        onClearToast()
                        onJumpToCurrentMonth()
                        onSelectTab(AppTab.SPENDING)
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }

    if (showLiveSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLiveSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = PaperBg,
        ) {
            LiveStatusSheet(
                smsPermissionGranted = smsPermissionGranted,
                readSmsPermissionGranted = readSmsPermissionGranted,
                isConfigured = uiState.config.isConfigured,
                isScanning = isScanningAny,
                onRequestSmsPermission = {
                    showLiveSheet = false
                    onRequestSmsPermission()
                },
                onOpenScanPast = {
                    showLiveSheet = false
                    showScanSmsSheet = true
                },
                onDismiss = { showLiveSheet = false },
            )
        }
    }

    if (showScanSmsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showScanSmsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = PaperBg,
        ) {
            ScanPastSheet(
                smsScanState = uiState.smsScan,
                emailScanState = uiState.emailScan,
                readSmsPermissionGranted = readSmsPermissionGranted,
                isBackendConfigured = uiState.config.isConfigured,
                isEmailBackfillConfigured = uiState.emailBackfillConfig.isConfigured,
                onRequestReadSmsPermission = onRequestReadSmsPermission,
                onStartSmsScan = onStartSmsScan,
                onCancelSmsScan = onCancelSmsScan,
                onClearSmsResult = onClearSmsScanResult,
                onStartEmailScan = onStartEmailScan,
                onClearEmailResult = onClearEmailScanResult,
                onDismiss = { showScanSmsSheet = false },
            )
        }
    }
}

@Composable
private fun WarmPaperHeader(
    title: String,
    subtitle: String,
    showLivePill: Boolean,
    isLiveHealthy: Boolean,
    onRefresh: () -> Unit,
    onLiveClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PaperBg)
            .statusBarsPadding()
            .padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = PaperInk,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = PaperMuted,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Refresh,
                    contentDescription = "Refresh",
                    tint = PaperMuted,
                    modifier = Modifier.size(18.dp),
                )
            }

            if (showLivePill) {
                Surface(
                    onClick = onLiveClick,
                    shape = CircleShape,
                    color = PaperSurface,
                    shadowElevation = 2.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (isLiveHealthy) LiveGreen else AmberWarn),
                        )
                        Text(
                            text = if (isLiveHealthy) "Live" else "Check",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = PaperInk,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpendingHeader(
    selectedMonth: YearMonth,
    searchActive: Boolean,
    onStepMonth: (Long) -> Unit,
    onSelectMonth: (YearMonth) -> Unit,
    onToggleSearch: () -> Unit,
) {
    val today = remember { LocalDate.now() }
    val todayUtcMillis = remember(today) { today.toUtcPickerMillis() }
    val currentMonth = YearMonth.from(today)
    val atCurrentMonth = selectedMonth >= currentMonth
    var showMonthPicker by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PaperBg)
            .statusBarsPadding()
            .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Spending",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = PaperInk,
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = PaperSurface,
                shadowElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { onStepMonth(-1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = AppIcons.ChevronLeft,
                            contentDescription = "Previous month",
                            tint = PaperInk,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = formatCompactMonth(selectedMonth),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = PaperInk,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showMonthPicker = true }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !atCurrentMonth) { onStepMonth(1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = AppIcons.ChevronRight,
                            contentDescription = "Next month",
                            tint = if (atCurrentMonth) PaperDisabled else PaperInk,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            IconButton(
                onClick = onToggleSearch,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Search,
                    contentDescription = "Search expenses",
                    tint = if (searchActive) Terracotta else PaperInk,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }

    if (showMonthPicker) {
        val initialDate = if (selectedMonth == currentMonth) today else selectedMonth.atDay(1)
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialDate.toUtcPickerMillis(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayUtcMillis
                override fun isSelectableYear(year: Int): Boolean = year <= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { showMonthPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val picked = millis.toUtcLocalDate()
                            val clamped = if (picked.isAfter(today)) today else picked
                            onSelectMonth(YearMonth.from(clamped))
                        }
                        showMonthPicker = false
                    },
                ) {
                    Text("OK", color = Terracotta, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showMonthPicker = false }) {
                    Text("Cancel", color = PaperMuted)
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun WarmPaperBottomBar(
    selectedTab: AppTab,
    pendingCount: Int,
    onSelectTab: (AppTab) -> Unit,
) {
    Surface(color = PaperBg) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = PaperBorder, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BottomNavTab(
                    label = AppTab.LOG.label,
                    icon = AppIcons.Plus,
                    selected = selectedTab == AppTab.LOG,
                    badgeCount = 0,
                    onClick = { onSelectTab(AppTab.LOG) },
                    modifier = Modifier.weight(1f),
                )
                BottomNavTab(
                    label = AppTab.REVIEW.label,
                    icon = AppIcons.Inbox,
                    selected = selectedTab == AppTab.REVIEW,
                    badgeCount = pendingCount,
                    onClick = { onSelectTab(AppTab.REVIEW) },
                    modifier = Modifier.weight(1f),
                )
                BottomNavTab(
                    label = AppTab.SPENDING.label,
                    icon = AppIcons.PieChart,
                    selected = selectedTab == AppTab.SPENDING,
                    badgeCount = 0,
                    onClick = { onSelectTab(AppTab.SPENDING) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun BottomNavTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (selected) TerracottaSoft else Color.Transparent
    val contentColor = if (selected) Terracotta else PaperMuted

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(21.dp),
            )
            if (badgeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 10.dp, y = (-5).dp)
                        .height(17.dp)
                        .background(Terracotta, CircleShape)
                        .padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        style = TabularStyle,
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
        )
    }
}

@Composable
private fun ToastBanner(
    message: String,
    showViewAction: Boolean,
    onView: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = PaperInk,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = message,
                color = PaperBg,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showViewAction) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "View",
                    color = TerracottaLight,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable(onClick = onView),
                )
            }
        }
    }
}

@Composable
private fun StatusBanner(
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    isError: Boolean = false,
) {
    val containerColor = if (isError) DangerSoft else TerracottaSoft
    val contentColor = if (isError) DangerRed else TerracottaText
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
                    Text(actionLabel, color = contentColor, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PaperCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = PaperSurface,
        shadowElevation = 2.dp,
        content = content,
    )
}

@Composable
private fun CategoryIconBadge(
    category: String,
    size: Dp = 38.dp,
    iconSize: Dp = 18.dp,
) {
    val visual = categoryVisual(category)
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(if (size >= 34.dp) 12.dp else 9.dp))
            .background(visual.color.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = visual.icon,
            contentDescription = categoryDisplayLabel(category),
            tint = visual.color,
            modifier = Modifier.size(iconSize),
        )
    }
}

private val LOG_CATEGORY_ORDER = listOf(
    "Food",
    "Transport",
    "Bills",
    "Health",
    "Shopping",
    "Groceries",
    "Entertainment",
    "Other",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LogScreen(
    isSaving: Boolean,
    onSave: (
        amountCentavos: Long,
        merchant: String,
        category: String,
        paymentMethod: String?,
        occurredAtIso: String?,
        onSuccess: () -> Unit,
    ) -> Unit,
) {
    val today = remember { LocalDate.now() }
    val todayUtcMillis = remember(today) { today.toUtcPickerMillis() }

    var amountText by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Food") }
    var paymentMethod by remember { mutableStateOf("Cash") }
    var selectedDate by remember { mutableStateOf(today) }
    var showDatePicker by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val isCustomDate = selectedDate != today && selectedDate != today.minusDays(1)
    val customDateLabel = remember(selectedDate) {
        DateTimeFormatter.ofPattern("MMM d", Locale.US).format(selectedDate)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Card 1: Amount + inline Paid With segmented bar
            PaperCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "AMOUNT",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = PaperMuted,
                        letterSpacing = 1.sp,
                    )
                    val amountTextStyle = TextStyle(
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = PaperInk,
                        textAlign = TextAlign.Start,
                        fontFeatureSettings = "tnum",
                    )
                    val textMeasurer = rememberTextMeasurer()
                    val density = LocalDensity.current
                    val amountFocusRequester = remember { FocusRequester() }
                    val displayAmountText = amountText.ifEmpty { "0.00" }
                    val amountFieldWidth = remember(
                        displayAmountText,
                        amountText.isEmpty(),
                        amountTextStyle,
                        textMeasurer,
                        density,
                    ) {
                        val textWidthPx = textMeasurer.measure(
                            text = displayAmountText,
                            style = amountTextStyle,
                            maxLines = 1,
                            softWrap = false,
                        ).size.width
                        val cursorPad = if (amountText.isEmpty()) 0.dp else 3.dp
                        with(density) { textWidthPx.toDp() } + cursorPad
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { amountFocusRequester.requestFocus() }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "₱",
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            color = Terracotta,
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        BasicTextField(
                            value = amountText,
                            onValueChange = {
                                amountText = it
                                validationError = null
                            },
                            singleLine = true,
                            cursorBrush = SolidColor(Terracotta),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            textStyle = amountTextStyle,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .width(amountFieldWidth)
                                .focusRequester(amountFocusRequester),
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (amountText.isEmpty()) {
                                        Text(
                                            text = "0.00",
                                            style = amountTextStyle.copy(color = PaperMuted),
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                    }
                    Text(
                        text = "Cash, offline, or uncaptured purchase",
                        style = MaterialTheme.typography.bodySmall,
                        color = PaperMuted,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PaperSurfaceAlt)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        for (method in COMMON_PAYMENT_METHODS) {
                            val active = paymentMethod.equals(method, ignoreCase = true)
                            Surface(
                                onClick = { paymentMethod = method },
                                shape = RoundedCornerShape(9.dp),
                                color = if (active) PaperSurface else Color.Transparent,
                                shadowElevation = if (active) 1.dp else 0.dp,
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = method,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (active) PaperInk else PaperMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 2: Merchant & Date (Today / Yesterday / Pick)
            PaperCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = "Merchant / Note",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = PaperMuted,
                        )
                        OutlinedTextField(
                            value = merchant,
                            onValueChange = {
                                merchant = it
                                validationError = null
                            },
                            placeholder = { Text("e.g. Jollibee, Jeepney, Coffee", color = PaperHint) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = PaperSurfaceAlt,
                                unfocusedContainerColor = PaperSurfaceAlt,
                                focusedBorderColor = Terracotta,
                                unfocusedBorderColor = Color.Transparent,
                                focusedTextColor = PaperInk,
                                unfocusedTextColor = PaperInk,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Date",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = PaperMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val isToday = selectedDate == today
                            val isYesterday = selectedDate == today.minusDays(1)
                            Surface(
                                onClick = { selectedDate = today },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isToday) PaperInk else PaperSurfaceAlt,
                            ) {
                                Text(
                                    text = "Today",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isToday) PaperBg else PaperMuted,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                            Surface(
                                onClick = { selectedDate = today.minusDays(1) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isYesterday) PaperInk else PaperSurfaceAlt,
                            ) {
                                Text(
                                    text = "Yesterday",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isYesterday) PaperBg else PaperMuted,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                            Surface(
                                onClick = { showDatePicker = true },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isCustomDate) PaperInk else PaperSurfaceAlt,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Calendar,
                                        contentDescription = "Pick date",
                                        tint = if (isCustomDate) PaperBg else PaperMuted,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = if (isCustomDate) customDateLabel else "Pick",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isCustomDate) PaperBg else PaperMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 3: Compact 2-row Category chips with line icons
            PaperCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Category",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = PaperMuted,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (preset in LOG_CATEGORY_ORDER) {
                            val active = category.equals(preset, ignoreCase = true)
                            val visual = categoryVisual(preset)
                            Surface(
                                onClick = { category = preset },
                                shape = RoundedCornerShape(11.dp),
                                color = if (active) Terracotta else PaperSurfaceAlt,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = visual.icon,
                                        contentDescription = null,
                                        tint = if (active) Color.White else visual.color,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = categoryDisplayLabel(preset),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (active) Color.White else PaperInk,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            validationError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = DangerRed,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        // Pinned Save button above bottom nav bar
        Button(
            enabled = !isSaving,
            onClick = {
                val centavos = parsePhpToCentavos(amountText)
                val trimmedMerchant = merchant.trim()
                when {
                    centavos == null -> validationError = "Enter a valid positive amount (e.g. 185.50)."
                    trimmedMerchant.isEmpty() -> validationError = "Enter a merchant or short note."
                    else -> {
                        validationError = null
                        val occurredAt = manualOccurredAtIso(selectedDate)
                        onSave(centavos, trimmedMerchant, category, paymentMethod, occurredAt) {
                            amountText = ""
                            merchant = ""
                            selectedDate = LocalDate.now()
                        }
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Terracotta,
                contentColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .height(50.dp),
        ) {
            Text(
                text = if (isSaving) "Saving..." else "Save Expense",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = selectedDate.toUtcPickerMillis(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayUtcMillis
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val picked = millis.toUtcLocalDate()
                            selectedDate = if (picked.isAfter(today)) today else picked
                        }
                        showDatePicker = false
                    },
                ) {
                    Text("OK", color = Terracotta, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", color = PaperMuted)
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

private data class SourceBadgeStyle(
    val label: String,
    val bg: Color,
    val text: Color,
)

private fun sourceBadgeStyle(tx: TransactionDto): SourceBadgeStyle = when {
    tx.paymentEventId != null && tx.receiptEventId != null -> SourceBadgeStyle(
        label = "SMS + Receipt",
        bg = MatchedBadgeBg,
        text = MatchedBadgeText,
    )
    tx.paymentEventId != null -> SourceBadgeStyle(
        label = "SMS",
        bg = SmsBadgeBg,
        text = SmsBadgeText,
    )
    tx.receiptEventId != null -> SourceBadgeStyle(
        label = "Gmail Receipt",
        bg = GmailBadgeBg,
        text = GmailBadgeText,
    )
    else -> SourceBadgeStyle(
        label = "Manual",
        bg = PaperSurfaceAlt,
        text = PaperMuted,
    )
}

private fun quickCategoryChoices(currentCategory: String): List<String> {
    val result = mutableListOf<String>()
    val normalizedCurrent = COMMON_CATEGORIES.firstOrNull {
        it.equals(currentCategory.trim(), ignoreCase = true)
    }
    val defaults = listOf("Food", "Transport", "Bills", "Other")
    // Keep Food first when present in defaults, and always include the transaction's smart guess
    if (normalizedCurrent != null && defaults.none { it.equals(normalizedCurrent, ignoreCase = true) }) {
        result.add("Food")
        result.add(normalizedCurrent)
        for (cat in listOf("Bills", "Other", "Transport")) {
            if (result.size >= 4) break
            if (result.none { it.equals(cat, ignoreCase = true) }) result.add(cat)
        }
        return result
    }
    return defaults
}

@Composable
private fun SyncStatusStrip(
    smsHealthy: Boolean,
    gmailConfigured: Boolean,
    isScanningGmail: Boolean,
    lastGmailScanAtEpochMs: Long?,
    onOpenScanPast: () -> Unit,
    onScanGmailNow: () -> Unit,
) {
    val lastScanLabel = lastGmailScanAtEpochMs?.let { "Last scan ${formatRelativeElapsed(it)}" }
        ?: "Auto hourly"

    PaperCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    SyncMiniBadge(label = "SMS", ok = smsHealthy)
                    SyncMiniBadge(label = "Gmail", ok = gmailConfigured)
                    Text(
                        text = lastScanLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = PaperMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Scan Past",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Terracotta,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenScanPast)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (!gmailConfigured) {
                        "Add EMAIL_BACKFILL_URL & SECRET to enable instant scan"
                    } else if (isScanningGmail) {
                        "Checking last 2 days of receipts..."
                    } else {
                        "Need receipts right now?"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PaperMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    onClick = { if (gmailConfigured && !isScanningGmail) onScanGmailNow() },
                    shape = RoundedCornerShape(10.dp),
                    color = if (gmailConfigured) TerracottaSoft else PaperSurfaceAlt,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isScanningGmail) {
                            CircularProgressIndicator(
                                color = TerracottaText,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "Scanning Gmail...",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TerracottaText,
                            )
                        } else {
                            Icon(
                                imageVector = AppIcons.Refresh,
                                contentDescription = null,
                                tint = if (gmailConfigured) TerracottaText else PaperHint,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "Scan Gmail Now",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (gmailConfigured) TerracottaText else PaperHint,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncMiniBadge(
    label: String,
    ok: Boolean,
) {
    Surface(
        shape = CircleShape,
        color = if (ok) SyncOkBg else SyncWarnBg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (ok) {
                Icon(
                    imageVector = AppIcons.Check,
                    contentDescription = null,
                    tint = SyncOkText,
                    modifier = Modifier.size(10.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (ok) SyncOkText else SyncWarnText,
                fontSize = 10.sp,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewScreen(
    transactions: List<TransactionDto>,
    busyIds: Set<Int>,
    isConfirmingAll: Boolean,
    isLoading: Boolean,
    hasMore: Boolean,
    smsHealthy: Boolean,
    gmailConfigured: Boolean,
    isScanningGmail: Boolean,
    lastGmailScanAtEpochMs: Long?,
    onRefresh: () -> Unit,
    onOpenScanPast: () -> Unit,
    onScanGmailNow: () -> Unit,
    onConfirmWithCategory: (TransactionDto, String?) -> Unit,
    onConfirmAll: (Map<Int, String>) -> Unit,
    onDismiss: (TransactionDto) -> Unit,
    onEditAndConfirm: (id: Int, merchant: String, category: String) -> Unit,
    onDeleteTransaction: (Int) -> Unit,
    onLoadMore: () -> Unit,
) {
    var editingTx by remember { mutableStateOf<TransactionDto?>(null) }
    var expandedIds by remember { mutableStateOf(setOf<Int>()) }
    var selectedCategories by remember { mutableStateOf(mapOf<Int, String>()) }

    Column(modifier = Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = isLoading && transactions.isNotEmpty(),
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "sync_status_strip") {
                    SyncStatusStrip(
                        smsHealthy = smsHealthy,
                        gmailConfigured = gmailConfigured,
                        isScanningGmail = isScanningGmail,
                        lastGmailScanAtEpochMs = lastGmailScanAtEpochMs,
                        onOpenScanPast = onOpenScanPast,
                        onScanGmailNow = onScanGmailNow,
                    )
                }

                when {
                    isLoading && transactions.isEmpty() -> {
                        item(key = "loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = Terracotta)
                            }
                        }
                    }

                    transactions.isEmpty() -> {
                        item(key = "empty_inbox_zero") {
                            PaperCard {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 36.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(TerracottaSoft),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Check,
                                            contentDescription = null,
                                            tint = TerracottaText,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Inbox zero",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = PaperInk,
                                    )
                                    Text(
                                        text = "New payment SMS and shopping receipts will show up here automatically.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PaperMuted,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        items(transactions, key = { it.id }) { tx ->
                            val expanded = tx.id in expandedIds
                            val activeCategory = selectedCategories[tx.id] ?: tx.category
                            PendingTransactionCard(
                                tx = tx,
                                selectedCategory = activeCategory,
                                isBusy = tx.id in busyIds,
                                isExpanded = expanded,
                                onSelectCategory = { cat ->
                                    selectedCategories = selectedCategories + (tx.id to cat)
                                },
                                onToggleExpand = {
                                    expandedIds = if (expanded) expandedIds - tx.id else expandedIds + tx.id
                                },
                                onConfirm = {
                                    val override = selectedCategories[tx.id]
                                    onConfirmWithCategory(tx, override)
                                },
                                onEdit = { editingTx = tx },
                                onDismiss = { onDismiss(tx) },
                            )
                        }
                        if (hasMore) {
                            item(key = "load_more_pending") {
                                OutlinedButton(
                                    onClick = onLoadMore,
                                    enabled = !isLoading,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, PaperBorder),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = if (isLoading) "Loading..." else "Load more",
                                        color = PaperInk,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (transactions.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PaperBg)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Button(
                    enabled = !isConfirmingAll && busyIds.isEmpty(),
                    onClick = { onConfirmAll(selectedCategories) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PaperInk,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(
                        text = if (isConfirmingAll) "Confirming..." else "Confirm All (${transactions.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    editingTx?.let { tx ->
        ModalBottomSheet(
            onDismissRequest = { editingTx = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = PaperBg,
        ) {
            EditTransactionSheet(
                tx = tx,
                confirmLabel = "Save & Confirm",
                onCancel = { editingTx = null },
                onSave = { merchant, category ->
                    editingTx = null
                    onEditAndConfirm(tx.id, merchant, category)
                },
                onDelete = {
                    editingTx = null
                    onDeleteTransaction(tx.id)
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PendingTransactionCard(
    tx: TransactionDto,
    selectedCategory: String,
    isBusy: Boolean,
    isExpanded: Boolean,
    onSelectCategory: (String) -> Unit,
    onToggleExpand: () -> Unit,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val badge = sourceBadgeStyle(tx)
    val quickChoices = remember(tx.category) { quickCategoryChoices(tx.category) }

    PaperCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top row: Source badge + relative timestamp + Edit
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = badge.bg,
                    ) {
                        Text(
                            text = badge.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badge.text,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                    Text(
                        text = formatRelativeShortDateTime(tx.occurredAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = PaperMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "Edit",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PaperMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = !isBusy, onClick = onEdit)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }

            // Merchant + Amount
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tx.merchant,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = PaperInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (tx.items.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            onClick = onToggleExpand,
                            shape = RoundedCornerShape(6.dp),
                            color = PaperSurfaceAlt,
                        ) {
                            val count = tx.items.size
                            val suffix = if (isExpanded) "▴" else "▾"
                            Text(
                                text = "$count item${if (count > 1) "s" else ""} $suffix",
                                style = MaterialTheme.typography.labelSmall,
                                color = PaperMuted,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatPhp(tx.amountCentavos),
                    style = MaterialTheme.typography.titleMedium.merge(TabularStyle),
                    fontWeight = FontWeight.Bold,
                    color = PaperInk,
                )
            }

            if (tx.items.isNotEmpty() && isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PaperSurfaceAlt)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (item in tx.items) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${item.quantity}× ${item.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = PaperInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = formatPhp(item.priceCentavos),
                                style = MaterialTheme.typography.bodySmall.merge(TabularStyle),
                                color = PaperMuted,
                            )
                        }
                    }
                }
            }

            // 4 Quick inline category pills
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (choice in quickChoices) {
                    val active = selectedCategory.trim().equals(choice, ignoreCase = true)
                    val visual = categoryVisual(choice)
                    Surface(
                        onClick = { if (!isBusy) onSelectCategory(choice) },
                        shape = CircleShape,
                        color = if (active) TerracottaSoft else PaperSurfaceAlt,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = visual.icon,
                                contentDescription = null,
                                tint = if (active) TerracottaText else PaperMuted,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = categoryDisplayLabel(choice),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) TerracottaText else PaperInk,
                            )
                        }
                    }
                }
            }

            // Ignore / Confirm buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { if (!isBusy) onDismiss() },
                    shape = RoundedCornerShape(12.dp),
                    color = PaperSurfaceAlt,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Ignore",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = PaperInk,
                        )
                    }
                }

                Button(
                    onClick = onConfirm,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PaperInk,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                ) {
                    Text(
                        text = "Confirm",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpendingScreen(
    selectedMonth: YearMonth,
    selectedCategoryFilter: String?,
    searchQuery: String,
    showSearch: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    summary: SummaryDto?,
    transactions: List<TransactionDto>,
    isLoading: Boolean,
    hasMore: Boolean,
    onRefresh: () -> Unit,
    onToggleCategoryFilter: (String) -> Unit,
    onClearCategoryFilter: () -> Unit,
    onEditTransaction: (id: Int, merchant: String, category: String) -> Unit,
    onDeleteTransaction: (Int) -> Unit,
    onLoadMore: () -> Unit,
) {
    var editingTx by remember { mutableStateOf<TransactionDto?>(null) }

    val filteredTransactions = remember(transactions, selectedCategoryFilter, searchQuery) {
        val byCat = if (selectedCategoryFilter == null) {
            transactions
        } else {
            transactions.filter { it.category.equals(selectedCategoryFilter, ignoreCase = true) }
        }
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            byCat
        } else {
            byCat.filter { tx ->
                tx.merchant.lowercase().contains(q) ||
                    tx.category.lowercase().contains(q) ||
                    (tx.paymentMethod?.lowercase()?.contains(q) == true) ||
                    tx.items.any { it.name.lowercase().contains(q) }
            }
        }
    }

    val groupedTransactions = remember(filteredTransactions) {
        filteredTransactions.groupBy { formatDayGroupHeader(it.occurredAt) }
    }

    PullToRefreshBox(
        isRefreshing = isLoading && (summary != null || transactions.isNotEmpty()),
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showSearch) {
                item(key = "spending_search") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("Search merchant, category, item...", color = PaperHint) },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = onClearSearch) {
                                Icon(
                                    imageVector = AppIcons.Close,
                                    contentDescription = "Clear search",
                                    tint = PaperMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = PaperSurface,
                            unfocusedContainerColor = PaperSurface,
                            focusedBorderColor = Terracotta,
                            unfocusedBorderColor = Color.Transparent,
                            focusedTextColor = PaperInk,
                            unfocusedTextColor = PaperInk,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (summary != null) {
                item {
                    HeroTotalCard(summary = summary, selectedMonth = selectedMonth)
                }

                if (summary.byCategory.isNotEmpty()) {
                    item {
                        CategoryBreakdownCard(
                            summary = summary,
                            selectedCategory = selectedCategoryFilter,
                            onSelectCategory = onToggleCategoryFilter,
                            onClearFilter = onClearCategoryFilter,
                        )
                    }
                }
            }

            if (isLoading && summary == null && transactions.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = Terracotta)
                    }
                }
            } else if (!isLoading && filteredTransactions.isEmpty()) {
                item {
                    PaperCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = if (searchQuery.isNotBlank() || selectedCategoryFilter != null) {
                                    "No matching expenses"
                                } else {
                                    "No expenses recorded"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = PaperInk,
                            )
                            Text(
                                text = if (searchQuery.isNotBlank() || selectedCategoryFilter != null) {
                                    "Try clearing your filter or search query."
                                } else {
                                    "Nothing logged or auto-captured for ${formatMonthTitle(selectedMonth)}."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = PaperMuted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                for ((groupTitle, groupItems) in groupedTransactions) {
                    item(key = "group_$groupTitle") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = groupTitle.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = PaperMuted,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            PaperCard {
                                Column {
                                    groupItems.forEachIndexed { index, tx ->
                                        HistoryRow(
                                            tx = tx,
                                            onClick = { editingTx = tx },
                                        )
                                        if (index < groupItems.lastIndex) {
                                            HorizontalDivider(
                                                color = PaperBorder,
                                                thickness = 1.dp,
                                                modifier = Modifier.padding(horizontal = 14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (hasMore) {
                item {
                    OutlinedButton(
                        onClick = onLoadMore,
                        enabled = !isLoading,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, PaperBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (isLoading) "Loading..." else "Load more",
                            color = PaperInk,
                        )
                    }
                }
            }
        }
    }

    editingTx?.let { tx ->
        ModalBottomSheet(
            onDismissRequest = { editingTx = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = PaperBg,
        ) {
            EditTransactionSheet(
                tx = tx,
                confirmLabel = "Save Changes",
                onCancel = { editingTx = null },
                onSave = { merchant, category ->
                    editingTx = null
                    onEditTransaction(tx.id, merchant, category)
                },
                onDelete = {
                    editingTx = null
                    onDeleteTransaction(tx.id)
                },
            )
        }
    }
}

@Composable
private fun HeroTotalCard(
    summary: SummaryDto,
    selectedMonth: YearMonth,
) {
    val dailyAvg = remember(summary.totalCentavos, selectedMonth) {
        dailyAverageCentavos(summary.totalCentavos, selectedMonth)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(colors = listOf(PaperInkSoft, PaperInk)),
            )
            .padding(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Total Spent",
                        style = MaterialTheme.typography.labelMedium,
                        color = PaperHint,
                    )
                    Text(
                        text = formatPhp(summary.totalCentavos),
                        style = MaterialTheme.typography.headlineMedium.merge(TabularStyle),
                        fontWeight = FontWeight.Bold,
                        color = PaperBg,
                    )
                    Text(
                        text = "Daily avg: ${formatPhp(dailyAvg)}",
                        style = MaterialTheme.typography.labelSmall.merge(TabularStyle),
                        color = PaperHint,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.12f),
                ) {
                    Text(
                        text = "${summary.count} expense${if (summary.count == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = PaperBg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            // Proportional stacked category bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f)),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (summary.totalCentavos > 0 && summary.byCategory.isNotEmpty()) {
                    for (entry in summary.byCategory) {
                        val fraction = (entry.totalCentavos.toFloat() / summary.totalCentavos.toFloat())
                            .coerceAtLeast(0.04f)
                        Box(
                            modifier = Modifier
                                .weight(fraction)
                                .fillMaxHeight()
                                .background(categoryVisual(entry.category).color),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryBreakdownCard(
    summary: SummaryDto,
    selectedCategory: String?,
    onSelectCategory: (String) -> Unit,
    onClearFilter: () -> Unit,
) {
    val hasUncategorized = summary.byCategory.any {
        it.category.equals("Uncategorized", ignoreCase = true) && it.count > 0
    }

    PaperCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "BY CATEGORY · TAP TO FILTER",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PaperMuted,
                    letterSpacing = 0.6.sp,
                )
                if (selectedCategory != null) {
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Terracotta,
                        modifier = Modifier.clickable(onClick = onClearFilter),
                    )
                } else if (hasUncategorized) {
                    Text(
                        text = "Sort →",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Terracotta,
                        modifier = Modifier.clickable { onSelectCategory("Uncategorized") },
                    )
                }
            }

            for (entry in summary.byCategory) {
                val pct = if (summary.totalCentavos > 0) {
                    ((entry.totalCentavos.toDouble() / summary.totalCentavos.toDouble()) * 100.0).roundToInt()
                } else {
                    0
                }
                val color = categoryVisual(entry.category).color
                val isSelected = selectedCategory.equals(entry.category, ignoreCase = true)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) TerracottaSoft else Color.Transparent)
                        .clickable { onSelectCategory(entry.category) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CategoryIconBadge(
                                category = entry.category,
                                size = 28.dp,
                                iconSize = 15.dp,
                            )
                            Text(
                                text = categoryDisplayLabel(entry.category),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = PaperInk,
                            )
                            Text(
                                text = "(${entry.count})",
                                style = MaterialTheme.typography.bodySmall,
                                color = PaperMuted,
                            )
                        }
                        Text(
                            text = "${formatPhp(entry.totalCentavos)} · $pct%",
                            style = MaterialTheme.typography.bodySmall.merge(TabularStyle),
                            fontWeight = FontWeight.SemiBold,
                            color = PaperInk,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(PaperSurfaceAlt),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction = (pct / 100f).coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(color),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    tx: TransactionDto,
    onClick: () -> Unit,
) {
    val isUncategorized = tx.category.equals("Uncategorized", ignoreCase = true)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIconBadge(tx.category)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tx.merchant,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = PaperInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val metaText = buildAnnotatedString {
                if (isUncategorized) {
                    withStyle(SpanStyle(color = Terracotta, fontWeight = FontWeight.Medium)) {
                        append("Tap to categorize")
                    }
                } else {
                    append(categoryDisplayLabel(tx.category))
                }
                tx.paymentMethod?.let { append(" · $it") }
                append(" · ${formatTimeOnly(tx.occurredAt)}")
            }
            Text(
                text = metaText,
                style = MaterialTheme.typography.bodySmall,
                color = PaperMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = formatPhp(tx.amountCentavos),
            style = MaterialTheme.typography.bodyMedium.merge(TabularStyle),
            fontWeight = FontWeight.Bold,
            color = PaperInk,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditTransactionSheet(
    tx: TransactionDto,
    confirmLabel: String,
    onCancel: () -> Unit,
    onSave: (merchant: String, category: String) -> Unit,
    onDelete: () -> Unit,
) {
    var merchant by remember(tx.id) { mutableStateOf(tx.merchant) }
    var category by remember(tx.id) { mutableStateOf(tx.category) }
    var validationError by remember(tx.id) { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember(tx.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "Edit Transaction",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PaperInk,
                )
                Text(
                    text = formatPhp(tx.amountCentavos),
                    style = MaterialTheme.typography.bodySmall.merge(TabularStyle),
                    fontWeight = FontWeight.SemiBold,
                    color = Terracotta,
                )
            }
            Surface(
                onClick = onCancel,
                shape = RoundedCornerShape(10.dp),
                color = PaperSurfaceAlt,
            ) {
                Text(
                    text = "Cancel",
                    style = MaterialTheme.typography.labelMedium,
                    color = PaperMuted,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Merchant",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = PaperMuted,
            )
            OutlinedTextField(
                value = merchant,
                onValueChange = {
                    merchant = it
                    validationError = null
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = PaperSurfaceAlt,
                    unfocusedContainerColor = PaperSurfaceAlt,
                    focusedBorderColor = Terracotta,
                    unfocusedBorderColor = PaperBorder,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Category",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = PaperMuted,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (preset in LOG_CATEGORY_ORDER) {
                    val active = category.trim().equals(preset, ignoreCase = true)
                    val visual = categoryVisual(preset)
                    Surface(
                        onClick = { category = preset },
                        shape = RoundedCornerShape(11.dp),
                        color = if (active) Terracotta else PaperSurfaceAlt,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = visual.icon,
                                contentDescription = null,
                                tint = if (active) Color.White else visual.color,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = categoryDisplayLabel(preset),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) Color.White else PaperInk,
                            )
                        }
                    }
                }
            }
        }

        validationError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = DangerRed,
            )
        }

        Button(
            onClick = {
                val m = merchant.trim()
                val c = category.trim()
                if (m.isEmpty() || c.isEmpty()) {
                    validationError = "Merchant and category cannot be blank"
                } else {
                    onSave(m, c)
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Terracotta,
                contentColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(confirmLabel, fontWeight = FontWeight.Bold)
        }

        TextButton(
            onClick = { showDeleteConfirm = true },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text(
                text = "Delete transaction",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = DangerRed,
            )
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = PaperSurface,
            title = {
                Text(
                    text = "Delete this transaction?",
                    fontWeight = FontWeight.Bold,
                    color = PaperInk,
                )
            },
            text = {
                Text(
                    text = "This permanently removes \"${tx.merchant}\" (${formatPhp(tx.amountCentavos)}). Matching auto-captured SMS or emails won't be re-added on future scans.",
                    color = PaperMuted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                ) {
                    Text("Delete", color = DangerRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = PaperMuted, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }
}

@Composable
private fun LiveStatusSheet(
    smsPermissionGranted: Boolean,
    readSmsPermissionGranted: Boolean,
    isConfigured: Boolean,
    isScanning: Boolean,
    onRequestSmsPermission: () -> Unit,
    onOpenScanPast: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Auto-Capture Status",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = PaperInk,
            )
            Surface(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp),
                color = PaperSurfaceAlt,
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelMedium,
                    color = PaperMuted,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }

        PaperCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (isConfigured) LiveGreen else AmberWarn),
                    )
                    Text(
                        text = if (isConfigured) "Connected to Render backend" else "Missing build credentials",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = PaperInk,
                    )
                }
                Text(
                    text = if (smsPermissionGranted) {
                        "SMS auto-capture permission granted (active)."
                    } else {
                        "SMS auto-capture permission is not granted yet."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PaperMuted,
                )
                Text(
                    text = if (readSmsPermissionGranted) {
                        "Past SMS scan permission granted (READ_SMS)."
                    } else {
                        "Past SMS scan permission (READ_SMS) not granted yet."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PaperMuted,
                )
                Text(
                    text = "Email receipts captured via Apps Script (hourly trigger + Scan Now).",
                    style = MaterialTheme.typography.bodySmall,
                    color = PaperMuted,
                )
            }
        }

        OutlinedButton(
            onClick = onOpenScanPast,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, PaperBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (isScanning) "View Scan Progress" else "Scan Past SMS & Gmail",
                color = Terracotta,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (!smsPermissionGranted) {
            Button(
                onClick = onRequestSmsPermission,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Terracotta,
                    contentColor = Color.White,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Grant SMS Permission", fontWeight = FontWeight.Bold)
            }
        }
    }
}

private enum class ActiveDatePickerTarget {
    START,
    END,
}

private val SCAN_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

private fun LocalDate.toUtcPickerMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toUtcLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ScanPastSheet(
    smsScanState: SmsScanUiState,
    emailScanState: SmsScanUiState,
    readSmsPermissionGranted: Boolean,
    isBackendConfigured: Boolean,
    isEmailBackfillConfigured: Boolean,
    onRequestReadSmsPermission: () -> Unit,
    onStartSmsScan: (startDate: LocalDate, endDateInclusive: LocalDate) -> Unit,
    onCancelSmsScan: () -> Unit,
    onClearSmsResult: () -> Unit,
    onStartEmailScan: (startDate: LocalDate, endDateInclusive: LocalDate) -> Unit,
    onClearEmailResult: () -> Unit,
    onDismiss: () -> Unit,
) {
    val today = remember { LocalDate.now() }
    val todayUtcMillis = remember(today) { today.toUtcPickerMillis() }

    var selectedSource by remember { mutableStateOf(BackfillSource.SMS) }
    var activePreset by remember { mutableStateOf<SmsScanPreset?>(SmsScanPreset.LAST_7_DAYS) }
    var startDate by remember {
        mutableStateOf(SmsBackfillScanner.presetDateRange(SmsScanPreset.LAST_7_DAYS, today).startDate)
    }
    var endDate by remember {
        mutableStateOf(SmsBackfillScanner.presetDateRange(SmsScanPreset.LAST_7_DAYS, today).endDateInclusive)
    }
    var pickerTarget by remember { mutableStateOf<ActiveDatePickerTarget?>(null) }

    val activeScanState = if (selectedSource == BackfillSource.SMS) smsScanState else emailScanState
    val clearActiveResult = {
        if (selectedSource == BackfillSource.SMS) onClearSmsResult() else onClearEmailResult()
    }

    val rangeValidation = remember(startDate, endDate) {
        try {
            SmsBackfillScanner.validateDateRange(startDate, endDate)
            null
        } catch (e: IllegalArgumentException) {
            e.message ?: "Invalid date range."
        }
    }

    val dayCount = remember(startDate, endDate) {
        java.time.temporal.ChronoUnit.DAYS.between(startDate, endDate) + 1L
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Scan Past",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PaperInk,
                )
                Text(
                    text = "Max 31 days (1 month) per scan",
                    style = MaterialTheme.typography.bodySmall,
                    color = PaperMuted,
                )
            }
            Surface(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp),
                color = PaperSurfaceAlt,
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelMedium,
                    color = PaperMuted,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }

        // Warm Paper segmented toggle: SMS | Gmail
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PaperSurfaceAlt)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (source in BackfillSource.entries) {
                val active = selectedSource == source
                Surface(
                    onClick = { selectedSource = source },
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) PaperSurface else Color.Transparent,
                    shadowElevation = if (active) 1.dp else 0.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = source.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) PaperInk else PaperMuted,
                        )
                    }
                }
            }
        }

        if (selectedSource == BackfillSource.SMS) {
            Text(
                text = "Only outgoing e-wallet / payment SMS are read and uploaded. OTPs, MPINs, incoming transfers, and personal texts stay on-device.",
                style = MaterialTheme.typography.bodySmall,
                color = PaperMuted,
            )

            if (!readSmsPermissionGranted) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = TerracottaSoft,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "READ_SMS permission is required to read historical messages from your inbox.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TerracottaText,
                        )
                        Button(
                            onClick = onRequestReadSmsPermission,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Terracotta,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Grant READ_SMS Permission", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            Text(
                text = "Searches Shopee, Lazada, and TikTok Shop receipt emails via your Apps Script Web App and forwards them to the backend.",
                style = MaterialTheme.typography.bodySmall,
                color = PaperMuted,
            )

            if (!isEmailBackfillConfigured) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = TerracottaSoft,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Setup needed: deploy email-worker/gmail-backfill.gs as a Web App, then add EMAIL_BACKFILL_URL and EMAIL_BACKFILL_SECRET to android/local.properties and rebuild the APK.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TerracottaText,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }

        PaperCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "QUICK PRESETS",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PaperMuted,
                    letterSpacing = 0.6.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (preset in SmsScanPreset.entries) {
                        val selected = activePreset == preset
                        Surface(
                            onClick = {
                                if (!activeScanState.isScanning) {
                                    val range = SmsBackfillScanner.presetDateRange(preset, today)
                                    activePreset = preset
                                    startDate = range.startDate
                                    endDate = range.endDateInclusive
                                    clearActiveResult()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) PaperInk else PaperSurfaceAlt,
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) PaperBg else PaperInk,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            )
                        }
                    }
                }

                HorizontalDivider(color = PaperBorder, thickness = 1.dp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DatePickerChip(
                        label = "Start",
                        value = SCAN_DATE_FORMATTER.format(startDate),
                        enabled = !activeScanState.isScanning,
                        onClick = { pickerTarget = ActiveDatePickerTarget.START },
                        modifier = Modifier.weight(1f),
                    )
                    DatePickerChip(
                        label = "End",
                        value = SCAN_DATE_FORMATTER.format(endDate),
                        enabled = !activeScanState.isScanning,
                        onClick = { pickerTarget = ActiveDatePickerTarget.END },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (rangeValidation != null) {
                    Text(
                        text = rangeValidation,
                        style = MaterialTheme.typography.bodySmall,
                        color = DangerRed,
                        fontWeight = FontWeight.Medium,
                    )
                } else {
                    Text(
                        text = "$dayCount day${if (dayCount == 1L) "" else "s"} selected (max ${SmsBackfillScanner.MAX_SCAN_DAYS})",
                        style = MaterialTheme.typography.labelSmall,
                        color = PaperMuted,
                    )
                }
            }
        }

        if (activeScanState.isScanning) {
            PaperCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val progressText = when {
                        selectedSource == BackfillSource.GMAIL -> "Scanning Gmail receipts..."
                        activeScanState.total > 0 -> "Scanning ${activeScanState.current} / ${activeScanState.total}..."
                        else -> "Reading matching payment SMS..."
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.bodySmall.merge(TabularStyle),
                            fontWeight = FontWeight.SemiBold,
                            color = PaperInk,
                        )
                        if (selectedSource == BackfillSource.SMS) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = DangerRed,
                                modifier = Modifier.clickable(onClick = onCancelSmsScan),
                            )
                        }
                    }
                    if (selectedSource == BackfillSource.SMS && activeScanState.total > 0) {
                        LinearProgressIndicator(
                            progress = { (activeScanState.current.toFloat() / activeScanState.total.toFloat()).coerceIn(0f, 1f) },
                            color = Terracotta,
                            trackColor = PaperSurfaceAlt,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                        )
                    } else {
                        LinearProgressIndicator(
                            color = Terracotta,
                            trackColor = PaperSurfaceAlt,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                        )
                    }
                    if (selectedSource == BackfillSource.GMAIL) {
                        Text(
                            text = "Runs sequentially on Apps Script; larger ranges can take 15–60s.",
                            style = MaterialTheme.typography.labelSmall,
                            color = PaperMuted,
                        )
                    }
                }
            }
        }

        activeScanState.errorMessage?.let { err ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = DangerSoft,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = DangerRed,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        activeScanState.summary?.takeIf { !activeScanState.isScanning }?.let { summary ->
            ScanSummaryCard(
                rangeLabel = activeScanState.rangeLabel,
                summary = summary,
                emptyMessage = if (selectedSource == BackfillSource.SMS) {
                    "No matching payment SMS found in this date range."
                } else {
                    "No matching receipt emails found in this date range."
                },
            )
        }

        val canStart = when (selectedSource) {
            BackfillSource.SMS -> readSmsPermissionGranted && isBackendConfigured
            BackfillSource.GMAIL -> isEmailBackfillConfigured
        } && rangeValidation == null && !activeScanState.isScanning

        val buttonLabel = when {
            activeScanState.isScanning -> "Scanning..."
            selectedSource == BackfillSource.SMS -> "Scan SMS"
            else -> "Scan Gmail"
        }

        Button(
            enabled = canStart,
            onClick = {
                if (selectedSource == BackfillSource.SMS) {
                    onStartSmsScan(startDate, endDate)
                } else {
                    onStartEmailScan(startDate, endDate)
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Terracotta,
                contentColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(
                text = buttonLabel,
                fontWeight = FontWeight.Bold,
            )
        }
    }

    pickerTarget?.let { target ->
        val initialMillis = when (target) {
            ActiveDatePickerTarget.START -> startDate.toUtcPickerMillis()
            ActiveDatePickerTarget.END -> endDate.toUtcPickerMillis()
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    utcTimeMillis <= todayUtcMillis
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickerTarget = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selected = datePickerState.selectedDateMillis?.toUtcLocalDate()
                        if (selected != null) {
                            activePreset = null
                            when (target) {
                                ActiveDatePickerTarget.START -> startDate = selected
                                ActiveDatePickerTarget.END -> endDate = selected
                            }
                            clearActiveResult()
                        }
                        pickerTarget = null
                    },
                ) {
                    Text("OK", color = Terracotta, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pickerTarget = null }) {
                    Text("Cancel", color = PaperMuted)
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun DatePickerChip(
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = { if (enabled) onClick() },
        shape = RoundedCornerShape(12.dp),
        color = PaperSurfaceAlt,
        border = BorderStroke(1.dp, PaperBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = PaperMuted,
                letterSpacing = 0.5.sp,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall.merge(TabularStyle),
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) PaperInk else PaperHint,
            )
        }
    }
}

@Composable
private fun ScanSummaryCard(
    rangeLabel: String?,
    summary: SmsScanSummary,
    emptyMessage: String,
) {
    PaperCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (summary.cancelled) "SCAN CANCELLED" else "SCAN RESULT",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (summary.cancelled) AmberWarn else LiveGreen,
                    letterSpacing = 0.6.sp,
                )
                rangeLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = PaperMuted,
                    )
                }
            }

            if (summary.totalMatched == 0) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = PaperInk,
                )
            } else {
                Text(
                    text = "Added ${summary.added} / Matched ${summary.matched} / Already saved ${summary.alreadySaved} / Skipped or Failed ${summary.skippedOrFailed}",
                    style = MaterialTheme.typography.bodySmall.merge(TabularStyle),
                    fontWeight = FontWeight.SemiBold,
                    color = PaperInk,
                )
                summary.lastError?.let { err ->
                    Text(
                        text = "Last issue: $err",
                        style = MaterialTheme.typography.labelSmall,
                        color = DangerRed,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
