"""메모 400개를 실제 앱에 넣고 한 건씩 기대 결과와 대조하는 대량 점검 (모의 AI 사용)"""
import json, re, glob, random, sqlite3, collections, calendar
exec(open('test/full.py').read().split('ONLY=[x for x')[0])
random.seed(7); KST=D.timezone(D.timedelta(hours=9)); BASE=D.datetime.now(KST)
trim=lambda s:s.strip(''.join(map(chr,range(33))))
def tok(s):
    def dd(m): return (BASE+D.timedelta(days=int(m[1]))).replace(hour=0,minute=0,second=0).strftime(m[2] or '%Y-%m-%d')
    s=re.sub(r'\{D([+-]\d+)(?::([^}]*))?\}',dd,s)
    return re.sub(r'\{N([+-]\d+)\}',lambda m:(BASE+D.timedelta(minutes=int(m[1]))).strftime('%Y-%m-%d %H:%M'),s)
def walk(o):
    if isinstance(o,str): return tok(o)
    if isinstance(o,list): return [walk(x) for x in o]
    if isinstance(o,dict): return {k:walk(v) for k,v in o.items()}
    return o
def load():
    F=[[dict(walk({k:v for k,v in json.loads(l).items() if k!='memo'}),memo=json.loads(l)['memo'],file=os.path.basename(p)[0]) for l in open(p) if l.strip()] for p in sorted(glob.glob('test/bulk/*.jsonl'))]
    out=[]
    for f in F:
        for r in f: r['memo']=r['memo'].replace('\r\n','\n')
    for i in range(max(map(len,F))): out+=[f[i] for f in F if i<len(f)]
    return out
def nxt(due,r):
    d=D.datetime.strptime(due,'%Y-%m-%d %H:%M' if len(due)>=16 else '%Y-%m-%d'); o=d; n=0; t0=D.datetime.now(KST).replace(tzinfo=None,hour=0,minute=0,second=0,microsecond=0)
    while 1:
        n+=1
        if r in('daily','weekly'): d=o+D.timedelta(days=n*(7 if r=='weekly' else 1))
        else:
            m=o.month-1+n*(12 if r=='yearly' else 1); y=o.year+m//12; m=m%12+1; d=o.replace(year=y,month=m,day=min(o.day,calendar.monthrange(y,m)[1]))
        if d>=t0: return d.strftime('%Y-%m-%d %H:%M' if len(due)>=16 else '%Y-%m-%d')
def dbpull():
    sh('rm -f /data/local/tmp/b.db*'); sh(f'sqlite3 {DB} ".timeout 8000" ".backup /data/local/tmp/b.db"'); sh('chmod 666 /data/local/tmp/b.db'); adb('pull','/data/local/tmp/b.db','b.db'); c=sqlite3.connect('b.db'); c.row_factory=sqlite3.Row; return c
def counts(): return dict(x.split('|') for x in sql('select status,count(*) from memo group by status').splitlines() if '|' in x)
def rpc(p,o): return json.loads(U.urlopen(U.Request('http://127.0.0.1:8099'+p,data=json.dumps(o,ensure_ascii=False).encode())).read())
q=lambda s:"'"+s.replace("'","''")+"'"
ROWS=load(); BY={}; MID={}; NOTE=[]
def insert(rows):
    s='.timeout 8000\nbegin;\n'; now=int(time.time()*1000); sh(f'mkdir -p /data/data/{P}/files/bulk'); os.makedirs('aud',exist_ok=True); au=0
    for r in rows:
        path='null'
        if r['kind']=='audio':
            open(f"aud/{r['id']}.aac",'wb').write(('BULK:'+r['id']+':').encode()+b'\0'*3000); path=q(f"/data/data/{P}/files/bulk/{r['id']}.aac"); au=1
        s+=f"insert into memo(path,created,duration,status,kind,transcript) values({path},{now-r.get('age_min',0)*60000},{5000 if au else 0},'pending',{q('text' if r['kind']=='text' else 'memo')},{q(r['memo']) if r['kind']=='text' else 'null'});\n"
    s+='commit;\n'; open('ins.sql','w').write(s); adb('push','ins.sql','/data/local/tmp/ins.sql')
    if au: adb('push','aud/.',f'/data/data/{P}/files/bulk/'); u=sh(f'stat -c %u /data/data/{P}').strip(); sh(f'chown -R {u}:{u} /data/data/{P}/files/bulk; restorecon -R /data/data/{P}/files'); S.run('rm -rf aud',shell=True)
    a=int(sql('select ifnull(max(id),0) from memo')); e=sh(f'sqlite3 {DB} < /data/local/tmp/ins.sql 2>&1'); b=int(sql('select max(id) from memo'))
    if b-a<len(rows): ok('메모 넣기',False,(a,b,len(rows),e))
    for r,i in zip(rows,range(b-len(rows)+1,b+1)): MID[r['id']]=i
