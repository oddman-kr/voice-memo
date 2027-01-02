"""PC 연동·첨부·사람 연결 점검. 가상 폰은 실제 서버에 붙고, 이 스크립트가 PC와 상대 폰 노릇을 해요. 끝나면 서버에서 지워요."""
import sys,random,io,uuid,base64,subprocess
sys.path.insert(0,'test')
exec(open('test/full.py').read().split('ONLY=[x for x')[0])
from server_test import call as _call
def call(*a,**k):
    for n in range(4):
        try: return _call(*a,**k)
        except Exception as e: print('  · 서버 다시',e); time.sleep(3)
    return 0,{}
u=lambda:str(uuid.uuid4()); W={}; day=lambda n:(D.datetime.now(D.timezone(D.timedelta(hours=9)))+D.timedelta(n)).strftime('%Y-%m-%d')
class PC:
    def __init__(s,t): s.t=t; s.r={}; s.q=0; s.posts={}; s.pq=0
    def pull(s,push=()):
        push=list(push)
        while 1:
            c,r=call(s.t,'sync',since=s.q,psince=s.pq,push=push); push=[]
            if c!=200: print('  · sync',c,r); return s
            for x in r['recs']: s.r[x['id']]=x
            for p in r['posts']: s.posts[p['id']]=p
            s.q=r['seq']; s.pq=r['pseq']; s.friends=r['friends']
            if not r['more']: return s
    def all(s,t): return {k:v['data'] for k,v in s.r.items() if v['type']==t and not v.get('del')}
    def item(s,text): s.pull(); return [(k,v) for k,v in s.all('item').items() if v.get('text')==text]
    def put(s,id,type,**p): s.pull([{'id':id,'type':type,'patch':p}])
    def rm(s,id,type): s.pull([{'id':id,'type':type,'del':True}])
def new(text,**k): return dict(memo=None,category='할 일',text=text,due=None,amount=None,person=None,done=False,created=int(time.time()*1000),repeat=None,place=None,note=None)|k
def setrow(t):
    tap('설정',wait=3); return tap(t,scroll=8)
def upg():
    "쓰던 버전 위에 덮어 깔기"
    global setup
    U.urlretrieve('https://github.com/oddman-kr/voice-memo/releases/download/app-v44/voicememo-v1.0.44.apk','old.apk'); adb('root'); time.sleep(3); adb('wait-for-device'); sh('settings put secure show_ime_with_hard_keyboard 0'); print(adb('install','-g','old.apk',t=180)); until(lambda:(app(),has('설정',3))[1],150)
    write('T_before'); time.sleep(3); n=sql('select count(*) from memo'); v=sql('pragma user_version'); sql("insert into item(memo_id,category,text,created) values(1,'다이소','옛 항목',1)"); print(adb('install','-r','-g','mock.apk',t=180)); print(S.run(['adb','install','-r','-g','mock.apk'],capture_output=True).stderr[:300]); app(); ok('메모가 그대로, 저장소가 새 모양으로',n=='1' and sql('select count(*) from memo')=='1' and int(sql('pragma user_version'))>int(v) and sql("select text from item")=='옛 항목',(n,v,sql('pragma user_version'))); ok('옛 항목이 보여요',has('옛 항목',5)); sh(f'pm clear {P}')

def solo():
    "사람만 연결하면 메모는 안 올라감"
    ok('사람 먼저 켜기',setrow('함께하는 사람')); shot('l0_people'); ok('무엇이 저장되는지',has('켜면 내 이름과*')); tap('동의하고 켜기',scroll=3); ok('켜짐',until(lambda:has('초대하기'),20)); time.sleep(6); t=re.search(r'name="token">([^<]+)',pref('sync'))[1]; r=call(t,'sync')[1]; ok('서버에 메모가 하나도 없음',r['recs']==[],r['recs'][:2]); back()

