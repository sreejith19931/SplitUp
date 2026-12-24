// SplitUp push-relay serverless function (Vercel).
//
// The Android app cannot hold the OneSignal REST API key (it would be
// extractable from the APK). Instead it calls this endpoint with the
// *sender's own Firebase ID token*; we verify the token against Google's
// public certs (no service account needed), sanity-check the payload, check
// that the sender is a member of the named group (using the sender's own
// Firestore access), apply a simple per-user rate limit, and only then
// forward the push to OneSignal with the key from env vars.
//
// Required env var: ONESIGNAL_REST_KEY (Vercel -> Settings -> Environment Variables).

const ONESIGNAL_APP_ID = process.env.ONESIGNAL_APP_ID || "607e86ec-f74c-4419-ab95-2e420c912bde";
const FIREBASE_PROJECT_ID = "splitup-8b56a";
const CERTS_URL =
  "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com";

let cachedCerts = null;
let cachedCertsAt = 0;
let cachedCertsTtlMs = 60 * 60 * 1000;

const REQUEST_TIMEOUT_MS = 8000;

function fetchWithTimeout(url, options, timeoutMs = REQUEST_TIMEOUT_MS) {
  return fetch(url, { ...options, signal: AbortSignal.timeout(timeoutMs) });
}

// Simple per-instance sliding-window rate limit. Serverless instances are not
// shared, so this is best-effort protection; a shared store (Redis/Firestore)
// would be needed for a hard global limit.
const RATE_LIMIT_WINDOW_MS = 10 * 60 * 1000;
const RATE_LIMIT_MAX = 60;
const rateBuckets = new Map();

function isRateLimited(uid) {
  const now = Date.now();
  const recent = (rateBuckets.get(uid) || []).filter((t) => now - t < RATE_LIMIT_WINDOW_MS);
  if (recent.length >= RATE_LIMIT_MAX) {
    rateBuckets.set(uid, recent);
    return true;
  }
  recent.push(now);
  rateBuckets.set(uid, recent);
  if (rateBuckets.size > 1000) {
    for (const [key, times] of rateBuckets) {
      if (!times.length || now - times[times.length - 1] >= RATE_LIMIT_WINDOW_MS) {
        rateBuckets.delete(key);
      }
    }
  }
  return false;
}

function parseMaxAgeMs(cacheControl) {
  if (!cacheControl) return null;
  const match = /(?:^|,)\s*max-age=(\d+)/i.exec(cacheControl);
  if (!match) return null;
  const seconds = Number(match[1]);
  if (!Number.isFinite(seconds)) return null;
  // Keep Google's rotation window, bounded to 60s..24h so a bad header cannot
  // pin a stale key forever or force a cert fetch on every request.
  return Math.min(Math.max(seconds * 1000, 60 * 1000), 24 * 60 * 60 * 1000);
}

async function getFirebasePublicCerts() {
  const now = Date.now();
  if (cachedCerts && now - cachedCertsAt < cachedCertsTtlMs) return cachedCerts;
  const res = await fetchWithTimeout(CERTS_URL);
  if (!res.ok) throw new Error(`cert fetch failed: ${res.status}`);
  const certs = await res.json(); // { kid: x509 PEM, ... }
  cachedCerts = certs;
  cachedCertsAt = now;
  cachedCertsTtlMs = parseMaxAgeMs(res.headers.get("cache-control")) || 60 * 60 * 1000;
  return cachedCerts;
}

