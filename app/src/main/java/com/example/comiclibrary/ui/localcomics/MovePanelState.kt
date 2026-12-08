package com.example.comiclibrary.ui.localcomics

data class MovePanelState(
    val total: Int = 0, val names: List<String> = emptyList(),
    val busy: Boolean = false, val completed: Boolean = false, val stopping: Boolean = false,
    val processed: Int = 0, val succeeded: Int = 0, val remaining: Int = 0,
    val current: String = "", val destination: String = "",
    val failures: List<String> = emptyList(), val error: String? = null
)

fun validCollectionName(name: String): Boolean = name.isNotBlank() && name.length <= 120 &&
    name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.isISOControl() }