def pair():
    "PC에서 보기"
    global pc
    ok('설정에 PC에서 보기',setrow('PC에서 보기')); shot('l1_consent'); ok('무엇이 저장되는지 먼저 알려줘요',has('켜면 이 폰의*')); tap('동의하고 켜기',scroll=3)
    def code():
        m=[n['d'] for n in nodes() if re.fullmatch(r'\d{8}',n['d'])]; return m and m[0]
    c=until(code,40); ok('연결 숫자가 보여요',c); shot('l2_code')
    s,r=call(None,'pair_claim',code=c,label='크롬 · 윈도우'); ok('숫자로 PC 연결',s==200,r); pc=PC(r['token']); W['acct']=r
    ok('폰 창에 연결된 PC가 나와요',until(lambda:has('크롬 · 윈도우') or sh('input swipe 540 1700 540 1100 300') and 0,25)); shot('l3_linked'); back()
    pc.pull(); n=int(sql('select count(*) from item')); ok('있던 항목이 모두 올라옴',len(pc.all('item'))==n,(len(pc.all('item')),n)); ok('메모·분류도',len(pc.all('memo'))==int(sql('select count(*) from memo')) and len(list(pc.all('cats').values())[0]['list'])==5)

def two():
    "PC와 폰이 서로 고치기"
    app(); i=u(); pc.put(i,'item',**new('PC에서 쓴 일',due=day(1)+' 15:00',note='둘째 줄\n셋째 줄')); ok('PC에서 적으면 폰에',until(lambda:sql("select due||'|'||note from item where text='PC에서 쓴 일'"),30)==day(1)+' 15:00|둘째 줄\n셋째 줄',sql("select due,note from item where text='PC에서 쓴 일'")); ok('화면에도 저절로',until(lambda:has('PC에서 쓴 일') or sh('input swipe 540 1700 540 1200 300') and 0,15)); shot('l4_from_pc')
    pc.put(i,'item',text='PC에서 고친 일',amount='12,000원',category='쿠팡'); ok('제목·금액·분류 고치기',until(lambda:sql("select category||amount from item where text='PC에서 고친 일'"),30)=='쿠팡12,000원')
    pc.put(i,'item',due=None); ok('날짜 지우기',until(lambda:sql("select due is null from item where text='PC에서 고친 일'")=='1',30))
    pc.put(i,'item',done=True); ok('PC에서 완료',until(lambda:sql("select done from item where text='PC에서 고친 일'")=='1',30))
    a,_=pc.item('분리수거')[0]; n=sql("select count(*) from item where text='분리수거'"); pc.put(a,'item',done=True); ok('반복 항목을 PC에서 끝내면 다음 번이 하나만',until(lambda:sql("select count(*) from item where text='분리수거'")==str(int(n)+1),30)); time.sleep(20); g=pc.item('분리수거'); ok('PC에도 다음 번이 하나만',len([1 for _,v in g if not v['done']])==1 and len(g)==int(n)+1,g)
    fresh(); tap('수세미',scroll=6); ok('열어 적기 화면',has('완료하기')); n=find('자세한 내용을 적어 보세요'); n and tapn(n); sh('input text hello'); time.sleep(4)
    k=pc.item('수세미')[0][0]; pc.put(k,'item',category='쿠팡'); sh('input text world'); ok('폰에서 적는 중에 PC가 다른 칸을 고쳐도 둘 다 남음',until(lambda:pc.item('수세미') and pc.item('수세미')[0][1]['note']=='helloworld' and sql("select category from item where text='수세미'")=='쿠팡',40),pc.item('수세미')); shot('l5_note'); back(); hide()
    pc.rm(i,'item'); ok('PC에서 지우면 폰에서도',until(lambda:sql("select count(*) from item where text='PC에서 고친 일'")=='0',30))
    m=u(); pc.put(m,'memo',transcript='T_newcat',created=int(time.time()*1000),duration=0,kind='text',status='pending',title=None,summary=None,actions=None,error=None); ok("PC의 'AI로 나누기'를 폰이 정리해 돌려줌",until(lambda:pc.item('우유') and pc.r[m]['data']['status']=='done',60),(last('transcript||status'),pc.r.get(m)))
    a=u(); at=int((time.time()+7200)*1000); pc.put(a,'alarm',at=at,label='PC알람',days=0,memo=None,armed=False); ok('PC에서 맞춘 알람이 폰에 예약됨',until(lambda:any(x['label']=='PC알람' for x in alarms()) and pend(),30),alarms()); ok('PC에 받았다고 보임',until(lambda:pc.pull().r[a]['data']['armed'],30)); pc.rm(a,'alarm'); ok('PC에서 알람 지우기',until(lambda:not any(x['label']=='PC알람' for x in alarms()),30))

