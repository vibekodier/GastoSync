package com.expensetracker.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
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
    onClearEmailScanResult: () -> Unit,
    onSelectTab: (AppTab) -> Unit,
    onRefresh: () -> Unit,
    onClearError: () -> Unit,
    onClearToast: () -> Unit,
    onConfirm: (TransactionDto) -> Unit,
    onDismiss: (TransactionDto) -> Unit,
    onEditAndConfirm: (id: Int, merchant: String, category: String) -> Unit,
    onEditHistory: (id: Int, merchant: String, category: String) -> Unit,
    onDeleteTransaction: (Int) -> Unit,
    onLoadMorePending: () -> Unit,
    onStepMonth: (Long) -> Unit,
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
        AppTab.REVIEW -> if (uiState.pendingTransactions.isNotEmpty()) {
            "${uiState.pendingTransactions.size} auto-captured waiting"
        } else {
            "All caught up"
        }
        AppTab.SPENDING -> "${formatMonthTitle(uiState.selectedMonth)} · Confirmed"
    }

    val isLiveHealthy = smsPermissionGranted && uiState.config.isConfigured
    val isScanningAny = uiState.smsScan.isScanning || uiState.emailScan.isScanning

    Scaffold(
        containerColor = PaperBg,
        topBar = {
            WarmPaperHeader(
                title = headerTitle,
                subtitle = headerSubtitle,
                isLiveHealthy = isLiveHealthy,
                onRefresh = onRefresh,
                onLiveClick = { showLiveSheet = true },
            )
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
                        isLoading = uiState.isLoadingPending,
                        hasMore = uiState.pendingNextCursor != null,
                        isScanning = isScanningAny,
                        onRefresh = onRefresh,
                        onOpenScanPast = { showScanSmsSheet = true },
                        onConfirm = onConfirm,
                        onDismiss = onDismiss,
                        onEditAndConfirm = onEditAndConfirm,
                        onDeleteTransaction = onDeleteTransaction,
                        onLoadMore = onLoadMorePending,
                    )

                    AppTab.SPENDING -> SpendingScreen(
                        selectedMonth = uiState.selectedMonth,
                        selectedCategoryFilter = uiState.selectedCategoryFilter,
                        summary = uiState.summary,
                        transactions = uiState.historyTransactions,
                        isLoading = uiState.isLoadingHistory,
                        hasMore = uiState.historyNextCursor != null,
                        onRefresh = onRefresh,
                        onStepMonth = onStepMonth,
                        onJumpToCurrentMonth = onJumpToCurrentMonth,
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
    isLiveHealthy: Boolean,
    onRefresh: () -> Unit,
    onLiveClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PaperBg)
            .statusBarsPadding()
            .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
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

            Surface(
                onClick = onLiveClick,
                shape = CircleShape,
                color = PaperSurface,
                border = BorderStroke(1.dp, PaperBorder),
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
        shape = RoundedCornerShape(20.dp),
        color = PaperSurface,
        border = BorderStroke(1.dp, PaperBorder),
        content = content,
    )
}

