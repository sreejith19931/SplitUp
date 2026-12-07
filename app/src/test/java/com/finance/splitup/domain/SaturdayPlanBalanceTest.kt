package com.finance.splitup.domain

import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Reproduces the Saturday Plan group balance discrepancy seen on-device
 * (app showed You +35.23 / Geetika -35.23 / Akshay missing while the true
 * nets from the cloud doc are You -36.66 / Geetika -17.95 / Akshay +54.61).
 */
class SaturdayPlanBalanceTest {

    private val members = listOf(
        "Sreejith Rajagopalan",
        "Geetika Preman",
        "Akshay Narayan Sivasubramanian"
    )

    // Cloud doc: memberEmails are MISALIGNED with members order (akshay first
    // while Sreejith is members[0]).
    private val memberEmails = listOf(
        "akshay3900@gmail.com",
        "gpk0208@gmail.com",
        "punartham1993@gmail.com"
    )

    private fun group(expenses: List<GroupExpense>) = Group(
        id = "sat",
        name = "Saturday Plan",
        members = members,
        memberEmails = memberEmails,
        expenses = expenses,
        createdBy = "Sreejith Rajagopalan"
    )

    private val cloudExpenses = listOf(
        GroupExpense(id = "e1", title = "Ice Tea and Spezi", amount = 10.20, paidBy = "Akshay Narayan Sivasubramanian",
            splitAmong = listOf("Sreejith Rajagopalan", "Geetika Preman"), category = "Other"),
        GroupExpense(id = "e2", title = "Burgers, Dips, Fries", amount = 58.20, paidBy = "Akshay Narayan Sivasubramanian",
            splitAmong = listOf("Sreejith Rajagopalan", "Akshay Narayan Sivasubramanian", "Geetika Preman"), category = "Food & Dining"),
        GroupExpense(id = "e3", title = "Glühwein", amount = 8.0, paidBy = "Geetika Preman",
            splitAmong = listOf("Akshay Narayan Sivasubramanian", "Geetika Preman"), category = "Food & Dining"),
        GroupExpense(id = "e4", title = "Drinks", amount = 24.78, paidBy = "Akshay Narayan Sivasubramanian",
            splitAmong = listOf("Geetika Preman"), category = "Food & Dining"),
        GroupExpense(id = "e5", title = "Parking", amount = 3.0, paidBy = "Sreejith Rajagopalan",
            splitAmong = listOf("Sreejith Rajagopalan", "Akshay Narayan Sivasubramanian", "Geetika Preman"), category = "Transport"),
        GroupExpense(id = "e6", title = "Bowling", amount = 42.50, paidBy = "Geetika Preman",
            splitAmong = listOf("Sreejith Rajagopalan", "Akshay Narayan Sivasubramanian", "Geetika Preman"), category = "Entertainment")
    )

    @Test
    fun `cloud data yields correct net balances`() {
        val uc = CalculateGroupSettlementsUseCase()
        val nets = uc.calculateNetBalances(
            group(cloudExpenses),
            currentUserName = "Sreejith Rajagopalan",
            currentUserEmail = "punartham1993@gmail.com"
        )
        println("NETS: $nets")
        val settlements = uc.calculateSettlements(
            group(cloudExpenses),
            currentUserName = "Sreejith Rajagopalan",
            currentUserEmail = "punartham1993@gmail.com"
        )
        println("SETTLEMENTS: $settlements")

        // Equal splits ground truth:
        // You: +3.00 payer - 5.10 - 19.40 - 1.00 - 14.16 = -36.66
        assertEquals(-36.66, nets["Sreejith Rajagopalan"]!!, 0.01)
        assertEquals(-17.95, nets["Geetika Preman"]!!, 0.01)
        assertEquals(54.61, nets["Akshay Narayan Sivasubramanian"]!!, 0.01)
        // Everyone must be present as a key
        assertEquals(3, nets.size)
    }
}