def offline():
    "인터넷이 끊겼을 때"
    k,_=pc.item('수세미')[0]; sh('svc wifi disable; svc data disable'); time.sleep(4); app(); i0=sql("select id from item where text='수세미'"); write('T_x'); write('T_y') if 0 else None; fresh(); 
    tap('수세미',scroll=6); n=find('제목') or find('수세미'); tapn(n); sh('input keyevent 123'); sh('input text 99'); time.sleep(1.5); back(); back() if has('완료하기') else None
    t=sql(f'select text from item where id={i0}'); ok('끊겨도 폰에서 고쳐짐',t=='수세미99',t); pc.put(k,'item',amount='1,000원'); sh('svc wifi enable; svc data enable'); ok('다시 이어지면 양쪽 것이 모두',until(lambda:sql(f"select text||amount from item where id={i0}")=='수세미991,000원' and pc.pull().r[k]['data']['text']=='수세미99',90),(sql(f"select text,amount from item where id={i0}"),pc.r[k]))

def photos():
    "사진·영상"
    sh('mkdir -p /sdcard/Pictures'); adb('push','test/p1.jpg','/sdcard/Pictures/p1.jpg'); adb('push','test/v1.mp4','/sdcard/Pictures/v1.mp4')
    def ids(kind):
        for _ in range(12):
            for f in('p1.jpg','v1.mp4'): sh(f'content call --uri content://media --method scan_file --arg /sdcard/Pictures/{f}'); sh(f'am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/{f}')
            time.sleep(3); o=sh(f'content query --uri content://media/external/{kind}/media --projection _id:_display_name'); m=re.findall(r'_id=(\d+)',o)
            if m: return m
        print(o[:300]); return []
    img=ids('images'); vid=ids('video'); print(img,vid)
    share=lambda t,x:print(sh(f'su 2000 am start -W -n {P}/.ShareActivity -a android.intent.action.SEND -t {t} --grant-read-uri-permission {x}'))
    n=int(sql('select count(*) from memo')); share('text/plain','--es android.intent.extra.TEXT T_items_from_kakao'); time.sleep(3); ok('카톡 글 공유 → 메모',int(sql('select count(*) from memo'))==n+1 and 'kakao' in last('transcript'),last('transcript'))
    share('image/jpeg',f'-d content://media/external/images/media/{img[-1]} --eu android.intent.extra.STREAM content://media/external/images/media/{img[-1]}'); ok('사진 공유 → AI가 읽어 항목으로',until(lambda:sql("select amount from item where text='도시가스 요금'"),40)=='32,410원',(last('status||ifnull(error,\'\')'),ailog()[-1])); ok('AI에 사진이 갔어요',ailog()[-1]['pics']==1,ailog()[-1]); ok('큰 사진은 줄여서 저장',sql('select w||mime from att order by id desc limit 1')=='2048image/jpeg',sql('select * from att'))
    fresh(); ok('목록에 작은 사진',find('사진') or [sh('input swipe 540 1600 540 1100 300') for _ in range(4)] and find('사진')); shot('l6_row'); ok('PC로 올라감',until(lambda:[x for x in pc.pull().all('att').values() if x['up']],60)); a=[k for k,v in pc.all('att').items() if v['up']][0]; r=call(pc.t,'down',ids=[a])[1]; b=U.urlopen(r['urls'][a]).read(); ok('PC에서 열리는 사진',b[:2]==b'\xff\xd8' and len(b)>5000,len(b))
    tap('사진'); time.sleep(2); shot('l7_viewer'); ok('크게 보기',has('공유하기')); back()
    share('video/mp4',f'-d content://media/external/video/media/{vid[-1]} --eu android.intent.extra.STREAM content://media/external/video/media/{vid[-1]}'); ok('영상 공유',until(lambda:sql("select count(*) from att where mime like 'video/%' and dur>1000")=='1',30),sql('select * from att')); time.sleep(4)
    # 앱 안에서 고르기
    fresh(); tap('글로 적기',wait=3); time.sleep(1); hide(); tap('사진·영상 넣기'); shot('l8_menu'); tap('갤러리에서 고르기'); time.sleep(4); shot('l9_picker'); ns=nodes(); g=[x for x in ns if re.search(r'(?i)photo taken|photo|사진',x['d']) and x['y']>500 and x['b'][2]-x['b'][0]>150 and x['b'][2]-x['b'][0]<700]; print([x['d'] for x in g][:5]); g and tapn(g[0]); time.sleep(1); (tap('Add (1)') or tap('Add*') or tap('추가*') or tap('Done')); time.sleep(4); shot('l10_draft'); ok('쓰는 창에 붙음',sql('select count(*) from att where memo_id=-1')=='1',sql('select id,memo_id,mime from att'))
    back() if not has('저장하고 정리하기') else None; fresh(); tap('글로 적기',wait=3); ok('창을 닫았다 열어도 붙인 사진이 남음',has('사진',3)); hide(); tap('저장하고 정리하기',wait=2); done(); ok('사진만으로 저장',sql('select count(*) from att where memo_id=-1')=='0' and last()=='done',last('status||ifnull(error,\'\')'))
    # 카메라로 찍기
    fresh(); tap('글로 적기',wait=3); time.sleep(1); hide(); tap('사진·영상 넣기'); tap('사진 찍기'); time.sleep(6)
    for w in('While using the app','Next','NEXT','OK','Got it'): tap(w) if has(w) else None
    shot('l10b_camera'); ok('카메라가 열려요',any('camera' in n['p'].lower() for n in nodes()),[n['p'] for n in nodes()][:3]); sh('input keyevent 27'); time.sleep(5); shot('l10c_shot'); n=find('Done') or find('OK') or find('Save'); n and tapn(n); time.sleep(4); ok('찍은 사진이 붙어요',sql('select count(*) from att where memo_id=-1')=='1',[(n['t'],n['d']) for n in nodes()][:12]); fresh(); tap('글로 적기',wait=3); hide(); tap('저장하고 정리하기',wait=2); done()
    # PC에서 붙인 사진
    i=pc.item('도시가스 요금')[0][0]; pc.put(i,'item',text='PC에서 붙임'); f=u(); d=open('test/pc.jpg','rb').read(); r=call(pc.t,'up',id=f,size=len(d))[1]
    for k in('thumb','file'): U.urlopen(U.Request(r[k],d,{'Content-Type':'image/jpeg','x-upsert':'true'},method='PUT'))
    pc.put(f,'att',owner=i,name='PC.jpg',mime='image/jpeg',size=len(d),w=640,h=400,dur=0,created=int(time.time()*1000),up=True); ok('PC에서 붙인 사진이 폰에 내려옴',until(lambda:f+'.t.jpg' in sh(f'ls /data/data/{P}/files/att'),40),sh(f'ls /data/data/{P}/files/att'))
    fresh(); tap('PC에서 붙임',scroll=8); time.sleep(3); shot('l11_note'); ok('열면 두 장이 보임',len([n for n in nodes() if n['d']=='사진'])>=2); back()
    pc.rm(f,'att'); ok('PC에서 지우면 폰 파일도',until(lambda:f not in sh(f'ls /data/data/{P}/files/att'),40))

