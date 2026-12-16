# Design note: group document read rule

Status: implemented. `firestore.rules` now restricts group reads to members and serves invite previews through `groups/{groupId}/invite/{token}` with owner-applied join requests. This note is kept as design background.

## The problem

Today `groups/{groupId}` allows `read: if isSignedIn()`. Any account that
learns a group id reads the whole document: member names, member emails,
payment handles, every expense and every amount. The id travels in invite
links, QR codes, push payloads and logs.

A narrow rule is easy: `allow read: if isMemberIn(resource.data)`. It breaks
one real flow: a person who is not yet a member opens an invite link and
must see enough to accept it.

## The rule we want

One read rule with three paths, no fourth:

1. **Member** — `isMemberIn(resource.data)`. Full document.
2. **Invitee with a token** — reads only
   `groups/{groupId}/invite/{tokenId}`. That document holds the group name,
   the owner's display name, the emoji, the member count and a `revoked`
   flag. It holds no amounts, no emails, no handles and no expense list.
   `allow read: if isSignedIn()` on that subcollection only.
3. **Nothing else.** `user_lookup` keeps serving "find friends"; it is
   separate and must not be widened to cover invites.

## How a non-member joins

The join must not require reading the group. Two options:

- **Owner-device join (no server today).** The invitee writes
  `join_requests/{groupId}_{uid}` with create-only rules and no read. The
  owner's phone, which is a member, applies the request by appending the
  uid and email to the group in one transaction, then deletes the request.
  Works with the current stack; adds one hop.
- **Server join (later).** A Cloud Function validates the token, checks the
  group is not archived, appends the member and returns only a success
  flag. Cleaner, but it adds a backend to a project that has none.

## What must keep working

- A member reads their group offline from the local Room copy. The rule only
  gates the cloud read, so the local copy and the sync push are unaffected.
- An approval card for the owner still reads the group; the owner is a
  member.
- A removed member loses the cloud read on the next request, because
  `isMemberIn(resource.data)` is evaluated against the new member list.
- An invite link that is revoked deletes the token document, so the link
  stops showing even a preview.

## Deploy order

1. Ship the client that writes and reads `groups/{id}/invite/{token}` and
   the `join_requests` path. Keep the old rule.
2. One release later, tighten the group read rule. Keep the old link format
   working through the preview document, not through the group document.
3. Remove the wide rule.

Rollback is one rule deploy: restore `read: if isSignedIn()`.

## Tests to add before the deploy

In `firestore-tests/`:

- a member reads the group; a stranger is denied;
- a stranger reads the invite preview;
- the invite preview document holds no `expenses`, `memberEmails` or handle
  fields (shape test on the written document);
- a stranger cannot create or overwrite the invite preview;
- a stranger cannot append themselves to `memberUids`;
- the owner applies a join request and the joiner then reads the group.

Estimated work: client + token document, medium; join path, large; rules and
tests, small.
