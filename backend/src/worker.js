// INFINITY AI — backend cloud indépendant (Cloudflare Worker ou Node via ../node/server.mjs)
// Aucune clé secrète dans ce fichier : la clé OpenRouter vient du secret
// OPENROUTER_API_KEY de l'hébergeur, ou de la connexion OAuth /setup
// (clé alors stockée côté serveur en KV, jamais exposée à l'app).
const VERSION = "1.3.0";
const DEFAULT_MODELS = {
  1: "liquid/lfm-3-1.7b:free",
  2: "google/gemma-4-26b-a4b-it:free",
  3: "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
  4: "z-ai/glm-5.3:free",
  5: "nvidia/nemotron-3-ultra-550b-a55b:free",
};
const LEVEL_NAMES = { 1: "Rapide", 2: "Équilibré", 3: "Raisonnement", 4: "Avancé", 5: "Max" };
const FALLBACK_MODEL = "openrouter/free";
const SYSTEM_PROMPT =
  "Tu es INFINITY AI, un assistant utile et honnête. Réponds dans la langue de l'utilisateur, " +
  "clairement et sans inventer de faits. Si tu ne sais pas, dis-le.";

function models(env) {
  const m = {};
  for (let i = 1; i <= 5; i++) m[i] = env["MODEL_L" + i] || DEFAULT_MODELS[i];
  return m;
}
function dailyLimit(env) {
  const n = parseInt(env.DAILY_LIMIT || "45", 10);
  return Number.isFinite(n) && n > 0 ? n : 45;
}
const enc = new TextEncoder();
const dec = new TextDecoder();
function b64url(bytes) {
  let s = "";
  for (const b of new Uint8Array(bytes)) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
function b64urlDecode(str) {
  str = str.replace(/-/g, "+").replace(/_/g, "/");
  while (str.length % 4) str += "=";
  const bin = atob(str);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}
function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", ...cors() },
  });
}
function cors() {
  return {
    "access-control-allow-origin": "*",
    "access-control-allow-methods": "GET,POST,DELETE,OPTIONS",
    "access-control-allow-headers": "authorization,content-type",
    "x-content-type-options": "nosniff",
  };
}
async function jwtSecret(env) {
  if (env.JWT_SECRET) return env.JWT_SECRET;
  let s = await env.INFINITY_KV.get("sys:jwt-secret");
  if (!s) {
    s = b64url(crypto.getRandomValues(new Uint8Array(32)));
    await env.INFINITY_KV.put("sys:jwt-secret", s);
  }
  return s;
}
async function hmacKey(secret) {
  return crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]);
}
async function makeToken(env, email) {
  const header = b64url(enc.encode(JSON.stringify({ alg: "HS256", typ: "JWT" })));
  const payload = b64url(enc.encode(JSON.stringify({ sub: email, exp: Math.floor(Date.now() / 1000) + 30 * 86400 })));
  const sig = await crypto.subtle.sign("HMAC", await hmacKey(await jwtSecret(env)), enc.encode(header + "." + payload));
  return header + "." + payload + "." + b64url(sig);
}
async function authEmail(env, request) {
  const h = request.headers.get("authorization") || "";
  if (!h.startsWith("Bearer ")) return null;
  const parts = h.slice(7).split(".");
  if (parts.length !== 3) return null;
  try {
    const ok = await crypto.subtle.verify(
      "HMAC", await hmacKey(await jwtSecret(env)), b64urlDecode(parts[2]), enc.encode(parts[0] + "." + parts[1]));
    if (!ok) return null;
    const payload = JSON.parse(dec.decode(b64urlDecode(parts[1])));
    if (!payload.sub || payload.exp < Math.floor(Date.now() / 1000)) return null;
    // Compte supprimé = token refusé, même s'il n'est pas expiré.
    if (!(await env.INFINITY_KV.get(userKey(payload.sub)))) return null;
    return payload.sub;
  } catch { return null; }
}
async function hashPassword(password, saltB64) {
  const salt = saltB64 ? b64urlDecode(saltB64) : crypto.getRandomValues(new Uint8Array(16));
  const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations: 100000 }, key, 256);
  return { salt: b64url(salt), hash: b64url(bits) };
}
const userKey = (email) => "user:" + encodeURIComponent(email);
const convPrefix = (email) => "conv:" + encodeURIComponent(email) + ":";
const usageKey = (email) => "usage:" + encodeURIComponent(email) + ":" + new Date().toISOString().slice(0, 10);

