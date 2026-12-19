package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CategoryDetectorTest {

    @Before
    fun setUp() {
        CategoryDetector.clearLearnedMappingsForTesting()
    }

    @Test
    fun testFoodAndDiningDetection() {
        val titles = listOf(
            "Starbucks Coffee",
            "McDonald's Drive Thru",
            "DoorDash Order",
            "Boba Tea & Snacks",
            "Local Ramen Shop"
        )
        titles.forEach { title ->
            val result = CategoryDetector.detectCategory(title)
            assertEquals("Failed for title: $title", ExpenseCategories.FOOD, result.category)
        }
    }

    @Test
    fun testGroceriesDetection() {
        val titles = listOf(
            "Whole Foods Market",
            "Weekly Groceries",
            "Costco Wholesale",
            "Trader Joe's"
        )
        titles.forEach { title ->
            val result = CategoryDetector.detectCategory(title)
            assertEquals("Failed for title: $title", ExpenseCategories.GROCERIES, result.category)
        }
    }

    @Test
    fun testTransportDetection() {
        val titles = listOf(
            "Uber Ride to Downtown",
            "Shell Gas Station Fuel",
            "Monthly Metro Pass",
            "Delta Airfare Ticket",
            "Tesla Supercharger",
            "Yellow Cab Taxi",
            "Highway Toll"
        )
        titles.forEach { title ->
            val result = CategoryDetector.detectCategory(title)
            assertEquals("Failed for title: $title", ExpenseCategories.TRANSPORT, result.category)
        }
    }

    @Test
    fun testShoppingDetection() {
        val titles = listOf(
            "Apple Store iPhone",
            "Best Buy Laptop",
            "Zara Summer Dress",
            "Amazon Prime Order",
            "Nike Sneakers",
            "IKEA Office Desk"
        )
        titles.forEach { title ->
            val result = CategoryDetector.detectCategory(title)
            assertEquals("Failed for title: $title", ExpenseCategories.SHOPPING, result.category)
        }
    }

    @Test
    fun testBillsAndUtilitiesDetection() {
        val titles = listOf(
            "Monthly Electric Bill",
            "Comcast Internet WiFi",
            "Apartment House Rent",
            "Health Insurance Premium",
            "College Tuition Fee",
            "Water Utility Payment"
        )
        titles.forEach { title ->
            val result = CategoryDetector.detectCategory(title)
            assertEquals("Failed for title: $title", ExpenseCategories.BILLS, result.category)
        }
    }

    @Test
    fun testEntertainmentDetection() {
        val titles = listOf(
            "Netflix Monthly Subscription",
            "Spotify Premium",
            "IMAX Movie Tickets",
            "Steam Video Game",
            "Planet Fitness Gym Membership",
            "Concert Ticketmaster"
        )
        titles.forEach { title ->
            val result = CategoryDetector.detectCategory(title)
            assertEquals("Failed for title: $title", ExpenseCategories.ENTERTAINMENT, result.category)
        }
    }

    @Test
    fun testIncomeDetection() {
        val titles = listOf(
            "Monthly Salary Paycheck",
            "Freelance Client Payout",
            "Tax Refund Deposit",
            "Quarterly Dividends"
        )
        titles.forEach { title ->
            val result = CategoryDetector.detectCategory(title)
            assertEquals("Failed for title: $title", ExpenseCategories.INCOME, result.category)
        }
    }

    @Test
    fun testUserLearningMechanism() {
        val customTitle = "Joe's Special Workshop"
        CategoryDetector.learnCategory(customTitle, ExpenseCategories.ENTERTAINMENT)

        val result = CategoryDetector.detectCategory(customTitle)
        assertEquals(ExpenseCategories.ENTERTAINMENT, result.category)
        assertTrue(result.isLearned)
    }

    @Test
    fun testFuzzyMatchingAndSanitization() {
        val typoTitle = "Starbux Coffee"
        val result1 = CategoryDetector.detectCategory(typoTitle)
        assertEquals(ExpenseCategories.FOOD, result1.category)

        val clutteredTitle = "SQ *WALMART SUPERCENTER #1234 90210"
        val result2 = CategoryDetector.detectCategory(clutteredTitle)
        assertEquals(ExpenseCategories.GROCERIES, result2.category)
    }

    @Test
    fun testMultiLanguageDetection() {
        // Hinglish
        val hinglishFood = CategoryDetector.detectCategory("chai aur nashta")
        assertEquals(ExpenseCategories.FOOD, hinglishFood.category)

        val hinglishBill = CategoryDetector.detectCategory("bijli bill")
        assertEquals(ExpenseCategories.BILLS, hinglishBill.category)

        // German
        val germanFood = CategoryDetector.detectCategory("kaffee und kuchen")
        assertEquals(ExpenseCategories.FOOD, germanFood.category)

        val germanTransport = CategoryDetector.detectCategory("fahrkarte berlin")
        assertEquals(ExpenseCategories.TRANSPORT, germanTransport.category)

        val germanBill = CategoryDetector.detectCategory("monatsmiete und strom")
        assertEquals(ExpenseCategories.BILLS, germanBill.category)
    }

    @Test
    fun testGeneralTitlesMapToClosestExistingCategory() {
        val expected = mapOf(
            "emergency" to ExpenseCategories.HEALTH,
            "medical" to ExpenseCategories.HEALTH,
            "ambulance" to ExpenseCategories.HEALTH,
            "hospital" to ExpenseCategories.HEALTH,
            "medicine" to ExpenseCategories.HEALTH,
            "function" to ExpenseCategories.ENTERTAINMENT,
            "function hall" to ExpenseCategories.ENTERTAINMENT,
            "event" to ExpenseCategories.ENTERTAINMENT,
            "party" to ExpenseCategories.ENTERTAINMENT,
            "festival" to ExpenseCategories.ENTERTAINMENT,
            "pooja" to ExpenseCategories.ENTERTAINMENT,
            "relative" to ExpenseCategories.OTHER,
            "relatives" to ExpenseCategories.OTHER,
            "family" to ExpenseCategories.OTHER,
            "family transfer" to ExpenseCategories.OTHER,
            "transfer" to ExpenseCategories.OTHER,
            "gift" to ExpenseCategories.OTHER,
            "rent" to ExpenseCategories.BILLS,
            "bill" to ExpenseCategories.BILLS,
            "emi" to ExpenseCategories.BILLS,
            "fuel" to ExpenseCategories.TRANSPORT,
            "hotel" to ExpenseCategories.TRAVEL,
            "trip" to ExpenseCategories.TRAVEL,
            "travel" to ExpenseCategories.TRAVEL,
            "donation" to ExpenseCategories.OTHER,
            "charity" to ExpenseCategories.OTHER
        )
        expected.forEach { (title, category) ->
            val result = CategoryDetector.detectCategory(title, timestamp = noon)
            assertEquals("Wrong category for title: $title", category, result.category)
            assertTrue("Expected a confident match for: $title", result.confidence > 0f)
        }
    }

    @Test
    fun testRealPositiveTitles() {
        val expected = mapOf(
            "grocery" to ExpenseCategories.GROCERIES,
            "swiggy" to ExpenseCategories.FOOD,
            "uber" to ExpenseCategories.TRANSPORT,
            "electricity bill" to ExpenseCategories.BILLS
        )
        expected.forEach { (title, category) ->
            val result = CategoryDetector.detectCategory(title, timestamp = noon)
            assertEquals("Wrong category for title: $title", category, result.category)
        }
    }

    @Test
    fun testNonsenseTitleIsNotFoodAndHasNoConfidence() {
        // Use a timestamp inside the breakfast/lunch window so the temporal
        // prior would previously have forced Food & Dining.
        val result = CategoryDetector.detectCategory("zxqv blorptastic", timestamp = morning)
        assertEquals(ExpenseCategories.OTHER, result.category)
        assertEquals(0f, result.confidence, 0.001f)
        assertTrue(result.matchedKeyword == null)
    }

    private val noon: Long = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 13)
        set(java.util.Calendar.MINUTE, 0)
    }.timeInMillis

    private val morning: Long = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 8)
        set(java.util.Calendar.MINUTE, 0)
    }.timeInMillis
}
