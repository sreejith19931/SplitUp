package com.finance.splitup.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale
import com.finance.splitup.data.UiMessage

object PaymentDeepLinkHelper {

    /** Opens the payment app itself when the payee hasn't set a handle: launch
     *  the app, fall back to its Play Store listing, then to its website. */
    private fun launchAppToPaymentPage(
        context: Context,
        packageName: String,
        fallbackWebUrl: String,
        appName: String
    ): Boolean {
        val launchIntent = try {
            context.packageManager.getLaunchIntentForPackage(packageName)
        } catch (_: Exception) {
            null
        }
        return try {
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                com.finance.splitup.MainActivity.isExternalActionInProgress = true
                context.startActivity(launchIntent)
                true
            } else {
                val store = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
                store.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(store)
                true
            }
        } catch (_: Exception) {
            try {
                val web = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackWebUrl))
                web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                com.finance.splitup.MainActivity.isExternalActionInProgress = true
                context.startActivity(web)
                true
            } catch (e: Exception) {
                UiMessage.show("Could not launch $appName: ${e.localizedMessage}")
                false
            }
        }
    }

    fun launchUpiPayment(
        context: Context,
        vpa: String,
        payeeName: String,
        amount: Double,
        currency: String = "INR",
        note: String = "SplitUp Settlement"
    ): Boolean {
        val cleanVpa = vpa.trim()
        if (cleanVpa.isBlank()) {
            val displayName = payeeName.ifBlank { "Recipient" }
            UiMessage.showLong("$displayName has not set up a UPI VPA.")
            return false
        }
        return try {
            val formattedAmount = String.format(Locale.US, "%.2f", amount)
            val currStr = if (currency.contains("INR") || currency.contains("₹")) "INR" else "EUR"
            val uri = Uri.parse("upi://pay?pa=$cleanVpa&pn=${Uri.encode(payeeName)}&am=$formattedAmount&cu=$currStr&tn=${Uri.encode(note)}")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            val chooser = Intent.createChooser(intent, "Pay via UPI App")
            com.finance.splitup.MainActivity.isExternalActionInProgress = true
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            UiMessage.show("No UPI payment app found: ${e.localizedMessage}")
            false
        }
    }

    fun launchPaypalPayment(
        context: Context,
        paypalHandle: String,
        amount: Double,
        payeeName: String = "",
        currencySymbol: String = "$"
    ): Boolean {
        val cleanHandle = paypalHandle.trim().removePrefix("@")
        if (cleanHandle.isBlank()) {
            val displayName = payeeName.ifBlank { "Recipient" }
            UiMessage.showLong("$displayName hasn't added a PayPal username — opening PayPal to send it manually.")
            return launchAppToPaymentPage(context, "com.paypal.android.p2pmobile", "https://www.paypal.com/", "PayPal")
        }
        return try {
            val formattedAmount = String.format(Locale.US, "%.2f", amount)
            val paypalUrl = if (amount > 0) {
                "https://paypal.me/$cleanHandle/$formattedAmount"
            } else {
                "https://paypal.me/$cleanHandle"
            }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(paypalUrl))
            // Keep the app from re-locking (biometric timeout 0) while the
            // user is in PayPal — same courtesy the UPI/app paths get.
            com.finance.splitup.MainActivity.isExternalActionInProgress = true
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            UiMessage.show("Could not launch PayPal: ${e.localizedMessage}")
            false
        }
    }

    fun launchVenmoPayment(
        context: Context,
        venmoHandle: String,
        amount: Double,
        payeeName: String = "",
        note: String = "SplitUp"
    ): Boolean {
        val cleanHandle = venmoHandle.trim().removePrefix("@")
        if (cleanHandle.isBlank()) {
            val displayName = payeeName.ifBlank { "Recipient" }
            UiMessage.showLong("$displayName hasn't added a Venmo username — opening Venmo to send it manually.")
            return launchAppToPaymentPage(context, "com.venmo", "https://venmo.com/", "Venmo")
        }
        return try {
            val formattedAmount = String.format(Locale.US, "%.2f", amount)
            val uri = Uri.parse("https://venmo.com/$cleanHandle?txn=pay&amount=$formattedAmount&note=${Uri.encode(note)}")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            com.finance.splitup.MainActivity.isExternalActionInProgress = true
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            UiMessage.show("Could not launch Venmo: ${e.localizedMessage}")
            false
        }
    }

    fun launchRevolutPayment(
        context: Context,
        revolutTag: String,
        payeeName: String = ""
    ): Boolean {
        val cleanTag = revolutTag.trim().removePrefix("@")
        if (cleanTag.isBlank()) {
            val displayName = payeeName.ifBlank { "Recipient" }
            UiMessage.showLong("$displayName hasn't added a Revolut tag — opening Revolut to send it manually.")
            return launchAppToPaymentPage(context, "com.revolut.revolut", "https://revolut.com/", "Revolut")
        }
        return try {
            val uri = Uri.parse("https://revolut.me/$cleanTag")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            com.finance.splitup.MainActivity.isExternalActionInProgress = true
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            UiMessage.show("Could not launch Revolut: ${e.localizedMessage}")
            false
        }
    }
}