// Minimal RS256 JWT verification for Firebase ID tokens (Node crypto, no deps).
async function verifyFirebaseIdToken(idToken) {
  const parts = String(idToken || "").split(".");
  if (parts.length !== 3) throw new Error("malformed token");

  const crypto = require("crypto");
  const header = JSON.parse(Buffer.from(parts[0], "base64url").toString("utf8"));
  if (header.alg !== "RS256") throw new Error("unexpected alg");

  const certs = await getFirebasePublicCerts();
  const certPem = certs[header.kid];
  if (!certPem) throw new Error("unknown token key id");

  const x509 = new crypto.X509Certificate(certPem);
  const verifier = crypto.createVerify("RSA-SHA256");
  verifier.update(`${parts[0]}.${parts[1]}`);
  if (!verifier.verify(x509.publicKey, parts[2], "base64url")) {
    throw new Error("bad signature");
  }

  const claims = JSON.parse(Buffer.from(parts[1], "base64url").toString("utf8"));
  const nowSec = Math.floor(Date.now() / 1000);
  if (claims.exp <= nowSec) throw new Error("token expired");
  if (claims.iat > nowSec + 300) throw new Error("token issued in the future");
  if (claims.aud !== FIREBASE_PROJECT_ID) throw new Error("wrong audience");
  if (claims.iss !== `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`) {
    throw new Error("wrong issuer");
  }
  if (!claims.sub) throw new Error("missing subject");

  return claims; // { sub: uid, email?, name?, ... }
}

const FIRESTORE_BASE =
  `https://firestore.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}` +
  `/databases/(default)/documents`;

function firestoreDocUrl(path) {
  return `${FIRESTORE_BASE}/${path}`;
}

