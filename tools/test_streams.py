import os, re, json, time, urllib.request, urllib.error, ssl, sys
from concurrent.futures import ThreadPoolExecutor, as_completed
from urllib.parse import urlparse

BASE = r'D:\Code\zhiboApk\tools\sources'
LISTS = ['ccsh_full.m3u','ccsh_lite.m3u','bigbiggrandg.m3u','guovin_gd.txt','imdazui.m3u','iptvorg_cn.m3u','kimentanm.m3u','mytvandroid.m3u']
UA = 'Mozilla/5.0 (Linux; Android 10; SM-G975F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36'

TARGETS = [
    'CCTV-1','CCTV-2','CCTV-5','CCTV-5+','CCTV-6','CCTV-7','CCTV-8','CCTV-9','CCTV-10','CCTV-11',
    'CCTV-12','CCTV-13','CCTV-14','CCTV-15','CCTV-16','CCTV-17',
    '浙江卫视','江苏卫视','湖南卫视','东方卫视','北京卫视','广东卫视','深圳卫视','山东卫视','安徽卫视',
    '四川卫视','湖北卫视','河南卫视','河北卫视','江西卫视','福建东南卫视','内蒙古卫视','辽宁卫视','吉林卫视',
    '上海新闻综合','广东珠江','广州综合','广州新闻','苏州新闻综合','南京新闻综合','杭州综合','深圳都市',
    '山东生活','浙江民生休闲','湖北新闻','河南新闻','重庆新闻','成都新闻综合','武汉新闻综合'
]

def norm(s):
    s = s.strip()
    s = re.sub(r'\([^)]*\)|（[^）]*）|\[[^\]]*\]|【[^】]*】', '', s)
    s = s.replace('CCTV-', 'CCTV').replace('cctv-', 'cctv')
    s = re.sub(r'(1080p|720p|576p|540p|480p|360p|2160p|4K|8K|高清|超清|标清|HD|SD)', '', s, flags=re.I)
    s = re.sub(r'[\s\-_·•]+', '', s)
    return s.lower()

entries = []
for fn in LISTS:
    p = os.path.join(BASE, fn)
    if not os.path.exists(p): continue
    data = open(p, encoding='utf-8-sig', errors='replace').read().splitlines()
    cur = None
    pending = {}
    for line in data:
        line = line.strip()
        if not line: continue
        if line.startswith('#EXTINF'):
            m = re.search(r'group-title="([^"]*)"', line)
            group = m.group(1) if m else ''
            title = line.rsplit(',', 1)[-1].strip()
            ref = re.search(r'http-referrer="([^"]*)"', line)
            pending = {}
            if ref: pending['Referer'] = ref.group(1)
            cur = (group, title, dict(pending))
        elif line.startswith('#EXTVLCOPT:'):
            opt = line[len('#EXTVLCOPT:'):]
            if opt.lower().startswith('http-referrer='): pending['Referer'] = opt.split('=',1)[1]
            elif opt.lower().startswith('http-user-agent='): pending['User-Agent'] = opt.split('=',1)[1]
        elif line.startswith('#'):
            continue
        else:
            if cur is not None:
                url = line
                headers = {}
                if '|' in url:
                    url, opts = url.split('|', 1)
                    for part in opts.split('&'):
                        if '=' in part:
                            k, v = part.split('=', 1)
                            kl = k.lower()
                            if kl in ('user-agent','ua'): headers['User-Agent'] = v
                            elif kl in ('referer','referrer'): headers['Referer'] = v
                headers.update({k:v for k,v in pending.items() if k not in headers})
                entries.append({'list':fn,'group':cur[0],'title':cur[1],'url':url.strip(),'headers':headers})
                cur = None
                pending = {}

# dedupe by url
seen = set(); dedup = []
for e in entries:
    if e['url'] in seen: continue
    seen.add(e['url']); dedup.append(e)
entries = dedup

print('total entries', len(entries), file=sys.stderr)
# group matching entries per target, limit per target
selected = {}
for t in TARGETS:
    nt = norm(t)
    cand = []
    for e in entries:
        n = norm(e['title'])
        if not n: continue
        ok = n == nt
        if not ok and t.startswith('CCTV'): ok = n.startswith(nt)
        if not ok and not t.startswith('CCTV'):
            ok = n.startswith(nt) or nt in n
        if ok:
            cand.append(e)
    # prioritize list order, and prefer http(s)/m3u8-ish
    order = {fn:i for i,fn in enumerate(LISTS)}
    cand.sort(key=lambda e: (order.get(e['list'],99), 0 if e['url'].startswith('https://') else 1))
    # limit to 6 candidates per target
    selected[t] = cand[:6]

def probe(e):
    url = e['url']
    if not re.match(r'^https?://', url):
        return ('SKIP', 0, 'non-http')
    headers = {'User-Agent': e['headers'].get('User-Agent', UA), 'Accept':'*/*'}
    if e['headers'].get('Referer'): headers['Referer'] = e['headers']['Referer']
    req = urllib.request.Request(url, headers=headers)
    t0 = time.time()
    try:
        # do not verify certificates? keep strict first
        r = urllib.request.urlopen(req, timeout=10)
        ct = r.headers.get('Content-Type','')
        data = r.read(1024)
        r.close()
        elapsed = time.time()-t0
        if data[:3] == b'\xef\xbb\xbf': data = data[3:]
        head = data[:600].decode('utf-8','ignore')
        typ = 'UNKNOWN'
        if '#EXTM3U' in head or '#EXTINF' in head:
            typ='HLS'
        elif data[:3] == b'FLV':
            typ='FLV'
        elif data and data[0] == 0x47:
            typ='TS'
        elif 'html' in ct.lower() or '<html' in head.lower():
            typ='HTML'
        return (typ, int(elapsed*1000), f'{r.status} {ct}'.strip())
    except Exception as ex:
        return ('ERR', int((time.time()-t0)*1000), str(ex)[:120])

if __name__ == '__main__':
    import threading
    results = {}
    # Flatten selected, limit total
    tasks = []
    for t, cand in selected.items():
        for e in cand:
            tasks.append((t, e))
    print('testing', len(tasks), 'urls', file=sys.stderr)
    with ThreadPoolExecutor(max_workers=16) as ex:
        fut = {ex.submit(probe, e): (t,e) for t,e in tasks}
        for f in as_completed(fut):
            t,e = fut[f]
            typ, ms, msg = f.result()
            results.setdefault(t, []).append({'list':e['list'],'group':e['group'],'title':e['title'],'url':e['url'],'headers':e['headers'],'type':typ,'ms':ms,'msg':msg})
    # print ordered
    for t in TARGETS:
        rs = results.get(t, [])
        good = [r for r in rs if r['type'] in ('HLS','TS','FLV')]
        print('='*10, t, f'({len(good)}/{len(rs)} usable)')
        for r in sorted(rs, key=lambda x: (0 if x['type'] in ('HLS','TS','FLV') else 1, x['ms'])):
            print(f"  [{r['type']}] {r['list']} | {r['group']} | {r['title']} | {r['url']} | {r['ms']}ms | {r['msg']}")
    json.dump(results, open(r'D:\Code\zhiboApk\tools\stream_test_results.json','w',encoding='utf-8'), ensure_ascii=False, indent=1)
