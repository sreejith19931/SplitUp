package com.finance.splitup.domain

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.FxRate
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupIdentity
import com.finance.splitup.data.Settlement
import kotlin.math.abs

data class SettlementResult(
    val netBalances: Map<String, Double>,
    val settlements: List<Settlement>
)

class CalculateGroupSettlementsUseCase {

    /**
     * One member row of the group with a unique display key.
     *
     * A display name is not an identity: two accounts can share a name. A
     * unique name keeps its plain text (so existing screens and tests read
     * "Alice"); a duplicated name gets a unique key ("Name (email)" or
     * "Name #2") so the two rows can never collapse into one balance.
     */
    private data class Row(
        val index: Int,
        val name: String,
        val email: String,
        val key: String
    )

    private fun rowsOf(group: Group): List<Row> {
        val names = (group.members + group.invitedMembers)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { group.memberAccounts.map { it.name.trim() }.filter { it.isNotEmpty() } }
        val counts = names.groupingBy { it.lowercase() }.eachCount()
        val used = mutableSetOf<String>()
        return names.mapIndexed { index, name ->
            val email = GroupIdentity.emailOf(group, name, index).trim().lowercase()
            val duplicateName = (counts[name.lowercase()] ?: 1) > 1
            var key = when {
                !duplicateName -> name
                email.isNotBlank() -> "$name ($email)"
                else -> "$name #${index + 1}"
            }
            if (key in used) key = "$name #${index + 1}"
            used += key
            Row(index = index, name = name, email = email, key = key)
        }
    }

    /**
     * The member row that is the signed-in user, resolved in ONE place for every
     * balance reader.
     *
     * A unique name resolves by name (this keeps legacy groups with misaligned
     * email arrays correct). When two rows share the name, the email decides.
     * Email is also the fallback when the display name changed after joining.
     */
    fun canonicalSelfName(
        group: Group,
        currentUserName: String = "You",
        currentUserEmail: String = ""
    ): String {
        val rows = rowsOf(group)
        val email = currentUserEmail.trim().lowercase()
        val named = if (currentUserName.isNotBlank() && !currentUserName.equals("You", ignoreCase = true)) {
            rows.filter { it.name.equals(currentUserName.trim(), ignoreCase = true) }
        } else emptyList()

        if (named.size == 1) return named.first().key
        if (named.size > 1) {
            if (email.isNotEmpty()) {
                named.firstOrNull { it.email.equals(email, ignoreCase = true) }?.let { return it.key }
            }
            return named.first().key
        }
        if (email.isNotEmpty()) {
            rows.firstOrNull { it.email.equals(email, ignoreCase = true) }?.let { return it.key }
        }
        rows.firstOrNull { it.name.equals("You", ignoreCase = true) }?.let { return it.key }
        return "You"
    }

