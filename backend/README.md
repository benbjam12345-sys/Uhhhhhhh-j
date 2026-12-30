# Project Ultra PlayFab moderation backend

This is the server-side API used by the Project Ultra Admin Android app. It calls PlayFab Server APIs from a trusted backend. **Never put the PlayFab Title Secret Key in the APK, Unity client, or any public repository.**

## Required configuration

Create a PlayFab title in your own PlayFab account, then configure these environment variables on a server you control:

- `PLAYFAB_TITLE_ID`: your title's public ID.
- `PLAYFAB_SECRET_KEY`: your title secret key; backend only.
- `OWNER_PLAYFAB_ID`: the exact PlayFab ID for the one owner account.
- `GAME_SERVER_KEY`: a long random secret used only by your own authoritative game server.
- `STORE_PATH`: location for the username/admin/audit JSON store. This location must be on persistent storage.
- `PORT`: hosting port, usually supplied by the platform.
- `ALLOWED_ORIGIN`: optional if a browser-based admin UI needs CORS.

Install/run with Node.js 20 or later:

```sh
cd backend
cp .env.example .env
# Fill in .env locally; do not commit it.
npm start
``

This server uses only Node.js built-ins, so no npm dependencies are required. Use HTTPS in deployment. For a host with ephemeral filesystems, attach a persistent disk and set `STORE_PATH` to that disk; otherwise the username registry, admin grants, and audit trail can be lost on restart.

## Admin app

The app asks for a local convenience PIN (`Ben Jammy 1 2 3`; the spoken equivalent “Ben Jammy one two three” is accepted), then signs in to your PlayFab title with a PlayFab account email/password. Enter this service's public HTTPS base URL in the app.

The PIN is not a cryptographic secret: an APK can be reverse-engineered. The actual authority is server-verified PlayFab sign-in plus server-side role checking. Only the PlayFab ID configured as `OWNER_PLAYFAB_ID` can grant other users administrator privileges. Admins can search registered usernames/IDs, create timed bans with a required reason, permanent bans with a required reason, and unban a player after a confirmation prompt.

## Username lookup

The backend deliberately does not trust a random game client to claim an arbitrary username. Your authoritative game server must call `POST /api/game/register-name` with the header `X-Game-Server-Key: <GAME_SERVER_KEY>` and JSON `{"playFabId":"...","gameUsername":"..." }` after it validates the real in-game account/name mapping.

## Game enforcement

PlayFab's Server/BanUsers and Server/RevokeAllBansForUser apply and revoke PlayFab bans. The game/server must check the authenticated player's ban state when allowing a player into your own sessions. The API `POST /api/game/check-access` validates the PlayFab session ticket and checks current bans. This endpoint can be called from your game, but a client-only check is bypassable; for strong enforcement, call it from the authoritative server before adding a player to a room.

## API endpoints

- `POST /api/me` — authenticated PlayFab ID and role.
- `POST /api/players/search` — admin-only username/PlayFab ID search.
- `POST /api/players/grant-admin` — owner-only admin grant.
- `POST /api/players/ban` — timed ban (hours + reason).
- `POST /api/players/permanent-ban` — permanent ban (reason, no expiry).
- `POST /api/players/unban` — revoke all active bans, after the app confirms.
- `POST /api/game/register-name` — trusted game-server-only registry update.
- `POST /api/game/check-access` — validate session ticket and deny currently banned players.
- `GET /health` — health check.

Every admin API call re-authenticates the PlayFab session ticket and verifies the caller's server-side role. The admin grant, ban, permanent-ban, and unban operations are recorded in the audit trail (last 1000 actions).
