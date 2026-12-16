/**
 * CRayChildCare — Free Cloudflare Worker + KV Cloud Sync Relay
 *
 * Implements the exact JSON REST API used by CRayAdmin and CRayChild,
 * so you can paste your `https://<worker>.<subdomain>.workers.dev` URL
 * directly into Cloud Sync URL (works over 4G/5G Mobile Data & Wi-Fi with no VPN!).
 *
 * Setup (takes ~2 minutes in Cloudflare Dashboard):
 * 1. Go to https://dash.cloudflare.com -> Storage & Databases -> KV -> Create namespace "CRAY_KV"
 * 2. Go to Workers & Pages -> Create -> Create Worker -> name it "cray-sync" -> Deploy
 * 3. Click "Edit code", paste this entire file, and click "Deploy"
 * 4. Go to Worker Settings -> Bindings -> Add -> KV Namespace:
 *    - Variable name: CRAY_KV
 *    - KV namespace: CRAY_KV
 *    Click Save!
 * 5. Copy your Worker URL (e.g. https://cray-sync.yourname.workers.dev) and paste it into
 *    CRayAdmin -> Settings -> Cloud Sync URL AND CRayChild -> Cloud Sync URL!
 */

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const corsHeaders = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, PUT, POST, PATCH, DELETE, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type, X-HTTP-Method-Override",
      "Content-Type": "application/json; charset=UTF-8",
    };

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders });
    }

    const override = request.headers.get("X-HTTP-Method-Override");
    const method = (override || request.method).toUpperCase();

    // Expect paths like /families/<CODE>.json or /families/<CODE>/devices/<ID>.json
    const cleanPath = url.pathname.replace(/^\/+/, "").replace(/\.json$/, "");
    const segments = cleanPath.split("/").filter(Boolean);

    if (segments.length < 2 || segments[0] !== "families") {
      return new Response(JSON.stringify({ ok: true, service: "CRayChildCare Sync Relay" }), {
        status: 200,
        headers: corsHeaders,
      });
    }

    if (!env.CRAY_KV) {
      return new Response(JSON.stringify({ error: "KV binding CRAY_KV not configured" }), {
        status: 500,
        headers: corsHeaders,
      });
    }

    const familyCode = segments[1].toUpperCase();
    const kvKey = `family:${familyCode}`;
    const subPath = segments.slice(2);

    const existingRaw = await env.CRAY_KV.get(kvKey);
    const familyData = existingRaw ? JSON.parse(existingRaw) : {};

    if (method === "GET") {
      const target = navigateGet(familyData, subPath);
      return new Response(JSON.stringify(target ?? null), { status: 200, headers: corsHeaders });
    }

    if (method === "DELETE") {
      navigateDelete(familyData, subPath);
      await env.CRAY_KV.put(kvKey, JSON.stringify(familyData));
      return new Response("null", { status: 200, headers: corsHeaders });
    }

    if (method === "PUT" || method === "PATCH") {
      const bodyText = await request.text();
      const bodyJson = bodyText ? JSON.parse(bodyText) : null;
      if (method === "PUT") {
        navigatePut(familyData, subPath, bodyJson);
      } else {
        navigatePatch(familyData, subPath, bodyJson || {});
      }
      await env.CRAY_KV.put(kvKey, JSON.stringify(familyData));
      return new Response(JSON.stringify(bodyJson), { status: 200, headers: corsHeaders });
    }

    return new Response(JSON.stringify({ error: "Method not allowed" }), {
      status: 405,
      headers: corsHeaders,
    });
  },
};

function navigateGet(obj, path) {
  let cur = obj;
  for (const seg of path) {
    if (cur == null || typeof cur !== "object" || !(seg in cur)) return null;
    cur = cur[seg];
  }
  return cur;
}

function navigatePut(obj, path, value) {
  if (path.length === 0) return;
  let cur = obj;
  for (let i = 0; i < path.length - 1; i++) {
    const seg = path[i];
    if (!cur[seg] || typeof cur[seg] !== "object") cur[seg] = {};
    cur = cur[seg];
  }
  cur[path[path.length - 1]] = value;
}

function navigatePatch(obj, path, patchObj) {
  let cur = obj;
  for (const seg of path) {
    if (!cur[seg] || typeof cur[seg] !== "object") cur[seg] = {};
    cur = cur[seg];
  }
  if (patchObj && typeof patchObj === "object") {
    for (const [k, v] of Object.entries(patchObj)) {
      cur[k] = v;
    }
  }
}

function navigateDelete(obj, path) {
  if (path.length === 0) return;
  let cur = obj;
  for (let i = 0; i < path.length - 1; i++) {
    const seg = path[i];
    if (!cur[seg] || typeof cur[seg] !== "object") return;
    cur = cur[seg];
  }
  delete cur[path[path.length - 1]];
}
