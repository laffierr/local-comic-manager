package com.example.comiclibrary.ui.component

import android.database.sqlite.SQLiteConstraintException
import androidx.compose.runtime.Immutable

@Immutable
data class TagOperationState(
    val isBusy: Boolean = false,
    val error: String? = null,
    val successMessage: String? = null,
    val completedVersion: Int = 0,
    val completedAction: String? = null
)

fun tagErrorMessage(error: Exception): String = when (error) {
    is IllegalArgumentException -> error.message ?: "请检查标签名称"
    is SQLiteConstraintException -> "标签已变更，请重新选择后重试"
    is SecurityException -> "没有操作权限，请重新授权"
    else -> "无法保存标签，请重试"
}
