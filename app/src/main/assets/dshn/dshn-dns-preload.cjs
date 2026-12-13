'use strict';

/**
 * DSHN Node.js DNS compatibility & resilience preload (`--require=/opt/dshn/dshn-dns-preload.cjs`).
 *
 * Resolution hierarchy (designed for Android + bxroot containers):
 *   0. Loopback (`localhost` / `*.localhost`, dual-stack 127.0.0.1 + ::1) and `/etc/hosts` (<0.1ms, works offline).
 *   1. Android host native DNS bridge (`DSHN_DNS_BRIDGE_DIR/dns-bridge-*.json`, loopback TCP -> Android `netd`):
 *      - Automatically inherits VPN Fake-IP (Clash/Mihomo/V2Ray), Tailscale MagicDNS, Android Private DNS (DoT),
 *        Wi-Fi LAN router DNS, mDNS `.local`, carrier DNS64/NAT64, and instant Wi-Fi <-> 5G switches.
 *      - Automatically invalidates the in-process DNS cache whenever network generation changes.
 *   2. Native glibc `dns.lookup` (with live-synced `/etc/resolv.conf` + `options timeout:2 attempts:2`).
 *   3. Fast c-ares Resolver (`timeout: 1500ms, tries: 1`):
 *      - Stage 3a: sanitized `/etc/resolv.conf` nameservers.
 *      - Stage 3b: backup public DNS (`223.5.5.5`, `119.29.29.29`, `8.8.8.8`, `1.1.1.1`) when primary servers
 *        time out or fail transiently on non-VPN networks (never leaks DNS when VPN is active).
 *
 * Preserves accurate Node error codes (`ENOTFOUND` vs `ENODATA` vs `EAI_AGAIN`) instead of masking NXDOMAIN.
 */

const dns = require('node:dns');
const fs = require('node:fs');
const net = require('node:net');
const path = require('node:path');

