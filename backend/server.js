"use strict";

const http = require("node:http");
const fs = require("node:fs");
const path = require("node:path");
const crypto = require("node:crypto");

const PORT = Number(process.env.PORT || 8080);
const TITLE_ID = (process.env.PLAYFAB_TITLE_ID || "").trim();
const SECRET_KEY = (process.env.PLAYFAB_SECRET_KEY || "").trim();
const OWNER_PLAYFAB_ID = (process.env.OWNER_PLAYFAB_ID || "").trim();
const GAME_SERVER_KEY = (process.env.GAME_SERVER_KEY || "").trim();
const ADMIN_PIN = (process.env.ADMIN_PIN || "").trim();
const ADMIN_SESSION_SECRET = (process.env.ADMIN_SESSION_SECRET || "").trim();
const STORE_PATH = path.resolve(process.env.STORE_PATH || "./data/project-ultra-store.json");
const ALLOWED_ORIGIN = (process.env.ALLOWED_ORIGIN || "").trim();
const MAX_REASON = 140;

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

function ensureConfig() {
  const missing = [];
  if (!TITLE_ID) missing.push("PLAYFAB_TITLE_ID");
  if (!SECRET_KEY) missing.push("PLAYFAB_SECRET_KEY");
  if (!OWNER_PLAYFAB_ID) missing.push("OWNER_PLAYFAB_ID");
  if (!GAME_SERVER_KEY) missing.push("GAME_SERVER_KEY");
  if (!ADMIN_PIN) missing.push("ADMIN_PIN");
  if (!ADMIN_SESSION_SECRET || ADMIN_SESSION_SECRET.length < 32) missing.push("ADMIN_SESSION_SECRET (at least 32 characters)");
  if (missing.length) {
    console.error("Missing required environment variables:", missing.join(", "));
    process.exit(1);
  }
}

