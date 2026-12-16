import json, collections, re
r=json.load(open(r'D:\Code\zhiboApk\tools\deep_results_all.json',encoding='utf-8'))
print(type(r), len(r))
print('keys sample', list(r[0].keys()))
ok=[x for x in r if x.get('ok')]
print('ok',len(ok),'unique titles',len({x['title'] for x in ok}))
print('groups', collections.Counter(x.get('group','') for x in ok).most_common(10))
print('names containing 购物', [x['title'] for x in ok if '购物' in x['title']][:20])
