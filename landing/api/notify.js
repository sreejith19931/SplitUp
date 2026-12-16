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

async function getFirebasePublicCerts() {
  const now = Date.now();
  if (cachedCerts && now - cachedCertsAt < 60 * 60 * 1000) return cachedCerts;
  const res = await fetch(CERTS_URL);
  if (!res.ok) throw new Error(`cert fetch failed: ${res.status}`);
  cachedCerts = await res.json(); // { kid: x509 PEM, ... }
  cachedCertsAt = now;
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

// Reads the group through the sender's own Firestore access (rules still
// apply) and checks that the sender is a member or the owner. Returns true
// only when the relationship is proven.
async function isSenderGroupMember(idToken, groupId, sender) {
  if (!groupId || groupId.length > 200 || /[/\\]/.test(groupId)) return false;
  const url =
    `https://firestore.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}` +
    `/databases/(default)/documents/groups/${encodeURIComponent(groupId)}`;
  let res;
  try {
    res = await fetch(url, {
      headers: { Authorization: `Bearer ${idToken}` },
    });
  } catch (_e) {
    return false;
  }
  if (!res.ok) return false;
  let doc;
  try {
    doc = await res.json();
  } catch (_e) {
    return false;
  }
  const fields = doc && doc.fields ? doc.fields : {};
  const stringArray = (field) => {
    const values = field?.arrayValue?.values;
    return Array.isArray(values) ? values.map((v) => String(v.stringValue || "").toLowerCase()) : [];
  };
  const uid = String(sender.sub || "").toLowerCase();
  const email = String(sender.email || "").toLowerCase();
  const memberUids = stringArray(fields.memberUids);
  const memberEmails = stringArray(fields.memberEmails);
  const ownerEmail = String(fields.ownerEmail?.stringValue || "").toLowerCase();
  if (uid && memberUids.includes(uid)) return true;
  if (email && memberEmails.includes(email)) return true;
  if (email && ownerEmail && ownerEmail === email) return true;
  return false;
}

function badRequest(res, msg) {
  res.statusCode = 400;
  res.setHeader("Content-Type", "application/json");
  res.end(JSON.stringify({ error: msg }));
}

module.exports = async (req, res) => {
  if (req.method !== "POST") {
    res.statusCode = 405;
    return res.end("Method Not Allowed");
  }

  const authHeader = req.headers.authorization || "";
  if (!authHeader.startsWith("Bearer ")) {
    res.statusCode = 401;
    return res.end(JSON.stringify({ error: "Missing Bearer token" }));
  }

  const idToken = authHeader.slice(7);
  let sender;
  try {
    sender = await verifyFirebaseIdToken(idToken);
  } catch (e) {
    res.statusCode = 401;
    return res.end(JSON.stringify({ error: `Invalid token: ${e.message}` }));
  }

  if (isRateLimited(sender.sub)) {
    res.statusCode = 429;
    return res.end(JSON.stringify({ error: "Too many requests" }));
  }

  let body;
  try {
    body = typeof req.body === "string" ? JSON.parse(req.body) : req.body;
  } catch (_e) {
    return badRequest(res, "Invalid JSON body");
  }

  const title = String(body?.title || "").trim();
  const contents = String(body?.body || "").trim();
  const targetUids = Array.isArray(body?.targetUids) ? body.targetUids.map(String) : [];
  const groupId = String(body?.groupId || "");

  if (!title || title.length > 120) return badRequest(res, "Invalid title");
  if (!contents || contents.length > 400) return badRequest(res, "Invalid body");
  if (!groupId) return badRequest(res, "Missing groupId");
  if (targetUids.length === 0 || targetUids.length > 50) return badRequest(res, "Invalid targetUids");
  if (targetUids.some((u) => !/^[A-Za-z0-9_-]{1,128}$/.test(u))) {
    return badRequest(res, "Invalid target uid format");
  }

  if (!(await isSenderGroupMember(idToken, groupId, sender))) {
    res.statusCode = 403;
    res.setHeader("Content-Type", "application/json");
    return res.end(JSON.stringify({ error: "Sender is not a member of this group" }));
  }

  // Whitelisted, bounded passthrough data for deep-link / dedupe on the client.
  const extraData = {};
  const src = body?.data && typeof body.data === "object" ? body.data : {};
  for (const [k, v] of Object.entries(src)) {
    if (Object.keys(extraData).length >= 10) break;
    if (
      /^(groupId|requestId|requestType|targetId|senderUid|groupName)$/.test(k) &&
      typeof v === "string" &&
      v.length <= 200
    ) {
      extraData[k] = v;
    }
  }

  const restKey = process.env.ONESIGNAL_REST_KEY;
  if (!restKey) {
    console.error("ONESIGNAL_REST_KEY is not configured");
    res.statusCode = 500;
    return res.end(JSON.stringify({ error: "Push relay not configured" }));
  }

  const payload = {
    app_id: ONESIGNAL_APP_ID,
    include_aliases: { external_id: targetUids },
    target_channel: "push",
    headings: { en: title },
    contents: { en: contents },
    data: { groupId, senderUid: sender.sub, ...extraData },
  };

  try {
    const osRes = await fetch("https://onesignal.com/api/v1/notifications", {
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
      res.statusCode = 502;
      return res.end(JSON.stringify({ error: "OneSignal rejected notification" }));
    }
    res.setHeader("Content-Type", "application/json");
    return res.end(JSON.stringify({ ok: true }));
  } catch (e) {
    console.error("OneSignal request failed", e);
    res.statusCode = 502;
    return res.end(JSON.stringify({ error: "Failed to reach OneSignal" }));
  }
};
