/**
 * Insert-only Cordis plugin injected via `dsh --profile acp --patch /opt/dshn/dshn-bridge.patch.yml`.
 * Exposes read-only session listing / surface projection, stored history images, live context inspection
 * (system prompt, tools, skills, token breakdown & cache hit rate), slash commands,
 * DSH plugin bundle management, and human-in-the-loop ask_user_question responses
 * over a bind-mounted Unix domain socket.
 *
 * Security invariant: Never moves, modifies, or quarantines unreadable/corrupt session files.
 */
import net from "node:net";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { randomUUID } from "node:crypto";
import { execFile } from "node:child_process";

export const name = "dshn-session-bridge";
export const inject = ["sessionQuery"];

function encodeSessionSegment(raw) {
  if (!raw || typeof raw !== "string") return "";
  if (raw === ".") return "~002E";
  if (raw === "..") return "~002E~002E";
  let out = "";
  for (let i = 0; i < raw.length; i++) {
    const code = raw.charCodeAt(i);
    const ch = String.fromCharCode(code);
    if (ch !== "~" && /^[A-Za-z0-9._-]$/.test(ch)) out += ch;
    else out += "~" + code.toString(16).toUpperCase().padStart(4, "0");
  }
  return out;
}

function isStrictSubpath(parentDir, targetPath) {
  const rel = path.relative(path.resolve(parentDir), path.resolve(targetPath));
  return Boolean(rel) && !rel.startsWith("..") && !path.isAbsolute(rel);
}

function safeUnlink(sockPath) {
  try {
    if (fs.existsSync(sockPath)) fs.unlinkSync(sockPath);
  } catch {}
}

function sendLine(socket, payload) {
  if (!socket.destroyed && socket.writable) {
    socket.write(`${JSON.stringify(payload)}\n`);
  }
}

const IMAGE_REF_ID = /^sha256:[a-f0-9]{64}$/;
const IMAGE_REF_TYPES = new Set(["image/png", "image/jpeg", "image/webp", "image/gif"]);
// DSH normalizes stored pictures to <= 4 MiB; refuse references that claim far more than that.
const MAX_HISTORY_IMAGE_BYTES = 16 * 1024 * 1024;

/** Minimal durable image reference accepted by AttachmentStore.readImage(), or null when malformed. */
function normalizeImageRef(raw) {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const { attachmentId, mediaType, bytes, width, height } = raw;
  if (typeof attachmentId !== "string" || !IMAGE_REF_ID.test(attachmentId)) return null;
  if (typeof mediaType !== "string" || !IMAGE_REF_TYPES.has(mediaType)) return null;
  for (const n of [bytes, width, height]) {
    if (!Number.isSafeInteger(n) || n <= 0) return null;
  }
  return { attachmentId, mediaType, bytes, width, height };
}

function truncateText(text, maxChars) {
  const s = typeof text === "string" ? text : "";
  if (s.length <= maxChars) return { text: s, truncated: false };
  return { text: s.slice(0, maxChars), truncated: true };
}

function interpolateTemplate(text, variables) {
  if (typeof text !== "string" || !variables || typeof variables !== "object") {
    return typeof text === "string" ? text : "";
  }
  return text.replace(/\{\{([a-z][a-z0-9_]*)\}\}/g, (full, key) => {
    const val = variables[key];
    return typeof val === "string" ? val : full;
  });
}

function inferToolSource(toolName) {
  const n = String(toolName || "");
  if (n.includes("__") || n.startsWith("mcp_") || n.startsWith("mcp:") || n.startsWith("dshn-device-bridge")) {
    return "mcp";
  }
  return "builtin";
}

function checkPnpmAvailable() {
  const candidates = [
    "/opt/node24/bin/pnpm",
    "/usr/local/bin/pnpm",
    "/usr/bin/pnpm",
  ];
  for (const p of candidates) {
    try {
      fs.accessSync(p, fs.constants.X_OK);
      return true;
    } catch {}
  }
  const pathEnv = process.env.PATH || "";
  for (const dir of pathEnv.split(":")) {
    if (!dir) continue;
    try {
      fs.accessSync(path.join(dir, "pnpm"), fs.constants.X_OK);
      return true;
    } catch {}
  }
  return false;
}

function readBundledPnpmVersion() {
  try {
    const pkgPath = "/opt/node24/lib/node_modules/pnpm/package.json";
    if (!fs.existsSync(pkgPath)) return null;
    const raw = JSON.parse(fs.readFileSync(pkgPath, "utf8"));
    return typeof raw?.version === "string" && raw.version.trim() ? raw.version.trim() : null;
  } catch {
    return null;
  }
}

