package com.appforge.app.legal

import org.junit.Assert.*
import org.junit.Test

class LegalDocumentsTest {

    @Test
    fun `all three draft documents are listed`() {
        val docs = LegalDocuments.all()
        assertEquals(3, docs.size)
        assertTrue(docs.any { it == LegalDocuments.Document.TERMS })
        assertTrue(docs.any { it == LegalDocuments.Document.PRIVACY })
        assertTrue(docs.any { it == LegalDocuments.Document.ACCEPTABLE_USE })
    }

    @Test
    fun `draft banner is explicit`() {
        assertTrue(LegalDocuments.DRAFT_BANNER.contains("DRAFT"))
        assertTrue(LegalDocuments.DRAFT_BANNER.contains("legal review"))
    }

    @Test
    fun `document titles are set`() {
        LegalDocuments.all().forEach {
            assertTrue(it.title.isNotBlank())
            assertTrue(it.assetPath.startsWith("legal/"))
        }
    }
}
