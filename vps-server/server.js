const http = require("http");
const fs = require("fs");
const path = require("path");
const zlib = require("zlib");

const PORT = process.env.PORT || 8787;
const DATA_DIR = path.join(__dirname, "data");
const MAX_BODY_BYTES = 25 * 1024 * 1024; // 25 MB (supports voice clips & PDF review sheets)

fs.mkdirSync(DATA_DIR, { recursive: true });
const cache = new Map();
const pendingSaveTimers = new Map();

function sendJson(req, res, statusCode, payloadStr) {
  const acceptEnc = String(req.headers["accept-encoding"] || "");
  if (payloadStr.length > 1024 && acceptEnc.includes("gzip")) {
    zlib.gzip(Buffer.from(payloadStr, "utf8"), (err, gz) => {
      if (err) {
        res.writeHead(statusCode);
        return res.end(payloadStr);
      }
      res.setHeader("Content-Encoding", "gzip");
      res.writeHead(statusCode);
      res.end(gz);
    });
  } else {
    res.writeHead(statusCode);
    res.end(payloadStr);
  }
}

function loadFamily(code) {
  if (cache.has(code)) return cache.get(code);
  const file = path.join(DATA_DIR, `${code}.json`);
  let data = {};
  if (fs.existsSync(file)) {
    try {
      data = JSON.parse(fs.readFileSync(file, "utf8"));
    } catch {
      data = {};
    }
  }
  cache.set(code, data);
  return data;
}

function saveFamily(code, data) {
  cache.set(code, data);
  // Coalesce async disk writes per family (1.5s debounce) so heartbeats never block the event loop
  if (pendingSaveTimers.has(code)) return;
  const timer = setTimeout(async () => {
    pendingSaveTimers.delete(code);
    const latest = cache.get(code);
    if (!latest) return;
    const file = path.join(DATA_DIR, `${code}.json`);
    const tmp = `${file}.tmp`;
    try {
      await fs.promises.writeFile(tmp, JSON.stringify(latest), "utf8");
      await fs.promises.rename(tmp, file);
    } catch (err) {
      console.error(`Failed saving family ${code}:`, err.message);
    }
  }, 1500);
  pendingSaveTimers.set(code, timer);
}

function navigateGet(obj, segs) {
  let cur = obj;
  for (const seg of segs) {
    if (cur == null || typeof cur !== "object" || !(seg in cur)) return null;
    cur = cur[seg];
  }
  return cur;
}

function navigatePut(obj, segs, value) {
  if (segs.length === 0) return;
  let cur = obj;
  for (let i = 0; i < segs.length - 1; i++) {
    const seg = segs[i];
    if (!cur[seg] || typeof cur[seg] !== "object") cur[seg] = {};
    cur = cur[seg];
  }
  cur[segs[segs.length - 1]] = value;
}

function navigatePatch(obj, segs, patchObj) {
  let cur = obj;
  for (const seg of segs) {
    if (!cur[seg] || typeof cur[seg] !== "object") cur[seg] = {};
    cur = cur[seg];
  }
  if (patchObj && typeof patchObj === "object") {
    for (const [k, v] of Object.entries(patchObj)) {
      cur[k] = v;
    }
  }
}

function navigateDelete(obj, segs) {
  if (segs.length === 0) return;
  let cur = obj;
  for (let i = 0; i < segs.length - 1; i++) {
    const seg = segs[i];
    if (!cur[seg] || typeof cur[seg] !== "object") return;
    cur = cur[seg];
  }
  delete cur[segs[segs.length - 1]];
}

const server = http.createServer((req, res) => {
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Access-Control-Allow-Methods", "GET, PUT, POST, PATCH, DELETE, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, X-HTTP-Method-Override");
  res.setHeader("Content-Type", "application/json; charset=UTF-8");

  if (req.method === "OPTIONS") {
    res.writeHead(204);
    return res.end();
  }

  const override = req.headers["x-http-method-override"];
  const method = (override || req.method || "GET").toUpperCase();

  const pathname = new URL(req.url, "http://localhost").pathname;
  const cleanPath = pathname.replace(/^\/+/, "").replace(/\.json$/, "");
  const segments = cleanPath.split("/").filter(Boolean);

  if (segments.length < 2 || segments[0] !== "families") {
    res.writeHead(200);
    return res.end(JSON.stringify({ ok: true, service: "CRayChildCare VPS Sync Relay" }));
  }

  const familyCode = segments[1].toUpperCase().replace(/[^A-Z0-9_-]/g, "");
  if (!familyCode) {
    res.writeHead(400);
    return res.end(JSON.stringify({ error: "Invalid family code" }));
  }

  const subPath = segments.slice(2);
  let familyData = loadFamily(familyCode);

  if (method === "GET") {
    const target = navigateGet(familyData, subPath);
    return sendJson(req, res, 200, JSON.stringify(target ?? null));
  }

  if (method === "DELETE") {
    if (subPath.length === 0) {
      familyData = {};
    } else {
      navigateDelete(familyData, subPath);
    }
    saveFamily(familyCode, familyData);
    res.writeHead(200);
    return res.end("null");
  }

  if (method === "PUT" || method === "PATCH") {
    let body = "";
    let size = 0;
    req.on("data", (chunk) => {
      size += chunk.length;
      if (size > MAX_BODY_BYTES) {
        res.writeHead(413);
        res.end(JSON.stringify({ error: "Payload too large" }));
        req.destroy();
        return;
      }
      body += chunk.toString("utf8");
    });
    req.on("end", () => {
      try {
        const bodyJson = body ? JSON.parse(body) : null;
        if (method === "PUT") {
          if (subPath.length === 0) {
            familyData = bodyJson || {};
          } else {
            navigatePut(familyData, subPath, bodyJson);
          }
        } else {
          navigatePatch(familyData, subPath, bodyJson || {});
        }
        saveFamily(familyCode, familyData);
        res.writeHead(200);
        res.end(JSON.stringify(bodyJson));
      } catch (err) {
        res.writeHead(400);
        res.end(JSON.stringify({ error: "Invalid JSON" }));
      }
    });
    return;
  }

  res.writeHead(405);
  res.end(JSON.stringify({ error: "Method not allowed" }));
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`CRayChildCare Sync Relay running on port ${PORT}`);
});
