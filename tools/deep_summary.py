import json
r=json.load(open(r'D:\Code\zhiboApk\tools\deep_results.json',encoding='utf-8'))
ok=sum(1 for v in r.values() for x in v if x['ok']); tot=sum(len(v) for v in r.values())
print('channels',len(r),'sources',tot,'deep-OK',ok)
