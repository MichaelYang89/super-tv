// Minimal CDP driver using Node 24 built-in WebSocket.
// Usage: node cdp_probe.mjs <url> [waitSeconds]
const url = process.argv[2] || 'https://topy.tv/GhgblizVioqCCOcf?lang=zh';
const waitSec = Number(process.argv[3] || 15);

const version = await fetch('http://127.0.0.1:9222/json/version').then(r => r.json());
const ws = new WebSocket(version.webSocketDebuggerUrl);
let seq = 0;
const pending = new Map();
const events = [];
await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = reject; });
ws.onmessage = (e) => {
  const m = JSON.parse(e.data);
  if (m.id && pending.has(m.id)) {
    const { resolve, reject } = pending.get(m.id);
    pending.delete(m.id);
    m.error ? reject(new Error(JSON.stringify(m.error))) : resolve(m.result);
  } else if (m.method) {
    events.push(m);
  }
};
function send(method, params = {}, sessionId) {
  return new Promise((resolve, reject) => {
    const id = ++seq;
    pending.set(id, { resolve, reject });
    ws.send(JSON.stringify({ id, method, params, ...(sessionId ? { sessionId } : {}) }));
  });
}
const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
await send('Runtime.enable', {}, sessionId);
await send('Page.enable', {}, sessionId);
await send('Network.enable', {}, sessionId);
await send('Page.navigate', { url }, sessionId);
await new Promise(r => setTimeout(r, waitSec * 1000));

async function evalJs(expression, awaitPromise = false) {
  const r = await send('Runtime.evaluate', { expression, awaitPromise, returnByValue: true }, sessionId);
  if (r.exceptionDetails) return { error: r.exceptionDetails.text + ' ' + (r.exceptionDetails.exception?.description || '') };
  return r.result.value;
}
console.log('TITLE:', await evalJs('document.title'));
console.log('LOCATION:', await evalJs('location.href'));
console.log('HTML LEN:', await evalJs('document.documentElement.outerHTML.length'));
console.log('CHALLENGE:', await evalJs('JSON.stringify({challengeHidden: document.querySelector("#securityChallenge")?.hidden, turnstile: !!window.turnstile, iframes: document.querySelectorAll("iframe").length, bodyText: document.body?.innerText?.slice(0,300)})'));
console.log('COOKIES:', await evalJs('document.cookie'));
console.log('API PROBE:');
console.log(await evalJs(`(async()=>{
  const uid='GhgblizVioqCCOcf';
  try{
    const cap=await fetch('/api/channels/by-uid/'+uid+'/capability',{headers:{Accept:'application/json'}}).then(r=>r.json());
    const r=await fetch('/api/channels/by-uid/'+uid+'/play',{headers:{Accept:'application/json','X-Topy-Playback-Capability':cap.playback_capability}});
    const t=await r.text();
    return r.status+' '+t.slice(0,500);
  }catch(e){ return 'ERR '+e; }
})()`, true));
const nets = events.filter(e => e.method === 'Network.responseReceived' && /api\/|challenges\.cloudflare|turnstile/.test(e.params.response.url));
console.log('NETWORK:', nets.map(e => e.params.response.status + ' ' + e.params.response.url).join('\n'));
if (events.some(e => e.method === 'Runtime.exceptionThrown')) {
  console.log('EXCEPTIONS:', events.filter(e => e.method === 'Runtime.exceptionThrown').map(e => e.params.exceptionDetails.text + ' ' + (e.params.exceptionDetails.exception?.description||'')).slice(0,10).join('\n'));
}
// Keep target open for manual inspection? Close it.
await send('Target.closeTarget', { targetId });
ws.close();
process.exit(0);