if (globalThis.__DSHN_DNS_PRELOAD_INSTALLED__) {
  module.exports = globalThis.__DSHN_DNS_PRELOAD_INTERNALS__ || {};
} else {
  globalThis.__DSHN_DNS_PRELOAD_INSTALLED__ = true;

  const DEFAULT_BACKUP_SERVERS = ['223.5.5.5', '119.29.29.29', '8.8.8.8', '1.1.1.1'];
  const CACHE_TTL_MS = 10_000;
  const BRIDGE_TIMEOUT_MS = 2_500;
  const CARES_TIMEOUT_MS = 1_500;
  const BRIDGE_DESCRIPTOR_NAMES = ['dns-bridge-runtime.json', 'dns-bridge-app.json'];

  const cache = new Map();
  let lastNetworkGenerationKey = '';
  let resolvMtimeMs = -1;
  let cachedResolvServers = [];
  let hostsMtimeMs = -1;
  let cachedHosts = new Map();
  let bridgeCacheMtimeKey = '';
  let cachedBridgeDescriptors = [];

  function isUsableDnsServerIp(ip) {
    if (typeof ip !== 'string') return false;
    const clean = ip.trim();
    if (!clean || clean.includes('%')) return false;
    const lower = clean.toLowerCase();
    if (
      lower === '0.0.0.0' ||
      lower === '::' ||
      lower === '::1' ||
      lower === '127.0.0.1' ||
      lower === '127.0.0.53'
    ) {
      return false;
    }
    if (
      lower.startsWith('fe8') ||
      lower.startsWith('fe9') ||
      lower.startsWith('fea') ||
      lower.startsWith('feb')
    ) {
      return false;
    }
    return net.isIP(clean) !== 0;
  }

  function getBridgeDir() {
    return process.env.DSHN_DNS_BRIDGE_DIR || '/run/dshn-bridge';
  }

  function getResolvConfPath() {
    return process.env.DSHN_RESOLV_CONF_PATH || '/etc/resolv.conf';
  }

  function getHostsPath() {
    return process.env.DSHN_HOSTS_PATH || '/etc/hosts';
  }

  function getBackupServers(descriptor) {
    if (descriptor && Array.isArray(descriptor.backupServers)) {
      const valid = descriptor.backupServers.filter(isUsableDnsServerIp);
      if (valid.length > 0) return valid;
    }
    const envRaw = process.env.DSHN_DNS_BACKUP_SERVERS || process.env.BXROOT_DNS_FALLBACK_SERVERS || '';
    if (envRaw.trim()) {
      const parsed = envRaw
        .split(/[,\s]+/)
        .map((s) => s.trim())
        .filter(isUsableDnsServerIp);
      if (parsed.length > 0) return parsed;
    }
    return DEFAULT_BACKUP_SERVERS;
  }

  function loadBridgeDescriptors() {
    if (process.env.DSHN_DISABLE_DNS_BRIDGE === '1') {
      return [];
    }
    const dir = getBridgeDir();
    const statParts = [];
    const candidates = [];
    for (const name of BRIDGE_DESCRIPTOR_NAMES) {
      const full = path.join(dir, name);
      try {
        const st = fs.statSync(full);
        statParts.push(`${name}:${st.mtimeMs}:${st.size}`);
        candidates.push({ full, mtimeMs: st.mtimeMs });
      } catch {
        statParts.push(`${name}:-1`);
      }
    }
    const mtimeKey = statParts.join('|');
    if (mtimeKey === bridgeCacheMtimeKey) {
      return cachedBridgeDescriptors;
    }
    const parsed = [];
    for (const c of candidates) {
      try {
        const obj = JSON.parse(fs.readFileSync(c.full, 'utf8'));
        if (
          obj &&
          typeof obj.port === 'number' &&
          obj.port >= 1 &&
          obj.port <= 65535 &&
          typeof obj.token === 'string' &&
          obj.token.length >= 16
        ) {
          parsed.push({
            port: obj.port,
            token: obj.token,
            generation: typeof obj.generation === 'number' ? obj.generation : 0,
            vpnActive: Boolean(obj.vpnActive),
            allowPublicFallback: obj.allowPublicFallback !== false,
            backupServers: Array.isArray(obj.backupServers) ? obj.backupServers : null,
            updatedAtMs: typeof obj.updatedAtMs === 'number' ? obj.updatedAtMs : c.mtimeMs,
          });
        }
      } catch {
        // Ignore stale or partially written descriptor
      }
    }
    parsed.sort((a, b) => b.updatedAtMs - a.updatedAtMs);
    bridgeCacheMtimeKey = mtimeKey;
    cachedBridgeDescriptors = parsed;
    return parsed;
  }

  function loadResolvServers() {
    try {
      const p = getResolvConfPath();
      const st = fs.statSync(p);
      if (st.mtimeMs === resolvMtimeMs) return cachedResolvServers;
      const text = fs.readFileSync(p, 'utf8');
      const parsed = [];
      for (const raw of text.split(/\r?\n/)) {
        const line = raw.replace(/[#;].*$/, '').trim();
        const m = /^nameserver\s+(\S+)/i.exec(line);
        if (m && isUsableDnsServerIp(m[1]) && !parsed.includes(m[1])) {
          parsed.push(m[1]);
        }
      }
      resolvMtimeMs = st.mtimeMs;
      cachedResolvServers = parsed;
      return parsed;
    } catch {
      return [];
    }
  }

  function loadHostsMap() {
    try {
      const p = getHostsPath();
      const st = fs.statSync(p);
      if (st.mtimeMs === hostsMtimeMs) return cachedHosts;
      const map = new Map();
      const text = fs.readFileSync(p, 'utf8');
      for (const raw of text.split(/\r?\n/)) {
        const line = raw.replace(/#.*$/, '').trim();
        if (!line) continue;
        const parts = line.split(/\s+/);
        if (parts.length < 2) continue;
        const ip = parts[0];
        const fam = net.isIP(ip);
        if (!fam) continue;
        for (let i = 1; i < parts.length; i++) {
          const host = parts[i].toLowerCase();
          if (!map.has(host)) map.set(host, []);
          const list = map.get(host);
          if (!list.some((e) => e.address === ip && e.family === fam)) {
            list.push({ address: ip, family: fam });
          }
        }
      }
      hostsMtimeMs = st.mtimeMs;
      cachedHosts = map;
      return map;
    } catch {
      return cachedHosts;
    }
  }

  function syncCacheGeneration(descriptors) {
    loadResolvServers();
    const primary = descriptors[0];
    const genKey = `${resolvMtimeMs}|${primary ? `${primary.port}:${primary.generation}:${primary.vpnActive}` : 'none'}`;
    if (genKey !== lastNetworkGenerationKey) {
      cache.clear();
      lastNetworkGenerationKey = genKey;
    }
  }

  function normalizeOptions(options) {
    if (typeof options === 'number') {
      return { family: options, all: false, order: 'verbatim' };
    }
    if (options && typeof options === 'object') {
      const family = typeof options.family === 'number' ? options.family : 0;
      let order = 'verbatim';
      if (options.order === 'ipv4first' || options.order === 'ipv6first' || options.order === 'verbatim') {
        order = options.order;
      } else if (options.verbatim === false) {
        order = 'ipv4first';
      }
      return {
        family,
        all: Boolean(options.all),
        order,
      };
    }
    return { family: 0, all: false, order: 'verbatim' };
  }

  function orderRecords(records, order) {
    if (!Array.isArray(records) || records.length <= 1) return records;
    if (order === 'ipv4first') {
      return [...records.filter((r) => r.family === 4), ...records.filter((r) => r.family === 6)];
    }
    if (order === 'ipv6first') {
      return [...records.filter((r) => r.family === 6), ...records.filter((r) => r.family === 4)];
    }
    return records;
  }

  function resolveLocal(hostname, family, order) {
    const lower = hostname.toLowerCase();
    if (lower === 'localhost' || lower.endsWith('.localhost')) {
      if (family === 6) return [{ address: '::1', family: 6 }];
      if (family === 4) return [{ address: '127.0.0.1', family: 4 }];
      const both = [
        { address: '127.0.0.1', family: 4 },
        { address: '::1', family: 6 },
      ];
      return orderRecords(both, order === 'ipv6first' ? 'ipv6first' : 'ipv4first');
    }
    const entries = loadHostsMap().get(lower);
    if (!entries || entries.length === 0) return null;
    const filtered = family === 0 ? entries : entries.filter((e) => e.family === family);
    return filtered.length > 0 ? orderRecords(filtered, order) : null;
  }

  function makeDnsError(code, hostname, detail) {
    const msg = detail
      ? `getaddrinfo ${code} ${hostname} (${detail})`
      : `getaddrinfo ${code} ${hostname}`;
    const err = new Error(msg);
    err.code = code;
    err.syscall = 'getaddrinfo';
    err.hostname = hostname;
    return err;
  }

  function isTransientDnsCode(code) {
    return (
      code === 'EAI_AGAIN' ||
      code === 'ETIMEOUT' ||
      code === 'ESERVFAIL' ||
      code === 'ECONNREFUSED' ||
      code === 'EREFUSED' ||
      code === 'ECANCELLED' ||
      code === 'EAI_FAIL' ||
      code === 'ENETUNREACH' ||
      code === 'EHOSTUNREACH'
    );
  }

  function shouldFallbackFromGlibc(err) {
    if (!err) return false;
    const c = err.code;
    return (
      isTransientDnsCode(c) ||
      c === 'ENOTFOUND' ||
      c === 'EAI_NODATA' ||
      c === 'EAI_NONAME'
    );
  }

  function querySingleBridge(descriptor, hostname, family) {
    return new Promise((resolve) => {
      let settled = false;
      let buf = '';
      const sock = net.createConnection({ host: '127.0.0.1', port: descriptor.port });
      const finish = (result) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        try {
          sock.destroy();
        } catch {
          // ignore
        }
        resolve(result);
      };
      const timer = setTimeout(() => {
        finish({ reachable: true, ok: false, code: 'ETIMEOUT', transient: true, message: 'DNS bridge timed out' });
      }, BRIDGE_TIMEOUT_MS);

      sock.setEncoding('utf8');
      sock.once('connect', () => {
        try {
          sock.write(JSON.stringify({ token: descriptor.token, host: hostname, family }) + '\n');
        } catch (err) {
          finish({ reachable: false, ok: false, code: 'EAI_AGAIN', transient: true, message: err.message });
        }
      });
      sock.on('data', (chunk) => {
        buf += chunk;
        const nl = buf.indexOf('\n');
        if (nl >= 0) {
          const line = buf.slice(0, nl).trim();
          try {
            const resp = JSON.parse(line);
            if (resp && resp.ok && Array.isArray(resp.records) && resp.records.length > 0) {
              finish({
                reachable: true,
                ok: true,
                records: resp.records,
                vpnActive: Boolean(resp.vpnActive),
              });
            } else {
              finish({
                reachable: true,
                ok: false,
                code: (resp && resp.code) || 'ENOTFOUND',
                transient: Boolean(resp && resp.transient),
                vpnActive: Boolean(resp && resp.vpnActive),
                message: (resp && resp.message) || '',
              });
            }
          } catch {
            finish({ reachable: false, ok: false, code: 'EAI_AGAIN', transient: true, message: 'Malformed bridge JSON' });
          }
        }
      });
      sock.once('error', (err) => {
        finish({ reachable: false, ok: false, code: 'EAI_AGAIN', transient: true, message: err.message });
      });
      sock.once('end', () => {
        if (!settled) {
          finish({ reachable: false, ok: false, code: 'EAI_AGAIN', transient: true, message: 'Bridge closed early' });
        }
      });
    });
  }

  async function resolveViaHostBridge(descriptors, hostname, family) {
    for (const desc of descriptors) {
      const res = await querySingleBridge(desc, hostname, family);
      if (res.reachable) {
        return { descriptor: desc, ...res };
      }
    }
    return null;
  }

  async function queryCaresWithServers(servers, hostname, family) {
    if (!servers || servers.length === 0) {
      return { records: [], codes: ['EAI_AGAIN'] };
    }
    const resolver = new dns.promises.Resolver({ timeout: CARES_TIMEOUT_MS, tries: 1 });
    try {
      resolver.setServers(servers);
    } catch {
      return { records: [], codes: ['EAI_AGAIN'] };
    }

    const errors = [];
    const tasks = [];
    if (family === 0 || family === 4) {
      tasks.push(
        resolver.resolve4(hostname).then(
          (addrs) => addrs.map((address) => ({ address, family: 4 })),
          (err) => {
            if (err && err.code) errors.push(err.code);
            return [];
          }
        )
      );
    }
    if (family === 0 || family === 6) {
      tasks.push(
        resolver.resolve6(hostname).then(
          (addrs) => addrs.map((address) => ({ address, family: 6 })),
          (err) => {
            if (err && err.code) errors.push(err.code);
            return [];
          }
        )
      );
    }

    const groups = await Promise.all(tasks);
    return { records: groups.flat(), codes: errors };
  }

  function classifyCaresFailure(codes) {
    if (!codes || codes.length === 0) return { code: 'EAI_AGAIN', transient: true };
    const hasTransient = codes.some(isTransientDnsCode);
    const hasNotFound = codes.includes('ENOTFOUND') || codes.includes('ENODATA');
    if (hasTransient && !hasNotFound) {
      return { code: 'EAI_AGAIN', transient: true };
    }
    if (hasNotFound && !hasTransient) {
      return {
        code: codes.every((c) => c === 'ENODATA') ? 'ENODATA' : 'ENOTFOUND',
        transient: false,
      };
    }
    return { code: hasTransient ? 'EAI_AGAIN' : 'ENOTFOUND', transient: hasTransient };
  }

  async function resolveViaCaresChain(hostname, family, allowPublicFallback, backupServers) {
    const resolvServers = loadResolvServers();
    let lastFailure = { code: 'EAI_AGAIN', transient: true };

    if (resolvServers.length > 0) {
      const r1 = await queryCaresWithServers(resolvServers, hostname, family);
      if (r1.records.length > 0) {
        return { ok: true, records: r1.records };
      }
      lastFailure = classifyCaresFailure(r1.codes);
      if (!lastFailure.transient) {
        return { ok: false, code: lastFailure.code, transient: false };
      }
    }

    if (allowPublicFallback) {
      const remainingBackup = backupServers.filter((s) => !resolvServers.includes(s));
      const fallbackList = remainingBackup.length > 0 ? remainingBackup : backupServers;
      if (fallbackList.length > 0) {
        const r2 = await queryCaresWithServers(fallbackList, hostname, family);
        if (r2.records.length > 0) {
          return { ok: true, records: r2.records };
        }
        lastFailure = classifyCaresFailure(r2.codes);
      }
    }

    return { ok: false, code: lastFailure.code, transient: lastFailure.transient };
  }

  function cacheGet(hostname, family) {
    const key = `${hostname.toLowerCase()}|${family}`;
    const hit = cache.get(key);
    if (hit && hit.expiresAt > Date.now()) {
      return hit.records;
    }
    if (hit) cache.delete(key);
    return null;
  }

  function cacheSet(hostname, family, records) {
    if (!records || records.length === 0) return;
    if (cache.size > 256) cache.clear();
    const key = `${hostname.toLowerCase()}|${family}`;
    cache.set(key, { records, expiresAt: Date.now() + CACHE_TTL_MS });
  }

  function repairDefaultCaresServers() {
    try {
      const current = dns.getServers();
      const usable = current.filter(isUsableDnsServerIp);
      if (usable.length === 0) {
        const fromResolv = loadResolvServers();
        dns.setServers(fromResolv.length > 0 ? fromResolv : DEFAULT_BACKUP_SERVERS);
      }
    } catch {
      // Non-fatal
    }
  }

  repairDefaultCaresServers();

  const origLookup = dns.lookup.bind(dns);
  const origPromisesLookup = dns.promises.lookup.bind(dns.promises);

  function callOrigLookupPromise(hostname, options) {
    return new Promise((resolve, reject) => {
      origLookup(hostname, options, (err, address, family) => {
        if (err) return reject(err);
        if (options && typeof options === 'object' && options.all) {
          return resolve(address);
        }
        return resolve([{ address, family }]);
      });
    });
  }

  async function resolveHostname(hostname, rawOptions, norm) {
    const descriptors = loadBridgeDescriptors();
    syncCacheGeneration(descriptors);

    const cached = cacheGet(hostname, norm.family);
    if (cached) {
      return orderRecords(cached, norm.order);
    }

    const primaryDesc = descriptors[0] || null;
    const allowPublicFallback = primaryDesc ? primaryDesc.allowPublicFallback : true;
    const backupServers = getBackupServers(primaryDesc);

    // Tier 1: Android host DNS bridge (honors VPN Fake-IP, Private DNS DoT, LAN router DNS, mDNS)
    if (descriptors.length > 0) {
      const bridgeRes = await resolveViaHostBridge(descriptors, hostname, norm.family);
      if (bridgeRes) {
        if (bridgeRes.ok) {
          cacheSet(hostname, norm.family, bridgeRes.records);
          return orderRecords(bridgeRes.records, norm.order);
        }
        if (!bridgeRes.transient) {
          throw makeDnsError(bridgeRes.code || 'ENOTFOUND', hostname, bridgeRes.message || undefined);
        }
        // Bridge reported transient failure (timeout / offline / carrier DNS blip): fall through
      }
    }

    // Tier 2: glibc native getaddrinfo (uses live-synced /etc/resolv.conf)
    let glibcErr = null;
    try {
      const nativeRecords = await callOrigLookupPromise(hostname, {
        ...(typeof rawOptions === 'object' && rawOptions ? rawOptions : {}),
        family: norm.family,
        all: true,
      });
      if (Array.isArray(nativeRecords) && nativeRecords.length > 0) {
        cacheSet(hostname, norm.family, nativeRecords);
        return orderRecords(nativeRecords, norm.order);
      }
    } catch (err) {
      glibcErr = err;
      if (!shouldFallbackFromGlibc(err)) {
        throw err;
      }
    }

    // Tier 3: Fast c-ares (/etc/resolv.conf -> backup public DNS on non-VPN transient failure)
    const caresRes = await resolveViaCaresChain(
      hostname,
      norm.family,
      allowPublicFallback,
      backupServers
    );
    if (caresRes.ok) {
      cacheSet(hostname, norm.family, caresRes.records);
      return orderRecords(caresRes.records, norm.order);
    }

    const finalCode = caresRes.code || (glibcErr && glibcErr.code) || 'EAI_AGAIN';
    const detail = caresRes.transient ? 'DNS servers unreachable or timed out' : undefined;
    throw makeDnsError(finalCode, hostname, detail);
  }

  function validateFamilyOption(options) {
    if (typeof options === 'number') {
      if (options !== 0 && options !== 4 && options !== 6) {
        return false;
      }
      return true;
    }
    if (options && typeof options === 'object' && options.family !== undefined) {
      return options.family === 0 || options.family === 4 || options.family === 6;
    }
    return true;
  }

  dns.lookup = function dshnLookup(hostname, options, callback) {
    let opts = options;
    let cb = callback;
    if (typeof opts === 'function') {
      cb = opts;
      opts = {};
    }
    if (
      typeof hostname !== 'string' ||
      !hostname ||
      net.isIP(hostname) ||
      !validateFamilyOption(opts)
    ) {
      return origLookup(hostname, opts, cb);
    }

    const norm = normalizeOptions(opts);
    const local = resolveLocal(hostname, norm.family, norm.order);
    if (local) {
      process.nextTick(() => {
        if (norm.all) cb(null, local);
        else cb(null, local[0].address, local[0].family);
      });
      return;
    }

    resolveHostname(hostname, opts, norm).then(
      (records) => {
        if (norm.all) return cb(null, records);
        return cb(null, records[0].address, records[0].family);
      },
      (err) => cb(err)
    );
  };

  dns.promises.lookup = async function dshnPromisesLookup(hostname, options) {
    if (
      typeof hostname !== 'string' ||
      !hostname ||
      net.isIP(hostname) ||
      !validateFamilyOption(options)
    ) {
      return origPromisesLookup(hostname, options);
    }
    const norm = normalizeOptions(options);
    const local = resolveLocal(hostname, norm.family, norm.order);
    if (local) {
      return norm.all ? local : { address: local[0].address, family: local[0].family };
    }
    const records = await resolveHostname(hostname, options, norm);
    return norm.all ? records : { address: records[0].address, family: records[0].family };
  };

  const internals = {
    isUsableDnsServerIp,
    resolveLocal,
    classifyCaresFailure,
    clearCache: () => {
      cache.clear();
      resolvMtimeMs = -1;
      hostsMtimeMs = -1;
      bridgeCacheMtimeKey = '';
      lastNetworkGenerationKey = '';
    },
  };
  globalThis.__DSHN_DNS_PRELOAD_INTERNALS__ = internals;
  module.exports = internals;
}
