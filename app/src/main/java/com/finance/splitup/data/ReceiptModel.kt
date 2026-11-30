package com.finance.splitup.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class ReceiptLineItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val price: Double,
    val assignedTo: List<String> = emptyList()
)

@Serializable
data class ExtractedReceipt(
    val merchantName: String,
    val date: String,
    val totalAmount: Double,
    val subtotal: Double = 0.0,
    val taxAmount: Double = 0.0,
    val tipAmount: Double = 0.0,
    val lineItems: List<ReceiptLineItem>,
    val currency: String = Currencies.EUR,
    val confidenceScore: Float = 0.98f
)


