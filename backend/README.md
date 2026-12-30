# Project Ultra PlayFab moderation backend

This is the server-side API used by the Project Ultra Admin Android app. It calls PlayFab Server APIs from a trusted backend. **Never put the PlayFab Title Secret Key in the APK, Unity client, or any public repository.**

## Required configuration

Create a PlayFab title in your own PlayFab account, then configure these environment variables on a server you control:

- `PLAYFAB_TITLE_ID`: your title's public ID.
- `PLAYFAB_SECRET_KEY`: your title secret key; backend only.
- `OWNER_PLAYFAB_ID`: the exact PlayFab ID for the one owner account.
- `GAME_SERVER_KEY`: a long random secret used only by your own authoritative game server.
- `ADMIN_PIN`: the normalized owner passcode checked by the server.
- `ADMIN_SESSION_SECRET`: a random signing secret of at least 32 characters for eight-hour admin sessions.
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

The Android app uses a single owner passcode (Ben B Jammy) and does not ask for a PlayFab email or password. The app calls POST /api/admin/login; the backend checks ADMIN_PIN from its environment and returns a signed, eight-hour owner session. Set ADMIN_PIN on the backend host to the lowercase normalized value accepted by the app. Set ADMIN_SESSION_SECRET to a random secret of at least 32 characters. The app must be built with the backend HTTPS URL via gradle -PadminApiRoot=https://YOUR-HOST assembleDebug; if that URL is blank, the passcode unlocks only the local interface and live search/actions remain disconnected.

The passcode is not a strong security boundary because it can be extracted from a distributed APK. The server validates it and signs short-lived owner sessions, but anyone who obtains the passcode can act as owner. Treat it as a convenience owner lock and rotate it if it leaks. Keep the PlayFab Title Secret Key and session-signing secret exclusively on the backend. Only an owner session can grant other users administrator privileges.

## Username lookup

The backend does not trust a player to register an arbitrary username. An authoritative game server can call `POST /api/game/register-name` with `X-Game-Server-Key` after validating its own canonical name mapping. A Unity client can instead call `POST /api/game/register-self-name` using that player's PlayFab Session Ticket; the backend checks the requested name against that same account's verified PlayFab title display name before storing it. The game must set its title display name to the player's canonical in-game name before registration.

## Game enforcement

PlayFab's Server/BanUsers and Server/RevokeAllBansForUser apply and revoke PlayFab bans. The game/server must check the authenticated player's ban state when allowing a player into your own sessions. The API `POST /api/game/check-access` validates the PlayFab session ticket and checks current bans. This endpoint can be called from your game, but a client-only check is bypassable; for strong enforcement, call it from the authoritative server before adding a player to a room.

## API endpoints

- `POST /api/admin/login` — exchange the owner passcode for a signed, eight-hour admin session.
- `POST /api/me` — authenticated owner ID and role.
- `POST /api/players/search` — admin-only username/PlayFab ID search.
- `POST /api/players/grant-admin` — owner-only admin grant.
- `POST /api/players/ban` — timed ban (hours + reason).
- `POST /api/players/permanent-ban` — permanent ban (reason, no expiry).
- `POST /api/players/unban` — revoke all active bans, after the app confirms.
- `POST /api/game/register-name` — trusted game-server-only registry update.
- `POST /api/game/check-access` — validate session ticket and deny currently banned players.
- `GET /health` — health check.

Every admin API call validates the signed, time-limited owner session issued after the PIN check. The game access endpoint separately validates a player's real PlayFab session ticket. The admin grant, ban, permanent-ban, and unban operations are recorded in the audit trail (last 1000 actions).
