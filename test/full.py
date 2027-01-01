"""에뮬레이터에서 음메의 기능을 실제로 눌러 보는 전체 점검"""
import subprocess as S, re, time, sys, os, json, html, urllib.request as U, datetime as D, traceback
P='kr.oddman.voicememo'; DB=f'/data/data/{P}/databases/memo.db'
os.makedirs('shots',exist_ok=True); R=[]
def adb(*a,t=60):
    try: return S.run(['adb',*a],capture_output=True,timeout=t).stdout.decode('utf8','replace')
    except S.TimeoutExpired: return ''
def sh(c,t=60): return adb('shell',c,t=t)
def sql(q):
    open('q.sql','w').write(q); adb('push','q.sql','/data/local/tmp/q.sql')
    return sh(f"sqlite3 {DB} < /data/local/tmp/q.sql").replace('\r','').strip()
def pref(n): return html.unescape(sh(f'cat /data/data/{P}/shared_prefs/{n}.xml'))
def alarms():
    m=re.search(r'name="list">(.*?)</string>',pref('alarms'),re.S); return json.loads(m[1]) if m else []
def ok(n,c,info=''):
    R.append((bool(c),n,str(info)[:260])); print('PASS' if c else 'FAIL',n,'' if c else info,flush=True)
    if not c: shot('FAIL_%02d'%len(R))