async function apiKey(env) {
  if (env.OPENROUTER_API_KEY) return env.OPENROUTER_API_KEY;
  return (await env.INFINITY_KV.get("sys:openrouter-key")) || null;
}
function htmlPage(title, body) {
  return new Response(
    `<!doctype html><html lang="fr"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">` +
    `<title>${title}</title><body style="font-family:sans-serif;background:#0b0b12;color:#fff;` +
    `display:flex;min-height:100vh;align-items:center;justify-content:center;margin:0">` +
    `<main style="max-width:420px;padding:24px;text-align:center">${body}</main></body></html>`,
    { headers: { "content-type": "text/html; charset=utf-8", "x-content-type-options": "nosniff" } });
}
// Connexion OpenRouter en 1 clic (OAuth PKCE officiel, aucun copier-coller de clé).
// Autorisée uniquement tant qu'aucune clé n'est configurée : ensuite verrouillée.
async function handleSetup(env, url) {
  if (await apiKey(env))
    return htmlPage("INFINITY AI", "<h1>✅ Déjà configuré</h1><p>INFINITY AI est connecté à OpenRouter. Ouvre l'application et discute.</p>");
  if (url.pathname === "/setup") {
    return htmlPage("INFINITY AI — connexion",
      "<h1>INFINITY AI</h1><p>Dernière étape : connecte ton compte OpenRouter. " +
      "La clé sera créée et gardée côté serveur, tu n'as rien à copier.</p>" +
      '<p><a href="/setup/start" style="display:inline-block;background:#6c5cff;color:#fff;' +
      'padding:14px 28px;border-radius:12px;text-decoration:none;font-weight:bold">Connecter OpenRouter</a></p>');
  }
  if (url.pathname === "/setup/start") {
    const verifier = b64url(crypto.getRandomValues(new Uint8Array(32)));
    const challenge = b64url(await crypto.subtle.digest("SHA-256", enc.encode(verifier)));
    await env.INFINITY_KV.put("sys:oauth-verifier",
      JSON.stringify({ verifier, exp: Date.now() + 10 * 60000 }));
    const auth = "https://openrouter.ai/auth?callback_url=" +
      encodeURIComponent(url.origin + "/setup/callback") +
      "&code_challenge=" + challenge + "&code_challenge_method=S256";
    return Response.redirect(auth, 302);
  }
  if (url.pathname === "/setup/callback") {
    const code = url.searchParams.get("code");
    const raw = await env.INFINITY_KV.get("sys:oauth-verifier");
    if (!code || !raw) return htmlPage("INFINITY AI", "<h1>❌ Lien expiré</h1><p><a href=\"/setup\" style=\"color:#9d8fff\">Recommencer</a></p>");
    const { verifier, exp } = JSON.parse(raw);
    if (Date.now() > exp) return htmlPage("INFINITY AI", "<h1>❌ Lien expiré</h1><p><a href=\"/setup\" style=\"color:#9d8fff\">Recommencer</a></p>");
    const res = await fetch("https://openrouter.ai/api/v1/auth/keys", {
      method: "POST", headers: { "content-type": "application/json" },
      body: JSON.stringify({ code, code_verifier: verifier, code_challenge_method: "S256" }),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || !data.key)
      return htmlPage("INFINITY AI", "<h1>❌ Échec de connexion</h1><p><a href=\"/setup\" style=\"color:#9d8fff\">Réessayer</a></p>");
    await env.INFINITY_KV.put("sys:openrouter-key", data.key);
    await env.INFINITY_KV.delete("sys:oauth-verifier");
    return htmlPage("INFINITY AI", "<h1>✅ Connecté !</h1><p>INFINITY AI est prêt. Ouvre l'application, crée ton compte et discute.</p>");
  }
  return null;
}

async function usageToday(env, email) {
  return parseInt((await env.INFINITY_KV.get(usageKey(email))) || "0", 10) || 0;
}
// Mode auto (level 0), heuristique simple et documentée :
// message court/simple -> L1/L2 ; mots-clés code/maths/raisonnement ou
// texte long -> L3/L4 ; texte très long ou 3+ signaux complexes -> L5.
// But : ne dépenser un gros modèle que quand la demande le justifie.
export function autoLevel(message) {
  const t = message.toLowerCase();
  const hard = ["code", "programme", "fonction", "bug", "algorithme", "math", "équation", "equation",
    "démontre", "demontre", "raisonne", "analyse en profondeur", "stratégie", "strategie", "architecture",
    "pourquoi", "explique en détail", "compare", "plan complet"];
  const hits = hard.filter((w) => t.includes(w)).length;
  if (message.length > 1200 || hits >= 3) return 5;
  if (message.length > 600 || hits >= 2) return 4;
  if (message.length > 250 || hits >= 1) return 3;
  if (message.length > 80) return 2;
  return 1;
}

async function handleChat(env, email, body) {
  const message = typeof body.message === "string" ? body.message.trim() : "";
  // Pièces jointes (bouton + de l'app) : images en data URL, fichiers texte en clair.
  // Jamais stockées en base : seul leur nom reste dans l'historique.
  const attachments = (Array.isArray(body.attachments) ? body.attachments : []).slice(0, 4)
    .filter((a) => a && typeof a.name === "string" && typeof a.data === "string")
    .map((a) => ({ name: a.name.slice(0, 120), kind: a.kind === "image" ? "image" : "text",
      data: a.data.slice(0, a.kind === "image" ? 2500000 : 30000) }))
    .filter((a) => a.kind !== "image" || a.data.startsWith("data:image/"));
  if (!message && attachments.length === 0) return json({ error: "Message vide." }, 400);
  if (message.length > 8000) return json({ error: "Message trop long (8000 caractères max)." }, 400);
  const key = await apiKey(env);
  if (!key)
    return json({ error: "Serveur non configuré : connecte OpenRouter via /setup côté serveur." }, 503);
  const limit = dailyLimit(env);
  const used = await usageToday(env, email);
  if (used >= limit)
    return json({ error: `Limite quotidienne atteinte (${limit}/jour). Réessaie demain.` }, 429);

  let level = parseInt(body.level ?? 0, 10);
  if (!(level >= 0 && level <= 5)) level = 0;
  if (level === 0) level = autoLevel(message);
  const hasImage = attachments.some((a) => a.kind === "image");
  // Image jointe = modèles vision gratuits vérifiés au catalogue OpenRouter
  // (input_modalities image), quel que soit le niveau choisi.
  const VISION_MODELS = [env.MODEL_VISION, "particle-ai/particle-1:free",
    "nvidia/nemotron-3.5-super-vl:free", "google/gemma-4-31b-it:free",
    DEFAULT_MODELS[3], DEFAULT_MODELS[2]].filter(Boolean);
  const model = hasImage ? VISION_MODELS[0] : models(env)[level];

  let conv = null;
  if (body.conversationId) {
    const raw = await env.INFINITY_KV.get(convPrefix(email) + body.conversationId);
    if (raw) conv = JSON.parse(raw);
  }
  if (!conv) {
    conv = { id: crypto.randomUUID(),
      title: (message || "📎 " + attachments[0].name).slice(0, 40), updatedAt: Date.now(), messages: [] };
  }
  const storedMessage = (attachments.length
    ? attachments.map((a) => "📎 " + a.name).join("\n") + (message ? "\n" + message : "")
    : message);
  // Génération d'image gratuite (Pollinations, sans clé) : « génère/dessine/crée
  // une image de… » ou /image … . Limites du gratuit : 1 à la fois, attente entre
  // chaque, petit logo. Pas d'édition img2img gratuite vérifiée.
  const wantsImage = /^\/image\b/i.test(message) ||
    /\b(génère|genere|crée|cree|dessine|fabrique)\b[^.]{0,40}\b(image|photo|dessin|logo|illustration|affiche)\b/i.test(message);
  if (wantsImage && !hasImage) {
    const prompt = message.replace(/^\/image\s*/i, "").slice(0, 500) || "une belle image";
    const seed = Math.floor(Math.random() * 1000000);
    let imgRes;
    try {
      imgRes = await fetch("https://image.pollinations.ai/prompt/" +
        encodeURIComponent(prompt) + "?width=768&height=768&seed=" + seed);
    } catch { imgRes = null; }
    if (!imgRes || !imgRes.ok)
      return json({ error: "Génération d'image gratuite saturée pour le moment. Réessaie dans une minute." }, 502);
    const bytes = new Uint8Array(await imgRes.arrayBuffer());
    let bin = "";
    for (let i = 0; i < bytes.length; i += 8192)
      bin += String.fromCharCode(...bytes.subarray(i, i + 8192));
    const dataUrl = "data:image/jpeg;base64," + btoa(bin);
    await env.INFINITY_KV.put(usageKey(email), String(used + 1));
    conv.messages.push({ role: "user", content: storedMessage, level, model: "pollinations/sana", ts: Date.now() });
    conv.messages.push({ role: "assistant", content: "🎨 Image générée : " + prompt,
      level, model: "pollinations/sana", ts: Date.now() });
    conv.updatedAt = Date.now();
    await env.INFINITY_KV.put(convPrefix(email) + conv.id, JSON.stringify(conv));
    const stream = new ReadableStream({
      start(controller) {
        const send = (o) => controller.enqueue(enc.encode("data: " + JSON.stringify(o) + "\n\n"));
        send({ type: "meta", conversationId: conv.id, level, model: "pollinations/sana" });
        send({ type: "delta", text: "🎨 Voici ton image (génération gratuite, petit logo inclus) :" });
        send({ type: "image", data: dataUrl });
        send({ type: "done", usage: { requestsToday: used + 1, limitPerDay: limit } });
        controller.close();
      },
    });
    return new Response(stream, {
      headers: { "content-type": "text/event-stream; charset=utf-8", "cache-control": "no-cache", ...cors() },
    });
  }
  // Contenu réel envoyé au modèle : texte + fichiers texte + images (vision).
  let userText = message || "Analyse la pièce jointe.";
  for (const a of attachments.filter((x) => x.kind === "text"))
    userText += "\n\n--- Fichier joint : " + a.name + " ---\n" + a.data;
  const userContent = hasImage
    ? [{ type: "text", text: userText },
       ...attachments.filter((x) => x.kind === "image")
         .map((x) => ({ type: "image_url", image_url: { url: x.data } }))]
    : userText;
  // Contexte envoyé au modèle : system + 20 derniers messages (nouveau inclus).
  const history = [...conv.messages.slice(-19).map((m) => ({ role: m.role, content: m.content })),
    { role: "user", content: userContent }];
  const payload = {
    model, stream: true,
    messages: [{ role: "system", content: SYSTEM_PROMPT }, ...history],
  };
  const base = (env.OPENROUTER_BASE_URL || "https://openrouter.ai/api/v1").replace(/\/$/, "");
  async function call(m) {
    return fetch(base + "/chat/completions", {
      method: "POST",
      headers: {
        authorization: "Bearer " + key,
        "content-type": "application/json",
        "http-referer": "https://github.com/Lucieytbe/INFINITY-AI",
        "x-title": "INFINITY AI",
      },
      body: JSON.stringify({ ...payload, model: m }),
    });
  }
  let upstream;
  let usedModel = model;
  try {
    upstream = await call(model);
    // Image : chaîne de modèles vision gratuits si le premier est saturé (503/429).
    if (hasImage && !upstream.ok) {
      for (const alt of VISION_MODELS.slice(1)) {
        if (alt === model) continue;
        upstream = await call(alt);
        if (upstream.ok) { usedModel = alt; break; }
      }
    }
    // Bascule automatique avant le début du stream : 429 / 404 / 5xx.
    if (!upstream.ok && (upstream.status === 429 || upstream.status === 404 || upstream.status >= 500)
        && model !== FALLBACK_MODEL && !hasImage) {
      upstream = await call(FALLBACK_MODEL);
      usedModel = FALLBACK_MODEL;
    }
  } catch {
    return json({ error: "Fournisseur IA injoignable. Réessaie dans un instant." }, 502);
  }
  if (!upstream.ok || !upstream.body) {
    const status = upstream.status === 429 ? 429 : 502;
    return json({ error: status === 429
      ? "Les modèles gratuits sont saturés pour le moment (limite du fournisseur). Réessaie dans une minute."
      : "Le fournisseur IA a renvoyé une erreur (" + upstream.status + ")." }, status);
  }
  await env.INFINITY_KV.put(usageKey(email), String(used + 1));

  const stream = new ReadableStream({
    async start(controller) {
      const send = (obj) => controller.enqueue(enc.encode("data: " + JSON.stringify(obj) + "\n\n"));
      send({ type: "meta", conversationId: conv.id, level, model: usedModel });
      let full = "";
      let streamFailed = false;
      try {
        const reader = upstream.body.getReader();
        let buf = "";
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          buf += dec.decode(value, { stream: true });
          let idx;
          while ((idx = buf.indexOf("\n")) >= 0) {
            const line = buf.slice(0, idx).trim();
            buf = buf.slice(idx + 1);
            if (!line.startsWith("data:")) continue;
            const data = line.slice(5).trim();
            if (data === "[DONE]") continue;
            try {
              const chunk = JSON.parse(data);
              const delta = chunk.choices?.[0]?.delta?.content || "";
              if (delta) { full += delta; send({ type: "delta", text: delta }); }
            } catch { /* ligne partielle ignorée */ }
          }
        }
      } catch (e) {
        streamFailed = true;
        send({ type: "error", message: "Connexion au modèle interrompue." });
      }
      if (!streamFailed && !full) {
        // Réponse vide du fournisseur : erreur pendant le stream, pas un faux done.
        send({ type: "error", message: "Le modèle n'a renvoyé aucune réponse. Réessaie." });
        controller.close();
        return;
      }
      if (full) {
        conv.messages.push({ role: "user", content: storedMessage, level, model: usedModel, ts: Date.now() });
        conv.messages.push({ role: "assistant", content: full, level, model: usedModel, ts: Date.now() });
        conv.updatedAt = Date.now();
        await env.INFINITY_KV.put(convPrefix(email) + conv.id, JSON.stringify(conv));
      }
      if (!streamFailed) {
        send({ type: "done", usage: { requestsToday: used + 1, limitPerDay: limit } });
      }
      controller.close();
    },
  });
  return new Response(stream, {
    headers: { "content-type": "text/event-stream; charset=utf-8", "cache-control": "no-cache", ...cors() },
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;
    if (request.method === "OPTIONS") return new Response(null, { headers: cors() });
    try {
      if (path.startsWith("/setup") && request.method === "GET") {
        const r = await handleSetup(env, url);
        if (r) return r;
      }
      if (path === "/health" && request.method === "GET") {
        const m = models(env);
        return json({ ok: true, version: VERSION, configured: !!(await apiKey(env)),
          levels: [1, 2, 3, 4, 5].map((i) => ({ level: i, name: LEVEL_NAMES[i], model: m[i] })) });
      }
      if ((path === "/auth/register" || path === "/auth/login") && request.method === "POST") {
        const body = await request.json().catch(() => ({}));
        const email = String(body.email || "").trim().toLowerCase();
        const password = String(body.password || "");
        if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) return json({ error: "Adresse e-mail invalide." }, 400);
        if (password.length < 8) return json({ error: "Mot de passe : 8 caractères minimum." }, 400);
        const raw = await env.INFINITY_KV.get(userKey(email));
        if (path === "/auth/register") {
          if (raw) return json({ error: "Un compte existe déjà avec cet e-mail. Connecte-toi." }, 409);
          const { salt, hash } = await hashPassword(password);
          await env.INFINITY_KV.put(userKey(email), JSON.stringify({ email, salt, hash, createdAt: Date.now() }));
        } else {
          if (!raw) return json({ error: "E-mail ou mot de passe incorrect." }, 401);
          const user = JSON.parse(raw);
          const { hash } = await hashPassword(password, user.salt);
          if (hash !== user.hash) return json({ error: "E-mail ou mot de passe incorrect." }, 401);
        }
        return json({ token: await makeToken(env, email), user: { email } });
      }

      const email = await authEmail(env, request);
      if (!email) return json({ error: "Session expirée ou invalide. Reconnecte-toi." }, 401);
      const prefix = convPrefix(email);

      if (path === "/conversations" && request.method === "GET") {
        const list = await env.INFINITY_KV.list({ prefix });
        const conversations = [];
        for (const k of list.keys) {
          const raw = await env.INFINITY_KV.get(k.name);
          if (!raw) continue;
          const c = JSON.parse(raw);
          conversations.push({ id: c.id, title: c.title, updatedAt: c.updatedAt });
        }
        conversations.sort((a, b) => b.updatedAt - a.updatedAt);
        return json({ conversations });
      }
      if (path === "/conversations" && request.method === "POST") {
        const body = await request.json().catch(() => ({}));
        const conv = { id: crypto.randomUUID(), title: String(body.title || "Nouvelle conversation").slice(0, 80),
          updatedAt: Date.now(), messages: [] };
        await env.INFINITY_KV.put(prefix + conv.id, JSON.stringify(conv));
        return json({ conversation: conv });
      }
      const convMatch = path.match(/^\/conversations\/([\w-]+)$/);
      if (convMatch && request.method === "GET") {
        const raw = await env.INFINITY_KV.get(prefix + convMatch[1]);
        if (!raw) return json({ error: "Conversation introuvable." }, 404);
        return json({ conversation: JSON.parse(raw) });
      }
      if (convMatch && request.method === "DELETE") {
        await env.INFINITY_KV.delete(prefix + convMatch[1]);
        return json({ ok: true });
      }
      if (path === "/usage" && request.method === "GET") {
        return json({ requestsToday: await usageToday(env, email), limitPerDay: dailyLimit(env) });
      }
      if (path === "/export" && request.method === "GET") {
        const list = await env.INFINITY_KV.list({ prefix });
        const conversations = [];
        for (const k of list.keys) {
          const raw = await env.INFINITY_KV.get(k.name);
          if (raw) conversations.push(JSON.parse(raw));
        }
        return json({ exportedAt: new Date().toISOString(), email, conversations });
      }
      if (path === "/account" && request.method === "DELETE") {
        const list = await env.INFINITY_KV.list({ prefix });
        for (const k of list.keys) await env.INFINITY_KV.delete(k.name);
        const usage = await env.INFINITY_KV.list({ prefix: "usage:" + encodeURIComponent(email) + ":" });
        for (const k of usage.keys) await env.INFINITY_KV.delete(k.name);
        await env.INFINITY_KV.delete(userKey(email));
        return json({ ok: true });
      }
      if (path === "/chat" && request.method === "POST") {
        const body = await request.json().catch(() => ({}));
        return await handleChat(env, email, body);
      }
      return json({ error: "Route introuvable." }, 404);
    } catch (e) {
      return json({ error: "Erreur serveur : " + (e && e.message ? e.message : "inconnue") }, 500);
    }
  },
};