def people():
    "함께하는 사람"
    global B
    B=PC(call(None,'open',name='순이',label='엄마폰')[1]['token']); fresh(); ok('설정에 함께하는 사람',setrow('함께하는 사람')); shot('l12_people'); tap('초대하기',scroll=3); tap('예: 정열'); sh('input text JY'); hide(); tap('예: 엄마, 지훈이'); sh('input text Mom'); hide(); tap('부모님'); shot('l13_invite'); tap('초대 링크 만들기',scroll=5); time.sleep(3); shot('l14_code')
    c=[n['t'] for n in nodes() if re.fullmatch(r'[A-Z0-9]{4}-[A-Z0-9]{4}',n['t'])]; ok('초대 코드',c)
    s,r=call(B.t,'invite_accept',code=c[0],name='순이',nick='아들',allow_alarm=True); ok('상대가 수락',s==200,r); back(); fresh(); ok('폰에 연결됨',until(lambda:'Mom' in pref('sync'),30))
    x=u(); call(B.t,'send',to=W['acct']['acct'],id=x,kind='todo',data={'text':'화분에 물 주기','due':day(1)}); y=u(); call(B.t,'send',to=W['acct']['acct'],id=y,kind='alarm',data={'text':'약 먹어','at':int((time.time()+9000)*1000)})
    ok('상대가 보낸 할 일',until(lambda:sql("select sender||due from item where text='화분에 물 주기'"),30)=='Mom'+day(1)); ok('상대가 맞춘 알람',until(lambda:[a for a in alarms() if a['label']=='약 먹어' and a['from']=='Mom'],20),alarms()); ok('알림으로 알려줌','할 일을 보냈어요' in notifs()); ok('상대에게 받음 표시',until(lambda:B.pull().posts[x]['state']=='got' and B.posts[y]['state']=='got',30),B.posts)
    fresh(); [sh('input swipe 540 1700 540 1200 300') for _ in range(2)]; shot('l15_received'); sql("select 1"); i=pc.item('화분에 물 주기')[0][0]; pc.put(i,'item',done=True); ok('끝내면 상대에게 완료 표시',until(lambda:B.pull().posts[x]['state']=='done',50),B.posts.get(x)); ok('두 번 들어오지 않음',sql("select count(*) from item where text='화분에 물 주기'")=='1')
    home(); sh(f'am start -n {P}/.MainActivity'); write('T_send'); ok('말로 부탁하면 확인 카드',until(lambda:sql("select count(*) from post where state='ask'")=='2',40),sql('select * from post')); ok('AI에 연결된 사람을 알려줌',ailog()[-1]['friends']); fresh(); ok('보낼까요?',has('Mom님에게 보낼까요?',5)); shot('l16_ask'); tap('보내기'); ok('누르면 감',until(lambda:len([p for p in B.pull().posts.values() if not p['mine']])==1,40),B.posts); tap('취소'); ok('취소하면 안 감',until(lambda:sql("select count(*) from post where state='ask'")=='0',10)); time.sleep(5); ok('하나만 감',len([p for p in B.pull().posts.values() if not p['mine']])==1)
    C=PC(call(None,'open',name='지훈',label='폰')[1]['token']); c=call(C.t,'invite_new',name='지훈',nick='정열',rel='친구')[1]['code']; sh(f'am start -a android.intent.action.VIEW -d "eumme://invite/{c}"'); ok('초대 링크를 누르면 앱이 열려요',until(lambda:has('지훈님과 연결할까요?'),25)); shot('l17_accept'); tap('연결하기',scroll=6); ok('링크로 연결',until(lambda:len(C.pull().friends)==1,25)); W['C']=C; shot('l18_people2')

