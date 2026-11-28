package com.appforge.app.ui

data class ProjectUiModel(
    val id: String,
    val name: String,
    val packageName: String,
    val hasApk: Boolean = false,
    val isInstalled: Boolean = false,
    val lastBuildError: String? = null,
    /** versionCode of the latest build of this project. */
    val versionCode: Int = 1,
    /** versionCode of the copy installed on this phone, if any. */
    val installedVersionCode: Long? = null,
    val originalPrompt: String = "",
    /** Newest first. */
    val versions: List<VersionUi> = emptyList(),
    val icon: com.appforge.app.ai.generation.IconSpec? = null
)

data class VersionUi(
    val versionCode: Int,
    val timestamp: Long,
    val kind: String,
    val prompt: String,
    val canRestore: Boolean
)