async function readFirestoreDoc(idToken, url) {
  try {
    const res = await fetchWithTimeout(url, {
      headers: { Authorization: `Bearer ${idToken}` },
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (_e) {
    return null;
  }
}

function stringArray(field) {
  const values = field?.arrayValue?.values;
  return Array.isArray(values) ? values.map((v) => String(v.stringValue || "")) : [];
}

// Reads the group through the sender's own Firestore access (rules still
// apply) and checks that the sender is a member or the owner. Returns the
// group fields only when the relationship is proven, otherwise null.
async function readGroupForMember(idToken, groupId, sender) {
  if (!groupId || groupId.length > 200 || /[/\\]/.test(groupId)) return null;
  const doc = await readFirestoreDoc(idToken, firestoreDocUrl(`groups/${encodeURIComponent(groupId)}`));
  if (!doc) return null;
  const fields = doc.fields || {};
  const uid = String(sender.sub || "");
  const email = String(sender.email || "").toLowerCase();
  const memberUids = stringArray(fields.memberUids);
  const memberEmails = stringArray(fields.memberEmails).map((v) => v.toLowerCase());
  const ownerEmail = String(fields.ownerEmail?.stringValue || "").toLowerCase();
  const ownerUid = String(fields.ownerUid?.stringValue || "");
  if (uid && (memberUids.includes(uid) || (ownerUid && ownerUid === uid))) return fields;
  if (email && (memberEmails.includes(email) || (ownerEmail && ownerEmail === email))) return fields;
  return null;
}

// Only group members may be push targets. memberUids is authoritative for
// accounts that have joined; legacy groups may only list emails, so resolve
// those through the public user_lookup/{email} documents (the same lookup the
// app itself uses) and accept UIDs found there.
async function resolveAllowedTargetUids(idToken, fields) {
  const allowed = new Set(stringArray(fields.memberUids));
  const ownerUid = String(fields.ownerUid?.stringValue || "");
  if (ownerUid) allowed.add(ownerUid);
  const emails = stringArray(fields.memberEmails)
    .map((v) => v.trim().toLowerCase())
    .filter(Boolean)
    .slice(0, 50);
  if (emails.length === 0) return allowed;
  const docs = await Promise.all(
    emails.map((email) =>
      readFirestoreDoc(idToken, firestoreDocUrl(`user_lookup/${encodeURIComponent(email)}`))
    )
  );
  for (const doc of docs) {
    const uid = String(doc?.fields?.uid?.stringValue || "");
    if (uid) allowed.add(uid);
  }
  return allowed;
}

function sendJson(res, status, obj) {
  res.statusCode = status;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  res.setHeader("Cache-Control", "no-store");
  res.end(JSON.stringify(obj));
}

function badRequest(res, msg) {
  sendJson(res, 400, { error: msg });
}

module.exports = async (req, res) => {
  if (req.method !== "POST") {
    res.setHeader("Allow", "POST");
    return sendJson(res, 405, { error: "Method Not Allowed" });
  }

  const authHeader = req.headers.authorization || "";
  if (!authHeader.startsWith("Bearer ")) {
    return sendJson(res, 401, { error: "Missing Bearer token" });
  }

  const idToken = authHeader.slice(7);
  let sender;
  try {
    sender = await verifyFirebaseIdToken(idToken);
  } catch (e) {
    return sendJson(res, 401, { error: `Invalid token: ${e.message}` });
  }

  if (isRateLimited(sender.sub)) {
    return sendJson(res, 429, { error: "Too many requests" });
  }

  let body;
  try {
    body = typeof req.body === "string" ? JSON.parse(req.body) : req.body;
  } catch (_e) {
    return badRequest(res, "Invalid JSON body");
  }

  const title = String(body?.title || "").trim();
  const contents = String(body?.body || "").trim();
  const targetUids = Array.isArray(body?.targetUids) ? [...new Set(body.targetUids.map(String))] : [];
  const groupId = String(body?.groupId || "");

  if (!title || title.length > 120) return badRequest(res, "Invalid title");
  if (!contents || contents.length > 400) return badRequest(res, "Invalid body");
  if (!groupId || groupId.length > 200 || /[/\\]/.test(groupId)) return badRequest(res, "Invalid groupId");
  if (targetUids.length === 0 || targetUids.length > 50) return badRequest(res, "Invalid targetUids");
  if (targetUids.some((u) => !/^[A-Za-z0-9_-]{1,128}$/.test(u))) {
    return badRequest(res, "Invalid target uid format");
  }

  // Membership is checked on the server with the sender's own Firestore
  // access: the sender must be in the group AND every target must be a member
  // of that same group. A member of group A cannot push to users in group B.
  const groupFields = await readGroupForMember(idToken, groupId, sender);
  if (!groupFields) {
    return sendJson(res, 403, { error: "Sender is not a member of this group" });
  }
  const allowedTargets = await resolveAllowedTargetUids(idToken, groupFields);
  if (targetUids.some((uid) => !allowedTargets.has(uid))) {
    return sendJson(res, 403, { error: "One or more target users are not members of this group" });
  }

  // Whitelisted, bounded passthrough data for deep-link / dedupe on the
  // client. groupId and senderUid are server-owned and never taken from here.
  const extraData = {};
  const src = body?.data && typeof body.data === "object" ? body.data : {};
  for (const [k, v] of Object.entries(src)) {
    if (Object.keys(extraData).length >= 10) break;
    if (
      /^(requestId|requestType|targetId|groupName)$/.test(k) &&
      typeof v === "string" &&
      v.length <= 200
    ) {
      extraData[k] = v;
    }
  }

  const restKey = process.env.ONESIGNAL_REST_KEY;
  if (!restKey) {
    console.error("ONESIGNAL_REST_KEY is not configured");
    return sendJson(res, 500, { error: "Push relay not configured" });
  }

  const payload = {
    app_id: ONESIGNAL_APP_ID,
    include_aliases: { external_id: targetUids },
    target_channel: "push",
    headings: { en: title },
    contents: { en: contents },
    // Server-owned fields come last so passthrough data can never override them.
    data: { ...extraData, groupId, senderUid: sender.sub },
  };

  try {
    const osRes = await fetchWithTimeout("https://onesignal.com/api/v1/notifications", {
      method: "POST",
      headers: {
        "Content-Type": "application/json; charset=utf-8",
        Authorization: `Basic ${restKey}`,
      },
      body: JSON.stringify(payload),
    });
    const text = await osRes.text();
    if (!osRes.ok) {
      console.error(`OneSignal rejected notification: ${osRes.status} ${text.slice(0, 300)}`);
      return sendJson(res, 502, { error: "OneSignal rejected notification" });
    }
    return sendJson(res, 200, { ok: true });
  } catch (e) {
    console.error("OneSignal request failed", e);
    return sendJson(res, 502, { error: "Failed to reach OneSignal" });
  }
};