function emptyStore() {
  return { players: {}, adminIds: [], audit: [] };
}
function readStore() {
  try {
    const parsed = JSON.parse(fs.readFileSync(STORE_PATH, "utf8"));
    return {
      players: parsed.players && typeof parsed.players === "object" ? parsed.players : {},
      adminIds: Array.isArray(parsed.adminIds) ? parsed.adminIds : [],
      audit: Array.isArray(parsed.audit) ? parsed.audit : []
    };
  } catch (e) {
    if (e.code !== "ENOENT") console.error("Could not read store; starting fresh:", e.message);
    return emptyStore();
  }
}
function writeStore(state) {
  fs.mkdirSync(path.dirname(STORE_PATH), { recursive: true });
  const temporary = STORE_PATH + ".tmp";
  fs.writeFileSync(temporary, JSON.stringify(state, null, 2), { mode: 0o600 });
  fs.renameSync(temporary, STORE_PATH);
}
function addAudit(state, actorId, action, targetId, details = {}) {
  state.audit.push({ at: new Date().toISOString(), actorId, action, targetId, details });
  if (state.audit.length > 1000) state.audit.splice(0, state.audit.length - 1000);
}
function json(res, status, data) {
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
  res.end(JSON.stringify(data));
}
function sendError(res, error) {
  const status = error instanceof HttpError ? error.status : 502;
  if (!(error instanceof HttpError)) console.error(error);
  json(res, status, { error: status === 502 ? "PlayFab/backend request failed." : error.message });
}
async function body(req) {
  const chunks = [];
  let length = 0;
  for await (const chunk of req) {
    length += chunk.length;
    if (length > 64 * 1024) throw new HttpError(413, "Request body is too large.");
    chunks.push(chunk);
  }
  if (!length) return {};
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    throw new HttpError(400, "Request body must be valid JSON.");
  }
}
function safeString(v, max = 180) {
  return typeof v === "string" ? v.trim().slice(0, max) : "";
}
async function playfab(api, payload) {
  const response = await fetch(`https://${TITLE_ID}.playfabapi.com/Server/${api}`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-SecretKey": SECRET_KEY
    },
    body: JSON.stringify(payload)
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok || (typeof result.code === "number" && result.code >= 400)) {
    const message = result.errorMessage || result.error || `PlayFab ${api} failed (${response.status}).`;
    throw new HttpError(502, message);
  }
  return result.data || {};
}
function constantTimeEqual(a, b) {
  const left = Buffer.from(String(a));
  const right = Buffer.from(String(b));
  return left.length === right.length && crypto.timingSafeEqual(left, right);
}
function makeOwnerToken() {
  const now = Date.now();
  const payload = Buffer.from(JSON.stringify({
    role: "owner",
    iat: now,
    exp: now + 8 * 60 * 60 * 1000
  })).toString("base64url");
  const signature = crypto.createHmac("sha256", ADMIN_SESSION_SECRET).update(payload).digest("base64url");
  return payload + "." + signature;
}
function authenticateAdmin(req) {
  const header = req.headers.authorization || "";
  const match = /^Bearer\s+(.+)$/i.exec(header);
  if (!match) throw new HttpError(401, "Unlock the admin app with the owner PIN first.");
  const token = match[1].trim();
  const parts = token.split(".");
  if (parts.length !== 2) throw new HttpError(401, "Admin session is invalid. Unlock again.");
  const [payloadPart, suppliedSignature] = parts;
  const expectedSignature = crypto.createHmac("sha256", ADMIN_SESSION_SECRET).update(payloadPart).digest("base64url");
  if (!constantTimeEqual(suppliedSignature, expectedSignature)) throw new HttpError(401, "Admin session is invalid. Unlock again.");
  let payload;
  try { payload = JSON.parse(Buffer.from(payloadPart, "base64url").toString("utf8")); }
  catch { throw new HttpError(401, "Admin session is invalid. Unlock again."); }
  if (payload.role !== "owner" || !Number.isFinite(payload.exp) || payload.exp <= Date.now()) {
    throw new HttpError(401, "Admin session expired. Enter the owner PIN again.");
  }
  return { playFabId: OWNER_PLAYFAB_ID, role: "owner", store: readStore() };
}
async function authenticatePlayer(req) {
  const header = req.headers.authorization || "";
  const match = /^Bearer\s+(.+)$/i.exec(header);
  if (!match) throw new HttpError(401, "Sign in to PlayFab first.");
  const sessionTicket = match[1].trim();
  const data = await playfab("AuthenticateSessionTicket", { SessionTicket: sessionTicket });
  const user = data.UserInfo || data.Info || {};
  const playFabId = safeString(user.PlayFabId || data.PlayFabId, 64);
  if (!playFabId) throw new HttpError(401, "PlayFab session ticket was not accepted.");
  return { playFabId };
}
async function requireAuth(req) {
  req.actor = authenticateAdmin(req);
  return req.actor;
}
async function requireAdmin(req) {
  const actor = await requireAuth(req);
  if (actor.role !== "owner" && actor.role !== "admin") throw new HttpError(403, "This PlayFab account is not an administrator.");
  return actor;
}
function verifyGameServerKey(req) {
  const provided = safeString(req.headers["x-game-server-key"], 500);
  if (!provided || provided !== GAME_SERVER_KEY) throw new HttpError(401, "Trusted game-server authentication required.");
}
function isBanned(ban) {
  if (ban.Active !== true) return false;
  if (!ban.Expires) return true;
  const expires = Date.parse(ban.Expires + (/[zZ]|[+-]\d\d:\d\d$/.test(ban.Expires) ? "" : "Z"));
  return Number.isNaN(expires) || expires > Date.now();
}
function playerResult(id, record, store) {
  const gameUsername = record?.gameUsername || "";
  const displayName = record?.displayName || gameUsername || id;
  return {
    playFabId: id,
    gameUsername,
    displayName,
    isAdmin: store.adminIds.includes(id) || id === OWNER_PLAYFAB_ID
  };
}