def instant():
    "앱이 닫혀 있어도 바로 도착"
    fresh(); ok('깨우는 주소 등록',until(lambda:'name="push"' in pref('sync'),60),pref('sync')[:200]); time.sleep(3); T=[]
    for k in range(5):
        home(); time.sleep(1); sh(f'am kill {P}'); time.sleep(3); dead=not sh(f'pidof {P}').strip()
        if k==3: sh('dumpsys battery unplug; input keyevent 26; sleep 2; dumpsys deviceidle force-idle'); print(sh('dumpsys deviceidle get deep'))
        x=u(); t=time.time(); call(B.t,'send',to=W['acct']['acct'],id=x,kind='alarm',data={'text':f'즉시{k}','at':int((t+780)*1000)})
        g=until(lambda:B.pull().posts.get(x,{}).get('state')=='got',60); d=round(time.time()-t,1); T.append(d); ok(f"{k+1}번째: 닫힌 폰에 13분 뒤 알람{' (깊은 잠)' if k==3 else ''} 맞춰짐",g and dead and any(a['label']==f'즉시{k}' for a in alarms()),(d,dead))
        if k==3: sh('dumpsys deviceidle unforce; dumpsys battery reset; input keyevent 224; input keyevent 82')
    print('걸린 시간(초)',T); ok('모두 15초 안',max(T)<15,T); home(); sh(f'am kill {P}'); time.sleep(3); i=u(); t=time.time(); pc.put(i,'item',**new('PC 즉시')); ok('PC에서 적은 것도 닫힌 폰에 도착',until(lambda:sql("select count(*) from item where text='PC 즉시'")=='1',60),round(time.time()-t)); open('shots/times.txt','w').write(str(T))