@Composable
private fun CategoryMonogramBadge(category: String) {
    val visual = categoryVisual(category)
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(visual.color.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = visual.monogram,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = visual.color,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    var amountText by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Food") }
    var paymentMethod by remember { mutableStateOf("Cash") }
    var isYesterday by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Hero Amount Card
        PaperCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "AMOUNT",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PaperMuted,
                    letterSpacing = 1.sp,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "₱",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = Terracotta,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    BasicTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it
                            validationError = null
                        },
                        singleLine = true,
                        cursorBrush = SolidColor(Terracotta),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = TextStyle(
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold,
                            color = PaperInk,
                            textAlign = TextAlign.Center,
                            fontFeatureSettings = "tnum",
                        ),
                        modifier = Modifier.width(180.dp),
                        decorationBox = { innerTextField ->
                            Box(contentAlignment = Alignment.Center) {
                                if (amountText.isEmpty()) {
                                    Text(
                                        text = "0.00",
                                        fontSize = 36.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = PaperBorder,
                                        style = TabularStyle,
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
                    color = PaperHint,
                )
            }
        }

        // Merchant & Date Card
        PaperCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        shape = RoundedCornerShape(14.dp),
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
                        listOf(false to "Today", true to "Yesterday").forEach { (yest, label) ->
                            val active = isYesterday == yest
                            Surface(
                                onClick = { isYesterday = yest },
                                shape = RoundedCornerShape(10.dp),
                                color = if (active) PaperInk else PaperSurfaceAlt,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) PaperBg else PaperMuted,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Category Card
        PaperCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = PaperMuted,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (preset in COMMON_CATEGORIES) {
                        val active = category.equals(preset, ignoreCase = true)
                        val dotColor = if (active) Color.White else categoryVisual(preset).color
                        Surface(
                            onClick = { category = preset },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) Terracotta else PaperSurfaceAlt,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor),
                                )
                                Text(
                                    text = preset,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) Color.White else PaperInk,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Payment Method Card
        PaperCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Paid With",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = PaperMuted,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PaperSurfaceAlt)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (method in COMMON_PAYMENT_METHODS) {
                        val active = paymentMethod.equals(method, ignoreCase = true)
                        Surface(
                            onClick = { paymentMethod = method },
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

        validationError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = DangerRed,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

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
                        val occurredAt = manualOccurredAtIso(yesterday = isYesterday)
                        onSave(centavos, trimmedMerchant, category, paymentMethod, occurredAt) {
                            amountText = ""
                            merchant = ""
                            isYesterday = false
                        }
                    }
                }
            },
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Terracotta,
                contentColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text(
                text = if (isSaving) "Saving..." else "Save Expense",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewScreen(
    transactions: List<TransactionDto>,
    busyIds: Set<Int>,
    isLoading: Boolean,
    hasMore: Boolean,
    isScanning: Boolean,
    onRefresh: () -> Unit,
    onOpenScanPast: () -> Unit,
    onConfirm: (TransactionDto) -> Unit,
    onDismiss: (TransactionDto) -> Unit,
    onEditAndConfirm: (id: Int, merchant: String, category: String) -> Unit,
    onDeleteTransaction: (Int) -> Unit,
    onLoadMore: () -> Unit,
) {
    var editingTx by remember { mutableStateOf<TransactionDto?>(null) }
    var expandedIds by remember { mutableStateOf(setOf<Int>()) }

    PullToRefreshBox(
        isRefreshing = isLoading && transactions.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            isLoading && transactions.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Terracotta)
                }
            }

            transactions.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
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
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Inbox zero",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = PaperInk,
                        )
                        Text(
                            text = "New GCash SMS and shopping receipts will show up here automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = PaperMuted,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onOpenScanPast,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, PaperBorder),
                        ) {
                            Text(
                                text = if (isScanning) "Scanning Past..." else "Scan Past SMS & Gmail",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Terracotta,
                            )
                        }
                    }
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "scan_past_sms_row") {
                        Surface(
                            onClick = onOpenScanPast,
                            shape = RoundedCornerShape(14.dp),
                            color = PaperSurface,
                            border = BorderStroke(1.dp, PaperBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (isScanning) "Scanning past expenses..." else "Missed older SMS or email?",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PaperMuted,
                                )
                                Text(
                                    text = if (isScanning) "View" else "Scan Past",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Terracotta,
                                )
                            }
                        }
                    }
                    items(transactions, key = { it.id }) { tx ->
                        val expanded = tx.id in expandedIds
                        PendingTransactionCard(
                            tx = tx,
                            isBusy = tx.id in busyIds,
                            isExpanded = expanded,
                            onToggleExpand = {
                                expandedIds = if (expanded) expandedIds - tx.id else expandedIds + tx.id
                            },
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

private fun sourceBadgeLabel(tx: TransactionDto): String = when {
    tx.paymentEventId != null && tx.receiptEventId != null -> "GCash + Receipt"
    tx.paymentEventId != null -> "GCash SMS"
    tx.receiptEventId != null -> "Email Receipt"
    else -> "Manual"
}

@Composable
private fun PendingTransactionCard(
    tx: TransactionDto,
    isBusy: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    PaperCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                CategoryMonogramBadge(tx.category)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = tx.merchant,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = PaperInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatPhp(tx.amountCentavos),
                            style = MaterialTheme.typography.titleSmall.merge(TabularStyle),
                            fontWeight = FontWeight.Bold,
                            color = PaperInk,
                        )
                    }

                    Text(
                        text = "${tx.category} · ${formatShortDate(tx.occurredAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = PaperMuted,
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = PaperSurfaceAlt,
                        ) {
                            Text(
                                text = sourceBadgeLabel(tx),
                                style = MaterialTheme.typography.labelSmall,
                                color = PaperMuted,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        if (tx.items.isNotEmpty()) {
                            Surface(
                                onClick = onToggleExpand,
                                shape = RoundedCornerShape(6.dp),
                                color = TerracottaSoft,
                            ) {
                                val count = tx.items.size
                                val suffix = if (isExpanded) "▴" else "▾"
                                Text(
                                    text = "$count item${if (count > 1) "s" else ""} $suffix",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TerracottaText,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onConfirm,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Terracotta,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Confirm", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }

                Surface(
                    onClick = { if (!isBusy) onEdit() },
                    shape = RoundedCornerShape(12.dp),
                    color = PaperSurfaceAlt,
                ) {
                    Text(
                        text = "Edit",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = PaperInk,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }

                Surface(
                    onClick = { if (!isBusy) onDismiss() },
                    shape = RoundedCornerShape(12.dp),
                    color = DangerSoft,
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = AppIcons.Close,
                            contentDescription = "Dismiss",
                            tint = DangerRed,
                            modifier = Modifier.size(16.dp),
                        )
                    }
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
    summary: SummaryDto?,
    transactions: List<TransactionDto>,
    isLoading: Boolean,
    hasMore: Boolean,
    onRefresh: () -> Unit,
    onStepMonth: (Long) -> Unit,
    onJumpToCurrentMonth: () -> Unit,
    onToggleCategoryFilter: (String) -> Unit,
    onClearCategoryFilter: () -> Unit,
    onEditTransaction: (id: Int, merchant: String, category: String) -> Unit,
    onDeleteTransaction: (Int) -> Unit,
    onLoadMore: () -> Unit,
) {
    val currentMonth = YearMonth.now()
    val atCurrentMonth = selectedMonth >= currentMonth
    var editingTx by remember { mutableStateOf<TransactionDto?>(null) }

    val filteredTransactions = remember(transactions, selectedCategoryFilter) {
        if (selectedCategoryFilter == null) {
            transactions
        } else {
            transactions.filter { it.category.equals(selectedCategoryFilter, ignoreCase = true) }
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Month Backtracking Stepper
            item {
                PaperCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = { onStepMonth(-1) },
                            shape = RoundedCornerShape(12.dp),
                            color = PaperSurfaceAlt,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = AppIcons.ChevronLeft,
                                    contentDescription = "Previous month",
                                    tint = PaperInk,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = formatMonthTitle(selectedMonth),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = PaperInk,
                            )
                            if (atCurrentMonth) {
                                Text(
                                    text = "This month",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PaperMuted,
                                )
                            } else {
                                Text(
                                    text = "Back to ${formatShortMonth(currentMonth)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Terracotta,
                                    textDecoration = TextDecoration.Underline,
                                    modifier = Modifier.clickable(onClick = onJumpToCurrentMonth),
                                )
                            }
                        }

                        Surface(
                            onClick = { if (!atCurrentMonth) onStepMonth(1) },
                            shape = RoundedCornerShape(12.dp),
                            color = PaperSurfaceAlt,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = AppIcons.ChevronRight,
                                    contentDescription = "Next month",
                                    tint = if (atCurrentMonth) PaperDisabled else PaperInk,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (summary != null) {
                item {
                    HeroTotalCard(summary)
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
            } else if (!isLoading && transactions.isEmpty()) {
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
                                text = "No expenses recorded",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = PaperInk,
                            )
                            Text(
                                text = "Nothing logged or auto-captured for ${formatMonthTitle(selectedMonth)}.",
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
private fun HeroTotalCard(summary: SummaryDto) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(colors = listOf(PaperInkSoft, PaperInk)),
            )
            .padding(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(color),
                            )
                            Text(
                                text = entry.category,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryMonogramBadge(tx.category)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tx.merchant,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = PaperInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                add(tx.category)
                tx.paymentMethod?.let { add(it) }
                add(formatTimeOnly(tx.occurredAt))
            }.joinToString(" · ")
            Text(
                text = meta,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (preset in COMMON_CATEGORIES) {
                    val active = category.trim().equals(preset, ignoreCase = true)
                    Surface(
                        onClick = { category = preset },
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) Terracotta else PaperSurfaceAlt,
                    ) {
                        Text(
                            text = preset,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) Color.White else PaperInk,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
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
                        "SMS auto-capture permission granted (GCash active)."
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
                    text = "Email receipts forwarded via Cloudflare Worker.",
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

        // Warm Paper segmented toggle: GCash SMS | Gmail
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
                text = "Only GCash / 2882 outgoing expense SMS are read and uploaded. OTPs, MPINs, incoming transfers, and personal texts stay on-device.",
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
                        else -> "Reading matching GCash SMS..."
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
                    "No matching GCash expense SMS found in this date range."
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
