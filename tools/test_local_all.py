import os, re, json, time, urllib.request, sys, collections
from concurrent.futures import ThreadPoolExecutor, as_completed

BASE = r'D:\Code\zhiboApk\tools\sources'
UA = 'Mozilla/5.0 (Linux; Android 10; SM-G975F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36'

def parse(path, direct_only=False, group_filter=None):
    data = open(path, encoding='utf-8-sig', errors='replace').read().splitlines()
    cur = None
    out = []
    for line in data:
        line = line.strip()
        if line.startswith('#EXTINF'):
            m = re.search(r'group-title="([^"]*)"', line)
            group = m.group(1) if m else ''
            title = line.rsplit(',', 1)[-1].strip()
            cur = (group, title)
        elif line and not line.startswith('#'):
            if cur is None: continue
            url = line.strip()
            if direct_only and 'api2.52tb.xyz' in url:
                cur = None
                continue
            if group_filter and cur[0] not in group_filter:
                cur = None
                continue
            if url.startswith(('http://','https://')):
                out.append({'group':cur[0],'title':cur[1],'url':url,'file':os.path.basename(path)})
            cur = None
    return out

entries = []
entries += parse(os.path.join(BASE,'imdazui.m3u'), direct_only=True)
gset = {'上海频道','浙江频道','海南频道','湖南频道','北京频道','广东频道','教育频道','其他频道','超清频道'}
entries += [e for e in parse(os.path.join(BASE,'bigbiggrandg.m3u'), group_filter=gset) if not e['url'].startswith('http://[')]
entries += parse(os.path.join(BASE,'guovin_gd.txt'))
# dedupe by url
seen=set(); ded=[]
for e in entries:
    if e['url'] in seen: continue
    seen.add(e['url']); ded.append(e)
entries=ded
print('entries to test', len(entries), file=sys.stderr)

def probe(e):
    url=e['url']
    headers={'User-Agent':UA,'Accept':'*/*'}
    req=urllib.request.Request(url, headers=headers)
    t0=time.time()
    try:
        r=urllib.request.urlopen(req, timeout=8)
        ct=r.headers.get('Content-Type','')
        data=r.read(512)
        r.close()
        if data[:3]==b'\xef\xbb\xbf': data=data[3:]
        head=data[:400].decode('utf-8','ignore')
        typ='UNKNOWN'
        if '#EXTM3U' in head: typ='HLS'
        elif data[:3]==b'FLV': typ='FLV'
        elif data[:1]==b'\x47': typ='TS'
        elif 'html' in ct.lower() or '<html' in head.lower(): typ='HTML'
        return {'type':typ,'ms':int((time.time()-t0)*1000),'msg':f'{r.status} {ct}'[:100]}
    except Exception as ex:
        return {'type':'ERR','ms':int((time.time()-t0)*1000),'msg':str(ex)[:100]}

results=[]
with ThreadPoolExecutor(max_workers=32) as ex:
    futs={ex.submit(probe,e):e for e in entries}
    done=0
    for f in as_completed(futs):
        e=futs[f]; r=f.result(); done+=1
        e=dict(e); e.update(r); results.append(e)
        if done % 100 == 0: print('done',done,file=sys.stderr)

good=[r for r in results if r['type'] in ('HLS','TS','FLV')]
print('TOTAL',len(results),'GOOD',len(good),'HLS',sum(1 for r in good if r['type']=='HLS'))
byprov=collections.Counter()
for r in good:
    t=r['title']
    m=re.match(r'^([\u4e00-\u9fa5]{2,8}?)(?=[\s\u4e00-\u9fa5])', t)
    prov=m.group(1) if m else t[:4]
    byprov[prov]+=1
print('top prefixes', byprov.most_common(40))
print('--- sample working (first 80) ---')
for r in good[:80]:
    print(f"{r['file']} | {r['group']} | {r['title']} | {r['url']} | {r['ms']}ms")
json.dump(results, open(r'D:\Code\zhiboApk\tools\local_test_results.json','w',encoding='utf-8'), ensure_ascii=False, indent=1)
