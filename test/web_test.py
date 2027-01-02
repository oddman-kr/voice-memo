# PC 웹 점검: 실제 서버에 시험 계정을 만들어 폰 역할을 하면서 브라우저로 눌러 봐요
import sys,os,json,time,threading,http.server,functools,datetime as D,uuid,io
sys.path.insert(0,'test'); import server_test as T
from server_test import call,ok,u
from playwright.sync_api import sync_playwright
os.makedirs('shots',exist_ok=True)
H=functools.partial(http.server.SimpleHTTPRequestHandler,directory='docs'); H.log_message=lambda *a:0
class Q(http.server.SimpleHTTPRequestHandler):
    def __init__(s,*a,**k): super().__init__(*a,directory='docs',**k)
    def log_message(s,*a): pass
srv=http.server.ThreadingHTTPServer(('127.0.0.1',8123),Q); threading.Thread(target=srv.serve_forever,daemon=True).start()
A=call(None,'open',name='정열',label='폰')[1]; B=call(None,'open',name='순이',label='엄마폰')[1]; a,b=A['token'],B['token']
now=int(time.time()*1000); day=lambda n:(D.date.today()+D.timedelta(n)).isoformat()
push=[]; I={}
def item(k,text,cat='할 일',due=None,**x): I[k]=u(); push.append({'id':I[k],'type':'item','patch':dict(memo=x.pop('memo',None),category=cat,text=text,due=due,amount=None,person=None,done=False,created=now-len(push)*9e5,repeat=None,place=None,note=None)|x})
m=u(); push.append({'id':m,'type':'memo','patch':dict(transcript='다이소에서 건전지랑 수세미 사고 금요일까지 보고서 내기, 엄마한테 5만원 보내기',created=now-3e6,duration=0,kind='text',status='done',title=None,summary=None,actions=None,error=None)})
push.append({'id':u(),'type':'memo','patch':dict(transcript='',created=now-9e7,duration=7400,kind='memo',status='done',title=None,summary=None,actions='알람: 내일 오전 7:00 · 출근',error=None)})
item('late','도시가스 점검 예약','할 일',day(-2)); item('rep','분기 보고서 초안 내기','할 일',day(0)+' 15:00',memo=m,note='표는 작년 것 그대로 쓰고 숫자만 바꾸기'); item('money','엄마한테 용돈 보내기','송금',day(0),amount='50,000원',memo=m)
item('bat','건전지 AA 4개','다이소',memo=m); item('sponge','수세미','다이소',memo=m); item('tissue','휴지 30롤','쿠팡',day(1)); item('trash','분리수거 내놓기','할 일',day(4),repeat='weekly'); item('x','<img src=x onerror=alert(1)> 태그 글','기타'); item('long','아주 긴 글 '*60,'기타',note='줄1\n줄2'); item('dn','끝낸 일','할 일',done=True); item('mom','약국 들르기','할 일',day(2),sender='순이')
for n in range(150): item(f'n{n}',f'쌓인 일 {n}','기타',day(20+n%9))
push.append({'id':u(),'type':'alarm','patch':{'at':now+5e7,'label':'출근','days':31,'armed':True}})
call(a,'sync',push=push)
c=call(a,'invite_new',name='정열',nick='엄마',rel='부모님',allow_alarm=True)[1]['code']; call(b,'invite_accept',code=c,name='순이',allow_alarm=True)
def phone(since=0): 
    out={};s=since
    while 1:
        r=call(a,'sync',since=s)[1]
        for x in r['recs']: out[x['id']]=x
        s=r['seq']
        if not r['more']: return out
errs=[]
def until(f,sec=12):
    e=time.time()+sec
    while time.time()<e:
        try:
            if f(): return True
        except Exception: pass
        p.wait_for_timeout(500)
    return False
