package com.appforge.app.ai.generation

import android.content.Context

/** Loads the UI kit source that AppForge adds to every generated app. */
object UiKitTemplate {
    const val ASSET = "uikit/UiKit.java.txt"

    fun source(context: Context): String =
        context.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }

    /** The kit as a [GeneratedFile] in [packageName]. */
    fun file(context: Context, packageName: String): GeneratedFile =
        GeneratedFile(GenerationContract.UI_KIT_FILE, GenerationContract.withPackage(source(context), packageName))
}
