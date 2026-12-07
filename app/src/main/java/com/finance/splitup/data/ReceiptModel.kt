package com.finance.splitup.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class ReceiptLineItem(
    val id: String = UUID.randomUUID().toString(),
    // Every property MUST have a default: Firestore's mapper can only
    // deserialize classes with a no-argument constructor, and Kotlin only
    // synthesizes one when all constructor parameters are defaulted.
    // Without this, any group doc containing scanned receipt line items
    // fails "Could not deserialize object" and its realtime/fetch sync is
    // silently dropped.
    val name: String = "",
    val price: Double = 0.0,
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