def shot(n): open(f'shots/{n}.png','wb').write(S.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
def nodes():
    for _ in range(3):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml'); out=[]
        for m in re.finditer(r'<node [^>]*>',x):
            g=lambda k:html.unescape((re.search(rf''' {k}=("([^"]*)"|'([^']*)')''',m[0]) or [0,'""'])[1][1:-1])
            b=list(map(int,re.findall(r'-?\d+',g('bounds')))) or [0]*4
            out.append(dict(t=g('text'),d=g('content-desc'),c=g('class'),ck=g('checked')=='true',b=b,x=(b[0]+b[2])//2,y=(b[1]+b[3])//2,p=g('package')))
        if any(n['t']=="Wait" for n in out):
            w=[n for n in out if n['t']=='Wait'][0]; sh(f"input tap {w['x']} {w['y']}"); time.sleep(2); continue
        if out: return out
        time.sleep(1)
    return []
def find(w,ns=None,last=False):
    l=[n for n in (ns or nodes()) if w in (n['t'],n['d']) or (w.endswith('*') and (n['t'].startswith(w[:-1]) or n['d'].startswith(w[:-1])) and w!='*')]
    l=[n for n in l if n['b'][3]>n['b'][1]]
    return (l[-1] if last else l[0]) if l else None
def tapn(n): sh(f"input tap {n['x']} {n['y']}"); time.sleep(.9)
def tap(w,scroll=0,last=False,wait=0):
    for k in range(max(scroll,wait)+1):
        n=find(w,last=last)
        if n and not (scroll and n['y']>2300): tapn(n); return True
        if scroll: sh('input swipe 540 1600 540 1000 500')
        time.sleep(.6)
    print('  · 못 찾음:',w); return False
def has(w,wait=0):
    for k in range(wait+1):
        if find(w): return True
        if k<wait: time.sleep(1)
    return False
def back(): sh('input keyevent 4'); time.sleep(.7)
def hide():
    # API 34 가상 폰은 화면 키보드가 안 떠서, 뒤로 가기를 누르면 창이 닫혀요
    if sh('getprop ro.build.version.sdk').strip()!='34' and 'mInputShown=true' in sh('dumpsys input_method'): back()
def home(): sh('input keyevent 3'); time.sleep(1)
def app(extra=''): sh(f'am start -W -n {P}/.MainActivity {extra}'); time.sleep(1.5)
def fresh(extra=''): sh(f'am force-stop {P}'); app(extra)
def post(q): U.urlopen(U.Request('http://127.0.0.1:8099/queue/'+q,data=b'x')).read()
def ailog(): return json.load(U.urlopen('http://127.0.0.1:8099/'))
def until(f,t=20):
    e=time.time()+t
    while time.time()<e:
        v=f()
        if v: return v
        time.sleep(1)
    return f()
def write(tok):
    tap('정리'); 
    if not tap('글로 적기',wait=3): return False
    time.sleep(1.2); sh(f"input text {tok}"); time.sleep(.6)
    return tap('저장하고 정리하기',wait=2)
def last(col='status'): return sql(f'select {col} from memo order by id desc limit 1')
def done(t=25): return until(lambda:last() in('done','error','waiting','nokey') and last(),t)
def notifs(): return sh('dumpsys notification --noredact')
def playing(): return bool(re.search(r'usage=USAGE_ALARM.*',"\n".join(l for l in sh('dumpsys audio').splitlines() if 'state:started' in l)))
def pend(): return bool(re.search(r'Alarm\{[^\n]*'+re.escape(P)+r'\}[^\n]*\n[^\n]*ALARM_RING',sh('dumpsys alarm')))
def ringing(): return 'AlarmService' in sh(f'dumpsys activity services {P}')
def sect(f):
    print('==',f.__doc__,flush=True)
    try: f()
    except Exception as e: ok(f.__doc__+' (점검 중 오류)',False,repr(e)+traceback.format_exc()[-300:])
def kst(ms): return D.datetime.fromtimestamp(ms/1000,D.timezone(D.timedelta(hours=9)))

def setup():
    "준비"
    adb('root'); time.sleep(3); adb('wait-for-device')
    sh('settings put global hide_error_dialogs 1'); sh('cmd alarm set-timezone Asia/Seoul'); sh('settings put system screen_off_timeout 1800000')
    sh('settings put secure show_ime_with_hard_keyboard 0')
    print(adb('install','-r','-g','mock.apk',t=180))
    sh(f'pm revoke {P} android.permission.READ_CALENDAR; pm revoke {P} android.permission.WRITE_CALENDAR')
    sh('content insert --uri "content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=test&account_type=LOCAL" --bind account_name:s:test --bind account_type:s:LOCAL --bind name:s:test --bind calendar_displayName:s:TestCal --bind calendar_color:i:255 --bind calendar_access_level:i:700 --bind ownerAccount:s:test --bind visible:i:1 --bind sync_events:i:1')
    adb('logcat','-c'); until(lambda:(app(),has('설정',3))[1],150); ok('앱 첫 실행',has('설정',5)); shot('01_first')

def nokey():
    "키 없이 쓰기"
    write('T_items'); ok('키가 없으면 글 메모가 안 지워지고 대기해요',last()=='nokey',last())

def key():
    "API 키 저장"
    tap('설정'); tap('AIza로 시작하는 키') or tap('AIza*'); sh('input text TESTKEY123'); hide()
    tap('저장',scroll=25); ok('키 저장',('TESTKEY123' in pref('cfg')))
    ok('키를 넣으면 밀린 메모가 자동 정리돼요',done()=='done',last('status||error'))
    ok('보낸 요청에 내 키가 실려요',ailog()[-1]['key']=='TESTKEY123',ailog()[-1:])
    ok('항목 6개로 나뉘어 저장',sql('select count(*) from item')=='6',sql('select category,text from item'))
    app(); shot('02_items'); ok('홈에 분류 칩이 보여요',has('다이소 2',3)); [sh('input swipe 540 1600 540 600 300') for _ in range(3)]; time.sleep(1); shot('02b_bottom'); ok('목록 아래에 사람 표시가 없어요',sql("select count(*) from item where person='엄마'")=='1' and not has('엄마'))

def actions():
    "말로 완료·변경·삭제"
    write('T_actions'); done()
    ok('말로 완료',sql("select done from item where text='건전지 AA 4개'")=='1')
    ok('말로 날짜 변경',sql("select due from item where text='정형외과 예약'").endswith('10:00'),sql("select due from item where text='정형외과 예약'"))
    ok('말로 삭제',sql("select count(*) from item where text='휴지'")=='0')

def check():
    "체크·되돌리기·반복"
    fresh(); tap('송금 1'); ok('분류 칩으로 거르기',has('엄마 5만원 보내기') and not has('수세미')); 
    tap('완료'); ok('한 번 눌러선 완료 안 돼요',sql("select done from item where text like '엄마%'")=='0')
    tap('한 번 더 누르면 완료',wait=1); time.sleep(.5); ok('두 번 누르면 완료',sql("select done from item where text like '엄마%'")=='1')
    tap('되돌리기'); ok('되돌리기',sql("select done from item where text like '엄마%'")=='0')
    fresh(); n=find('분리수거') or (sh('input swipe 540 1600 540 900 400'),time.sleep(1),find('분리수거'))[2]
    ok('반복 항목 보임',n)
    if not n: return
    def menu(): tapn(find('분리수거'))
    menu(); tap('더보기',wait=2); shot('03_item_menu'); tap('완료로 표시'); time.sleep(.5)
    q="select count(*) from item where text='분리수거' and done=0"
    ok('반복 항목을 끝내면 다음 주 것이 생겨요',sql('select count(*) from item where text=\'분리수거\'')=='2' and sql(q)=='1',sql("select id,due,done from item where text='분리수거'"))
    tap('되돌리기'); ok('반복 항목을 되돌리면 하나만 남아요',sql("select count(*) from item where text='분리수거'")=='1',sql("select id,due,done from item where text='분리수거'"))

def itemmenu():
    "항목 메뉴"
    def menu(t,stay=False):
        fresh()
        for _ in range(4):
            n=find(t)
            if n and n['y']<2000: tapn(n); return True if stay else tap('더보기',wait=2)
            sh('input swipe 540 1600 540 1100 400'); time.sleep(.6)
    menu('수세미'); ok('글 메모에서 나온 항목은 원래 메모 보기',has('원래 메모 보기')); tap('원래 메모 보기'); ok('원래 메모가 열려요',has('글로 쓴 메모',2)); back()
    menu('수세미'); tap('다른 곳으로 옮기기'); tap('쿠팡'); ok('다른 분류로 옮기기',sql("select category from item where text='수세미'")=='쿠팡')
    menu('수세미'); ok('쿠팡 항목엔 쿠팡 찾기 버튼',has('쿠팡에서 찾기')); tap('열어서 적기'); time.sleep(1); e=[x for x in nodes() if x['c'].endswith('EditText')]; tapn(dict(x=e[0]['b'][2]-20,y=e[0]['y'])); sh('input keyevent 123'); sh('input text ZZ'); hide()
    e=[x for x in nodes() if x['c'].endswith('EditText')]; tapn(e[1]); sh('input text line1'); sh('input keyevent 66'); sh('input text line2'); time.sleep(1); shot('03b_note'); q="select note from item where text='수세미ZZ'"; ok('적는 대로 자동 저장',sql(q)=='line1\nline2',sql(q))
    hide(); back(); shot('03c_note_list'); ok('목록에 적은 내용 첫 줄',has('line1')); ok('제목 고치기',sql("select count(*) from item where text='수세미ZZ'")=='1',sql('select text from item'))
    menu('수세미ZZ',True); ok('다시 열어도 그대로',has('line1*',2)); e=[x for x in nodes() if x['c'].endswith('EditText')]; tapn(e[1]); sh('input keyevent 123'); sh('input text END'); home(); time.sleep(1); ok('적다가 홈으로 나가도 저장','END' in sql(q),sql(q))
    fresh(); tap('기록'); tap('T_items*'); tap('다시 정리',scroll=3); time.sleep(1); done(); ok('다시 정리해도 적은 내용은 남아요','END' in sql(q),sql('select text,note from item')); ok('다시 정리해도 완료 표시는 남아요',sql("select done from item where text='건전지 AA 4개'")=='1')
    sql("delete from item where text in('휴지','수세미')")
    menu('수세미ZZ'); tap('삭제'); ok('항목 삭제',sql("select count(*) from item where text like '수세미%'")=='0')

def cal():
    "캘린더"
    fresh(); tap('설정'); sw=[n for n in nodes() if n['c'].endswith('Switch')]; tapn(sw[0]); time.sleep(1); shot('04_cal_perm')
    for w in('Allow','허용','While using the app'):
        if tap(w): break
    ok('캘린더 연결',until(lambda:'calOn" value="true' in pref('cfg'),6),pref('cfg')); shot('05_cal_on'); back()
    ev=lambda:sh("content query --uri content://com.android.calendar/events --projection title:dtstart:rrule:deleted")
    ok('기한 있던 항목이 캘린더에 들어가요','정형외과 예약' in ev() and '분리수거' in ev(),ev())
    ok('반복 일정은 매주로','FREQ=WEEKLY' in ev(),ev())
    fresh(); n=find('정형외과 예약')
    if n:
        ok('지도 버튼은 없어요',not has('지도')); tapn(n); time.sleep(1); e=[x for x in nodes() if x['c'].endswith('EditText')]; tapn(dict(x=e[0]['b'][2]-20,y=e[0]['y'])); sh('input keyevent 123'); sh('input text QQ'); hide(); tap('뒤로'); time.sleep(1)
        ok('고치면 캘린더 제목도 바뀌어요','정형외과 예약QQ' in ev(),ev())
        fresh(); tapn(find('정형외과 예약QQ')); tap('더보기',wait=2); tap('삭제'); time.sleep(1)
        live=[l for l in ev().splitlines() if '정형외과' in l and 'deleted=0' in l]; ok('항목을 지우면 일정도 지워져요',not live,ev())
    else: ok('정형외과 항목 보임',False)

def cats():
    "분류 만들기·바꾸기·삭제"
    fresh(); tap('설정'); tap('분류 만들기·이름 바꾸기',scroll=25); tap('+ 새 분류 만들기',scroll=3); time.sleep(.6); tap('예: 이마트, 회사, 병원'); sh('input text Emart'); hide()
    tap('저장',scroll=3); ok('새 분류 저장','Emart' in pref('cfg')); fresh()
    write('T_newcat'); done(); ok('AI에게 새 분류를 알려줘요',any('Emart' in c for c in ailog()[-1]['cats']),ailog()[-1]); ok('새 분류로 정리',sql("select category from item where text='우유'")=='Emart')
    write('T_badcat'); done(); ok('모르는 분류는 기타로',sql("select category from item where text='이상한 것'")=='기타')
    fresh(); tap('설정'); tap('분류 만들기·이름 바꾸기',scroll=25); tap('Emart',last=True); time.sleep(.6)
    n=[x for x in nodes() if x['c'].endswith('EditText')][0]; tapn(n); sh('input keyevent 123'); sh('input text 24'); hide()
    tap('저장',scroll=3); ok('이름을 바꾸면 항목도 따라가요',sql("select category from item where text='우유'")=='Emart24',sql("select category from item where text='우유'"))
    fresh(); tap('설정'); tap('분류 만들기·이름 바꾸기',scroll=25); tap('Emart24',last=True); tap('분류 삭제',scroll=3); time.sleep(.5); shot('06_cat_del'); tap('삭제',last=True); time.sleep(.6)
    ok('분류를 지우면 항목은 기타로',sql("select category from item where text='우유'")=='기타' and 'Emart24' not in pref('cfg'),sql("select category from item where text='우유'"))

def errors():
    "AI 오류·인터넷 끊김"
    fresh()
    for q,want in(('500','불안정'),('429','한도'),('403','API 키'),('garbage','읽지 못'),('empty','읽지 못')):
        post(q); q in('garbage','empty') and post(q); write('T_retry'); done(); e=last("status||':'||ifnull(error,'')"); ok(f'AI 오류({q})에도 메모가 남고 이유를 알려줘요',e.startswith('error:') and want in e,e)
    shot('07_errors'); fresh(); time.sleep(6)
    ok('앱을 다시 열면 잠깐의 실패는 자동 재시도',sql("select count(*) from item where text='다시 시도 성공'") in('2','3','4','5'),sql("select status,error from memo where status<>'done'"))
    write('T_model'); done(); ok('AI 모델이 없어지면 다른 모델로',sql("select count(*) from item where text='다른 모델 성공'")=='1',ailog()[-2:])
    sh('svc wifi disable; svc data disable'); time.sleep(4); write('T_retry'); st=done(40); e=last("ifnull(error,'')"); ok('인터넷이 없으면 저장해 두고 알려줘요',st=='error' and '인터넷' in e,(st,e))
    sh('svc wifi enable; svc data enable'); time.sleep(12); fresh(); ok('인터넷이 돌아오면 정리',until(lambda:last()=='done',20),last("status||ifnull(error,'')"))
    write('T_empty'); ok('넣을 것 없는 메모도 정상 처리',done()=='done')

def rec():
    "녹음"
    n0=int(sql('select count(*) from memo')); home(); sh(f'am start -n {P}/.RecordActivity --ez toggle true'); time.sleep(4); shot('08_rec'); ok('녹음 화면이 바로 시작',has('다 말했어요'))
    tap('다 말했어요'); done(); ok('녹음이 저장되고 정리돼요',int(sql('select count(*) from memo'))==n0+1 and sql("select count(*) from item where text='음성으로 말한 일'")=='1',last("status||ifnull(error,'')"))
    ok('녹음 소리가 AI로 전달',ailog()[-1]['audio']>1000,ailog()[-1]); f=last('path'); ok('녹음 파일 보관',f in sh(f'ls {f}'))
    sh(f'am start -n {P}/.RecordActivity --ez toggle true'); time.sleep(3); tap('취소'); time.sleep(1); ok('취소하면 안 남아요',int(sql('select count(*) from memo'))==n0+1)
    home(); sh(f'am start -n {P}/.RecordActivity --ez toggle true'); time.sleep(3); home(); time.sleep(1); ok('화면을 나가도 계속 녹음','RecordService' in sh(f'dumpsys activity services {P}')); ok('녹음 중 알림','녹음 중' in notifs())
    sh(f'am start -n {P}/.RecordActivity --ez toggle true'); time.sleep(2); done(); ok('위젯을 다시 누르면 저장',int(sql('select count(*) from memo'))==n0+2)
    fresh(); tap('기록'); time.sleep(1); shot('09_hist'); n=find('듣기'); 
    if n:
        tapn(n); st=[l for l in sh('dumpsys audio').splitlines() if 'state:started' in l and 'USAGE_MEDIA' in l or 'state:started' in l and 'USAGE_UNKNOWN' in l]; ok('기록에서 녹음 듣기',st,sh('dumpsys audio | grep piid | tail -5'))
    else: ok('듣기 버튼',False)
    sh(f'am start -n {P}/.RecordActivity --ez toggle true'); time.sleep(3); t=time.time()
    while time.time()-t<190 and int(sql('select count(*) from memo'))==n0+2: time.sleep(5)
    ok('3분이 되면 저절로 저장',int(sql('select count(*) from memo'))==n0+3 and 175000<int(last('duration'))<186000,last('duration'))

def quick():
    "빠른 녹음"
    sh(f"cmd statusbar add-tile {P}/.RecordTile"); time.sleep(2); sh(f"cmd statusbar click-tile {P}/.RecordTile"); time.sleep(4); ok('빠른 설정 버튼으로 녹음','RecordService' in sh(f'dumpsys activity services {P}')); 
    sh('cmd statusbar collapse'); tap('취소',wait=2); time.sleep(1)
    fresh(); tap('설정'); 
    for _ in range(20):
        ns=nodes(); n=find("'바로 녹음' 아이콘 만들기",ns)
        if n and n['y']<2000: break
        sh('input swipe 540 1600 540 1000 500'); time.sleep(.6)
    s=[x for x in ns if x['c'].endswith('Switch') and abs(x['y']-n['y'])<120] if n else []
    if s: tapn(s[0])
    time.sleep(1); sh(f'am start -n {P}/.QuickRecord'); time.sleep(4); ok("'바로 녹음' 아이콘",'RecordService' in sh(f'dumpsys activity services {P}')); tap('취소',wait=2)

def widgets():
    "위젯"
    fresh(); 
    for w in('녹음 버튼 (1칸)','남은 것 보기 (2×2칸)','말하기 막대 (4칸)'):
        fresh(); tap('설정'); tap(w,scroll=25); time.sleep(2)
        for b in('Add to home screen','Add automatically','Add'):
            if tap(b): break
        time.sleep(1.5)
    home(); shot('10_widgets'); ids=sh('dumpsys appwidget'); ok('위젯 3종 추가',all(k in ids for k in('MemoWidget','ListWidget','BarWidget')))
    ns=nodes(); tot=sql('select count(*) from item where done=0'); ok('2×2 위젯 숫자가 실제와 같아요',find(tot,ns),(tot,[n['t'] for n in ns if n['t']]))
    page=lambda:has('글로 적기',2) or (sh('input swipe 900 1500 150 1500 200'),time.sleep(1.5),has('글로 적기',2))[2]
    page()
    if tap('눌러서 말하기'): time.sleep(3); ok('막대 위젯으로 녹음',has('다 말했어요')); tap('취소'); 
    else: ok('막대 위젯 보임',False)
    home(); page(); n=find('글로 적기') or find('글로 쓰기') or find('글로 적기*')
    if n: tapn(n); time.sleep(2); ok('막대 위젯 연필로 글쓰기',has('저장하고 정리하기',3)); back(); back()
    else: ok('막대 위젯 연필 버튼',False,[(n['t'],n['d']) for n in nodes()])

def loc(p):
    for v in('fused','gps','network'): sh(f'cmd location providers set-test-provider-location {v} --location {p} --accuracy 5')
def brief():
    "아침 요약·장소 알림"
    home(); sh(f'am broadcast -a kr.oddman.voicememo.BRIEF -n {P}/.Alerts'); time.sleep(2); ok('아침 요약 알림','오늘 남은 것' in notifs()); ok('다음 날 요약 예약','voicememo.BRIEF' in sh('dumpsys alarm'))
    sh('appops set com.android.shell android:mock_location allow; appops set 0 android:mock_location allow; cmd location set-location-enabled true')
    for v in('fused','gps','network'): print('  ',v,sh(f'cmd location providers add-test-provider {v}; cmd location providers set-test-provider-enabled {v} true').strip()[:120])
    loc('37.5,127.0'); fresh(); tap('설정'); tap('등록한 장소*',scroll=25); tap('지금 위치 추가',wait=2); tap('다이소'); 
    for _ in range(4): loc('37.5,127.0'); time.sleep(1.5)
    shot('11_place'); n=[x for x in nodes() if x['c'].endswith('EditText')]
    if n: tapn(n[0]); sh('input text Store'); 
    tap('저장',wait=2) or tap('등록',wait=1) or tap('추가',wait=1); time.sleep(1); pl=sql('select id,name,lat,lng from place'); ok('지금 위치를 장소로 등록',pl,[x['t'] for x in nodes() if x['t']])
    if not pl: return
    sql("insert into item(memo_id,category,text,done,created) values(1,'다이소','풀',0,1)"); fresh(); home(); sh('cmd statusbar collapse')
    for _ in range(15): loc('37.6,127.1'); time.sleep(1)
    got=False
    for _ in range(90):
        loc('37.5,127.0'); time.sleep(1.5)
        if '근처예요' in notifs(): got=True; break
    ok('그 근처에 가면 알림',got,sh('dumpsys location | grep -i -A3 voicememo | head -20'))

def alarm1():
    "알람: 말로 맞추기·상세·소리"
    fresh(); ok('기본값: 5분 간격·3번·최대 소리',(lambda x:'name="vol"' not in x and 'name="times"' not in x and 'name="snooze"' not in x)(pref('alarms'))); write('T_alarm'); done(); a=alarms(); ok('말한 알람이 맞춰져요',len(a)==1 and a[0]['label']=='약 먹기',a); ok('지난 시각은 못 맞췄다고 알려줘요','시간이 지나서' in last('actions'),last('actions'))
    ok('폰에 정확한 알람으로 등록',pend(),sh('dumpsys alarm | grep -A1 voicememo | head -12')); fresh(); tap('약 먹기'); time.sleep(1); shot('12_alarm_sheet'); ok('상세 창 기본값 표시',has('100%') and has('안 끄면 1분씩, 5분 간격으로 3번*') or has('100%')); ok('알람을 누르면 상세 창',has('소리 크기') and has('요일 반복*'))
    tap('들어보기'); ok('들어보기 소리',playing()); time.sleep(7); ok('들어보기는 저절로 멈춤',not playing())
    tap('알람 소리'); time.sleep(2.5); shot('13_picker'); 
    old=alarms()[0]['sound']
    if tap('Gems') or tap('Pixel Sounds'):
        time.sleep(1.5); shot('13b_picker'); ns=[n for n in nodes() if n['t'] and 400<n['y']<2100]; print('  소리 목록',[n['t'] for n in ns][:8]); ns and tapn(ns[2 if len(ns)>2 else 0]); time.sleep(1); shot('13c_picker')
        tap('SAVE') or tap('Save') or tap('OK') or tap('Done')
        for _ in range(3):
            if has('소리 크기'): break
            back()
    else:
        ch=[n for n in nodes() if n['c'].endswith('CheckedTextView') or n['c'].endswith('RadioButton')]
        len(ch)>4 and tapn(ch[4]); tap('OK')
    ok('소리를 고르고 상세 창으로 돌아와요',has('소리 크기',3),[n['t'] for n in nodes() if n['t']]); shot('13d_after')
    tap('2번',scroll=3); tap('15분'); tap('저장',scroll=3); a=alarms(); ok('소리·횟수·간격 저장',a and a[0]['times']==2 and a[0]['gap']==15 and 'media' in a[0]['sound'],a)
    fresh(); tap('기록'); tap('T_alarm*'); ok('기록 속 메모에서도 알람 설정',has('알람 오늘*') or has('알람 내일*')); back()
def soon(**k):
    """앱 저장소의 알람을 곧 울리게 직접 불러요"""
    i=alarms()[0]['id']; sh(f'am broadcast -a kr.oddman.voicememo.ALARM_RING -n {P}/.Alerts --el id {i}'); time.sleep(3); return i
def alarmpop():
    "알람 화면이 바로 뜨는지"
    a=alarms(); sh(f'appops set {P} SYSTEM_ALERT_WINDOW deny'); fresh(); ok('권한이 없으면 홈에서 안내',has('알람 화면이 바로 뜨게 해 주세요')); tap('알람 화면이 바로 뜨게 해 주세요'); shot('14a_guide'); tap('허용하러 가기'); time.sleep(2); shot('14b_overlay_setting'); ok('권한 설정으로 이동','settings' in sh('dumpsys activity activities | grep -i topResumed').lower(),sh('dumpsys activity activities | grep -i topResumed'))
    fresh(); soon(); ok('앱을 쓰는 중: 알람 화면이 바로',has('알람 끄기',4)); shot('14c_in_app'); tap('15분 뒤에 다시 울리기'); time.sleep(1); ok('화면에서 다시 울리기',not playing() and len(alarms())==1,alarms())
    sh('am start -a android.settings.SETTINGS'); time.sleep(2); soon(); time.sleep(1); shot('14d_no_perm'); ok('권한 없이 다른 앱을 쓰는 중: 누르라는 안내 알림','여기를 누르면' in notifs()); sh('cmd statusbar expand-notifications'); time.sleep(1.5); tap('여기를 누르면*'); ok('알림을 누르면 알람 화면',has('알람 끄기',4)); sh('cmd statusbar collapse'); tap('15분 뒤에 다시 울리기'); time.sleep(1)
    sh(f'appops set {P} SYSTEM_ALERT_WINDOW allow'); sh('am start -a android.settings.SETTINGS'); time.sleep(2); soon(); ok('권한을 켜면 다른 앱을 쓰는 중에도 알람 화면이 바로',has('알람 끄기',4)); time.sleep(2); shot('14e_over_other_app'); tap('15분 뒤에 다시 울리기'); time.sleep(1); fresh(); ok('권한이 있으면 안내가 사라져요',not has('알람 화면이 바로 뜨게 해 주세요'))
def alarm2():
    "알람: 미루기·끄기·반복·놓침"
    fresh(); i=soon(); shot('14_ring'); ok('울림',playing() and ringing()); sh('cmd statusbar expand-notifications'); time.sleep(1.5); ok('알림에 끄기·미루기 버튼',has('끄기') and has('15분 뒤 다시')); tap('15분 뒤 다시'); sh('cmd statusbar collapse'); time.sleep(1)
    a=alarms(); m=(a[0]['at']/1000-time.time())/60 if a else 0; ok('미루면 정한 간격(15분) 뒤로',a and 13<m<15.5,m); ok('미루면 소리가 멈춰요',not playing())
    fresh(); tap('약 먹기'); tap('월'); tap('화'); tap('수'); tap('목'); tap('금'); tap('1번',scroll=3); tap('저장',scroll=4); a=alarms(); ok('요일 반복 저장',a and a[0]['days']==31,a); fresh(); ok('홈에 평일로 보여요',has('약 먹기 · 평일'))
    home(); soon(); time.sleep(8); app(); r=until(lambda:find('알람 끄기'),8)
    shot('15_alarm_screen'); ok('알람 화면',r); r and tapn(r); time.sleep(1); a=alarms(); ok('끄면 다음 평일로 넘어가요',a and a[0]['at']/1000>time.time() and kst(a[0]['at']).weekday()<5 and not playing(),a)
    soon(); time.sleep(62); ok("'1번'이면 1분 뒤 저절로 멈춤",not playing() and not ringing()); ok('놓친 알람을 알려줘요','놓친 알람' in notifs())
    fresh(); tap('알람 지우기'); tap('지우기'); ok('알람 지우기',alarms()==[] and not pend(),alarms())
def alarm3():
    "알람: 기본 설정·끌 때까지·겹침·재부팅"
    fresh(); tap('설정'); tap('기본 알람 설정',scroll=15); ok('기본 알람 설정 창',has('따로 정하지 않은*',2)); sb=[n for n in nodes() if n['c'].endswith('SeekBar')]
    if sb: b=sb[0]['b']; sh(f'input tap {b[2]-60} {sb[0]["y"]}'); time.sleep(.5)
    tap('끌 때까지',scroll=2); tap('저장',scroll=3); ok('기본 소리 크기 저장','name="vol" value="100"' in pref('alarms') or 'name="vol" value="90"' in pref('alarms'),pref('alarms')[:300])
    vol=lambda:(re.search(r'volume is (\d+)',sh('cmd media_session volume --stream 4 --get')) or [0,'?'])[1]
    v0=vol(); fresh(); 
    for _ in range(2):
        tap('설정'); tap('1분 뒤 시험 알람',scroll=20); time.sleep(6)
    sh('input keyevent 223'); until(playing,80); ok('화면이 꺼져 있어도 정한 시각에 울려요',playing()); ok('정한 크기로 울려요',vol()!=v0,(v0,vol()))
    time.sleep(12); ok('울리는 중 다른 알람: 줄 서서 기다려요',len(alarms())==2 and playing(),alarms())
    shot('16_lock_ring'); time.sleep(65); ok("'끌 때까지'는 1분이 지나도 계속",playing()); sh('input keyevent 224'); time.sleep(1); n=find('알람 끄기'); shot('17_lock_ring_on'); ok('잠금 화면 위에 알람 화면',n); n and tapn(n); time.sleep(2.5); ok('하나를 끄면 기다리던 알람이 바로 이어서 울려요',playing() and len(alarms())==1,alarms()); shot('17b_next_ring'); tap('5분 뒤에*'); time.sleep(2); ok('이어서 울린 알람을 미루면 조용해지고 5분 뒤로',not playing() and len(alarms())==1 and alarms()[0]['at']/1000>time.time()+240,alarms()); ok('끄면 폰 알람 음량이 원래대로',vol()==v0 and not playing(),(v0,vol()))
    sh('wm dismiss-keyguard'); 
    sh(f'am force-stop {P}'); time.sleep(1); sh(f'am broadcast -a android.intent.action.BOOT_COMPLETED -n {P}/.Alerts -f 0x20'); time.sleep(3); ok('폰을 껐다 켜도 알람 유지',pend(),sh('dumpsys alarm | grep -i voicememo | head -8'))
    adb('install','-r','mock.apk',t=120); time.sleep(5); ok('앱을 업데이트해도 알람·메모 유지',pend() and len(alarms())==1 and int(sql('select count(*) from memo'))>5)
def memo():
    "메모 고치기·삭제"
    fresh(); [ (tap('알람 지우기'),tap('지우기')) for _ in alarms()]; tap('기록'); write('T_alarm'); done(); n=len(alarms()); tap('기록'); tap('T_alarm*'); shot('18_memo'); tap('고치기',scroll=2); time.sleep(1); sh('input keyevent 123'); sh('input text %sT_x'); tap('고치고 다시 정리하기'); time.sleep(3); ok('메모를 고치고 다시 정리해도 알람이 겹치지 않아요',len(alarms())==n==1,(n,alarms()))
    c=int(sql('select count(*) from memo')); fresh(); tap('기록'); tap('T_alarm*'); tap('메모 삭제',scroll=3); time.sleep(.5); tap('삭제',last=True); time.sleep(1); ok('메모를 지우면 알람도 같이',int(sql('select count(*) from memo'))==c-1 and alarms()==[],(c,alarms()))
def size():
    "화면 크기"
    fresh(); d=lambda:find('풀') or find('분리수거')
    shot('23_normal'); h={}
    for w in('작게','크게','보통'):
        tap('설정'); tap(w); time.sleep(2); ok(f"'{w}'로 바꾸면 설정 창이 그대로 열려 있어요",has('화면 크기*',2)); shot('24_set_'+{'작게':'s','크게':'l','보통':'m'}[w]); back(); time.sleep(.5); n=nodes(); g=find('기록',n); v=find('눌러서 말하기',n); h[w]=(g['b'][3]-g['b'][1],v['b']); shot('25_home_'+{'작게':'s','크게':'l','보통':'m'}[w])
    ok('크기가 실제로 달라져요',h['작게'][0]<h['보통'][0]<h['크게'][0],h)
    tap('눌러서 말하기'); time.sleep(2); ok('작아진 젖소 버튼으로 녹음',has('다 말했어요',2)); tap('취소')
def big():
    "많은 항목·화면"
    write('T_many'); done(); fresh(); shot('19_many'); ok('30개가 한 번에 들어와도 정상',int(sql("select count(*) from item where text like '물건%'"))==30); sh('settings put system font_scale 1.5'); time.sleep(2); fresh(); shot('20_bigfont'); ok('글자를 크게 해도 열려요',has('설정')); tap('설정'); shot('21_bigfont_settings'); back(); sh('settings put system font_scale 1.0'); time.sleep(1); sh('cmd uimode night yes'); fresh(); shot('22_dark'); ok('다크 모드에서도 열려요',has('설정')); sh('cmd uimode night no')
ONLY=[x for x in os.environ.get('ONLY','').split(',') if x]
for f in(setup,nokey,key,actions,check,itemmenu,cal,cats,errors,rec,quick,widgets,brief,alarm1,alarmpop,alarm2,alarm3,memo,size,big):
    if not ONLY or f.__name__ in ONLY: sect(f)
cr=adb('logcat','-d','-b','crash'); ok('점검 내내 앱이 꺼진 적 없음',P not in cr,cr[:1500]); anr=sh('logcat -d | grep -i "ANR in '+P+'"'); ok('멈춤(ANR) 없음',not anr.strip(),anr[:300])
f=[r for r in R if not r[0]]; open('shots/result.txt','w').write('\n'.join(('PASS ' if a else 'FAIL ')+b+('' if a else ' | '+c.replace('\n',' ')) for a,b,c in R)+f'\n합계 {len(R)}개 중 통과 {len(R)-len(f)}\n'+(cr if P in cr else ''))
