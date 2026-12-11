package com.finance.splitup.data

import androidx.compose.runtime.Immutable

/**
 * One row of a group's member list.
 *
 * Members are stored as display names and two accounts can share a name, so a
 * name cannot select a row. The position can: the order here is the same as the
 * group screen (joined members first, then invited ones).
 */
@Immutable
data class GroupMemberRow(
    val index: Int,
    val name: String,
    val email: String,
    val isPending: Boolean,
    val isCreator: Boolean,
    val isSelf: Boolean,
    /** True when another row carries the same normalised name. */
    val isNamesake: Boolean = false
) {
    /** "You" for the signed-in account, otherwise the stored name. */
    val label: String get() = if (isSelf) "You" else name
}

object GroupMemberRows {

    fun of(group: Group, selfName: String, selfEmail: String): List<GroupMemberRow> {
        val joined = group.members.mapIndexed { i, name -> rowOf(group, name, i, false, selfName, selfEmail) }
        val invited = group.invitedMembers.mapIndexed { i, name ->
            rowOf(group, name, group.members.size + i, true, selfName, selfEmail)
        }
        val all = joined + invited
        val keys = all.map { normalise(it.name) }
        return all.mapIndexed { i, row ->
            row.copy(isNamesake = keys.count { it == keys[i] && it.isNotEmpty() } > 1)
        }
    }

    private fun rowOf(
        group: Group,
        name: String,
        index: Int,
        isPending: Boolean,
        selfName: String,
        selfEmail: String
    ): GroupMemberRow {
        val email = GroupIdentity.emailOf(group, name, index)
        val isSelf = GroupIdentity.isMe(group, name, selfName, selfEmail, index)
        val isCreator = when {
            group.ownerEmail.isNotBlank() && email.isNotBlank() ->
                email == group.ownerEmail.trim().lowercase()
            group.createdBy.isNotBlank() ->
                name.trim() == group.createdBy.trim() || (isSelf && group.createdBy == "You")
            else -> false
        }
        return GroupMemberRow(index, name, email, isPending, isCreator, isSelf)
    }

    /** Drops one row by position. Two rows can hold the same name, so not by name. */
    fun removeAt(rows: List<GroupMemberRow>, index: Int): List<GroupMemberRow> =
        if (index in rows.indices) rows.filterIndexed { i, _ -> i != index } else rows

    /** Joined names in row order; duplicates are kept on purpose. */
    fun joinedNames(rows: List<GroupMemberRow>): List<String> =
        rows.filterNot { it.isPending }.map { it.name }

    fun joined(rows: List<GroupMemberRow>): List<GroupMemberRow> = rows.filterNot { it.isPending }

    fun invited(rows: List<GroupMemberRow>): List<GroupMemberRow> = rows.filter { it.isPending }

    private fun normalise(value: String): String =
        value.trim().lowercase().replace(" ", "").replace(".", "").replace("_", "").replace("-", "")
}
