# Project Ultra status

This repository now contains the Project Ultra Admin Android source updates and PlayFab moderation backend source.

## Admin app changes in this revision
- Launch PIN gate: `Ben Jammy 1 2 3` (also accepts the spoken form “Ben Jammy one two three”).
- Project Ultra Admin branding.
- Existing PlayFab email/password sign-in.
- Player search by registered in-game username or PlayFab ID.
- Owner-only grant-admin control, enforced by the backend.
- Timed ban + reason, permanent ban + reason, and a confirmation prompt before unban.

## Important deployment prerequisites
This code is not connected to a live PlayFab title until the owner configures their Title ID, server secret, owner PlayFab ID and public HTTPS backend URL. The PlayFab secret belongs only in backend environment variables. The app requires an online HTTPS backend.

The compiled Gorilla Tag fan-game APK cannot be reliably transformed into a new Project Ultra game by editing its package alone. The Unity project or an authoritative game-server project is needed to integrate the runtime Y-button admin panel, admin/owner tags, server-enforced bans/kicks and an owner-only cosmetic entitlement safely.

Deliberately disruptive “lag gun” and “crash gun” features are not implemented. Server-moderated kick/ban actions can be implemented in your own game, provided the server verifies moderator permissions.