def late():
    "늦게 오는 알람"
    fresh(); home(); sh(f'am kill {P}'); z=u(); call(B.t,'send',to=W['acct']['acct'],id=z,kind='alarm',data={'text':'늦은약','at':int((time.time()+8)*1000)}); time.sleep(25); sh(f'cmd jobscheduler run -f {P} 41'); ok('늦게 온 알람은 바로 울려요',until(ringing,40)); ok('늦었다고 알려줌','늦게 왔어요' in notifs()); shot('l20_late'); sh('input keyevent 3'); app(); tap('알람 끄기',wait=4); time.sleep(1)
    app(); write('T_send'); until(lambda:sql("select count(*) from post where state='ask'")=='2',40); sql("select 1"); n0=set(B.pull().posts); fresh(); k=sql("select id from post where state='ask' and kind='alarm'"); home()
    sh(f'am broadcast -a kr.oddman.voicememo.POST_SEND -n {P}/.Alerts --es id {k}'); ok('알림에서 보내기를 눌러도 감',until(lambda:k in {p['id'] for p in _call(B.t,'sync',psince=0)[1]['posts']},20))

def nowarn():
    "상대가 아직 못 받았을 때"
    C=PC(call(None,'open',name='꺼진폰',label='폰')[1]['token']); W['D']=C; c=call(C.t,'invite_new',name='꺼진폰',nick='정열')[1]['code']; t=re.search(r'name="token">([^<]+)',pref('sync'))[1]; call(t,'invite_accept',code=c,name='JY',nick='꺼진폰'); fresh(); until(lambda:'꺼진폰' in pref('sync'),30)
    f=[x for x in json.loads(re.search(r'name="friends">(.*?)</string>',pref('sync'),re.S)[1]) if x['nick']=='꺼진폰'][0]; k=u(); at=int((time.time()+3600)*1000); sql(f"insert into post(id,mine,peer,nick,kind,text,at,created,lid,state) values('{k}',1,'{f['id']}','꺼진폰','alarm','약',{at},{at},0,'queue')"); fresh(); until(lambda:sql(f"select state from post where id='{k}'")=='sent',20); home(); ok('1분 뒤 아직이라고 알려줌',until(lambda:'아직 꺼진폰님 폰에' in notifs(),120),sql(f"select * from post where id='{k}'")); shot('l21_warn')
    call(C.t,'sync'); call(C.t,'post_set',id=k,state='got'); app(); ok('들어가면 다시 알려줌',until(lambda:'이제 꺼진폰님 폰에' in notifs(),40))

