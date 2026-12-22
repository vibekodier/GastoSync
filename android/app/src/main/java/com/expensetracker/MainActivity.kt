package com.expensetracker

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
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
import com.expensetracker.ui.ExpenseTrackerViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                val context = LocalContext.current
                val lifecycleOwner = LocalLifecycleOwner.current
                val vm: ExpenseTrackerViewModel = viewModel()
                val uiState by vm.uiState.collectAsState()

                fun hasSmsPermission(): Boolean =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
                        PackageManager.PERMISSION_GRANTED

                var smsPermissionGranted by remember { mutableStateOf(hasSmsPermission()) }
                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    smsPermissionGranted = granted
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            smsPermissionGranted = hasSmsPermission()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                ExpenseTrackerApp(
                    uiState = uiState,
                    smsPermissionGranted = smsPermissionGranted,
                    onRequestSmsPermission = {
                        permissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
                    },
                    onSelectTab = vm::selectTab,
                    onRefresh = vm::refreshAll,
                    onOpenSettings = vm::openSettings,
                    onCloseSettings = vm::closeSettings,
                    onSaveConfig = vm::saveConfig,
                    onClearError = vm::clearError,
                    onConfirm = { tx ->
                        vm.reviewTransaction(id = tx.id, reviewStatus = ReviewStatus.CONFIRMED)
                    },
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
                    onLoadMorePending = vm::loadMorePending,
                    onSelectPeriod = vm::selectPeriod,
                    onLoadMoreHistory = vm::loadMoreHistory,
                )
            }
        }
    }
}
