// Beacon relay: a tiny ntfy-compatible message relay that runs on Cloudflare Workers.
//
// Beacon phones POST already-encrypted text to /<topic> and read it back with
// GET /<topic>/json?poll=1&since=<unix seconds | 12h | all | latest | message id>.
// Every request needs "Authorization: Bearer <RELAY_TOKEN>".
// Each topic is its own SQLite-backed Durable Object; messages are kept for 48 hours.

import { DurableObject } from "cloudflare:workers";

const TOPIC_RE = /^[A-Za-z0-9_-]{1,64}$/;
const MAX_BODY_BYTES = 4096;
const RETENTION_SEC = 48 * 3600;
const MAX_MESSAGES_PER_TOPIC = 5000;
const MAX_POLL_RESULTS = 1000;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const parts = url.pathname.split("/").filter(Boolean);

    if (parts.length === 0) return text("Beacon relay is running.\n");
    if (parts.length === 2 && parts[0] === "v1" && parts[1] === "health") {
      return json({ healthy: true });
    }

    if (!(await authorized(request, env))) {
      return json({ code: 40101, http: 401, error: "unauthorized" }, 401);
    }

    const topic = parts[0];
    if (!TOPIC_RE.test(topic)) return json({ http: 400, error: "invalid topic name" }, 400);
    const stub = env.TOPICS.get(env.TOPICS.idFromName(topic));

    // Publish
    if (parts.length === 1 && (request.method === "POST" || request.method === "PUT")) {
      const body = await request.text();
      if (new TextEncoder().encode(body).length > MAX_BODY_BYTES) {
        return json({ http: 413, error: "message too large" }, 413);
      }
      if (body.length === 0) return json({ http: 400, error: "empty message" }, 400);
      return json(await stub.publish(topic, body));
    }

    // Poll
    if (parts.length === 2 && parts[1] === "json" && request.method === "GET") {
      const since = parseSince(url.searchParams.get("since"));
      if (!since) return json({ http: 400, error: "invalid since parameter" }, 400);
      const messages = await stub.poll(topic, since);
      const ndjson = messages.map((m) => JSON.stringify(m)).join("\n");
      return new Response(ndjson ? ndjson + "\n" : "", {
        headers: { "Content-Type": "application/x-ndjson; charset=utf-8", "Cache-Control": "no-store" },
      });
    }

    return json({ http: 404, error: "not found" }, 404);
  },
};

export class Topic extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS messages (
      seq  INTEGER PRIMARY KEY AUTOINCREMENT,
      id   TEXT NOT NULL,
      time INTEGER NOT NULL,
      body TEXT NOT NULL
    )`);
    this.sql.exec("CREATE INDEX IF NOT EXISTS messages_time ON messages(time)");
    this.sql.exec("CREATE INDEX IF NOT EXISTS messages_id ON messages(id)");
  }

  publish(topic, body) {
    const now = Math.floor(Date.now() / 1000);
    const id = randomId();
    this.sql.exec("INSERT INTO messages (id, time, body) VALUES (?, ?, ?)", id, now, body);
    // Housekeeping: drop expired messages and cap the topic's size.
    this.sql.exec("DELETE FROM messages WHERE time < ?", now - RETENTION_SEC);
    this.sql.exec(
      "DELETE FROM messages WHERE seq <= (SELECT seq FROM messages ORDER BY seq DESC LIMIT 1 OFFSET ?)",
      MAX_MESSAGES_PER_TOPIC,
    );
    return { id, time: now, expires: now + RETENTION_SEC, event: "message", topic, message: body };
  }

  poll(topic, since) {
    const cutoff = Math.floor(Date.now() / 1000) - RETENTION_SEC;
    let rows;
    if (since.kind === "latest") {
      rows = this.sql
        .exec("SELECT id, time, body FROM messages WHERE time >= ? ORDER BY seq DESC LIMIT 1", cutoff)
        .toArray();
    } else if (since.kind === "id") {
      const found = this.sql.exec("SELECT seq FROM messages WHERE id = ?", since.value).toArray();
      const afterSeq = found.length ? found[0].seq : 0;
      rows = this.sql
        .exec(
          "SELECT id, time, body FROM messages WHERE seq > ? AND time >= ? ORDER BY seq LIMIT ?",
          afterSeq, cutoff, MAX_POLL_RESULTS,
        )
        .toArray();
    } else {
      // Newest MAX_POLL_RESULTS messages at or after the given time, oldest first.
      rows = this.sql
        .exec(
          "SELECT id, time, body FROM (SELECT seq, id, time, body FROM messages WHERE time >= ? ORDER BY seq DESC LIMIT ?) ORDER BY seq",
          Math.max(since.value, cutoff), MAX_POLL_RESULTS,
        )
        .toArray();
    }
    return rows.map((r) => ({
      id: r.id,
      time: r.time,
      expires: r.time + RETENTION_SEC,
      event: "message",
      topic,
      message: r.body,
    }));
  }
}

// --- helpers ---------------------------------------------------------------

/** Accepts unix seconds, a duration (30s, 10m, 12h, 2d), "all", "latest", or a message id. */
function parseSince(raw) {
  const now = Math.floor(Date.now() / 1000);
  if (raw === null || raw === "" || raw === "all") return { kind: "time", value: 0 };
  if (raw === "latest") return { kind: "latest" };
  if (/^\d{1,12}$/.test(raw)) return { kind: "time", value: Number(raw) };
  const d = /^(\d{1,6})([smhd])$/.exec(raw);
  if (d) {
    const mult = { s: 1, m: 60, h: 3600, d: 86400 }[d[2]];
    return { kind: "time", value: now - Number(d[1]) * mult };
  }
  if (/^[A-Za-z0-9]{1,32}$/.test(raw)) return { kind: "id", value: raw };
  return null;
}

async function authorized(request, env) {
  const expected = env.RELAY_TOKEN;
  if (!expected) return false; // refuse everything until a token is configured
  const header = request.headers.get("Authorization") || "";
  const m = /^Bearer\s+(.+)$/i.exec(header);
  if (!m) return false;
  const a = new TextEncoder().encode(m[1].trim());
  const b = new TextEncoder().encode(expected);
  if (a.byteLength !== b.byteLength) return false;
  return crypto.subtle.timingSafeEqual(a, b);
}

function randomId() {
  const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  const bytes = crypto.getRandomValues(new Uint8Array(12));
  let out = "";
  for (const b of bytes) out += alphabet[b % alphabet.length];
  return out;
}

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj) + "\n", {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" },
  });
}

function text(s, status = 200) {
  return new Response(s, { status, headers: { "Content-Type": "text/plain; charset=utf-8" } });
}