function pickLocalizedMeta(bundle, locale) {
  const wantZh = typeof locale === "string" && locale.toLowerCase().startsWith("zh");
  const meta = bundle?.meta ?? {};
  const locales = meta?.locales ?? {};
  const preferredOrder = wantZh
    ? ["zh-CN", "zh-Hans", "zh", "en-US", "en"]
    : ["en-US", "en", "zh-CN", "zh"];

  let localizedTitle = null;
  let localizedDesc = null;
  for (const lang of preferredOrder) {
    const entry = locales[lang];
    if (entry && typeof entry === "object") {
      if (!localizedTitle && typeof entry.displayName === "string" && entry.displayName.trim()) {
        localizedTitle = entry.displayName.trim();
      }
      if (!localizedTitle && typeof entry.title === "string" && entry.title.trim()) {
        localizedTitle = entry.title.trim();
      }
      if (!localizedTitle && typeof entry.name === "string" && entry.name.trim()) {
        localizedTitle = entry.name.trim();
      }
      if (!localizedDesc && typeof entry.description === "string" && entry.description.trim()) {
        localizedDesc = entry.description.trim();
      }
    }
  }
  const fallbackShortName = String(bundle?.name ?? "")
    .replace(/^@deepseek-ai\/dsh-/, "")
    .replace(/^@deepseek-ai\//, "");

  const displayName =
    localizedTitle ||
    (typeof meta.displayName === "string" && meta.displayName.trim()) ||
    (typeof meta.title === "string" && meta.title.trim()) ||
    fallbackShortName ||
    String(bundle?.name ?? "");

  const description =
    localizedDesc ||
    (typeof meta.description === "string" && meta.description.trim()) ||
    (typeof bundle?.description === "string" && bundle.description.trim()) ||
    "";

  return { displayName, description };
}

const UI_PANEL_PROTECTED_MARKERS = [
  "files/security",
  "secrets.enc",
  "adb_identity.enc",
  "audit.jsonl",
  ".credentials.yaml",
  "agent_secrets.enc",
  "third_party_keys.enc",
  "deepseek_account.enc",
];

function containsUiPanelProtectedMarker(p) {
  const norm = String(p || "").replace(/\\/g, "/").toLowerCase();
  return UI_PANEL_PROTECTED_MARKERS.some((m) => norm.includes(m));
}

function isAllowedPanelEntryPath(p) {
  const norm = String(p || "").replace(/\\/g, "/");
  return norm.startsWith("/root/") || norm.startsWith("/mnt/workspace/");
}

function readBundleUiPanels(bundle) {
  try {
    const bundleName = String(bundle?.name ?? "").trim();
    if (!bundleName || bundleName.includes("\0") || bundleName.includes("\\")) return [];
    // Reject path traversal in bundle names while permitting scoped names like @scope/pkg.
    const nameParts = bundleName.split("/");
    if (nameParts.length > 2 || nameParts.some((seg) => !seg || seg === "." || seg === "..")) {
      return [];
    }

    const dshHome = process.env.DSH_HOME || path.join(os.homedir(), ".dsh");
    const candidateRoots = [];
    for (const raw of [bundle?.root, bundle?.path, bundle?.dir]) {
      if (typeof raw === "string" && raw.trim().startsWith("/")) {
        candidateRoots.push(raw.trim());
      }
    }
    candidateRoots.push(path.join(dshHome, "profiles", "acp", "node_modules", ...nameParts));

    let pkgJson = null;
    let realBundleRoot = null;
    for (const cand of candidateRoots) {
      try {
        const pkgPath = path.join(cand, "package.json");
        if (!fs.existsSync(pkgPath)) continue;
        const resolvedRoot = fs.realpathSync(cand);
        if (!isAllowedPanelEntryPath(resolvedRoot) || containsUiPanelProtectedMarker(resolvedRoot)) {
          continue;
        }
        pkgJson = JSON.parse(fs.readFileSync(path.join(resolvedRoot, "package.json"), "utf8"));
        realBundleRoot = resolvedRoot;
        break;
      } catch {}
    }
    if (!pkgJson || !realBundleRoot) return [];

    const declared = pkgJson?.dshn?.uiPanels;
    if (!Array.isArray(declared) || declared.length === 0) return [];

    const out = [];
    const seenIds = new Set();
    for (const raw of declared) {
      if (!raw || typeof raw !== "object" || Array.isArray(raw)) continue;
      const id = typeof raw.id === "string" ? raw.id.trim() : "";
      const title = typeof raw.title === "string" ? raw.title.trim() : "";
      const entry = typeof raw.entry === "string" ? raw.entry.trim().replace(/\\/g, "/") : "";
      if (!id || !/^[A-Za-z0-9._-]{1,64}$/.test(id) || seenIds.has(id)) continue;
      if (!title || title.length > 80) continue;
      if (!entry || entry.startsWith("/") || entry.includes("\0")) continue;
      if (!/\.html?$/i.test(entry)) continue;
      const entryParts = entry.split("/");
      if (entryParts.some((seg) => !seg || seg === "." || seg === "..")) continue;
      if (containsUiPanelProtectedMarker(entry)) continue;

      const joined = path.resolve(realBundleRoot, entry);
      if (!isStrictSubpath(realBundleRoot, joined)) continue;
      let realEntry;
      try {
        realEntry = fs.realpathSync(joined);
        if (!fs.statSync(realEntry).isFile()) continue;
      } catch {
        continue;
      }
      if (!isStrictSubpath(realBundleRoot, realEntry)) continue;
      if (!isAllowedPanelEntryPath(realEntry) || containsUiPanelProtectedMarker(realEntry)) continue;

      seenIds.add(id);
      out.push({
        id,
        title,
        entry,
        entryPath: realEntry,
        allowNetwork: raw.allowNetwork === true,
      });
      if (out.length >= 8) break;
    }
    return out;
  } catch {
    return [];
  }
}

function extractLastTurnUsage(events) {
  if (!Array.isArray(events)) return null;
  for (let i = events.length - 1; i >= 0; i--) {
    const ev = events[i];
    if (!ev || (ev.type !== "assistant/message" && ev.type !== "assistant/attempt")) continue;
    let usage = ev.data?.usage;
    if (!usage && Array.isArray(ev.data?.stream)) {
      for (let j = ev.data.stream.length - 1; j >= 0; j--) {
        const chunk = ev.data.stream[j];
        if (chunk?.type === "usage" && chunk.usage) {
          usage = chunk.usage;
          break;
        }
      }
    }
    if (usage && typeof usage.inputTokens === "number") {
      const uncached = Math.max(0, Number(usage.inputTokens) || 0);
      const cacheRead = Math.max(0, Number(usage.cacheReadTokens) || 0);
      const cacheWrite = Math.max(0, Number(usage.cacheWriteTokens) || 0);
      const output = Math.max(0, Number(usage.outputTokens) || 0);
      const totalIn = uncached + cacheRead + cacheWrite;
      return {
        uncachedInputTokens: uncached,
        outputTokens: output,
        cacheReadTokens: cacheRead,
        cacheWriteTokens: cacheWrite,
        cacheHitRate: totalIn > 0 ? cacheRead / totalIn : null,
      };
    }
  }
  return null;
}

const FAST_CHAT_HANDOFF_PREFIX = "[DSHN_FAST_CHAT_HANDOFF_V1";
const FAST_CHAT_LATEST_MARKER = "[DSHN_LATEST_USER_MESSAGE]";

function truncateCodePoints(text, maxCodePoints) {
  if (typeof text !== "string" || !text) return "";
  let count = 0;
  let end = 0;
  for (const cp of text) {
    if (count >= maxCodePoints) {
      return `${text.slice(0, end).trimEnd()}…`;
    }
    count += 1;
    end += cp.length;
  }
  return text;
}

export function cleanSessionSnippet(raw, maxCodePoints = 80) {
  if (typeof raw !== "string") return "";
  const cleaned = raw
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F]/gu, " ")
    .replace(/```[a-zA-Z0-9_-]*\s*/g, " ")
    .replace(/```/g, " ")
    .replace(/^\s{0,3}(?:#{1,6}\s+|>\s+|[-*+]\s+)/gm, "")
    .replace(/\*\*|__|~~|`/g, "")
    .replace(/\s+/gu, " ")
    .trim();
  if (!cleaned) return "";
  return truncateCodePoints(cleaned, maxCodePoints);
}

export function extractTitleText(rawTitle) {
  let candidate = null;
  if (typeof rawTitle === "string") {
    candidate = rawTitle;
  } else if (rawTitle && typeof rawTitle === "object") {
    // DSH @deepseek-ai/dsh-session-title SessionTitleSnapshot stores the string under `.title`.
    if (typeof rawTitle.title === "string") {
      candidate = rawTitle.title;
    } else if (typeof rawTitle.text === "string") {
      candidate = rawTitle.text;
    }
  }
  if (!candidate) return null;
  const trimmed = cleanSessionSnippet(candidate, 60);
  if (!trimmed || trimmed.startsWith(FAST_CHAT_HANDOFF_PREFIX)) return null;
  return trimmed;
}

export function unpackFastChatHandoffText(raw) {
  if (typeof raw !== "string" || !raw.startsWith(FAST_CHAT_HANDOFF_PREFIX)) return null;
  const markerIdx = raw.indexOf(FAST_CHAT_LATEST_MARKER);
  if (markerIdx < 0) return null;
  const latestUserMessage = raw.slice(markerIdx + FAST_CHAT_LATEST_MARKER.length).trim();
  const priorTurns = [];
  const fenceStart = raw.indexOf("```json");
  if (fenceStart >= 0 && fenceStart < markerIdx) {
    const jsonStart = raw.indexOf("\n", fenceStart);
    const fenceEnd = jsonStart >= 0 ? raw.indexOf("```", jsonStart + 1) : -1;
    if (jsonStart >= 0 && fenceEnd > jsonStart && fenceEnd < markerIdx) {
      try {
        const parsed = JSON.parse(raw.slice(jsonStart + 1, fenceEnd).trim());
        if (Array.isArray(parsed)) {
          for (const item of parsed) {
            if (
              item &&
              (item.role === "user" || item.role === "assistant") &&
              typeof item.text === "string" &&
              item.text.trim()
            ) {
              priorTurns.push({ role: item.role, text: item.text.trim() });
            }
          }
        }
      } catch {}
    }
  }
  if (priorTurns.length === 0 && !latestUserMessage) return null;
  return { priorTurns, latestUserMessage };
}

function extractMessageContentParts(content, includeOnlyTextBlocks = false) {
  const texts = [];
  let imageCount = 0;
  let toolCount = 0;
  if (typeof content === "string") {
    if (content.trim()) texts.push(content);
    return { text: texts.join("\n"), imageCount, toolCount };
  }
  if (!Array.isArray(content)) {
    return { text: "", imageCount, toolCount };
  }
  for (const block of content) {
    if (!block || typeof block !== "object") continue;
    const type = block.type;
    if (type === "text" && typeof block.text === "string" && block.text.trim()) {
      texts.push(block.text);
    } else if (type === "image") {
      imageCount += 1;
    } else if (!includeOnlyTextBlocks && (type === "tool-call" || type === "tool_call")) {
      toolCount += 1;
    }
  }
  return { text: texts.join("\n"), imageCount, toolCount };
}

export function summarizeSessionSurface(events) {
  if (!Array.isArray(events) || events.length === 0) {
    return {
      fallbackTitle: null,
      firstUserText: null,
      lastUserText: null,
      firstAssistantText: null,
      lastAssistantText: null,
      updatedAt: 0,
      messageCount: 0,
    };
  }
  let firstUserText = null;
  let firstUserImageCount = 0;
  let lastUserText = null;
  let firstAssistantText = null;
  let lastAssistantText = null;
  let updatedAt = 0;
  let messageCount = 0;

  const recordUserText = (txt, imgCount = 0) => {
    const cleaned = typeof txt === "string" ? txt.trim() : "";
    if (!cleaned && imgCount <= 0) return;
    messageCount += 1;
    if (cleaned) {
      if (!firstUserText) firstUserText = cleaned;
      lastUserText = cleaned;
    } else if (!firstUserText && firstUserImageCount === 0 && imgCount > 0) {
      firstUserImageCount = imgCount;
    }
  };

  const recordAssistantText = (txt, hasNonText = false) => {
    const cleaned = typeof txt === "string" ? txt.trim() : "";
    if (!cleaned && !hasNonText) return;
    messageCount += 1;
    if (cleaned) {
      if (!firstAssistantText) firstAssistantText = cleaned;
      lastAssistantText = cleaned;
    }
  };

  for (const ev of events) {
    if (!ev || typeof ev !== "object") continue;
    const evTime = typeof ev.time === "number" && Number.isFinite(ev.time) ? ev.time : 0;
    const data = ev.data && typeof ev.data === "object" ? ev.data : null;
    if (!data) continue;

    if (ev.type === "user/message") {
      const sourceKind = data.source && typeof data.source === "object" ? data.source.kind : null;
      if (sourceKind != null && sourceKind !== "user" && sourceKind !== "retry") {
        continue;
      }
      const { text, imageCount } = extractMessageContentParts(data.content, true);
      const handoff = text ? unpackFastChatHandoffText(text) : null;
      if (handoff) {
        if (evTime > updatedAt) updatedAt = evTime;
        for (const prior of handoff.priorTurns) {
          if (prior.role === "user") recordUserText(prior.text, 0);
          else if (prior.role === "assistant") recordAssistantText(prior.text, false);
        }
        recordUserText(handoff.latestUserMessage, imageCount);
      } else if (text || imageCount > 0) {
        if (evTime > updatedAt) updatedAt = evTime;
        recordUserText(text, imageCount);
      }
    } else if (ev.type === "assistant/message") {
      const msgObj = data.message && typeof data.message === "object" ? data.message : data;
      const { text, imageCount, toolCount } = extractMessageContentParts(msgObj.content, false);
      if (text || imageCount > 0 || toolCount > 0) {
        if (evTime > updatedAt) updatedAt = evTime;
        recordAssistantText(text, imageCount > 0 || toolCount > 0);
      }
    }
  }

  let fallbackTitle = null;
  if (firstUserText) {
    fallbackTitle = cleanSessionSnippet(firstUserText, 48);
  } else if (firstUserImageCount > 0) {
    const imgPrefix = firstUserImageCount > 1 ? `[图片 ×${firstUserImageCount}]` : "[图片]";
    fallbackTitle = firstAssistantText
      ? `${imgPrefix} ${cleanSessionSnippet(firstAssistantText, 38)}`
      : imgPrefix;
  } else if (firstAssistantText) {
    fallbackTitle = cleanSessionSnippet(firstAssistantText, 48);
  }

  return {
    fallbackTitle: fallbackTitle || null,
    firstUserText,
    lastUserText,
    firstAssistantText,
    lastAssistantText,
    updatedAt,
    messageCount,
  };
}

function normalizeForCompare(str) {
  return typeof str === "string"
    ? str.replace(/…+$/u, "").replace(/\s+/gu, " ").trim().toLowerCase()
    : "";
}

export function pickDistinctSessionPreview(title, summary) {
  if (!summary) return null;
  const titleNorm = normalizeForCompare(title);
  const candidates = [
    summary.lastAssistantText,
    summary.lastUserText,
    summary.firstUserText,
  ];
  for (const raw of candidates) {
    if (!raw) continue;
    const snippet = cleanSessionSnippet(raw, 84);
    if (!snippet) continue;
    const snippetNorm = normalizeForCompare(snippet);
    if (!snippetNorm) continue;
    if (titleNorm && (snippetNorm === titleNorm || titleNorm.startsWith(snippetNorm))) {
      continue;
    }
    if (titleNorm && snippetNorm.startsWith(titleNorm) && snippetNorm.length <= titleNorm.length + 6) {
      continue;
    }
    return snippet;
  }
  return null;
}

export function apply(ctx) {
  const sockPath = process.env.DSHN_SESSION_BRIDGE_SOCK || "/run/dshn-bridge/session-bridge.sock";
  const logger = ctx.get("logger");

  try {
    fs.mkdirSync(path.dirname(sockPath), { recursive: true, mode: 0o700 });
  } catch {}
  safeUnlink(sockPath);

  const subscribers = new Set();
  const pendingQuestions = new Map();
  const sessionSummaryCache = new Map();
  const MAX_SESSION_SUMMARY_CACHE = 500;

  function cacheSessionSummary(sid, summary) {
    if (sessionSummaryCache.size >= MAX_SESSION_SUMMARY_CACHE && !sessionSummaryCache.has(sid)) {
      const oldestKey = sessionSummaryCache.keys().next().value;
      if (oldestKey !== undefined) sessionSummaryCache.delete(oldestKey);
    }
    sessionSummaryCache.set(sid, summary);
  }

  function findAgent(sessionId) {
    const agents = ctx.get("agents");
    if (!agents) return undefined;
    if (sessionId) return agents.get(sessionId);
    const list = agents.list?.() ?? [];
    // DSH 0.2.2-rc.5+ distinguishes ordinary forked sessions from explicit subagents via header.origin.
    const ordinary = list.find((a) => a?.session?.header?.origin !== "subagent");
    if (ordinary) return ordinary;
    const roots = agents.roots?.() ?? [];
    return roots[0] ?? list[0];
  }

  function liveSessionIds() {
    const agents = ctx.get("agents");
    const ids = new Set();
    if (!agents?.list) return ids;
    for (const agent of agents.list()) {
      const sid = agent?.session?.id ?? agent?.id;
      if (typeof sid === "string") ids.add(sid);
    }
    return ids;
  }

  const removeQuestionHook = ctx.on("user-questions/request", async (request, next) => {
    if (subscribers.size === 0) {
      return next();
    }
    const requestId = randomUUID();
    const sessionId = request.agent?.session?.id ?? null;
    const callId = request.wait?.callId ?? null;
    const timed = Boolean(request.wait?.timed);

    return new Promise((resolve, reject) => {
      const cleanup = () => {
        pendingQuestions.delete(requestId);
        if (request.signal) {
          request.signal.removeEventListener("abort", onAbort);
        }
      };
      const onAbort = () => {
        cleanup();
        for (const sub of subscribers) {
          sendLine(sub, { event: "question.cancelled", params: { requestId, sessionId, callId } });
        }
        const err = new Error("ask_user_question aborted");
        err.name = "AbortError";
        reject(err);
      };
      if (request.signal?.aborted) {
        onAbort();
        return;
      }
      pendingQuestions.set(requestId, { resolve, reject, cleanup });
      if (request.signal) {
        request.signal.addEventListener("abort", onAbort, { once: true });
      }
      const eventPayload = {
        event: "question.request",
        params: {
          requestId,
          sessionId,
          callId,
          timed,
          questions: request.questions ?? [],
        },
      };
      for (const sub of subscribers) {
        sendLine(sub, eventPayload);
      }
    });
  });

  async function inspectContext(sessionId) {
    const agent = findAgent(sessionId);
    const resolvedSessionId = agent?.session?.id ?? sessionId ?? null;
    const cwd = agent?.cwd ?? agent?.session?.header?.cwd ?? null;

    let tokenUsage = {
      uncachedInputTokens: 0,
      outputTokens: 0,
      cacheReadTokens: 0,
      cacheWriteTokens: 0,
      cacheHitRate: null,
    };
    let lastTurnUsage = null;
    let usedTokens = 0;
    let contextWindow = 0;
    let breakdown = {
      systemTokens: 0,
      toolsTokens: 0,
      messageTokens: 0,
    };

    const projections = ctx.get("sessionProjections");
    if (projections && agent?.session) {
      try {
        const snap = await Promise.resolve(
          projections.snapshot(agent.session, ["tokenUsage", "contextPressure", "contextBreakdown"])
        );
        const vals = snap?.values ?? snap ?? {};
        const tu = vals.tokenUsage;
        if (tu && typeof tu === "object") {
          const uncached = Math.max(0, Number(tu.uncachedInputTokens) || 0);
          const output = Math.max(0, Number(tu.outputTokens) || 0);
          const cacheRead = Math.max(0, Number(tu.cacheReadTokens) || 0);
          const cacheWrite = Math.max(0, Number(tu.cacheWriteTokens) || 0);
          const totalIn = uncached + cacheRead + cacheWrite;
          tokenUsage = {
            uncachedInputTokens: uncached,
            outputTokens: output,
            cacheReadTokens: cacheRead,
            cacheWriteTokens: cacheWrite,
            cacheHitRate: totalIn > 0 ? cacheRead / totalIn : null,
          };
        }
        const cp = vals.contextPressure;
        if (cp && typeof cp === "object") {
          usedTokens = Math.max(0, Number(cp.projectedTokens ?? cp.pressureTokens ?? 0) || 0);
          contextWindow = Math.max(0, Number(cp.contextWindow ?? 0) || 0);
        }
        const cb = vals.contextBreakdown;
        if (cb && typeof cb === "object") {
          breakdown = {
            systemTokens: Math.max(0, Number(cb.systemTokens) || 0),
            toolsTokens: Math.max(0, Number(cb.toolsTokens) || 0),
            messageTokens: Math.max(0, Number(cb.messageTokens) || 0),
          };
        }
      } catch (err) {
        logger?.warn?.(`[dshn-session-bridge] sessionProjections snapshot failed: ${err?.message ?? err}`);
      }
    }

    // Best-effort last-turn cache usage from session surface if available
    if (resolvedSessionId) {
      const sq = ctx.get("sessionQuery");
      if (sq && typeof sq.readSurface === "function") {
        try {
          const surface = await sq.readSurface(resolvedSessionId);
          lastTurnUsage = extractLastTurnUsage(surface?.events);
        } catch {}
      }
    }

    // Live system prompt sections, dynamic contexts, and registered tool schemas
    let totalPromptChars = 0;
    const sections = [];
    const contexts = [];
    const tools = [];
    const sysPromptSvc = ctx.get("systemPrompt");
    if (sysPromptSvc && typeof sysPromptSvc.assemble === "function") {
      try {
        const assembled = await sysPromptSvc.assemble({
          agent,
          scope: agent,
          cwd: cwd ?? "/root",
        });
        const vars = assembled?.variables ?? {};
        for (const sec of assembled?.sections ?? []) {
          if (sec?.retire) continue;
          const rawText =
            sec?.interpolate === false
              ? String(sec?.text ?? "")
              : interpolateTemplate(String(sec?.text ?? ""), vars);
          if (!rawText) continue;
          totalPromptChars += rawText.length;
          const preview = truncateText(rawText, 3000);
          sections.push({
            name: String(sec?.name ?? "section"),
            chars: rawText.length,
            preview: preview.text,
            truncated: preview.truncated,
          });
        }
        for (const c of assembled?.contexts ?? []) {
          const rawText = String(c?.text ?? "");
          if (!rawText) continue;
          const preview = truncateText(rawText, 1600);
          contexts.push({
            name: String(c?.name ?? "context"),
            chars: rawText.length,
            preview: preview.text,
            truncated: preview.truncated,
          });
        }
        for (const tool of assembled?.tools ?? []) {
          const desc = truncateText(String(tool?.description ?? "").replace(/\s+/g, " ").trim(), 220);
          tools.push({
            name: String(tool?.name ?? ""),
            description: desc.text,
            source: inferToolSource(tool?.name),
            deferLoading: Boolean(tool?.deferLoading),
          });
        }
      } catch (err) {
        logger?.warn?.(`[dshn-session-bridge] systemPrompt.assemble failed: ${err?.message ?? err}`);
      }
    }

    // Live discovered skills
    const skills = [];
    const skillsSvc = ctx.get("skills");
    if (skillsSvc && typeof skillsSvc.snapshot === "function") {
      try {
        const snap = await skillsSvc.snapshot({
          cwd: cwd ?? "/root",
          scope: agent,
        });
        for (const s of snap?.skills ?? []) {
          const base = s?.resourceBase;
          let locPath = null;
          if (base?.kind === "directory" && typeof base.path === "string") {
            locPath = base.path;
          } else if (base?.kind === "url" && typeof base.url === "string") {
            locPath = base.url;
          }
          skills.push({
            name: String(s?.name ?? ""),
            description: truncateText(String(s?.description ?? "").trim(), 240).text,
            whenToUse: typeof s?.whenToUse === "string" ? s.whenToUse.trim() : null,
            provider: String(s?.provider ?? "unknown"),
            path: locPath,
            modelInvocable: s?.invocation?.modelInvocable !== false,
            userInvocable: s?.invocation?.userInvocable !== false,
          });
        }
      } catch (err) {
        logger?.warn?.(`[dshn-session-bridge] skills.snapshot failed: ${err?.message ?? err}`);
      }
    }

    return {
      ok: true,
      sessionId: resolvedSessionId,
      cwd,
      hasLiveAgent: Boolean(agent),
      usedTokens,
      contextWindow,
      breakdown,
      tokenUsage,
      lastTurnUsage,
      systemPrompt: {
        totalChars: totalPromptChars,
        estimatedTokens: breakdown.systemTokens > 0 ? breakdown.systemTokens : Math.ceil(totalPromptChars / 3.5),
        sections,
        contexts,
      },
      tools,
      skills,
    };
  }

  async function listPlugins(locale) {
    const pm = ctx.get("pluginManager");
    const pnpmAvailable = checkPnpmAvailable();
    const pnpmVersion = pnpmAvailable ? readBundledPnpmVersion() : null;
    const hmrEnabled = Boolean(ctx.get("hmr"));
    if (!pm || typeof pm.listBundles !== "function") {
      return {
        ok: false,
        available: false,
        hmrEnabled,
        pnpmAvailable,
        pnpmVersion,
        profile: "acp",
        bundles: [],
        error: "pluginManager service is not loaded",
      };
    }
    const rawBundles = await Promise.resolve(pm.listBundles());
    const bundles = (Array.isArray(rawBundles) ? rawBundles : []).map((b) => {
      const { displayName, description } = pickLocalizedMeta(b, locale);
      const rows = Array.isArray(b.rows)
        ? b.rows.map((r) => ({
            id: String(r?.id ?? r?.name ?? ""),
            name: String(r?.name ?? r?.id ?? ""),
            enabled: r?.enabled !== false,
          }))
        : [];
      return {
        name: String(b.name ?? ""),
        displayName,
        description,
        version: typeof b.version === "string" ? b.version : null,
        availability: String(b.availability ?? "missing"),
        official: Boolean(b.official),
        optional: Boolean(b.optional),
        enabled: Boolean(b.enabled),
        installed: Boolean(b.installed),
        removable: Boolean(b.removable),
        readOnlyReason: typeof b.readOnlyReason === "string" ? b.readOnlyReason : null,
        listedByDefault: b.listedByDefault !== false,
        pluginCount: rows.length,
        plugins: rows,
        uiPanels: b.enabled ? readBundleUiPanels(b) : [],
        errorCode: typeof b.error?.code === "string" ? b.error.code : null,
        errorMessage:
          typeof b.error?.message === "string"
            ? b.error.message
            : typeof b.error?.code === "string"
              ? b.error.code
              : null,
      };
    });
    return {
      ok: true,
      available: true,
      hmrEnabled,
      pnpmAvailable,
      pnpmVersion,
      profile: "acp",
      bundles,
    };
  }

  async function handleRpc(socket, msg) {
    const { id, method, params = {} } = msg;
    const reply = (result) => sendLine(socket, { id, result });
    const fail = (code, message) => sendLine(socket, { id, error: { code, message } });

    try {
      switch (method) {
        case "ping": {
          return reply({
            ok: true,
            pid: process.pid,
            hasSessionQuery: Boolean(ctx.get("sessionQuery")),
            hasCommands: Boolean(ctx.get("commands")),
            hasAgents: Boolean(ctx.get("agents")),
            hasAttachments: Boolean(ctx.get("attachments")),
            hasAgentTeam: Boolean(ctx.get("agentTeam")),
            hasPluginManager: Boolean(ctx.get("pluginManager")),
            hasSystemPrompt: Boolean(ctx.get("systemPrompt")),
            hasSkills: Boolean(ctx.get("skills")),
            hasSessionProjections: Boolean(ctx.get("sessionProjections")),
            liveCount: liveSessionIds().size,
          });
        }

        case "events.subscribe": {
          subscribers.add(socket);
          return reply({ subscribed: true });
        }

        case "questions.answer": {
          const pending = pendingQuestions.get(params.requestId);
          if (!pending) return fail("NOT_FOUND", `Unknown question request: ${params.requestId}`);
          pending.cleanup();
          if (params.cancelled) {
            const err = new Error(params.reason || "Cancelled by user");
            err.name = "AbortError";
            pending.reject(err);
          } else {
            pending.resolve({ answers: Array.isArray(params.answers) ? params.answers : [] });
          }
          return reply({ ok: true });
        }

        case "sessions.list": {
          const sq = ctx.get("sessionQuery");
          if (!sq) return fail("UNAVAILABLE", "sessionQuery service is not loaded");
          const rawEntries = await sq.listSessions();
          // Hide subagent child sessions from the top-level chat drawer: dsh-acp refuses resuming them.
          const entries = rawEntries.filter((e) => e?.header?.origin !== "subagent");
          const liveIds = liveSessionIds();
          const isReadableStatus = (st) => !st || st === "current" || st === "ok" || st === "supported";
          const readableIds = [];
          for (const entry of entries) {
            if (isReadableStatus(entry.formatStatus)) {
              readableIds.push(entry.header.id);
            }
          }
          const titleMap = new Map();
          if (readableIds.length > 0 && typeof sq.readTitleSnapshots === "function") {
            const settled = await sq.readTitleSnapshots(readableIds);
            for (let i = 0; i < settled.length; i++) {
              const item = settled[i];
              const sid = item.sessionId ?? item.value?.session?.id ?? readableIds[i];
              if (item.status === "fulfilled" && item.value) {
                const titleText = extractTitleText(item.value.title);
                titleMap.set(sid, {
                  title: titleText,
                  corrupt: false,
                  error: null,
                });
              } else {
                titleMap.set(sid, {
                  title: null,
                  corrupt: true,
                  error: item.reason?.message ?? String(item.reason ?? "unreadable"),
                });
              }
            }
          }

          // Populate title fallback + 1-line conversation preview without activating any cold session.
          // Live sessions are read fresh from in-memory logs; cold sessions reuse an in-process cache.
          const summaryMap = new Map();
          if (typeof sq.readSurface === "function") {
            const toFetch = [];
            const sortedForSummary = [...entries].sort(
              (a, b) => (b.header?.createdAt || 0) - (a.header?.createdAt || 0)
            );
            let coldFetchBudget = 60;
            for (const entry of sortedForSummary) {
              const sid = entry.header.id;
              const titleInfo = titleMap.get(sid);
              const fmtBad = !isReadableStatus(entry.formatStatus);
              if (fmtBad || titleInfo?.corrupt) continue;
              const isLive = Boolean(entry.live || liveIds.has(sid));
              if (!isLive && sessionSummaryCache.has(sid)) {
                summaryMap.set(sid, sessionSummaryCache.get(sid));
              } else if (isLive || coldFetchBudget > 0) {
                if (!isLive) coldFetchBudget -= 1;
                toFetch.push({ sid, isLive });
              }
            }
            if (toFetch.length > 0) {
              const concurrency = 4;
              let cursor = 0;
              const worker = async () => {
                while (cursor < toFetch.length) {
                  const idx = cursor++;
                  const { sid } = toFetch[idx];
                  try {
                    const surface = await sq.readSurface(sid);
                    const summary = summarizeSessionSurface(surface?.events);
                    summaryMap.set(sid, summary);
                    cacheSessionSummary(sid, summary);
                  } catch {
                    // Preserve read-only safety: ignore transient preview failures without flagging healthy rows.
                  }
                }
              };
              const workers = [];
              for (let w = 0; w < Math.min(concurrency, toFetch.length); w++) {
                workers.push(worker());
              }
              await Promise.all(workers);
            }
          }

          const sessions = entries.map((entry) => {
            const sid = entry.header.id;
            const titleInfo = titleMap.get(sid);
            const summary = summaryMap.get(sid) ?? null;
            const fmtBad = !isReadableStatus(entry.formatStatus);
            const corrupt = fmtBad || Boolean(titleInfo?.corrupt);
            const resolvedTitle = titleInfo?.title || summary?.fallbackTitle || null;
            const preview = pickDistinctSessionPreview(resolvedTitle, summary);
            const createdAt = entry.header.createdAt || 0;
            const updatedAt = Math.max(createdAt, summary?.updatedAt || 0);
            return {
              id: sid,
              createdAt,
              updatedAt,
              cwd: entry.header.cwd ?? null,
              parentSession: entry.header.parentSession ?? null,
              origin: entry.header.origin ?? null,
              agentPreset: entry.header.agentPreset ?? null,
              isSeeded: Boolean(entry.header.isSeeded),
              delegationDepth: entry.header.delegationDepth ?? 0,
              live: Boolean(entry.live || liveIds.has(sid)),
              persisted: Boolean(entry.persisted),
              formatStatus: entry.formatStatus ?? "current",
              corrupt,
              readOnly: corrupt,
              title: resolvedTitle,
              preview,
              messageCount: summary?.messageCount ?? 0,
              error: titleInfo?.error ?? (fmtBad ? `formatStatus=${entry.formatStatus}` : null),
            };
          });
          sessions.sort((a, b) => (b.updatedAt || b.createdAt || 0) - (a.updatedAt || a.createdAt || 0));
          return reply({ sessions });
        }

        case "sessions.surface": {
          const sq = ctx.get("sessionQuery");
          if (!sq) return fail("UNAVAILABLE", "sessionQuery service is not loaded");
          const sessionId = params.sessionId;
          if (!sessionId || typeof sessionId !== "string") {
            return fail("INVALID_PARAMS", "sessionId is required");
          }
          try {
            const surface = await sq.readSurface(sessionId);
            return reply({
              ok: true,
              sessionId,
              live: liveSessionIds().has(sessionId),
              readOnly: false,
              corrupt: false,
              inheritedEventCount: surface.inheritedEventCount ?? 0,
              capturedThroughSeq: surface.capturedThroughSeq ?? 0,
              session: surface.session ?? null,
              events: Array.isArray(surface.events) ? surface.events : [],
            });
          } catch (err) {
            // Do NOT touch, move, or rewrite the unreadable file. Return read-only error metadata.
            return reply({
              ok: false,
              sessionId,
              live: liveSessionIds().has(sessionId),
              readOnly: true,
              corrupt: true,
              code: err?.code ?? "SESSION_READ_ERROR",
              message: err?.message ?? String(err),
            });
          }
        }

        case "attachments.image": {
          // Read-only: history keeps only the durable reference, so the app fetches the stored picture
          // to show it again. readImage() re-verifies the sha256 and the declared type/size/dimensions.
          const store = ctx.get("attachments");
          if (!store || typeof store.readImage !== "function") {
            return fail("UNAVAILABLE", "attachments service is not loaded");
          }
          const ref = normalizeImageRef(params.ref);
          if (!ref) return fail("INVALID_ATTACHMENT_REF", "attachment reference is invalid");
          if (ref.bytes > MAX_HISTORY_IMAGE_BYTES) {
            return reply({ ok: false, code: "ATTACHMENT_TOO_LARGE", message: `attachment is ${ref.bytes} bytes` });
          }
          try {
            const { data } = await store.readImage(ref);
            const buf = Buffer.from(data.buffer, data.byteOffset, data.byteLength);
            return reply({ ok: true, mediaType: ref.mediaType, bytes: buf.byteLength, base64: buf.toString("base64") });
          } catch (err) {
            return reply({
              ok: false,
              code: err?.code ?? "ATTACHMENT_READ_FAILED",
              message: err?.message ?? String(err),
            });
          }
        }

        case "sessions.delete": {
          const sessionId = typeof params.sessionId === "string" ? params.sessionId.trim() : "";
          if (!sessionId) {
            return fail("INVALID_PARAMS", "sessionId is required");
          }
          const sessionsSvc = ctx.get("sessions");
          if (sessionsSvc?.get?.(sessionId) !== undefined || liveSessionIds().has(sessionId)) {
            return fail("SESSION_ACTIVE", `Session is still active in runtime; close it before deleting: ${sessionId}`);
          }
          const persistence = ctx.get("sessionPersistence");
          const dshHome = process.env.DSH_HOME || path.join(os.homedir(), ".dsh");
          const sessionsRoot = path.resolve(
            typeof persistence?.root === "string" && persistence.root.trim()
              ? persistence.root
              : path.join(dshHome, "sessions")
          );
          const candidateDirs = new Set();
          if (persistence && typeof persistence.findLog === "function") {
            try {
              const found = await persistence.findLog(sessionId);
              if (found?.path) {
                const dir = path.dirname(path.resolve(found.path));
                if (isStrictSubpath(sessionsRoot, dir)) {
                  candidateDirs.add(dir);
                }
              }
            } catch {}
          }
          const encodedId = encodeSessionSegment(sessionId);
          if (encodedId && fs.existsSync(sessionsRoot)) {
            try {
              for (const projEntry of fs.readdirSync(sessionsRoot, { withFileTypes: true })) {
                if (!projEntry.isDirectory()) continue;
                const candidate = path.resolve(sessionsRoot, projEntry.name, encodedId);
                if (isStrictSubpath(sessionsRoot, candidate) && fs.existsSync(candidate)) {
                  candidateDirs.add(candidate);
                }
              }
            } catch {}
          }
          let removedCount = 0;
          for (const dir of candidateDirs) {
            if (!isStrictSubpath(sessionsRoot, dir)) continue;
            fs.rmSync(dir, { recursive: true, force: true });
            removedCount += 1;
          }
          try {
            persistence?.coldLogMemo?.delete?.(sessionId);
          } catch {}
          sessionSummaryCache.delete(sessionId);
          // Best-effort cleanup of persisted projection cache entry for this session
          try {
            const projCacheDir = path.resolve(dshHome, "storages", "session_projcache");
            if (encodedId && fs.existsSync(projCacheDir)) {
              for (const f of fs.readdirSync(projCacheDir)) {
                if (f === encodedId || f === `${encodedId}.json` || f === `${sessionId}.json`) {
                  const full = path.resolve(projCacheDir, f);
                  if (isStrictSubpath(projCacheDir, full)) {
                    fs.rmSync(full, { recursive: true, force: true });
                  }
                }
              }
            }
          } catch {}
          return reply({
            ok: true,
            sessionId,
            deletedFromDisk: removedCount > 0,
            removedCount,
          });
        }

        case "context.inspect": {
          const data = await inspectContext(params.sessionId ?? null);
          return reply(data);
        }

        case "plugins.list": {
          const data = await listPlugins(params.locale ?? "zh-CN");
          return reply(data);
        }

        case "plugins.panels": {
          const data = await listPlugins(params.locale ?? "zh-CN");
          const panels = [];
          for (const b of data.bundles ?? []) {
            if (!b?.enabled || !Array.isArray(b.uiPanels)) continue;
            for (const p of b.uiPanels) {
              panels.push({
                bundleName: b.name,
                bundleDisplayName: b.displayName,
                id: p.id,
                title: p.title,
                entry: p.entry,
                entryPath: p.entryPath,
                allowNetwork: Boolean(p.allowNetwork),
              });
            }
          }
          return reply({
            ok: data.ok,
            available: data.available,
            panels,
            error: data.error ?? null,
          });
        }

        case "plugins.setEnabled": {
          const pm = ctx.get("pluginManager");
          if (!pm || typeof pm.setBundleEnabled !== "function") {
            return fail("UNAVAILABLE", "pluginManager service is not loaded");
          }
          const bundleName = typeof params.name === "string" ? params.name.trim() : "";
          if (!bundleName) return fail("INVALID_PARAMS", "name is required");
          const enabled = Boolean(params.enabled);
          const res = await pm.setBundleEnabled(bundleName, enabled);
          const appState = String(res?.application ?? "unknown");
          const ok = appState !== "failed" && appState !== "cancelled";
          return reply({
            ok,
            name: bundleName,
            application: appState,
            restartRequired: appState === "restart-required" || (ok && !ctx.get("hmr")),
            diagnostic:
              res?.diagnostic ??
              res?.error?.message ??
              res?.error?.code ??
              null,
          });
        }

        case "plugins.install": {
          const pm = ctx.get("pluginManager");
          if (!pm || typeof pm.installBundle !== "function") {
            return fail("UNAVAILABLE", "pluginManager service is not loaded");
          }
          const spec = typeof params.spec === "string" ? params.spec.trim() : "";
          if (!spec) return fail("INVALID_PARAMS", "spec is required");
          const localCandidate = spec.replace(/^(?:file|link):/, "");
          if ((localCandidate !== spec || path.isAbsolute(localCandidate)) && !fs.existsSync(localCandidate)) {
            return reply({
              ok: false,
              application: "failed",
              restartRequired: false,
              diagnostic: `Local plugin path not found in container: ${localCandidate}`,
            });
          }
          if (!checkPnpmAvailable()) {
            return reply({
              ok: false,
              missingPnpm: true,
              application: "failed",
              restartRequired: false,
              diagnostic: "pnpm is not installed in the container (/opt/node24/bin/pnpm missing)",
            });
          }
          let res = await pm.installBundle(spec, { enabled: params.enabled !== false });
          // User already explicitly approved install/build scripts in DSHN's confirmation dialog;
          // if pnpm v10 blocked on pending build approvals, retry once with those builds approved.
          const pendingBuilds = Array.isArray(res?.pendingBuilds) ? res.pendingBuilds.filter(Boolean) : [];
          if ((res?.application === "failed" || res?.application === "cancelled") && pendingBuilds.length > 0) {
            res = await pm.installBundle(spec, {
              enabled: params.enabled !== false,
              approvedBuilds: pendingBuilds,
            });
          }
          const appState = String(res?.application ?? "unknown");
          const ok = appState !== "failed" && appState !== "cancelled";
          const pkgOut = typeof res?.packageResult?.output === "string" ? res.packageResult.output.trim() : "";
          const errCode = res?.error?.code;
          const friendlyCode =
            errCode === "not-bundle"
              ? "Package does not declare a DSH bundle manifest (missing package.json dsh.bundle)"
              : errCode === "incompatible-version"
                ? "Plugin package version is incompatible with current DSH runtime"
                : errCode === "already-installed"
                  ? "This plugin is already installed in the current profile"
                  : errCode === "invalid-spec"
                    ? `Invalid plugin spec: ${spec}`
                    : errCode === "ambiguous-install"
                      ? "Installed archive did not resolve to a single plugin package"
                      : null;
          const diag =
            friendlyCode ??
            res?.diagnostic ??
            (typeof res?.error?.message === "string" && res.error.message.trim() ? res.error.message.trim().slice(-600) : null) ??
            (pkgOut ? pkgOut.slice(-600) : null) ??
            errCode ??
            null;
          return reply({
            ok,
            name: typeof res?.target === "string" ? res.target : spec,
            application: appState,
            restartRequired: appState === "restart-required" || (ok && !ctx.get("hmr")),
            diagnostic: diag,
          });
        }

        case "plugins.remove": {
          const pm = ctx.get("pluginManager");
          if (!pm || typeof pm.removeBundle !== "function") {
            return fail("UNAVAILABLE", "pluginManager service is not loaded");
          }
          const bundleName = typeof params.name === "string" ? params.name.trim() : "";
          if (!bundleName) return fail("INVALID_PARAMS", "name is required");
          const res = await pm.removeBundle(bundleName);
          const appState = String(res?.application ?? "unknown");
          const ok = appState !== "failed" && appState !== "cancelled";
          return reply({
            ok,
            name: bundleName,
            application: appState,
            restartRequired: appState === "restart-required" || (ok && !ctx.get("hmr")),
            diagnostic:
              res?.diagnostic ??
              res?.error?.message ??
              res?.error?.code ??
              null,
          });
        }

        case "plugins.installPnpm": {
          if (checkPnpmAvailable()) {
            return reply({ ok: true, application: "ready", restartRequired: false, diagnostic: "pnpm already installed" });
          }
          const npmBin = fs.existsSync("/opt/node24/bin/npm") ? "/opt/node24/bin/npm" : "npm";
          const env = {
            ...process.env,
            PATH: `/opt/node24/bin:${process.env.PATH || "/usr/local/bin:/usr/bin:/bin"}`,
          };
          const output = await new Promise((resolve) => {
            // Repair path for environments without the bundled pnpm archive. Pin the same pure-JS
            // pnpm the APK bundles (env/pnpm-*.tgz.bin): pnpm >= 12 ships per-platform native
            // executables instead of bin/pnpm.cjs.
            execFile(
              npmBin,
              ["install", "-g", "pnpm@10.34.9", "--no-audit", "--no-fund"],
              { env, timeout: 150000, maxBuffer: 1024 * 1024 },
              (error, stdout, stderr) => {
                resolve({
                  ok: !error && checkPnpmAvailable(),
                  diagnostic: [stdout, stderr, error?.message].filter(Boolean).join("\n").trim().slice(-500),
                });
              }
            );
          });
          return reply({
            ok: output.ok,
            application: output.ok ? "ready" : "failed",
            restartRequired: false,
            diagnostic: output.diagnostic || null,
          });
        }

        case "providers.sync": {
          const providers =
            params.providers && typeof params.providers === "object" && !Array.isArray(params.providers)
              ? params.providers
              : {};
          const creds = ctx.get("credentials");
          if (creds && typeof creds.reload === "function") {
            try {
              await creds.reload();
            } catch {}
          }
          const hmrEnabled = Boolean(ctx.get("hmr"));
          const settingsSvc = ctx.get("settings");
          if (settingsSvc && typeof settingsSvc.replace === "function") {
            try {
              await settingsSvc.replace("llm-pi-ai", { providers });
              return reply({
                ok: true,
                liveApplied: hmrEnabled,
                restartRequired: !hmrEnabled,
              });
            } catch (err) {
              return reply({
                ok: true,
                liveApplied: false,
                restartRequired: true,
                diagnostic: err?.message ?? String(err),
              });
            }
          }
          return reply({
            ok: true,
            liveApplied: false,
            restartRequired: true,
          });
        }

        case "speech.status": {
          const stt = ctx.get("speechToText");
          const tts = ctx.get("textToSpeech");
          return reply({
            ok: true,
            sttAvailable: Boolean(stt && typeof stt.transcribe === "function"),
            ttsAvailable: Boolean(tts && typeof tts.synthesize === "function"),
            stt:
              stt && typeof stt.snapshot === "function"
                ? stt.snapshot()
                : stt && typeof stt.listProviders === "function"
                  ? { providers: stt.listProviders() }
                  : null,
            tts: tts && typeof tts.snapshot === "function" ? tts.snapshot() : null,
          });
        }

        case "speech.transcribe": {
          const stt = ctx.get("speechToText");
          if (!stt || typeof stt.resolve !== "function" || typeof stt.transcribe !== "function") {
            return reply({
              ok: false,
              code: "service-unavailable",
              diagnostic: "speechToText service is not loaded in DSH runtime",
            });
          }
          const wavPath = typeof params.wavPath === "string" ? path.resolve(params.wavPath) : "";
          const bridgeRoot = path.resolve(path.dirname(sockPath));
          if (!wavPath || !isStrictSubpath(bridgeRoot, wavPath) || !fs.existsSync(wavPath)) {
            return fail("INVALID_PARAMS", `WAV audio file not found inside bridge dir: ${wavPath}`);
          }
          const audio = fs.readFileSync(wavPath);
          const language = typeof params.language === "string" && params.language.trim() ? params.language.trim() : "auto";
          const ac = new AbortController();
          const timer = setTimeout(() => ac.abort(new Error("Speech transcription timed out")), 45000);
          try {
            const spec = stt.resolve({ audio, language });
            const res = await stt.transcribe(spec, ac.signal);
            return reply({
              ok: true,
              text: String(res?.text ?? ""),
              audioSeconds: Number(res?.audioSeconds ?? 0),
              inferenceSeconds: Number(res?.inferenceSeconds ?? 0),
              provider: spec?.provider?.info?.id ?? "deepseek-asr",
            });
          } catch (err) {
            return reply({
              ok: false,
              code: String(err?.code ?? "transcription-failed"),
              diagnostic: err?.message ?? String(err),
            });
          } finally {
            clearTimeout(timer);
          }
        }

        case "speech.synthesize": {
          const tts = ctx.get("textToSpeech");
          if (!tts || typeof tts.resolve !== "function" || typeof tts.synthesize !== "function") {
            return reply({
              ok: false,
              code: "service-unavailable",
              diagnostic: "textToSpeech service is not loaded in DSH runtime",
            });
          }
          const text = typeof params.text === "string" ? params.text.trim() : "";
          if (!text) return fail("INVALID_PARAMS", "text is required");
          const outPath = typeof params.outPath === "string" ? path.resolve(params.outPath) : "";
          const bridgeRoot = path.resolve(path.dirname(sockPath));
          if (!outPath || !isStrictSubpath(bridgeRoot, outPath)) {
            return fail("INVALID_PARAMS", `outPath must be inside ${bridgeRoot}`);
          }
          const voice = typeof params.voice === "string" && params.voice.trim() ? params.voice.trim() : undefined;
          const ac = new AbortController();
          const timer = setTimeout(() => ac.abort(new Error("Speech synthesis timed out")), 60000);
          try {
            const maxChars = 4500;
            const chunks = [];
            for (let i = 0; i < text.length; i += maxChars) {
              chunks.push(text.slice(i, i + maxChars));
            }
            const audioBuffers = [];
            let sampleRate = 24000;
            let usedVoice = voice ?? "stella";
            let providerId = "deepseek-tts";
            for (const segment of chunks) {
              const spec = tts.resolve(voice ? { text: segment, voice } : { text: segment });
              sampleRate = Number(spec?.provider?.info?.audio?.sampleRate ?? 24000);
              usedVoice = String(spec?.voice ?? usedVoice);
              providerId = String(spec?.provider?.info?.id ?? providerId);
              for await (const pcmChunk of tts.synthesize(spec, ac.signal)) {
                if (pcmChunk && pcmChunk.byteLength > 0) {
                  audioBuffers.push(Buffer.from(pcmChunk));
                }
              }
            }
            const merged = Buffer.concat(audioBuffers);
            fs.writeFileSync(outPath, merged, { mode: 0o600 });
            return reply({
              ok: true,
              sampleRate,
              encoding: "pcm-s16le",
              bytes: merged.byteLength,
              voice: usedVoice,
              provider: providerId,
            });
          } catch (err) {
            return reply({
              ok: false,
              code: String(err?.code ?? "synthesis-failed"),
              diagnostic: err?.message ?? String(err),
            });
          } finally {
            clearTimeout(timer);
          }
        }

        case "session.state": {
          const requestedSid = typeof params.sessionId === "string" && params.sessionId.trim()
            ? params.sessionId.trim()
            : undefined;
          const agent = findAgent(requestedSid);
          const planSvc = ctx.get("planMode");
          const goalSvc = ctx.get("goals");
          let planMode = { available: Boolean(planSvc && typeof planSvc.set === "function"), active: false, pending: null };
          let goal = null;
          let todos = [];

          if (agent && planSvc && typeof planSvc.get === "function") {
            try {
              const ps = planSvc.get(agent);
              if (ps && typeof ps === "object") {
                planMode = {
                  available: true,
                  active: Boolean(ps.active),
                  pending: typeof ps.pending === "boolean" ? ps.pending : null,
                };
              }
            } catch {}
          }

          if (agent && goalSvc && typeof goalSvc.get === "function") {
            try {
              const gv = goalSvc.get(agent);
              if (gv && typeof gv === "object") {
                goal = {
                  id: String(gv.id ?? ""),
                  revision: Number(gv.revision ?? 1),
                  objective: String(gv.objective ?? ""),
                  phase: String(gv.phase ?? "active"),
                  roundsStarted: Number(gv.roundsStarted ?? 0),
                  maxGoalRounds: Number(gv.maxGoalRounds ?? 0),
                  activation: String(gv.activation ?? "disarmed"),
                  blockedCode: gv.blockedReason?.code ? String(gv.blockedReason.code) : null,
                  blockedMessage: gv.blockedReason?.message ? String(gv.blockedReason.message) : null,
                };
              }
            } catch {}
          }

          // Extract latest todo/write snapshot from the live session or persisted log.
          try {
            const liveEvents = typeof agent?.session?.events === "function"
              ? agent.session.events()
              : Array.isArray(agent?.session?.events)
                ? agent.session.events
                : null;
            if (Array.isArray(liveEvents)) {
              for (let i = liveEvents.length - 1; i >= 0; i--) {
                const ev = liveEvents[i];
                if (ev?.type === "todo/write" && Array.isArray(ev?.data?.todos)) {
                  todos = ev.data.todos
                    .filter((item) => item && typeof item.content === "string" && item.content.trim())
                    .map((item) => ({
                      content: item.content.trim(),
                      status: String(item.status ?? "pending"),
                    }));
                  break;
                }
              }
            } else if (requestedSid) {
              const persistence = ctx.get("sessionPersistence");
              if (persistence && typeof persistence.read === "function") {
                const loaded = await persistence.read(requestedSid);
                const evs = loaded?.events ?? [];
                for (let i = evs.length - 1; i >= 0; i--) {
                  const ev = evs[i];
                  if (ev?.type === "todo/write" && Array.isArray(ev?.data?.todos)) {
                    todos = ev.data.todos
                      .filter((item) => item && typeof item.content === "string" && item.content.trim())
                      .map((item) => ({
                        content: item.content.trim(),
                        status: String(item.status ?? "pending"),
                      }));
                    break;
                  }
                }
              }
            }
          } catch {}

          return reply({
            ok: true,
            sessionId: agent?.session?.id ?? requestedSid ?? null,
            planMode,
            goal,
            todos,
          });
        }

        case "plan.set": {
          const planSvc = ctx.get("planMode");
          if (!planSvc || typeof planSvc.set !== "function") {
            return reply({
              ok: false,
              code: "service-unavailable",
              diagnostic: "planMode service is not loaded in DSH runtime",
            });
          }
          const agent = findAgent(typeof params.sessionId === "string" ? params.sessionId.trim() : undefined);
          if (!agent) {
            return fail("SESSION_NOT_LIVE", "No live agent found for session");
          }
          const active = Boolean(params.active);
          const outcome = String(planSvc.set(agent, active) ?? "noop");
          const next = typeof planSvc.get === "function" ? planSvc.get(agent) : { active };
          return reply({
            ok: true,
            outcome,
            active: Boolean(next?.active),
            pending: typeof next?.pending === "boolean" ? next.pending : null,
          });
        }

        case "goal.control": {
          const goalSvc = ctx.get("goals");
          if (!goalSvc || typeof goalSvc.get !== "function") {
            return reply({
              ok: false,
              code: "service-unavailable",
              diagnostic: "goals service is not loaded in DSH runtime",
            });
          }
          const agent = findAgent(typeof params.sessionId === "string" ? params.sessionId.trim() : undefined);
          if (!agent) {
            return fail("SESSION_NOT_LIVE", "No live agent found for session");
          }
          const action = typeof params.action === "string" ? params.action.trim().toLowerCase() : "";
          const current = goalSvc.get(agent);
          if (!current) {
            return reply({ ok: false, code: "GOAL_NOT_FOUND", diagnostic: "No active goal in this session" });
          }
          const ref = { id: current.id, revision: current.revision };
          let updated = null;
          if (action === "pause" && typeof goalSvc.pause === "function") {
            updated = goalSvc.pause(agent, ref);
          } else if (action === "resume" && typeof goalSvc.resume === "function") {
            updated = goalSvc.resume(agent, ref);
          } else if (action === "clear" && typeof goalSvc.clear === "function") {
            goalSvc.clear(agent, ref);
            updated = null;
          } else {
            return fail("INVALID_PARAMS", `Unsupported goal action: ${action}`);
          }
          return reply({
            ok: true,
            goal: updated
              ? {
                  id: String(updated.id ?? ""),
                  revision: Number(updated.revision ?? 1),
                  objective: String(updated.objective ?? ""),
                  phase: String(updated.phase ?? "active"),
                  roundsStarted: Number(updated.roundsStarted ?? 0),
                  maxGoalRounds: Number(updated.maxGoalRounds ?? 0),
                  activation: String(updated.activation ?? "disarmed"),
                  blockedCode: updated.blockedReason?.code ? String(updated.blockedReason.code) : null,
                  blockedMessage: updated.blockedReason?.message ? String(updated.blockedReason.message) : null,
                }
              : null,
          });
        }

        case "commands.list": {
          const cmds = ctx.get("commands");
          if (!cmds) return reply({ commands: [], unavailable: true });
          const agent = findAgent(params.sessionId);
          if (!agent) return reply({ commands: [], needsSession: true });
          const list = cmds.list(agent) ?? [];
          return reply({
            commands: list.map((c) => ({
              name: c.name,
              description: c.description ?? "",
              arguments: c.arguments ?? [],
            })),
          });
        }

        case "commands.execute": {
          const cmds = ctx.get("commands");
          if (!cmds) return fail("UNAVAILABLE", "commands service is not loaded");
          const line = params.line;
          if (!line || typeof line !== "string") return fail("INVALID_PARAMS", "line is required");
          const agent = findAgent(params.sessionId);
          if (!agent) return fail("SESSION_NOT_LIVE", "No live agent found for session");
          const ac = new AbortController();
          const timer = setTimeout(() => ac.abort(new Error("command execution timed out")), 120000);
          try {
            const executed = await cmds.execute(agent, line, [], ac.signal);
            if (!executed) return fail("UNKNOWN_COMMAND", `Unknown slash command: ${line}`);
            return reply({
              ok: executed.result?.kind !== "error",
              commandId: executed.commandId,
              result: executed.result ?? null,
            });
          } finally {
            clearTimeout(timer);
          }
        }

        default:
          return fail("METHOD_NOT_FOUND", `Unknown method: ${method}`);
      }
    } catch (err) {
      return fail(err?.code ?? "INTERNAL_ERROR", err?.message ?? String(err));
    }
  }

  const server = net.createServer((socket) => {
    let buf = "";
    socket.on("data", (chunk) => {
      buf += chunk.toString("utf8");
      for (;;) {
        const nl = buf.indexOf("\n");
        if (nl < 0) break;
        const line = buf.slice(0, nl).trim();
        buf = buf.slice(nl + 1);
        if (!line) continue;
        try {
          const msg = JSON.parse(line);
          void handleRpc(socket, msg);
        } catch (err) {
          sendLine(socket, { id: null, error: { code: "PARSE_ERROR", message: err.message } });
        }
      }
    });
    socket.on("close", () => {
      subscribers.delete(socket);
    });
    socket.on("error", () => {
      subscribers.delete(socket);
    });
  });

  server.on("error", (err) => {
    logger?.warn?.(`[dshn-session-bridge] server error: ${err.message}`);
  });

  server.listen(sockPath, () => {
    const appUid = Number(process.env.DSHN_APP_UID);
    const appGid = Number(process.env.DSHN_APP_GID || process.env.DSHN_APP_UID);
    if (Number.isInteger(appUid) && appUid > 0 && Number.isInteger(appGid) && appGid > 0) {
      try {
        fs.chownSync(sockPath, appUid, appGid);
      } catch {}
    }
    try {
      fs.chmodSync(sockPath, 0o600);
    } catch {}
    logger?.info?.(`[dshn-session-bridge] listening on ${sockPath}`);
  });

  ctx.on("dispose", () => {
    removeQuestionHook?.();
    for (const [reqId, pending] of pendingQuestions.entries()) {
      pending.cleanup();
      pending.reject(new Error("Session bridge disposed"));
      pendingQuestions.delete(reqId);
    }
    try {
      server.close();
    } catch {}
    safeUnlink(sockPath);
  });
}
