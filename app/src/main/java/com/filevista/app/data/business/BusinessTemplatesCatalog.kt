package com.filevista.app.data.business

/**
 * Built-in catalog of 5 ready-to-use offline English business templates.
 */
object BusinessTemplatesCatalog {
    val all: List<BusinessTemplate> = listOf(
        BusinessTemplate(
            id = "tpl_consulting",
            name = "Consulting & Services Invoice",
            description = "Hourly advisory, implementation, or professional service billing.",
            category = BusinessCategory.INVOICES,
            defaultItems = listOf(
                InvoiceLineItem("tpl_c_1", "Advisory & Consultation Hours", 8.0, 2500.0),
                InvoiceLineItem("tpl_c_2", "Documentation & Deliverable Review", 1.0, 5000.0)
            ),
            defaultTaxPercent = 18.0,
            defaultNotes = "Payment due within 15 days via bank transfer or UPI.",
            invoicePrefix = "INV"
        ),
        BusinessTemplate(
            id = "tpl_product_sales",
            name = "Product Sales Invoice",
            description = "Standard itemized invoice for physical goods or software licenses.",
            category = BusinessCategory.INVOICES,
            defaultItems = listOf(
                InvoiceLineItem("tpl_p_1", "Standard Product Unit", 5.0, 1200.0),
                InvoiceLineItem("tpl_p_2", "Packaging & Dispatch", 1.0, 350.0)
            ),
            defaultTaxPercent = 18.0,
            defaultNotes = "Goods remain the property of the seller until paid in full.",
            invoicePrefix = "INV"
        ),
        BusinessTemplate(
            id = "tpl_retainer",
            name = "Monthly Retainer Invoice",
            description = "Recurring monthly support, maintenance, or agency retainer.",
            category = BusinessCategory.INVOICES,
            defaultItems = listOf(
                InvoiceLineItem("tpl_r_1", "Monthly Support Retainer", 1.0, 25000.0)
            ),
            defaultTaxPercent = 18.0,
            defaultNotes = "Covers scheduled maintenance and priority response for the billing month.",
            invoicePrefix = "RET"
        ),
        BusinessTemplate(
            id = "tpl_quotation",
            name = "Project Quotation / Estimate",
            description = "Client-ready scope estimate with milestones before project kickoff.",
            category = BusinessCategory.QUOTES,
            defaultItems = listOf(
                InvoiceLineItem("tpl_q_1", "Phase 1: Discovery & Planning", 1.0, 15000.0),
                InvoiceLineItem("tpl_q_2", "Phase 2: Execution & QA", 1.0, 35000.0)
            ),
            defaultTaxPercent = 18.0,
            defaultNotes = "Quotation valid for 30 days from the issue date.",
            invoicePrefix = "QT"
        ),
        BusinessTemplate(
            id = "tpl_receipt_voucher",
            name = "Payment Receipt Voucher",
            description = "Formal acknowledgment of received client or vendor payment.",
            category = BusinessCategory.RECEIPTS,
            defaultItems = listOf(
                InvoiceLineItem("tpl_v_1", "Payment Received Against Invoice", 1.0, 10000.0)
            ),
            defaultTaxPercent = 0.0,
            defaultNotes = "Received with thanks. Retain this voucher for your tax records.",
            invoicePrefix = "RCP"
        )
    )
}
