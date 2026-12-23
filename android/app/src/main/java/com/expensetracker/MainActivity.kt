package com.expensetracker

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expensetracker.data.ReviewStatus
import com.expensetracker.ui.ExpenseTrackerApp
import com.expensetracker.ui.ExpenseTrackerTheme
import com.expensetracker.ui.ExpenseTrackerViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            ExpenseTrackerTheme {
                val context = LocalContext.current
                val lifecycleOwner = LocalLifecycleOwner.current
                val vm: ExpenseTrackerViewModel = viewModel()
                val uiState by vm.uiState.collectAsState()

                fun hasReceiveSmsPermission(): Boolean =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
                        PackageManager.PERMISSION_GRANTED

                fun hasReadSmsPermission(): Boolean =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
                        PackageManager.PERMISSION_GRANTED

                var smsPermissionGranted by remember { mutableStateOf(hasReceiveSmsPermission()) }
                var readSmsPermissionGranted by remember { mutableStateOf(hasReadSmsPermission()) }

                val receiveSmsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    smsPermissionGranted = granted
                }
                val readSmsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    readSmsPermissionGranted = granted
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            smsPermissionGranted = hasReceiveSmsPermission()
                            readSmsPermissionGranted = hasReadSmsPermission()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                ExpenseTrackerApp(
                    uiState = uiState,
                    smsPermissionGranted = smsPermissionGranted,
                    readSmsPermissionGranted = readSmsPermissionGranted,
                    onRequestSmsPermission = {
                        receiveSmsLauncher.launch(Manifest.permission.RECEIVE_SMS)
                    },
                    onRequestReadSmsPermission = {
                        readSmsLauncher.launch(Manifest.permission.READ_SMS)
                    },
                    onStartSmsScan = vm::startSmsScan,
                    onCancelSmsScan = vm::cancelSmsScan,
                    onClearSmsScanResult = vm::clearSmsScanResult,
                    onStartEmailScan = vm::startEmailScan,
                    onScanGmailNow = vm::scanGmailNow,
                    onClearEmailScanResult = vm::clearEmailScanResult,
                    onSelectTab = vm::selectTab,
                    onRefresh = vm::refreshAll,
                    onClearError = vm::clearError,
                    onClearToast = vm::clearToast,
                    onConfirmWithCategory = { tx, category ->
                        vm.reviewTransaction(
                            id = tx.id,
                            category = category,
                            reviewStatus = ReviewStatus.CONFIRMED,
                        )
                    },
                    onConfirmAll = vm::confirmAllPending,
                    onDismiss = { tx ->
                        vm.reviewTransaction(id = tx.id, reviewStatus = ReviewStatus.DISMISSED)
                    },
                    onEditAndConfirm = { id, merchant, category ->
                        vm.reviewTransaction(
                            id = id,
                            merchant = merchant,
                            category = category,
                            reviewStatus = ReviewStatus.CONFIRMED,
                        )
                    },
                    onEditHistory = vm::editHistoryTransaction,
                    onDeleteTransaction = vm::deleteTransaction,
                    onLoadMorePending = vm::loadMorePending,
                    onStepMonth = vm::stepMonth,
                    onSelectMonth = vm::selectMonth,
                    onJumpToCurrentMonth = vm::jumpToCurrentMonth,
                    onToggleCategoryFilter = vm::toggleCategoryFilter,
                    onClearCategoryFilter = vm::clearCategoryFilter,
                    onLoadMoreHistory = vm::loadMoreHistory,
                    onAddExpense = vm::createManualTransaction,
                )
            }
        }
    }
}
