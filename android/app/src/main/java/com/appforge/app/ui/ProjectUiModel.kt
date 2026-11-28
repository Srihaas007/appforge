package com.appforge.app.ui

data class ProjectUiModel(
    val id: String,
    val name: String,
    val packageName: String,
    val hasApk: Boolean = false,
    val isInstalled: Boolean = false,
    val lastBuildError: String? = null
)
