# Beacon relay (Cloudflare Worker)

A tiny always-on relay for Beacon that speaks the same protocol as ntfy, so the app works with it unchanged.

- `POST /<topic>` stores an (already encrypted) message, up to 4 KB.
- `GET /<topic>/json?poll=1&since=<unix seconds | 12h | all | latest | message id>` returns messages as NDJSON.
- Every request needs `Authorization: Bearer <RELAY_TOKEN>`. `/` and `/v1/health` are open, for checking it's up.
- Each topic is a SQLite-backed Durable Object. Messages are kept for 48 hours, up to 5,000 per topic.

Runs comfortably inside the Workers Free plan.

## Deploy

```
npm install
npx wrangler secret put RELAY_TOKEN     # paste a long random token
npx wrangler deploy
```

Then in Beacon: **Settings › Relay server**, enter `https://beacon-relay.<your-subdomain>.workers.dev` and the token, tap **Save server**, and send a new invite (the code carries the server and token).

## Local testing

```
echo 'RELAY_TOKEN=test-token' > .dev.vars
npx wrangler dev
curl -H 'Authorization: Bearer test-token' -d 'hello' localhost:8787/bcn_test
curl -H 'Authorization: Bearer test-token' 'localhost:8787/bcn_test/json?poll=1&since=all'
```
