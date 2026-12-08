package com.example.comiclibrary.ui.localcomics

import androidx.compose.runtime.Immutable

@Immutable
data class LocalComicsUiState(
    val showEditDialogForId: Long? = null,
    val deleteConfirmId: Long? = null,
    val deleteComicNames: List<String> = emptyList(),
    val snackbarMessage: String? = null,
    val isInitializing: Boolean = true,
    val isSetupComplete: Boolean = false,
    val isScanning: Boolean = false,
    val scanProgress: String = "",
    val showAddMenu: Boolean = false,
    val showOverflowMenu: Boolean = false,
    val showCreateCollectionDialog: Boolean = false,
    val showAddToCollectionDialog: Boolean = false,
    val pendingComicUri: String? = null
)