const server = http.createServer(async (req, res) => {
  try {
    if (ALLOWED_ORIGIN && req.headers.origin && req.headers.origin !== ALLOWED_ORIGIN) {
      throw new HttpError(403, "Origin not allowed.");
    }
    if (req.method === "OPTIONS") {
      const headers = {};
      if (ALLOWED_ORIGIN) {
        headers["Access-Control-Allow-Origin"] = ALLOWED_ORIGIN;
        headers["Vary"] = "Origin";
        headers["Access-Control-Allow-Headers"] = "Content-Type, Authorization, X-Game-Server-Key";
        headers["Access-Control-Allow-Methods"] = "GET, POST, OPTIONS";
      }
      res.writeHead(204, headers);
      return res.end();
    }
    if (ALLOWED_ORIGIN && req.headers.origin === ALLOWED_ORIGIN) {
      res.setHeader("Access-Control-Allow-Origin", ALLOWED_ORIGIN);
      res.setHeader("Vary", "Origin");
      res.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Game-Server-Key");
      res.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
    }

    const url = new URL(req.url, `http://${req.headers.host || "localhost"}`);
    if (req.method === "GET" && url.pathname === "/health") {
      return json(res, 200, { ok: true, service: "Project Ultra PlayFab backend" });
    }
    if (req.method !== "POST") throw new HttpError(405, "Use POST for this endpoint.");
    const data = await body(req);

    if (url.pathname === "/api/admin/login") {
      const suppliedPin = safeString(data.pin, 120);
      if (!suppliedPin || !constantTimeEqual(suppliedPin, ADMIN_PIN)) {
        throw new HttpError(401, "Incorrect owner PIN.");
      }
      return json(res, 200, {
        ok: true,
        token: makeOwnerToken(),
        role: "owner",
        playFabId: OWNER_PLAYFAB_ID,
        expiresInSeconds: 28800
      });
    }

    if (url.pathname === "/api/me") {
      const actor = await requireAuth(req);
      return json(res, 200, { role: actor.role, playFabId: actor.playFabId });
    }

    if (url.pathname === "/api/players/search") {
      const actor = await requireAdmin(req);
      const query = safeString(data.query, 100).toLocaleLowerCase();
      if (query.length < 2) throw new HttpError(400, "Enter at least two characters.");
      const store = actor.store;
      let results = Object.entries(store.players)
        .filter(([id, p]) => id.toLocaleLowerCase().includes(query) ||
          safeString(p.gameUsername, 120).toLocaleLowerCase().includes(query) ||
          safeString(p.displayName, 120).toLocaleLowerCase().includes(query))
        .slice(0, 25)
        .map(([id, record]) => playerResult(id, record, store));
      if (!results.length && /^[A-Za-z0-9]{12,64}$/.test(safeString(data.query, 100))) {
        try {
          const info = await playfab("GetUserAccountInfo", { PlayFabId: safeString(data.query, 64) });
          const user = info.UserInfo || {};
          const displayName = user.TitleInfo?.DisplayName || user.Username || safeString(data.query, 64);
          store.players[safeString(data.query, 64)] = {
            ...(store.players[safeString(data.query, 64)] || {}),
            displayName,
            updatedAt: new Date().toISOString()
          };
          writeStore(store);
          results = [playerResult(safeString(data.query, 64), store.players[safeString(data.query, 64)], store)];
        } catch {
          results = [];
        }
      }
      return json(res, 200, { players: results });
    }

    if (url.pathname === "/api/players/grant-admin") {
      const actor = await requireAdmin(req);
      if (actor.role !== "owner") throw new HttpError(403, "Only the owner can grant administrator permissions.");
      const targetId = safeString(data.playFabId, 64);
      if (!/^[A-Za-z0-9]{8,64}$/.test(targetId)) throw new HttpError(400, "Enter a valid PlayFab ID.");
      if (targetId === OWNER_PLAYFAB_ID) throw new HttpError(400, "The owner already has owner permissions.");
      const store = actor.store;
      if (!store.adminIds.includes(targetId)) store.adminIds.push(targetId);
      addAudit(store, actor.playFabId, "grant-admin", targetId);
      writeStore(store);
      return json(res, 200, { ok: true, playFabId: targetId, role: "admin" });
    }

    if (url.pathname === "/api/players/ban" || url.pathname === "/api/players/permanent-ban") {
      const actor = await requireAdmin(req);
      const targetId = safeString(data.playFabId, 64);
      const reason = safeString(data.reason, MAX_REASON);
      if (!/^[A-Za-z0-9]{8,64}$/.test(targetId)) throw new HttpError(400, "Select a valid player.");
      if (!reason) throw new HttpError(400, "A ban reason is required.");
      if (targetId === OWNER_PLAYFAB_ID) throw new HttpError(403, "The owner account cannot be banned from this panel.");
      const item = { PlayFabId: targetId, Reason: reason };
      if (url.pathname === "/api/players/ban") {
        const hours = Number(data.durationHours);
        if (!Number.isInteger(hours) || hours < 1 || hours > 87600) throw new HttpError(400, "Duration must be 1–87600 whole hours.");
        item.DurationInHours = hours;
      }
      const result = await playfab("BanUsers", { Bans: [item] });
      const store = actor.store;
      addAudit(store, actor.playFabId, url.pathname === "/api/players/ban" ? "timed-ban" : "permanent-ban", targetId,
        { reason, durationHours: item.DurationInHours ?? null });
      writeStore(store);
      return json(res, 200, { ok: true, bans: result.BanData || [] });
    }

    if (url.pathname === "/api/players/unban") {
      const actor = await requireAdmin(req);
      const targetId = safeString(data.playFabId, 64);
      if (!/^[A-Za-z0-9]{8,64}$/.test(targetId)) throw new HttpError(400, "Select a valid player.");
      const result = await playfab("RevokeAllBansForUser", { PlayFabId: targetId });
      const store = actor.store;
      addAudit(store, actor.playFabId, "unban", targetId);
      writeStore(store);
      return json(res, 200, { ok: true, banData: result.BanData || [] });
    }

    if (url.pathname === "/api/game/register-name") {
      verifyGameServerKey(req);
      const targetId = safeString(data.playFabId, 64);
      const username = safeString(data.gameUsername, 32);
      if (!/^[A-Za-z0-9]{8,64}$/.test(targetId)) throw new HttpError(400, "Invalid PlayFab ID.");
      if (!/^[A-Za-z0-9_ -]{2,24}$/.test(username)) throw new HttpError(400, "Username must be 2–24 letters, numbers, spaces, underscores, or hyphens.");
      const store = readStore();
      store.players[targetId] = {
        ...(store.players[targetId] || {}),
        gameUsername: username,
        displayName: username,
        updatedAt: new Date().toISOString()
      };
      writeStore(store);
      return json(res, 200, { ok: true });
    }

    if (url.pathname === "/api/game/register-self-name") {
      const actor = await authenticatePlayer(req);
      const requestedName = safeString(data.gameUsername, 32);
      if (!/^[A-Za-z0-9_ -]{2,24}$/.test(requestedName)) {
        throw new HttpError(400, "Username must be 2–24 letters, numbers, spaces, underscores, or hyphens.");
      }
      const info = await playfab("GetUserAccountInfo", { PlayFabId: actor.playFabId });
      const verifiedName = safeString(info.UserInfo?.TitleInfo?.DisplayName, 32);
      if (!verifiedName || verifiedName.toLocaleLowerCase() !== requestedName.toLocaleLowerCase()) {
        throw new HttpError(403, "The supplied name does not match this player's verified PlayFab title display name.");
      }
      const store = readStore();
      store.players[actor.playFabId] = {
        ...(store.players[actor.playFabId] || {}),
        gameUsername: verifiedName,
        displayName: verifiedName,
        updatedAt: new Date().toISOString()
      };
      writeStore(store);
      return json(res, 200, { ok: true, playFabId: actor.playFabId, gameUsername: verifiedName });
    }

    if (url.pathname === "/api/game/check-access") {
      const actor = await authenticatePlayer(req);
      const store = readStore();
      const isOwner = actor.playFabId === OWNER_PLAYFAB_ID;
      const isAdmin = isOwner || store.adminIds.includes(actor.playFabId);
      const role = isOwner ? "owner" : (isAdmin ? "admin" : "player");
      const identity = { playFabId: actor.playFabId, role, isAdmin, isOwner };
      const result = await playfab("GetUserBans", { PlayFabId: actor.playFabId });
      const bans = Array.isArray(result.BanData) ? result.BanData : [];
      const activeBan = bans.find(isBanned);
      if (activeBan) {
        return json(res, 403, {
          allowed: false,
          reason: activeBan.Reason || "Access blocked by a game ban.",
          expires: activeBan.Expires || null,
          ...identity
        });
      }
      return json(res, 200, { allowed: true, ...identity });
    }

    throw new HttpError(404, "Endpoint not found.");
  } catch (error) {
    sendError(res, error);
  }
});

ensureConfig();
server.listen(PORT, "0.0.0.0", () => {
  console.log(`Project Ultra PlayFab backend listening on port ${PORT}`);
  console.log("Owner PlayFab ID configured:", OWNER_PLAYFAB_ID ? "yes" : "no");
  console.log("PlayFab secret key is never returned to clients or logged.");
});