import json, re, sys, time, urllib.request, urllib.parse
from concurrent.futures import ThreadPoolExecutor, as_completed

UA='Mozilla/5.0 (Linux; Android 10; SM-G975F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36'
r=json.load(open(r'D:\Code\zhiboApk\tools\local_test_results.json',encoding='utf-8'))
good=[x for x in r if x['type'] in ('HLS','TS','FLV')]
prev=json.load(open(r'D:\Code\zhiboApk\tools\deep_results.json',encoding='utf-8'))
done={x['url'] for v in prev.values() for x in v}
todo=[x for x in good if x['url'] not in done]
print('good',len(good),'already tested',len(done),'todo',len(todo),file=sys.stderr)

def fetch(url, timeout=8):
    req=urllib.request.Request(url, headers={'User-Agent':UA,'Accept':'*/*'})
    r=urllib.request.urlopen(req,timeout=timeout)
    data=r.read(65536)
    return r.geturl(), r.headers.get('Content-Type',''), data, r.status

def deep(e):
    url=e['url']
    try:
        final, ct, data, status = fetch(url)
        txt=data.decode('utf-8','ignore')
        if '#EXTM3U' not in txt:
            return {'ok':False,'msg':f'no m3u8 ct={ct}'}
        lines=txt.splitlines()
        if '#EXT-X-STREAM-INF' in txt:
            nxt=None
            for i,l in enumerate(lines):
                if l.startswith('#EXT-X-STREAM-INF'):
                    for j in range(i+1,len(lines)):
                        if lines[j] and not lines[j].startswith('#'):
                            nxt=lines[j].strip(); break
                    if nxt: break
            if not nxt: return {'ok':False,'msg':'no variant'}
            final,ct,data,status=fetch(urllib.parse.urljoin(final,nxt))
            txt=data.decode('utf-8','ignore')
        seg=None
        for l in txt.splitlines():
            l=l.strip()
            if l and not l.startswith('#'):
                seg=l; break
        if not seg: return {'ok':False,'msg':'no segment'}
        sf,ct2,sdata,status2=fetch(urllib.parse.urljoin(final,seg))
        if len(sdata)==0: return {'ok':False,'msg':'empty'}
        kind='TS' if sdata[0]==0x47 else ('FLV' if sdata[:3]==b'FLV' else 'OTHER')
        return {'ok':True,'msg':f'seg {len(sdata)}B {kind}'}
    except Exception as ex:
        return {'ok':False,'msg':str(ex)[:120]}

out=[]
with ThreadPoolExecutor(max_workers=32) as ex:
    futs={ex.submit(deep,e):e for e in todo}
    n=0
    for f in as_completed(futs):
        e=dict(futs[f]); e.update(f.result()); out.append(e); n+=1
        if n%100==0: print('done',n,file=sys.stderr)

merged=dict(prev)
for e in out:
    merged.setdefault('__all__',[]).append(e)

# combine into one flat structure keyed by title
flat=[]
for v in prev.values(): flat += v
flat += out
json.dump(flat, open(r'D:\Code\zhiboApk\tools\deep_results_all.json','w',encoding='utf-8'), ensure_ascii=False, indent=1)
print('new done',len(out),'new ok',sum(1 for x in out if x['ok']),'total sources',len(flat),'total ok',sum(1 for x in flat if x['ok']),file=sys.stderr)
