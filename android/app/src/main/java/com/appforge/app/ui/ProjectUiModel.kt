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
    val icon: com.appforge.app.ai.generation.IconSpec? = null,
    /** Short permission names really declared in this app's manifest (from app.json). */
    val permissions: List<String> = emptyList(),
    val activities: List<String> = emptyList(),
    /** The user's own name (null = AI name) and custom icon file (null = AI icon). */
    val nameOverride: String? = null,
    val customIconPath: String? = null,
    /** An unfinished multi-step change, e.g. "Step 3 of 4: Evaluation bar (2 done)". */
    val pendingPlan: String? = null
)

data class VersionUi(
    val versionCode: Int,
    val timestamp: Long,
    val kind: String,
    val prompt: String,
    val canRestore: Boolean
)
