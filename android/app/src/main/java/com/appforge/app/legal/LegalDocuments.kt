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

    /** Short excerpt for onboarding consent UI (full text via [load]). */
    fun excerpt(document: Document, maxChars: Int = 420): String {
        val full = when (document) {
            Document.TERMS ->
                "You must be 18+. AppForge runs on your device. You are responsible for apps you generate and for complying with Android and third-party provider terms. Draft document — not legal advice."
            Document.PRIVACY ->
                "AppForge stores projects and keys on-device. Prompts go only to the AI provider you connect. No AppForge cloud account is required. Draft document — not legal advice."
            Document.ACCEPTABLE_USE ->
                "Do not use AppForge to build malware, spyware, or apps that harm others. Respect platform policies. Draft document — not legal advice."
        }
        return if (full.length <= maxChars) full else full.take(maxChars - 1) + "…"
    }
}