def chaos():
    "마구 섞기 (양쪽에서 고치고, 앱을 끄고)"
    fresh(); ids=[]; random.seed(7)
    for rnd in range(6):
        push=[]
        for _ in range(40):
            if ids and random.random()<.5: push.append({'id':random.choice(ids),'type':'item','patch':random.choice([{'text':f'글{random.random()}'},{'done':random.random()<.5},{'note':'메모\n'+str(random.random())},{'due':day(random.randint(-3,9))},{'category':random.choice(['쿠팡','다이소'])}])})
            elif ids and random.random()<.1: push.append({'id':ids.pop(random.randrange(len(ids))),'type':'item','del':True})
            else: i=u(); ids.append(i); push.append({'id':i,'type':'item','patch':new(f'섞기{rnd}-{_}')})
        pc.pull(push); sh(f'am start -n {P}/.MainActivity'); time.sleep(random.uniform(.5,5)); sh(f'am force-stop {P}')
        k=sql("select id from item where text like '섞기%' order by random() limit 3").split(); [sql(f"update item set text='폰에서{rnd}-{x}' where id={x}") for x in k]
    app(); time.sleep(45)
    def same():
        pc.pull(); a=sorted((v['text'],bool(v['done']),v.get('due') or '',v['category'],(v.get('note') or '').strip()) for v in pc.all('item').values())
        b=sorted((x['text'],bool(x['done']),x['due'] or '',x['category'],(x['note'] or '').strip()) for x in json.loads(sql("select json_group_array(json_object('text',text,'done',done,'due',due,'category',category,'note',note)) from item")))
        return a==b or ([x for x in a if x not in b][:4],[x for x in b if x not in a][:4],len(a),len(b))
    r=until(lambda:same()==True,60) or same(); ok('240번 섞고 6번 강제로 꺼도 양쪽이 똑같음',r is True,r); t=[v['text'] for v in pc.all('item').values() if v['text'].startswith(('섞기','폰에서'))]; ok('겹친 항목 없음',len(t)==len(set(t)),len(t))
    q=pc.q; time.sleep(40); pc.pull(); ok('가만히 두면 서버에 계속 쓰지 않음',pc.q==q,(q,pc.q))

def job():
    "앱이 닫혀 있을 때"
    home(); sh(f'am kill {P}'); time.sleep(3); i=u(); pc.put(i,'item',**new('닫혀 있을 때')); sh(f'cmd jobscheduler run -f {P} 41'); ok('뒤에서 받아옴',until(lambda:sql("select count(*) from item where text='닫혀 있을 때'")=='1',40))

def finish():
    "끄고 지우기"
    fresh(); setrow('PC에서 보기'); time.sleep(3); tap('PC 연결 끄고 서버에서 모두 지우기',scroll=5); shot('l19_wipe'); tap('모두 지우기'); n=sql('select count(*) from item'); ok('서버에서 지워짐',until(lambda:_call(pc.t,'sync')[0]==401,30)); ok('폰의 메모는 그대로',int(sql('select count(*) from item'))==int(n)>0); [call(x.t,'wipe') for x in(globals().get('B'),W.get('C'),W.get('D')) if x]

ONLY=[x for x in os.environ.get('ONLY','').split(',') if x]
for f in(upg,setup,nokey,key,solo,pair,two,offline,photos,people,instant,late,nowarn,chaos,job,finish):
    if not ONLY or f.__name__ in ONLY: sect(f)
cr=adb('logcat','-d','-b','crash'); ok('점검 내내 앱이 꺼진 적 없음',P not in cr,cr[:1500]); lg=sh('logcat -d -s eumme:W | tail -20'); print(lg); open('shots/logcat.txt','w').write(sh(f'logcat -d | grep -iE "{P}|ActivityTaskManager|lowmemory|FATAL" | tail -1500')); R[0][0] or 0
f=[r for r in R if not r[0]]; open('shots/result.txt','w').write('\n'.join(('PASS ' if a else 'FAIL ')+b+('' if a else ' | '+c.replace('\n',' ')) for a,b,c in R)+f'\n합계 {len(R)}개 중 통과 {len(R)-len(f)}\n'+(cr if P in cr else '')+lg)
