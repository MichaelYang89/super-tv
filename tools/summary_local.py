import json,re,collections
r=json.load(open(r'D:\Code\zhiboApk\tools\local_test_results.json',encoding='utf-8'))
good=[x for x in r if x['type'] in ('HLS','TS','FLV')]
print('good',len(good))
names=collections.Counter(x['title'] for x in good)
print('unique titles',len(names))
print('satellites:', [n for n in names if n.endswith('卫视')][:80])
print('CCTV:', [n for n in names if 'CCTV' in n][:60])
print('province-ish samples:', [n for n in names if any(k in n for k in ['新闻','综合','公共','生活','都市','体育','影视','科教','经济'])][:120])
