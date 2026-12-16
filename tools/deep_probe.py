import json, re, sys, time, urllib.request, urllib.parse, collections
from concurrent.futures import ThreadPoolExecutor, as_completed

UA='Mozilla/5.0 (Linux; Android 10; SM-G975F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36'
r=json.load(open(r'D:\Code\zhiboApk\tools\local_test_results.json',encoding='utf-8'))
good=[x for x in r if x['type'] in ('HLS','TS','FLV')]

# choose representative channels
want = ['CCTV1','CCTV2','CCTV3','CCTV4','CCTV5','CCTV5+','CCTV6','CCTV7','CCTV8','CCTV9','CCTV10','CCTV11','CCTV12','CCTV13','CCTV14','CCTV15','CCTV16','CCTV17',
        '浙江卫视','江苏卫视','湖南卫视','东方卫视','北京卫视','广东卫视','深圳卫视','山东卫视','安徽卫视','四川卫视','湖北卫视','河南卫视','河北卫视','江西卫视','内蒙古卫视','辽宁卫视','吉林卫视','黑龙江卫视','天津卫视','陕西卫视','云南卫视','贵州卫视','广西卫视','甘肃卫视','青海卫视','新疆卫视','宁夏卫视','西藏卫视','海南卫视','三沙卫视','大湾区卫视','东南卫视','山东教育卫视']
local = ['重庆新闻','广州电视台新闻频道','广州电视台综合频道','福建福州新闻','河北荆门新闻','湖北江夏新闻综合','湖南湘潭新闻综合','江苏句容新闻综合','黑龙江哈尔滨新闻','吉林东丰综合','广东体育','安徽灵璧综合','大丰新闻','亳州新闻','定西综合','福海汉语综合','甘肃古浪综合','广西南宁新闻综合','贵州正安综合','河南新野综合','哈尔滨新闻综合','湖南湘潭公共','江苏靖江新闻综合','江西分宜综合','辽宁朝阳新闻综合','内蒙古包头新闻综合','宁夏银川新闻综合','青海都兰综合','山东菏泽新闻综合','山西晋城新闻','陕西西安新闻','上海新闻综合','四川德阳新闻综合','天津新闻','云南文山综合','浙江苍南新闻综合','重庆璧山综合']

def norm(n): return re.sub(r'[\s\-_·•]','',n).lower()

def pick(target):
    nt=norm(target)
    # exact or contains; CCTV number exact
    cand=[x for x in good if norm(x['title'])==nt]
    if not cand:
        cand=[x for x in good if nt in norm(x['title'])]
    if target.startswith('CCTV'):
        key=target.replace('CCTV','').replace('-','').replace('+','p')
        def k(n):
            s=n.upper().replace('CCTV','').replace('-','').replace('+','p')
            m=re.match(r'(\d+p?)',s)
            return m.group(1) if m else ''
        cand=[x for x in good if k(x['title'])==key]
    cand.sort(key=lambda x:x['ms'])
    return cand[:3]

sel={}
for t in want+local:
    c=pick(t)
    if c: sel[t]=c
print('selected channels',len(sel),file=sys.stderr)

def fetch(url, timeout=10):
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
            return {'ok':False,'stage':'manifest','msg':f'no m3u8 ct={ct}'}
        # master playlist? find first non-comment URL
        lines=txt.splitlines()
        if '#EXT-X-STREAM-INF' in txt:
            nxt=None
            for i,l in enumerate(lines):
                if l.startswith('#EXT-X-STREAM-INF'):
                    for j in range(i+1,len(lines)):
                        if lines[j] and not lines[j].startswith('#'):
                            nxt=lines[j].strip(); break
                    if nxt: break
            if not nxt: return {'ok':False,'stage':'master','msg':'no variant'}
            vurl=urllib.parse.urljoin(final,nxt)
            final,ct,data,status=fetch(vurl)
            txt=data.decode('utf-8','ignore')
        # media playlist: find first segment
        seg=None
        for l in txt.splitlines():
            l=l.strip()
            if l and not l.startswith('#'):
                seg=l; break
        if not seg: return {'ok':False,'stage':'media','msg':'no segment'}
        surl=urllib.parse.urljoin(final,seg)
        sf,ct2,sdata,status2=fetch(surl)
        if len(sdata)==0: return {'ok':False,'stage':'segment','msg':'empty'}
        kind='TS' if sdata[0]==0x47 else ('FLV' if sdata[:3]==b'FLV' else 'OTHER')
        return {'ok':True,'stage':'segment','msg':f'seg {len(sdata)}B {kind} ct={ct2}','seg_type':kind,'seg_url':surl,'ms':e['ms']}
    except Exception as ex:
        return {'ok':False,'stage':'exception','msg':str(ex)[:120]}

out={}
tasks=[]
for t,entries in sel.items():
    for e in entries:
        tasks.append((t,e))
with ThreadPoolExecutor(max_workers=16) as ex:
    futs={ex.submit(deep,e):(t,e) for t,e in tasks}
    for f in as_completed(futs):
        t,e=futs[f]; res=f.result()
        out.setdefault(t,[]).append({**e,**res})

for t in want+local:
    if t not in out: continue
    rs=out[t]
    ok=[x for x in rs if x['ok']]
    print('='*8,t,f'({len(ok)}/{len(rs)} deep-OK)')
    for x in sorted(rs,key=lambda z:(0 if z['ok'] else 1, z.get('ms',99999))):
        print(f"  {'OK' if x['ok'] else 'FAIL'} | {x['file']} | {x['title']} | {x['url']} | {x['ms']}ms | {x['msg']}")
json.dump(out, open(r'D:\Code\zhiboApk\tools\deep_results.json','w',encoding='utf-8'), ensure_ascii=False, indent=1)
