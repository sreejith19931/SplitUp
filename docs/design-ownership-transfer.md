# Design note: ownership transfer

Status: implemented. Ownership transfer by account id, the owner-leave picker and the account-deletion preparation path exist in the app (`OwnershipTransfer`, `FinanceViewModel`). This note is kept as design background.

## The problem

A group has one owner (`ownerEmail`). Only the owner may delete the group,
approve a member's change or remove a member. When the owner leaves or
deletes the account, `ownerEmail` still names them, so every change waits
for someone who will never answer. The group becomes read-only for everyone.

## When a transfer happens

Three entry points, one code path:

1. **Owner leaves a group** — "Leave group" now shows a picker first.
2. **Owner deletes the account** — the delete flow lists the groups this
   account owns and asks once per group.
3. **Owner hands over on purpose** — a menu item "Make someone else the
   owner".

Each path calls one function: `transferOwnership(groupId, newOwnerEmail)`.
It writes `ownerEmail`, `createdBy` (the new owner's display name) and
`updatedAt` in one update. It does not touch the member arrays, the
expenses or the balances.

## Who can be the next owner

A member with a real email address. A pending invite cannot own a group.
The picker shows the member rows, not free text, and hides "You".

If the group has no other member with an address, the owner has two honest
choices: stay, or delete the group. The app says so and does not leave the
group ownerless.

## What the other members see

- An activity entry: "Sreejith made Pooja the owner".
- The group header reads "Created by Pooja" on the next sync.
- The approval cards move to the new owner on the next sync.
- Pending requests addressed to the old owner are **withdrawn**, and the
  requester gets one message: "Your request was withdrawn because the group
  owner changed. Please send it again." A new owner must not approve a
  change made under the old owner without seeing it asked for.
- Nothing else changes: balances, expenses, receipts and the member list
  stay exactly as they were.

## What happens to the old owner's data

The group and its history stay with the group. They are shared data, not
the old owner's property.

- Their expenses keep their name as the payer, exactly as today.
- Their remaining balance stays visible to the others as an unsettled
  amount. The leaving owner sees one dialog first: "You still owe €12.00 in
  Saturday Plan. Settle up first?" with Settle now / Leave anyway.
- Their own local copy of the group is removed on leave; the shared
  document keeps the history.
- If they only leave (not delete the account), nothing else of theirs is
  touched. Their personal expenses, incomes and investments stay.
- On account deletion, each owned group is transferred or deleted first.
  Only then does the existing cloud wipe run. No group is left with an
  absent owner.

## Rules and safety

The current rule lets any member update the group, so the transfer write
passes today. Before the group read rule is narrowed
(`docs/design-group-read-rule.md`), add one narrow rule: only the current
owner may change `ownerEmail`. Until that rule exists, the client check and
the activity entry are the guard.

A transfer must be idempotent. Two devices that transfer at the same time
resolve by `updatedAt`, and the losing write is reported once.

## Tests

- A member cannot become owner by editing their own copy.
- An owner with another addressable member must transfer or delete, not
  leave.
- A group with no other member cannot be left; it is deleted instead.
- Pending approvals to the old owner end as WITHDRAWN, with one message.
- Two-phone check: owner leaves, the other phone approves a new expense.

Estimated work: transfer + picker, medium; leave and delete guards, medium;
the narrow rule, small.
