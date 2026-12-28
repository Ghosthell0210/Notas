# Security Spec — Claridad Notes

## 1. Data Invariants

1. Every note under `/users/{userId}/notes/{noteId}` belongs strictly to `userId` (`ownerId == userId == request.auth.uid`), with `request.auth.token.email_verified == true`.
2. Every document ID (`userId`, `noteId`, `settingId`) matches `^[a-zA-Z0-9_\-]+$` with length <= 128.
3. No extra/shadow fields are allowed on create (`keys().hasOnly(...)`) or update (`diff().affectedKeys().hasOnly(...)`).
4. `ownerId`, `id`, and `createdAt` are immutable after creation; `createdAt` on create and `updatedAt` on create/update must equal `request.time`.
5. Strings have strict `maxLength` caps (`title <= 160`, `content <= 20000`, `originalContent <= 20000`, `summary <= 800`, `category <= 60`).
6. Arrays have strict size caps (`tags <= 10`, `tasks <= 30`, `ideas <= 8`) with element type guards when non-empty.
7. Settings under `/users/{userId}/settings/{settingId}` are strictly private to `userId`.
8. All other paths deny read and write by default.

## 2. Dirty Dozen Attack Payloads

1. **Unauthenticated Create**: Create `/users/userA/notes/n1` with `request.auth == null` -> DENIED.
2. **Cross-User Read**: Authenticated `userB` calls `get` on `/users/userA/notes/n1` -> DENIED.
3. **Cross-User List**: Authenticated `userB` queries `list` on `/users/userA/notes` -> DENIED.
4. **Unverified Email Write**: Authenticated `userA` with `email_verified: false` attempts `create` -> DENIED.
5. **Owner Spoofing**: Authenticated `userA` attempts `create` with `ownerId: "userB"` -> DENIED.
6. **Shadow Field Injection**: `userA` creates note with extra field `isAdmin: true` -> DENIED.
7. **ID Poisoning**: `userA` creates note with `noteId` containing spaces/symbols or > 128 chars -> DENIED.
8. **Content Resource Poisoning**: `userA` sets `title` > 160 chars or `content` > 20000 chars -> DENIED.
9. **Array Flood**: `userA` sets `tags` with 11 items or `tasks` with 31 items -> DENIED.
10. **Immutable Field Tampering**: `userA` updates `ownerId` or `createdAt` on existing note -> DENIED.
11. **Forged Timestamp**: `userA` creates note with client-provided `createdAt` != `request.time` -> DENIED.
12. **Type Poisoning on Update**: `userA` updates `pinned: "yes"` (string instead of bool) or `tags: [123]` -> DENIED.
