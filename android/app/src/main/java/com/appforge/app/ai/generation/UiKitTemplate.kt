package com.appforge.app.ai.generation

import android.content.Context

/** Loads the UI kit source that AppForge adds to every generated app. */
object UiKitTemplate {
    const val ASSET = "uikit/UiKit.java.txt"

    fun source(context: Context): String =
        context.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }

    const val GAME_ASSET = "uikit/GameKit.java.txt"

    /** The kit as a [GeneratedFile] in [packageName]. */
    fun file(context: Context, packageName: String): GeneratedFile =
        GeneratedFile(GenerationContract.UI_KIT_FILE, GenerationContract.withPackage(source(context), packageName))

    /** Every AppForge-provided file in [packageName]: UiKit.java and GameKit.java. */
    fun files(context: Context, packageName: String): List<GeneratedFile> = listOf(
        file(context, packageName),
        GeneratedFile(GenerationContract.GAME_KIT_FILE, GenerationContract.withPackage(
            context.assets.open(GAME_ASSET).use { it.readBytes().toString(Charsets.UTF_8) }, packageName))
    )
}
