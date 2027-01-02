"""모의 제미나이 서버: 메모 속 암호(T_...)에 따라 정해진 답을 줘요. 실제 AI 품질은 확인하지 않아요."""
import json, re, http.server, datetime as D
import base64, random, time
QUEUE=[]; LOG=[]; BULK={}; UNSEEN=[]; FAILED=set()
KST=D.timezone(D.timedelta(hours=9))
def now(): return D.datetime.now(KST)
def answer(tok, prompt, pics=0):
    n=now(); d=lambda k:(n+D.timedelta(days=k)).strftime('%Y-%m-%d')
    ids={m[2].strip():int(m[1]) for m in re.finditer(r'^(\d+) \| [^|]+ \| ([^|]+) \|',prompt,re.M)}
    r=dict(transcript='',title='',summary='',items=[],actions=[],alarms=[])
    I=lambda c,t,**k:r['items'].append(dict(category=c,text=t,**k))
    if tok=='T_items':
        I('다이소','건전지 AA 4개'); I('다이소','수세미'); I('송금','엄마 5만원 보내기',amount='50,000원',person='엄마')
        I('할 일','정형외과 예약',due=d(1)+' 15:00',place='정형외과'); I('할 일','분리수거',due=d(0),repeat='weekly'); I('쿠팡','휴지')
    elif tok=='T_alarm':
        r['alarms']=[dict(time=(n+D.timedelta(hours=2)).strftime('%Y-%m-%d %H:%M'),label='약 먹기'),dict(time=d(-1)+' 08:00',label='지난 알람')]
    elif tok=='T_actions':
        for t,i in ids.items():
            if t=='건전지 AA 4개': r['actions'].append(dict(type='complete',item_id=i))
            if t=='정형외과 예약': r['actions'].append(dict(type='update',item_id=i,due=d(3)+' 10:00',text=''))
            if t=='휴지': r['actions'].append(dict(type='delete',item_id=i))
    elif tok=='T_newcat': I('Emart','우유')
    elif tok=='T_badcat': I('없는분류','이상한 것')
    elif pics: I('송금','도시가스 요금',amount='32,410원',due=d(9))
    elif tok=='T_send': r['sends']=[dict(to=1,kind='alarm',text='약 드세요',time=(n+D.timedelta(hours=3)).strftime('%Y-%m-%d %H:%M')),dict(to=1,kind='todo',text='우유 사 오기',time='')]
    elif tok=='T_empty': pass
    elif tok=='T_voice': I('할 일','음성으로 말한 일')
    elif tok=='T_retry': I('할 일','다시 시도 성공')
    elif tok=='T_model': I('할 일','다른 모델 성공')
    elif tok=='T_many':
        for k in range(30): I('다이소','물건 %02d'%k)
    return r
class H(http.server.BaseHTTPRequestHandler):
    def log_message(s,*a): pass
    def out(s,c,o):
        b=json.dumps(o,ensure_ascii=False).encode(); s.send_response(c); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
    def do_GET(s): s.out(200,LOG)
    def do_POST(s):
        raw=s.rfile.read(int(s.headers.get('Content-Length',0)))
        if s.path.startswith('/queue/'): QUEUE.append(s.path[7:]); return s.out(200,{})
        if s.path=='/load':
            for r in json.loads(raw): BULK['id:'+r['id'] if r['kind']=='audio' else r['memo'].strip(''.join(map(chr,range(33))))]=r
            return s.out(200,{})
        if s.path=='/unseen': return s.out(200,UNSEEN)
        b=json.loads(raw); parts=b['contents'][0]['parts']; prompt=parts[0]['text']; audio=0
        if 'inline_data' in parts[1]:
            audio=len(parts[1]['inline_data']['data']); tok='T_voice'
        else: tok=(re.findall(r'T_\w+',parts[1]['text']) or ['T_empty'])[0]
        row=None
        if BULK:
            if audio: row=BULK.get('id:'+base64.b64decode(parts[1]['inline_data']['data'])[:40].decode('latin1').split(':')[1]) if b'BULK:' in base64.b64decode(parts[1]['inline_data']['data'])[:8] else None
            else: row=BULK.get(parts[1]['text'].split('[메모 내용]\n',1)[1])
        model=s.path.split('/')[-1].split(':')[0]
        LOG.append(dict(tok=tok,model=model,key=s.headers.get('x-goog-api-key'),audio=audio,pics=sum('inline_data' in q for q in parts[2:]),friends='연결된 사람' in prompt,cats=re.findall(r'^- (.+)$',prompt.split('공통 규칙')[0],re.M)))
        err=lambda c,m:s.out(c,{'error':{'message':m}})
        if row:
            time.sleep(random.uniform(.05,.4))
            if row['id'] not in FAILED and random.random()<.03: FAILED.add(row['id']); return err(500,'internal')
            txt=row.get('raw')
            if txt is None:
                o=json.loads(json.dumps(row['ai'],ensure_ascii=False))
                if not row.get('expect'):
                    ids={m[2]:int(m[1]) for m in re.finditer(r'^(\d+) \| [^|\n]+ \| (.+) \| [^|\n]+$',prompt,re.M)}; acts=[]
                    for a in o.get('actions',[]):
                        if a['ref'] in ids: acts.append(dict(type=a['type'],item_id=ids[a['ref']],due=a.get('due',''),text=a.get('text','')))
                        else: UNSEEN.append(dict(id=row['id'],ref=a['ref']))
                    o['actions']=acts
                txt=json.dumps(o,ensure_ascii=False)
            return s.out(200,{'candidates':[{'content':{'parts':[{'text':txt}]}}]})
        if QUEUE:
            q=QUEUE.pop(0)
            if q=='500': return err(500,'internal')
            if q=='429': return err(429,'quota')
            if q=='403': return err(403,'API key not valid')
            if q=='garbage': return s.out(200,{'candidates':[{'content':{'parts':[{'text':'이건 JSON이 아님'}]}}]})
            if q=='empty': return s.out(200,{'candidates':[]})
        if tok=='T_model' and model=='gemini-flash-lite-latest': return err(404,'model not found')
        s.out(200,{'candidates':[{'content':{'parts':[{'text':json.dumps(answer(tok,prompt,LOG[-1]['pics']),ensure_ascii=False)}]}}]})
http.server.ThreadingHTTPServer(('0.0.0.0',8099),H).serve_forever()
