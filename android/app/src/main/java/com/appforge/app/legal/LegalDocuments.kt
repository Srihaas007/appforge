package com.appforge.app.legal

import android.content.Context

/**
 * Loads draft legal documents from assets for in-app display.
 * All documents are marked DRAFT and require legal review before production use.
 */
object LegalDocuments {

    enum class Document(val assetPath: String, val title: String) {
        TERMS("legal/TERMS_OF_USE.md", "Terms of Use"),
        PRIVACY("legal/PRIVACY_POLICY.md", "Privacy Policy"),
        ACCEPTABLE_USE("legal/ACCEPTABLE_USE.md", "Acceptable Use")
    }

    const val DRAFT_BANNER =
        "DRAFT — Requires legal review before publication. Placeholders like [Controller name / contact email] are intentional."

    fun load(context: Context, document: Document): String {
        return try {
            context.assets.open(document.assetPath).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            "Unable to load ${document.title}.\n\n$DRAFT_BANNER"
        }
    }

    fun all(): List<Document> = Document.entries
}