def batches():
    cur=[]; seen=set()
    for r in ROWS:
        refs={(r['file'],a.get('ref')) for a in (r['ai'].get('actions') or []) if isinstance(a,dict) and a.get('ref')} if isinstance(r.get('ai'),dict) else set()
        if len(cur)>=40 or refs&seen: yield cur; cur=[]; seen=set()
        cur.append(r); seen|=refs
        if isinstance(r.get('ai'),dict) and isinstance(r['ai'].get('items'),list): seen|={(r['file'],i.get('text')) for i in r['ai']['items'] if isinstance(i,dict)}
        seen|={(r['file'],a.get('text')) for a in (r['ai'].get('actions') or []) if isinstance(a,dict) and a.get('text')} if isinstance(r.get('ai'),dict) else set()
    if cur: yield cur
def perf(tag):
    sh(f'am force-stop {P}'); adb('logcat','-c'); o=sh(f'am start -W -n {P}/.MainActivity'); t=re.search(r'TotalTime: (\d+)',o); time.sleep(4)
    sk=lambda:max([int(x) for x in re.findall(r'Skipped (\d+) frames',sh(f"logcat -d -s Choreographer:I"))] or [0]); a=sk(); adb('logcat','-c'); n=find('기록'); n and tapn(n); time.sleep(5); b=sk(); mem=re.search(r'TOTAL PSS:\s+(\d+)',sh(f'dumpsys meminfo {P}'))
    c=dict(tag=tag,memo=sql('select count(*) from memo'),open=sql('select count(*) from item where done=0'),start_ms=int(t[1]) if t else -1,home_stall_ms=a*17,hist_stall_ms=b*17,mem_mb=int(mem[1])//1024 if mem else -1); NOTE.append(c); print('성능',c,flush=True); tap('정리')
def run():
    "400개 넣고 정리하기"
    rpc('/load',ROWS); k=0; killed=0; T=time.time(); mark={100,200,300}
    for n,b in enumerate(batches()):
        insert(b); k+=len(b); app() if n else fresh()
        if n%9==4: time.sleep(1.2); sh(f'am force-stop {P}'); killed+=1; app()
        for w in range(60):
            c=counts(); left=int(c.get('pending',0))
            if not left: break
            if w%8==7: home(); app()
            time.sleep(1)
        else: ok(f'{k}개째까지 정리가 끝나요',False,c)
        for w in range(4):
            bad=sql("select count(*) from memo where status='error' and error not like '%읽지 못%' and error not like '%끝내지%' and error not like '%답을 주지%'")
            if bad=='0': break
            home(); app(); time.sleep(3)
        if n%6==0: print(' ',k,counts(),int(time.time()-T),'초',flush=True)
        for m in sorted(mark):
            if k>=m: mark.discard(m); perf(f'{m}개')
    for w in range(3): home(); app(); time.sleep(4)
    perf('전체'); ok('400개를 모두 넣었어요',k==len(ROWS),k); print('강제 종료',killed,'번',flush=True)
def compare():
    "한 건씩 대조"
    unseen=rpc('/unseen',{}); miss={(u['id'],u['ref']) for u in unseen}; NOTE.append(dict(unseen=len(miss)))
    ok('말로 완료·변경할 항목을 AI가 전부 볼 수 있어요',not miss,(len(miss),sorted(miss)[:5]))
    exp={}; idx={}; est={}
    for r in ROWS:
        L=exp.setdefault(r['id'],[]); est[r['id']]=(r.get('expect') or {}).get('status','done')
        src=(r['expect'].get('items') or []) if r.get('expect') else r['ai'].get('items',[])
        for i in src:
            x=dict(cat=i.get('category','기타'),text=trim(str(i.get('text',''))).lstrip('\ufeff'),due=i.get('due') or '',rep=(i.get('repeat') or '') if i.get('due') else '',done=0)
            if x['text'] and not any((y['cat'],y['text'],y['due'])==(x['cat'],x['text'],x['due']) for y in L): L.append(x); idx[(r['file'],x['text'])]=(x,L)
        if r.get('expect'): continue
        for a in r['ai'].get('actions',[]):
            if (r['id'],a['ref']) in miss or (r['file'],a['ref']) not in idx: continue
            x,l=idx[(r['file'],a['ref'])]
            if a['type']=='delete': l.remove(x)
            elif a['type']=='complete':
                x['done']=1
                if x['rep']: y=dict(x,done=0,due=nxt(x['due'],x['rep'])); l.append(y); idx[(r['file'],x['text'])]=(y,l)
            else:
                if a.get('due'): x['due']=a['due']
                if a.get('text'): x['text']=a['text']; idx[(r['file'],a['text'])]=(x,l)
    c=dbpull(); st=collections.defaultdict(list); em={}
    for r in ROWS:
        m=c.execute('select * from memo where id=?',(MID[r['id']],)).fetchone()
        if not m: st['메모가 사라짐'].append(r['id']); continue
        want=est[r['id']]; got=m['status']; blank=not trim(r['memo']) and r['kind']=='text'
        if blank: want='error'
        if got!=want: st['상태가 다름'].append((r['id'],r['type'],want,got,m['error'])); 
        if r['kind']=='text' and trim(m['transcript'] or '')!=trim(r['memo']): st['쓴 글이 바뀜'].append((r['id'],r['type']))
        if want=='error': continue
        key=lambda x:(x['cat'],x['text'],x['due'],x['rep'],x['done']); E=sorted(map(key,exp[r['id']])); G=sorted(((i['category'],i['text'],i['due'] or '',i['repeat'] or '',i['done']) for i in c.execute('select * from item where memo_id=?',(m['id'],))))
        if E!=G: st['항목이 다름'].append((r['id'],r['type'],[e for e in E if e not in G][:2],[g for g in G if g not in E][:2],len(E),len(G)))
    for n in('메모가 사라짐','상태가 다름','쓴 글이 바뀜','항목이 다름'): ok(f'{n}: 없음',not st[n],(len(st[n]),st[n][:3]))
    ev=sh("content query --uri content://com.android.calendar/events --projection _id:title:dtstart:deleted:eventStatus",120); live=set(); 
    for l in re.findall(r'Row: \d+ _id=(\d+), ',ev): live.add(int(l))
    it=c.execute("select id,text,due,event_id,done from item").fetchall(); ids=[i['event_id'] for i in it if i['event_id']]
    nol=[(i['text'][:30],i['due']) for i in it if i['due'] and not i['event_id'] and not i['done']]; ok('날짜 있는 항목은 모두 캘린더에',not nol,(len(nol),nol[:4])); ok('캘린더에 주인 없는 일정이 안 남아요',not(live-set(ids)),(len(live-set(ids)),len(live))); ok('한 일정을 두 항목이 안 나눠 가져요',len(ids)==len(set(ids)),len(ids)-len(set(ids))); ok('항목이 가리키는 일정이 실제로 있어요',not set(ids)-live,len(set(ids)-live))
    al=collections.Counter((kst(a['at']).strftime('%Y-%m-%d %H:%M'),a['label']) for a in alarms()); ea=collections.Counter()
    for r in ROWS:
        L=r['ai'].get('alarms') if isinstance(r.get('ai'),dict) else None
        if r.get('expect') or not trim(r['memo'] or 'x') : continue
        for a in (L or [])[:20]:
            if D.datetime.strptime(a['time'],'%Y-%m-%d %H:%M').replace(tzinfo=KST)>BASE+D.timedelta(hours=2): ea[(a['time'],trim(a.get('label','')))]+=1
    lost=ea-al; ok('말한 알람이 하나도 안 빠졌어요',not lost,(sum(lost.values()),'/',sum(ea.values()),list(lost)[:4])); n=len(alarms()); print('알람',n,'개',flush=True)
    nn=len(set(re.findall(r'Alarm\{(\w+)[^\n]*'+re.escape(P)+r'\}[^\n]*\n[^\n]*ALARM_RING',sh('dumpsys alarm')))); nn!=min(n,50) and open('shots/alarm.txt','w').write(json.dumps(alarms(),ensure_ascii=False)+'\n'+sh('dumpsys alarm')); ok('폰에 실제로 예약된 알람 수도 같아요',nn==min(n,50),(nn,n))
    json.dump(dict(diff=st,perf=NOTE,lost=[list(k) for k in lost]),open('shots/bulk.json','w'),ensure_ascii=False,indent=1)
def ui():
    "400개가 쌓인 채로 쓰기"
    fresh(); shot('b1_home'); t=time.time()
    for _ in range(25): sh('input swipe 540 1900 540 400 80')
    time.sleep(1); shot('b2_scrolled'); tap('기록'); time.sleep(3); shot('b3_hist')
    for _ in range(15): sh('input swipe 540 1900 540 400 80')
    time.sleep(1); shot('b4_hist_scrolled'); ok('기록 화면이 열려요',has('기록',3))
    for k in range(12):
        fresh() if k%4==0 else None; [sh('input swipe 540 1700 540 500 150') for _ in range(random.randint(0,5))]; time.sleep(.6); sh(f'input tap 500 {random.randint(900,1900)}'); time.sleep(1); shot(f'b5_open_{k}'); back()
        if not find('정리'): app()
    n=int(sql('select count(*) from memo')); write('T_items'); ok('400개가 있어도 새 메모를 바로 쓸 수 있어요',done()=='done' and int(sql('select count(*) from memo'))==n+1,(n,last("status||ifnull(error,'')")))
    c0=(sql('select count(*) from item'),len(alarms())); refd={(r['file'],a.get('ref')) for r in ROWS if isinstance(r.get('ai'),dict) and not r.get('expect') for a in r['ai'].get('actions') or []}
    good=[r for r in ROWS if r['kind']=='text' and isinstance(r.get('ai'),dict) and not r.get('expect') and trim(r['memo']) and not r['ai'].get('actions') and not any((r['file'],i.get('text')) in refd for i in r['ai'].get('items') or [])]
    live={int(x) for x in sql("select id from memo where status='done'").split()}; ids=[str(MID[r['id']]) for r in good if MID[r['id']] in live][20:50]; sql('update memo set status=\'pending\' where id in(%s)'%','.join(ids)); home(); app(); until(lambda:'pending' not in counts(),60); ok('이미 정리한 메모 30개를 다시 정리해도 늘거나 줄지 않아요',(sql('select count(*) from item'),len(alarms()))==c0,(c0,sql('select count(*) from item'),len(alarms())))
def random_play():
    "마구 누르기"
    sh('settings put system screen_off_timeout 1800000'); n=int(sql('select count(*) from memo')); adb('logcat','-c')
    for s in range(4):
        o=sh(f'monkey -p {P} -s {s+1} --throttle 40 --pct-syskeys 0 --pct-appswitch 3 --pct-anyevent 0 --ignore-security-exceptions 2500',400); ok(f'마구 누르기 {s+1}회차(2,500번)','// CRASH' not in o and 'ANR' not in o,re.findall(r'// (?:CRASH|Short Msg|Long Msg).*',o)[:4] or o[-200:]); app()
    shot('b6_after_monkey'); print('메모',n,'→',sql('select count(*) from memo')); 
for f in(setup,nokey,key,cal,run,compare,ui,random_play):
    sect(f)
    if f is cal: sh('input keyevent 4'); [sh(f'content delete --uri content://com.android.calendar/events --where "_id={i}"') for i in sql('select event_id from item where event_id>0').split()]; [sql('delete from '+x) for x in('item','memo')]
cr=adb('logcat','-d','-b','crash'); ok('점검 내내 앱이 꺼진 적 없음',P not in cr,cr[:1800]); anr=sh('logcat -d -b all | grep -iE "ANR in '+P+'|am_anr.*voicememo"'); ok('멈춤(ANR) 없음',not anr.strip(),anr[:400])
f=[r for r in R if not r[0]]; open('shots/result.txt','w').write('\n'.join(('PASS ' if a else 'FAIL ')+b+('' if a else ' | '+c.replace('\n',' ')) for a,b,c in R)+'\n'+'\n'.join(json.dumps(x,ensure_ascii=False) for x in NOTE)+f'\n합계 {len(R)}개 중 통과 {len(R)-len(f)}\n'+(cr if P in cr else ''))
