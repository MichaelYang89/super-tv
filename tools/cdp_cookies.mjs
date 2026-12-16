const version = await fetch('http://127.0.0.1:9222/json/version').then(r => r.json());
const ws = new WebSocket(version.webSocketDebuggerUrl);
let seq = 0; const pending = new Map();
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
ws.onmessage = e => { const m = JSON.parse(e.data); if (m.id && pending.has(m.id)) { const p = pending.get(m.id); pending.delete(m.id); m.error ? p.reject(new Error(JSON.stringify(m.error))) : p.resolve(m.result); } };
function send(method, params = {}) { return new Promise((resolve, reject) => { const id = ++seq; pending.set(id, { resolve, reject }); ws.send(JSON.stringify({ id, method, params })); }); }
const r = await send('Storage.getCookies', {});
for (const c of r.cookies.filter(c => c.domain.includes('topy') || c.domain.includes('cloudflare'))) {
  console.log(`${c.domain}\t${c.name}\tlen=${c.value.length}\tvalue=${c.value.slice(0, 120)}${c.value.length > 120 ? '...' : ''}\thttpOnly=${c.httpOnly}\tsession=${c.session}`);
}
ws.close(); process.exit(0);