    fun calculateNetBalances(
        group: Group,
        targetCurrency: String = group.expenses.firstOrNull()?.currency ?: Currencies.EUR,
        currentUserName: String = "You",
        currentUserEmail: String = ""
    ): Map<String, Double> {
        val rows = rowsOf(group)
        val canonicalSelf = canonicalSelfName(group, currentUserName, currentUserEmail)
        val selfEmail = currentUserEmail.trim().lowercase()
        val selfName = currentUserName.trim()

        // Every amount is accumulated in integer minor units so no cent is
        // lost to floating-point drift.
        val balances = LinkedHashMap<String, Long>()
        rows.forEach { balances[it.key] = 0L }

        fun resolveReference(reference: String): String {
            val text = reference.trim()
            if (text.isEmpty()) return ""
            if (text.equals("You", ignoreCase = true)) return canonicalSelf
            if (text.equals(canonicalSelf, ignoreCase = true) && canonicalSelf in balances) return canonicalSelf
            if (text.contains('@')) {
                rows.firstOrNull { it.email.equals(text, ignoreCase = true) }?.let { return it.key }
                if (selfEmail.isNotEmpty() && text.equals(selfEmail, ignoreCase = true)) return canonicalSelf
                return text.lowercase()
            }
            // Exact unique key (e.g. "Name (email)") wins.
            rows.firstOrNull { it.key.equals(text, ignoreCase = true) }?.let { return it.key }
            val named = rows.filter { it.name.equals(text, ignoreCase = true) }
            if (named.size == 1) return named.first().key
            if (named.isNotEmpty()) {
                // Namesakes: only the signed-in user's own name resolves to
                // self; an address or the unique key above resolves the rest.
                if (selfName.isNotEmpty() && text.equals(selfName, ignoreCase = true)) {
                    if (named.any { it.key == canonicalSelf }) return canonicalSelf
                    if (selfEmail.isNotEmpty()) {
                        named.firstOrNull { it.email.equals(selfEmail, ignoreCase = true) }?.let { return it.key }
                    }
                }
                return named.first().key
            }
            return text
        }

        fun add(key: String, deltaMinor: Long) {
            if (key.isEmpty()) return
            balances[key] = (balances[key] ?: 0L) + deltaMinor
        }

        // Resolve a split list row by row: two same-name rows listed twice map
        // to the two distinct rows (first occurrence -> first row, and so on).
        // Unique names and keys go through the normal resolver.
        fun resolveSplitList(names: List<String>): List<String> {
            val seenByName = mutableMapOf<String, Int>()
            val result = LinkedHashSet<String>()
            for (raw in names) {
                val text = raw.trim()
                if (text.isEmpty()) continue
                val isPlainDuplicatedName = !text.contains('@') &&
                    !text.equals("You", ignoreCase = true) &&
                    rows.none { it.key.equals(text, ignoreCase = true) } &&
                    rows.count { it.name.equals(text, ignoreCase = true) } > 1
                if (isPlainDuplicatedName) {
                    val occurrence = seenByName.getOrDefault(text.lowercase(), 0)
                    seenByName[text.lowercase()] = occurrence + 1
                    val candidates = rows.filter { it.name.equals(text, ignoreCase = true) }
                    val row = candidates.getOrNull(occurrence % candidates.size) ?: candidates.first()
                    result += row.key
                } else {
                    val key = resolveReference(text)
                    if (key.isNotEmpty()) result += key
                }
            }
            return result.toList()
        }

        // Equal split in minor units. The rounded share is computed once and
        // the rounding difference lands on the first member (the same order
        // the screens have always shown), always summing to the total.
        fun splitEvenlyStable(totalMinor: Long, count: Int): List<Long> {
            if (count <= 0) return emptyList()
            if (count == 1) return listOf(totalMinor)
            val roundedShare = java.math.BigDecimal.valueOf(totalMinor)
                .divide(java.math.BigDecimal.valueOf(count.toLong()), 0, java.math.RoundingMode.HALF_UP)
                .toLong()
            val remainder = totalMinor - roundedShare * count
            return List(count) { index -> if (index == 0) roundedShare + remainder else roundedShare }
        }

        for (expense in group.expenses) {
            val isIncome = expense.category == ExpenseCategories.INCOME || expense.amount < 0
            // The rate frozen on the row wins: a rate refresh must not change
            // a balance that was settled months ago.
            val convertedAmount = FxRate.convert(
                abs(expense.amount),
                expense.currency,
                targetCurrency,
                expense.fxRateToEur
            )
            if (!convertedAmount.isFinite() || expense.amount.isNaN()) continue
            val totalMinor = MoneyMath.toMinorUnits(convertedAmount)
            val payerKey = resolveReference(expense.paidBy)
            // Expense: payer is owed (+), members owe (-).
            // Income: payer owes (-), members are owed (+).
            val payerSign = if (isIncome) -1L else 1L
            val shareSign = -payerSign
            add(payerKey, payerSign * totalMinor)

            if (expense.splitMode == "CUSTOM" && expense.memberSplits.isNotEmpty()) {
                val entries = expense.memberSplits.entries.toList()
                val shares = MoneyMath.splitBySharesInMinorUnits(
                    totalMinor,
                    entries.map { it.value }
                )
                entries.forEachIndexed { index, entry ->
                    val memberKey = resolveReference(entry.key)
                    add(memberKey, shareSign * shares[index])
                }
            } else {
                val splitKeys = resolveSplitList(expense.splitAmong)
                    .ifEmpty { rows.map { it.key }.distinct() }
                if (splitKeys.isNotEmpty()) {
                    val shares = splitEvenlyStable(totalMinor, splitKeys.size)
                    splitKeys.forEachIndexed { index, key ->
                        add(key, shareSign * shares[index])
                    }
                }
            }
        }

        val rounded = balances.mapValues { MoneyMath.fromMinorUnits(it.value) }
        return MoneyMath.adjustResidualToZero(rounded)
    }

    fun calculateSettlements(
        group: Group,
        targetCurrency: String = group.expenses.firstOrNull()?.currency ?: Currencies.EUR,
        currentUserName: String = "You",
        currentUserEmail: String = ""
    ): List<Settlement> {
        val netBalances = calculateNetBalances(group, targetCurrency, currentUserName, currentUserEmail)
        val debtors = netBalances.filter { it.value < -0.01 }.mapValues { -it.value }.toMutableMap()
        val creditors = netBalances.filter { it.value > 0.01 }.toMutableMap()
        val settlements = mutableListOf<Settlement>()

        while (debtors.isNotEmpty() && creditors.isNotEmpty()) {
            val maxDebtor = debtors.maxByOrNull { it.value } ?: break
            val maxCreditor = creditors.maxByOrNull { it.value } ?: break

            val debtor = maxDebtor.key
            val debtorAmount = maxDebtor.value

            val creditor = maxCreditor.key
            val creditorAmount = maxCreditor.value

            val settleAmount = MoneyMath.round2(minOf(debtorAmount, creditorAmount))
            if (settleAmount > 0.009) {
                settlements.add(Settlement(from = debtor, to = creditor, amount = settleAmount))
            }

            val newDebtorBal = MoneyMath.round2((debtorAmount - settleAmount))
            if (newDebtorBal < 0.01) {
                debtors.remove(debtor)
            } else {
                debtors[debtor] = newDebtorBal
            }

            val newCreditorBal = MoneyMath.round2((creditorAmount - settleAmount))
            if (newCreditorBal < 0.01) {
                creditors.remove(creditor)
            } else {
                creditors[creditor] = newCreditorBal
            }
        }

        val combinedMap = mutableMapOf<Pair<String, String>, Double>()
        for (s in settlements) {
            val key = Pair(s.from, s.to)
            combinedMap[key] = (combinedMap[key] ?: 0.0) + s.amount
        }
        return combinedMap.map { (key, amount) ->
            Settlement(from = key.first, to = key.second, amount = MoneyMath.round2(amount))
        }.filter { it.amount > 0.009 }
    }

    fun execute(
        group: Group,
        targetCurrency: String = group.expenses.firstOrNull()?.currency ?: Currencies.EUR,
        currentUserName: String = "You",
        currentUserEmail: String = ""
    ): SettlementResult {
        val balances = calculateNetBalances(group, targetCurrency, currentUserName, currentUserEmail)
        val settlements = calculateSettlements(group, targetCurrency, currentUserName, currentUserEmail)
        return SettlementResult(netBalances = balances, settlements = settlements)
    }
}
