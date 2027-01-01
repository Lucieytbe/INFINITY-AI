// Test automatisé du backend INFINITY AI avec un faux fournisseur IA local (SSE).
// Usage : node backend/test/mock-test.mjs   (depuis la racine du dépôt)
import http from "node:http";
import { spawn } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
let BASE = ""; // défini après attribution d'un port libre
let failures = 0;
function check(name, cond, extra = "") {
  console.log((cond ? "PASS " : "FAIL ") + name + (extra ? " — " + extra : ""));
  if (!cond) failures++;
}

// Faux OpenRouter : répond en SSE comme le vrai.
const mock = http.createServer((req, res) => {
  let body = "";
  req.on("data", (c) => (body += c));
  req.on("end", () => {
    const parsed = JSON.parse(body || "{}");
    if (parsed.model && parsed.model.includes("modele-inexistant")) {
      res.writeHead(404, { "content-type": "application/json" });
      return res.end(JSON.stringify({ error: { message: "model not found" } }));
    }
    res.writeHead(200, { "content-type": "text/event-stream" });
    for (const t of ["Bonjour ", "moha, ", "je suis le faux modèle."]) {
      res.write("data: " + JSON.stringify({ choices: [{ delta: { content: t } }] }) + "\n\n");
    }
    res.write("data: [DONE]\n\n");
    res.end();
  });
});
await new Promise((r) => mock.listen(0, "127.0.0.1", r)); // port libre attribué par l'OS
const MOCK_PORT = mock.address().port;
// Port libre pour le backend : on réserve puis on relâche.
const API_PORT = await new Promise((resolve) => {
  const probe = http.createServer();
  probe.listen(0, "127.0.0.1", () => {
    const p = probe.address().port;
    probe.close(() => resolve(p));
  });
});
BASE = "http://127.0.0.1:" + API_PORT;

const dataFile = path.join(os.tmpdir(), "infinity-test-" + Date.now() + ".json");
const server = spawn(process.execPath, [path.join(here, "../node/server.mjs")], {
  env: { ...process.env, PORT: String(API_PORT), OPENROUTER_API_KEY: "test-key",
    OPENROUTER_BASE_URL: "http://127.0.0.1:" + MOCK_PORT + "/v1",
    INFINITY_DATA: dataFile, MODEL_L5: "modele-inexistant/x" },
  stdio: "ignore",
});
async function waitHealth() {
  for (let i = 0; i < 50; i++) {
    try { const r = await fetch(BASE + "/health"); if (r.ok) return await r.json(); } catch {}
    await new Promise((r) => setTimeout(r, 200));
  }
  throw new Error("backend injoignable");
}
try {
  const health = await waitHealth();
  check("health ok + 5 niveaux", health.ok && health.levels.length === 5);
  check("health configuré", health.configured === true);

  let r = await fetch(BASE + "/conversations");
  check("sans token refusé (401)", r.status === 401);

  r = await fetch(BASE + "/auth/register", { method: "POST", headers: { "content-type": "application/json" },
    body: JSON.stringify({ email: "moha@test.fr", password: "motdepasse123" }) });
  const reg = await r.json();
  check("inscription + token", r.ok && !!reg.token);
  const auth = { authorization: "Bearer " + reg.token, "content-type": "application/json" };

  r = await fetch(BASE + "/auth/login", { method: "POST", headers: { "content-type": "application/json" },
    body: JSON.stringify({ email: "moha@test.fr", password: "motdepasse123" }) });
  const login = await r.json();
  check("connexion + token", r.ok && !!login.token && login.user.email === "moha@test.fr");

  r = await fetch(BASE + "/auth/login", { method: "POST", headers: { "content-type": "application/json" },
    body: JSON.stringify({ email: "moha@test.fr", password: "mauvais-mot-de-passe" }) });
  check("mauvais mot de passe refusé", r.status === 401);

  // Chat niveau 2 en streaming
  r = await fetch(BASE + "/chat", { method: "POST", headers: auth,
    body: JSON.stringify({ level: 2, message: "Dis bonjour" }) });
  const sse = await r.text();
  check("chat meta reçu", sse.includes('"type":"meta"'));
  check("chat deltas streamés", sse.includes("Bonjour ") && sse.includes("faux modèle"));
  check("chat done + usage", sse.includes('"type":"done"') && sse.includes('"requestsToday":1'));
  const convId = JSON.parse(sse.split("\n").find((l) => l.includes('"meta"')).slice(6)).conversationId;

  // Niveau 5 = modèle inexistant -> fallback openrouter/free doit répondre
  r = await fetch(BASE + "/chat", { method: "POST", headers: auth,
    body: JSON.stringify({ conversationId: convId, level: 5, message: "Encore" }) });
  const sse2 = await r.text();
  check("fallback modèle automatique", sse2.includes("openrouter/free") && sse2.includes("Bonjour"));

  // Mode auto
  r = await fetch(BASE + "/chat", { method: "POST", headers: auth,
    body: JSON.stringify({ conversationId: convId, level: 0, message: "Salut" }) });
  const sse3 = await r.text();
  check("mode auto choisit un niveau", /"level":[1-5]/.test(sse3));

  r = await fetch(BASE + "/conversations/" + convId, { headers: auth });
  const conv = (await r.json()).conversation;
  check("historique sauvegardé (6 messages)", conv.messages.length === 6, conv.messages.length + " messages");

  r = await fetch(BASE + "/usage", { headers: auth });
  const usage = await r.json();
  check("usage = 3 requêtes", usage.requestsToday === 3, JSON.stringify(usage));

  r = await fetch(BASE + "/export", { headers: auth });
  const exp = await r.json();
  check("export JSON complet", exp.conversations.length === 1);

  r = await fetch(BASE + "/conversations/" + convId, { method: "DELETE", headers: auth });
  check("suppression conversation", r.ok);
  r = await fetch(BASE + "/account", { method: "DELETE", headers: auth });
  check("suppression compte", r.ok);
  r = await fetch(BASE + "/auth/login", { method: "POST", headers: { "content-type": "application/json" },
    body: JSON.stringify({ email: "moha@test.fr", password: "motdepasse123" }) });
  check("compte supprimé = login impossible", r.status === 401);
  r = await fetch(BASE + "/conversations", { headers: auth });
  check("compte supprimé = ancien token refusé", r.status === 401);
} finally {
  server.kill();
  mock.close();
  try { fs.unlinkSync(dataFile); } catch {}
}
console.log(failures === 0 ? "\nTOUT PASSE" : "\n" + failures + " ÉCHEC(S)");
process.exit(failures === 0 ? 0 : 1);