photo=lambda w:[x['data'] for x in phone().values() if x['type']=='att' and x.get('data',{}).get('w')==w and x['data']['up']]
with sync_playwright() as pw:
    br=pw.chromium.launch(args=['--ignore-certificate-errors'] if os.environ.get('HTTPS_PROXY') else [],proxy={'server':os.environ['HTTPS_PROXY'],'bypass':'127.0.0.1'} if os.environ.get('HTTPS_PROXY') else None)
    cx=br.new_context(viewport={'width':1360,'height':860},locale='ko-KR',timezone_id='Asia/Seoul',permissions=['clipboard-read','clipboard-write'],ignore_https_errors=True); p=cx.new_page()
    p.on('pageerror',lambda e:errs.append(str(e))); p.on('console',lambda m:m.type=='error' and errs.append(m.text)); p.on('dialog',lambda d:(d.type!='beforeunload' and errs.append('dialog '+d.message),d.accept()))
    p.on('requestfailed',lambda r:print('요청 실패',r.url[:90],r.failure))
    p.goto('http://127.0.0.1:8123/'); p.wait_for_timeout(1500); p.screenshot(path='shots/w0_gate.png')
    p.fill('.num','11111111'); t0=time.time(); p.wait_for_selector('.err:text-matches("다르|많이")'); print('응답',round(time.time()-t0,1),'초'); ok('틀린 숫자 안내','숫자가 다르' in p.inner_text('.err'),p.inner_text('.err'))
    code=call(a,'pair_new')[1]['code']; p.fill('.num',code); p.wait_for_selector('.it',timeout=20000); p.wait_for_timeout(1500); p.screenshot(path='shots/w1_all.png')
    ok('목록이 보임',p.locator('.it').count()>=80,p.locator('.it').count()); ok('태그가 글로 보임',p.locator('.tt img').count()==0)
    p.evaluate("document.querySelector('.scroll').scrollTo(0,1e6)"); p.wait_for_timeout(600); ok('아래로 내리면 더 나옴',p.locator('.it').count()>100,p.locator('.it').count()); p.evaluate("document.querySelector('.scroll').scrollTo(0,0)")
    p.fill('.comp textarea','내일 3시 치과 예약'); ok('날짜를 바로 알아봄','내일 오후 3:00' in p.inner_text('.comp .see'),p.inner_text('.comp .see')); p.screenshot(path='shots/w2_comp.png')
    p.press('.comp textarea','Enter'); p.fill('.comp textarea','쿠팡에서 물티슈\n엄마한테 3만원 보내기'); p.press('.comp textarea','Enter'); p.wait_for_timeout(2500)
    R=phone(); g=lambda t:[x['data'] for x in R.values() if x['type']=='item' and not x.get('del') and x['data'].get('text')==t]
    ok('PC에서 적은 것이 폰으로',g('치과 예약') and g('치과 예약')[0]['due']==day(1)+' 15:00',g('치과 예약')); ok('여러 줄은 따로, 분류 자동',g('물티슈')[0]['category']=='쿠팡' and g('엄마한테 3만원 보내기')[0]['category']=='송금' and g('엄마한테 3만원 보내기')[0]['amount']=='30,000원',(g('물티슈'),g('엄마한테 3만원 보내기')))
    t0=time.time(); call(a,'sync',push=[{'id':I['bat'],'type':'item','patch':{'text':'건전지 AAA 8개'}}]); p.wait_for_selector('text=건전지 AAA 8개',timeout=15000); print('폰→PC 반영',round(time.time()-t0,1),'초'); ok('폰에서 고치면 바로 보임',time.time()-t0<6,time.time()-t0)
    p.click('.it .tt:has-text("분기 보고서")'); p.wait_for_selector('.pane .note'); p.wait_for_timeout(300); p.screenshot(path='shots/w3_pane.png')
    p.click('.pane .note'); p.keyboard.press('End'); p.keyboard.type(' 그리고 금요일 전에 한 번 더 보기',delay=15); 
    call(a,'sync',push=[{'id':I['sponge'],'type':'item','patch':{'text':'초록 수세미'}}]); p.wait_for_timeout(1500); p.keyboard.type('!!'); p.wait_for_timeout(2500)
    v=phone()[I['rep']]['data']['note']; ok('적는 중에 폰이 바꿔도 글이 안 깨짐',v.endswith('한 번 더 보기!!') and '숫자만 바꾸기' in v,v)
    p.fill('#f-due',day(3)); p.dispatch_event('#f-due','change'); ok('날짜 고치기',until(lambda:phone()[I['rep']]['data']['due']==day(3)+' 15:00'))
    # 첨부
    p.evaluate("""async()=>{const c=document.createElement('canvas');c.width=3000;c.height=2000;const g=c.getContext('2d');g.fillStyle='#ffb3c1';g.fillRect(0,0,3000,2000);g.fillStyle='#1e1e24';g.font='300px sans-serif';g.fillText('PHOTO',900,1100);const b=await new Promise(r=>c.toBlob(r,'image/png'));const d=new DataTransfer();d.items.add(new File([b],'고지서.png',{type:'image/png'}));for(const t of['dragenter','dragover'])dispatchEvent(new DragEvent(t,{dataTransfer:d,bubbles:true,cancelable:true}));window.__d=d}"""); p.wait_for_timeout(200); p.screenshot(path='shots/w4_drop.png'); p.evaluate("dispatchEvent(new DragEvent('drop',{dataTransfer:window.__d,bubbles:true,cancelable:true}))"); p.wait_for_timeout(7000)
    at=[x for x in phone().values() if x['type']=='att' and not x.get('del')]; ok('끌어다 놓은 사진이 올라감',len(at)==1 and at[0]['data']['up'] and at[0]['data']['owner']==I['rep'] and at[0]['data']['w']==2048,at)
    p.screenshot(path='shots/w5_pic.png'); p.click('.pane .pic'); p.wait_for_timeout(1500); ok('크게 보기',p.evaluate("document.querySelector('.view img')?.naturalWidth")==2048); p.screenshot(path='shots/w6_view.png'); p.keyboard.press('Escape'); p.wait_for_timeout(200); ok('Esc로 사진만 닫힘',p.locator('.view').count()==0 and p.locator('.pane').count()==1)
    p.reload(); p.wait_for_selector('.it'); p.wait_for_timeout(3500); ok('새로 열어도 연결 유지·사진 보임',p.evaluate("[...document.querySelectorAll('.it .pic img')].some(i=>i.naturalWidth>100)"))
    # 붙여넣기: 파일이 아니라 클립보드에 그림 데이터만 있을 때 (캡처와 같음)
    CP="""async([c,tx,html])=>{const k=document.createElement('canvas');k.width=640;k.height=400;const g=k.getContext('2d');g.fillStyle=c;g.fillRect(0,0,640,400);const b=await new Promise(r=>k.toBlob(r,'image/png'));const o={};if(html)o['text/html']=new Blob(['<meta charset=utf-8><img src="'+k.toDataURL('image/png')+'">'],{type:'text/html'});else o['image/png']=b;if(tx)o['text/plain']=new Blob([tx],{type:'text/plain'});await navigator.clipboard.write([new ClipboardItem(o)])}"""
    p.evaluate('document.activeElement.blur()'); p.evaluate(CP,['#3182f6',None,False]); p.keyboard.press('Control+v'); p.wait_for_timeout(900); ok('빈 곳에서 캡처 붙여넣기',p.locator('.comp .pic img').count()==1); p.screenshot(path='shots/w5b_paste.png'); p.click('.comp .btn.primary'); ok('캡처가 사진 메모로 저장',until(lambda:len(photo(640))==1 and '캡처' in photo(640)[0]['name']),photo(640))
    p.click('.side .nav:has-text("다이소")'); p.click('.it .tt:has-text("수세미")'); p.evaluate('document.activeElement.blur()'); p.evaluate(CP,['#119e7a',None,False]); p.keyboard.press('Control+v'); ok('열어 둔 메모에 붙여넣기',until(lambda:len(photo(640))==2) and p.locator('.pane .pic').count()==1); p.keyboard.press('Escape'); p.click('.side .nav >> nth=1')
    p.evaluate('document.activeElement.blur()'); p.evaluate(CP,['#d99a00',None,True]); p.keyboard.press('Control+v'); p.wait_for_timeout(900); print('글 속 그림 붙여넣기:',p.locator('.comp .pic img').count()); [p.click('.comp .pic .x') for _ in range(p.locator('.comp .pic').count())]
    p.click('.comp textarea'); p.evaluate(CP,['#d99a00','엑셀에서 복사한 글',False]); p.keyboard.press('Control+v'); p.wait_for_timeout(500); ok('글과 그림이 같이 있으면 적는 칸엔 글',p.input_value('.comp textarea')=='엑셀에서 복사한 글' and p.locator('.comp .pic').count()==0,p.input_value('.comp textarea')); p.fill('.comp textarea',''); p.evaluate('document.activeElement.blur()')
    # 완료·되돌리기·지우기
    r=p.locator('.it',has_text='도시가스 점검'); r.locator('.ck').click(); p.click('.snack button'); p.wait_for_timeout(3000); ok('완료 되돌리기',phone()[I['late']]['data']['done'] is False)
    r=p.locator('.it',has_text='도시가스 점검'); r.hover(); r.locator('[aria-label=지우기]').click(); p.wait_for_timeout(1200); ok('지운 직후엔 아직 남아 있음',not phone()[I['late']].get('del')); ok('화면에서는 사라짐',p.locator('.it',has_text='도시가스 점검').count()==0); ok('잠시 뒤 폰에서도 지워짐',until(lambda:phone()[I['late']].get('del'),16))
    p.keyboard.press('/'); p.keyboard.type('휴지'); p.wait_for_timeout(300); ok('찾기',p.locator('.it').count()==1 and p.locator('mark').count()>=1); p.screenshot(path='shots/w7_find.png'); p.keyboard.press('Escape')
    p.click('.it .tt:has-text("쌓인 일 0")'); p.keyboard.press('Escape'); p.locator('.it',has_text='쌓인 일 9').first.click(modifiers=['Control']); p.locator('.it',has_text='쌓인 일 18').first.click(modifiers=['Shift']); n=p.locator('.it.sel').count(); ok('여러 개 고르기',n>=2 and p.locator('.bulk').count()==1,n); p.screenshot(path='shots/w8_bulk.png'); p.click('.bulk .primary'); p.wait_for_timeout(1500)
    p.click('text=함께하는 사람'); p.wait_for_timeout(400); p.click('.person .btn:has-text("보내기")'); p.fill('dialog input[maxlength="300"]','저녁 약 드세요'); p.click('dialog .seg button:has-text("알람")'); p.screenshot(path='shots/w9_send.png'); p.click('dialog .end .primary'); until(lambda:call(b,'sync')[1]['posts'])
    r=call(b,'sync')[1]; ok('PC에서 알람 보내기',len(r['posts'])==1 and r['posts'][0]['kind']=='alarm',r['posts']); call(b,'post_set',id=r['posts'][0]['id'],state='got'); ok('받음 표시',until(lambda:p.locator('.mt:has-text("받음")').count()>=1)); p.screenshot(path='shots/w10_people.png')
    p.click('text=초대하기'); p.fill('dialog input >> nth=1','지훈'); p.click('dialog .end .primary'); p.wait_for_selector('.code'); p.screenshot(path='shots/w11_invite.png'); ic=p.inner_text('dialog .code'); p.click('dialog:has(.code) .btn:has-text("닫기")')
    for v,nm in(('메모 기록','w12_memos'),('사진·영상','w13_pics'),('알람','w14_alarm'),('오늘','w15_today'),('완료한 것','w16_done'),('설정','w17_set')): p.click(f'.side .nav:has-text("{nm and v}") >> nth=0'); p.wait_for_timeout(500); p.screenshot(path=f'shots/{nm}.png')
    p.click('.seg button:has-text("어둡게")'); p.click('.side .nav >> nth=1'); p.click('.it >> nth=2'); p.wait_for_timeout(900); p.screenshot(path='shots/w18_dark.png')
    q=cx.new_page(); q.set_viewport_size({'width':390,'height':800}); q.goto('http://127.0.0.1:8123/'); q.wait_for_selector('.it'); q.wait_for_timeout(1200); q.screenshot(path='shots/w19_m.png'); ok('좁은 화면 가로 넘침 없음',q.evaluate('document.documentElement.scrollWidth<=innerWidth')); q.click('[aria-label=메뉴] >> nth=1') if 0 else q.click('button.only-m'); q.wait_for_timeout(400); q.screenshot(path='shots/w20_mnav.png'); q.click('.side .nav >> nth=1'); q.click('.it >> nth=1'); q.wait_for_timeout(500); q.screenshot(path='shots/w21_mpane.png'); q.close()
    i=br.new_context(ignore_https_errors=True,viewport={'width':390,'height':760},user_agent='Mozilla/5.0 (Linux; Android 14; SM-S921N) Chrome/130 Mobile').new_page(); i.goto('http://127.0.0.1:8123/#i='+ic); i.wait_for_selector('.code'); i.wait_for_timeout(500); i.screenshot(path='shots/w22_inv.png'); ok('초대 화면','정열' in i.inner_text('h1'))
    d=[x for x in call(a,'devices')[1]['devices'] if x['kind']=='web'][0]; call(a,'device_drop',id=d['id']); p.wait_for_selector('.num',timeout=10000); ok('폰에서 끊으면 PC가 바로 잠김','끊었어요' in p.inner_text('.err'))
    br.close()
bad=[e for e in errs if '404' not in e and '401' not in e]; ok('화면 오류 없음',not bad,bad[:5])
call(a,'wipe'); call(b,'wipe'); print('문제',T.bad); sys.exit(bool(T.bad))
