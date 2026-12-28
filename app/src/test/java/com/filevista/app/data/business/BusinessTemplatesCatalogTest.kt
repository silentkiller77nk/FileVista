package com.filevista.app.data.business

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BusinessTemplatesCatalogTest {

    @Test
    fun catalogContainsFiveValidTemplatesWithUniqueIdsAndPositiveTotals() {
        val templates = BusinessTemplatesCatalog.all
        assertEquals(5, templates.size)
        assertEquals(5, templates.map { it.id }.toSet().size)

        for (template in templates) {
            assertTrue("Template id blank", template.id.isNotBlank())
            assertTrue("Template name blank for ${template.id}", template.name.isNotBlank())
            assertTrue("Template description blank for ${template.id}", template.description.isNotBlank())
            assertTrue("Template prefix blank for ${template.id}", template.invoicePrefix.isNotBlank())
            assertTrue(
                "Invalid tax percent ${template.defaultTaxPercent} for ${template.id}",
                template.defaultTaxPercent in 0.0..100.0
            )
            assertTrue("Template items empty for ${template.id}", template.defaultItems.isNotEmpty())

            val totals = InvoiceCalculator.calculateTotals(
                items = template.defaultItems,
                taxPercent = template.defaultTaxPercent,
                discountPercent = 0.0
            )
            assertTrue(
                "Expected positive total for template ${template.id}, got ${totals.grandTotal}",
                totals.grandTotal > 0.0
            )
        }
    }

    @Test
    fun catalogCoversInvoicesQuotesAndReceiptVoucherCategories() {
        val categories = BusinessTemplatesCatalog.all.map { it.category }.toSet()
        assertTrue(BusinessCategory.INVOICES in categories)
        assertTrue(BusinessCategory.QUOTES in categories)
        assertTrue(BusinessCategory.RECEIPTS in categories)

        val prefixes = BusinessTemplatesCatalog.all.map { it.invoicePrefix }.toSet()
        assertTrue("INV" in prefixes)
        assertTrue("RET" in prefixes)
        assertTrue("QT" in prefixes)
        assertTrue("RCP" in prefixes)
    }

    @Test
    fun templateLookupByIdResolvesKnownEntryAndReturnsNullForUnknown() {
        val consulting = BusinessTemplatesCatalog.all.firstOrNull { it.id == "tpl_consulting" }
        assertEquals("Consulting & Services Invoice", consulting?.name)
        assertEquals("INV", consulting?.invoicePrefix)

        val missing = BusinessTemplatesCatalog.all.firstOrNull { it.id == "tpl_does_not_exist" }
        assertNull(missing)
    }
}
