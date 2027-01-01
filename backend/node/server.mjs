// INFINITY AI — serveur Node sans aucune dépendance (migration hors Cloudflare).
// Usage : OPENROUTER_API_KEY=... node server.mjs   (port : env PORT, défaut 8787)
// Données : fichier JSON local (env INFINITY_DATA ou DATA_FILE, défaut ./data.json à côté de ce fichier).
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import worker from "../src/worker.js";

const here = path.dirname(fileURLToPath(import.meta.url));
const dataFile = process.env.INFINITY_DATA || process.env.DATA_FILE || path.join(here, "data.json");
let store = {};
try { store = JSON.parse(fs.readFileSync(dataFile, "utf8")); } catch { store = {}; }
function save() {
  // Écriture synchrone atomique (tmp + rename) : rien n'est perdu si le
  // processus est tué juste après une écriture. Volume faible, coût négligeable.
  const tmp = dataFile + ".tmp";
  fs.writeFileSync(tmp, JSON.stringify(store));
  fs.renameSync(tmp, dataFile);
}
const KV = {
  async get(k) { return k in store ? store[k] : null; },
  async put(k, v) { store[k] = String(v); save(); },
  async delete(k) { delete store[k]; save(); },
  async list({ prefix = "" } = {}) {
    return { keys: Object.keys(store).filter((k) => k.startsWith(prefix)).map((name) => ({ name })) };
  },
};
const env = { ...process.env, INFINITY_KV: KV };
const port = parseInt(process.env.PORT || "8787", 10);

const server = http.createServer(async (req, res) => {
  try {
    const chunks = [];
    for await (const c of req) chunks.push(c);
    const body = Buffer.concat(chunks);
    const request = new Request("http://localhost" + req.url, {
      method: req.method,
      headers: req.headers,
      body: ["GET", "HEAD"].includes(req.method) || body.length === 0 ? undefined : body,
    });
    const response = await worker.fetch(request, env);
    res.writeHead(response.status, Object.fromEntries(response.headers.entries()));
    if (response.body) {
      const reader = response.body.getReader();
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        res.write(Buffer.from(value));
      }
    }
    res.end();
  } catch (e) {
    res.writeHead(500, { "content-type": "application/json" });
    res.end(JSON.stringify({ error: "Erreur serveur Node : " + e.message }));
  }
});
server.listen(port, () => console.log("INFINITY AI backend Node sur http://localhost:" + port));
