import json, re, sys, time, urllib.request, urllib.parse
from concurrent.futures import ThreadPoolExecutor, as_completed

UA='Mozilla/5.0 (Linux; Android 10; SM-G975F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36'
path=r'D:\Code\zhiboApk\tools\sources\ccsh_full.m3u'
data=open(path,encoding='utf-8-sig',errors='replace').read().splitlines()
cur=None; entries=[]
for line in data:
    line=line.strip()
    if line.startswith('#EXTINF'):
        m=re.search(r'group-title="([^"]*)"',line)
        g=m.group(1) if m else ''
        t=line.rsplit(',',1)[-1].strip()
        cur=(g,t)
    elif line.startswith('#') or not line:
        continue
    else:
        if cur and cur[0] in ('央视频道','卫视频道') and line.startswith(('http://','https://')):
            entries.append({'group':cur[0],'title':cur[1],'url':line,'file':'ccsh_full.m3u'})
        cur=None
# dedupe
seen=set(); todo=[]
for e in entries:
    if e['url'] in seen: continue
    seen.add(e['url']); todo.append(e)
print('entries',len(entries),'unique',len(todo),file=sys.stderr)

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
        if '#EXTM3U' not in txt: return {'ok':False,'msg':f'no m3u8 ct={ct}'}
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
            final,ct,data,status=fetch(urllib.parse.urljoin(final,nxt)); txt=data.decode('utf-8','ignore')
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
        if n%200==0: print('done',n,file=sys.stderr)
json.dump(out, open(r'D:\Code\zhiboApk\tools\deep_ccsh_results.json','w',encoding='utf-8'), ensure_ascii=False, indent=1)
print('done',len(out),'ok',sum(1 for x in out if x['ok']),file=sys.stderr)
