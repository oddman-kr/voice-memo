# 연동 서버 점검 (실제 서버에 시험 계정을 만들고 끝나면 지워요)
import json,urllib.request as U,urllib.error,uuid,time,sys
S='https://tognnsgghtmnwfwksegp.supabase.co/functions/v1/eumme-sync'
def call(t,a,**k):
    r=U.Request(S,json.dumps({'action':a,**k}).encode(),{'Content-Type':'application/json','x-region':'ap-northeast-2',**({'x-eumme-token':t} if t else {})})
    try: return 200,json.load(U.urlopen(r,timeout=40))
    except urllib.error.HTTPError as e:
        b=e.read()
        try: return e.code,json.loads(b)
        except Exception: return e.code,b[:300]
bad=0
def ok(n,c,x=''):
    global bad; bad+=not c; print('PASS' if c else 'FAIL',n,'' if c else x)
u=lambda:str(uuid.uuid4())
if __name__=='__main__':
    s,A=call(None,'open',name='시험A',label='폰A'); ok('계정 만들기',s==200,(s,A)); 
    if s!=200: sys.exit(1)
    s,B=call(None,'open',name='시험B',label='폰B'); a,b=A['token'],B['token']
    ok('토큰 없으면 막힘',call(None,'sync')[0]==401); ok('틀린 토큰 막힘',call('0'*64,'sync')[0]==401)
    i,m=u(),u()
    s,r=call(a,'sync',since=0,push=[{'id':m,'type':'memo','patch':{'transcript':'건전지 사기','status':'done'}},{'id':i,'type':'item','patch':{'memo':m,'text':'건전지','done':False}}]); ok('올리기',s==200 and len(r['recs'])==2,(s,r)); q=r['seq']
    s,p=call(a,'pair_new'); ok('연결 숫자',s==200 and len(p['code'])==8,p)
    ok('틀린 숫자',call(None,'pair_claim',code='00000000')[0]==404)
    s,W=call(None,'pair_claim',code=p['code'],label='크롬'); w=W.get('token'); ok('PC 연결',s==200 and W['acct']==A['acct'],W)
    ok('숫자는 한 번만',call(None,'pair_claim',code=p['code'])[0]==404)
    s,r=call(w,'sync',since=0); ok('PC에서 보임',len(r['recs'])==2,r)
    call(w,'sync',since=q,push=[{'id':i,'type':'item','patch':{'done':True}}]); s,r=call(a,'sync',since=q,push=[{'id':i,'type':'item','patch':{'text':'건전지 AA'}}])
    ok('동시에 다른 칸을 고쳐도 둘 다 남음',r['recs'][0]['data']=={'memo':m,'text':'건전지 AA','done':True},r['recs']); q=r['seq']
    s,r=call(a,'sync',since=q,push=[{'id':i,'type':'item','patch':{'done':True}}]); ok('같은 값이면 안 바뀜',r['seq']==q and not r['recs'],r)
    f=u(); s,r=call(a,'up',id=f,size=5); ok('올릴 주소',s==200,(s,r))
    for k in('file','thumb'):
        try: U.urlopen(U.Request(r[k],b'hello',{'Content-Type':'image/jpeg','x-upsert':'true'},method='PUT'),timeout=30)
        except urllib.error.HTTPError as e: ok('파일 올리기 '+k,0,e.read())
    call(a,'sync',push=[{'id':f,'type':'att','patch':{'up':True}}])
    s,r=call(w,'down',ids=[f]); ok('PC에서 파일 받기',U.urlopen(r['urls'][f]).read()==b'hello',r)
    s,r=call(b,'down',ids=[f]); ok('남은 내 파일을 못 받음',not r.get('urls'),r)
    ok('너무 큰 파일',call(a,'up',id=u(),size=60<<20)[0]==413)
    s,r=call(b,'sync',since=0); ok('남에게는 안 보임',s==200 and r['recs']==[],r)
    s,v=call(a,'invite_new',name='정열',nick='엄마',rel='부모님',allow_alarm=True); ok('초대',s==200,v); c=v['code']
    ok('내 초대는 내가 못 씀',call(a,'invite_accept',code=c)[0]==400)
    ok('초대 미리보기',call(None,'invite_peek',code=c)[1].get('name')=='정열')
    s,r=call(b,'invite_accept',code=c[:4]+'-'+c[4:].lower(),name='순이',allow_todo=True,allow_alarm=False); ok('수락',s==200 and r['friends'][0]['nick']=='정열' and r['friends'][0]['can_alarm'] is True,r)
    ok('초대는 한 번만',call(b,'invite_accept',code=c)[0]==404)
    ok('알람 꺼 두면 막힘',call(a,'send',to=B['acct'],id=u(),kind='alarm',data={'text':'약','at':time.time()*1000+9e5})[0]==403)
    call(b,'friend_set',id=A['acct'],allow_alarm=True); x=u(); s,r=call(a,'send',to=B['acct'],id=x,kind='alarm',data={'text':'약','at':time.time()*1000+9e5}); ok('알람 보내기',s==200,r)
    s,r=call(b,'sync',since=0); ok('상대가 받음',len(r['posts'])==1 and r['posts'][0]['data']['text']=='약' and not r['posts'][0]['mine'],r)
    call(b,'post_set',id=x,state='got'); s,r=call(a,'sync',since=0); ok('받았다고 보임',r['posts'][0]['state']=='got',r['posts'])
    call(a,'post_set',id=x,state='done'); ok('보낸 사람은 상태를 못 바꿈',call(a,'sync')[1]['posts'][0]['state']=='got')
    call(b,'friend_drop',id=A['acct']); ok('끊으면 못 보냄',call(a,'send',to=B['acct'],id=u(),kind='todo',data={'text':'x'})[0]==403); ok('양쪽에서 사라짐',call(a,'sync')[1]['friends']==[])
    call(a,'sync',push=[{'id':f,'type':'att','del':True}]); s,r=call(a,'down',ids=[f]); ok('지우면 파일도 사라짐',not r.get('urls'),r)
    s,d=call(a,'devices'); ok('기기 목록',len(d['devices'])==2,d); wd=[z['id'] for z in d['devices'] if z['kind']=='web'][0]
    ok('PC는 다른 기기를 못 끊음',call(w,'device_drop',id=d['devices'][0]['id'])[0]==403); ok('PC는 전체 삭제 못함',call(w,'wipe')[0]==403)
    call(a,'device_drop',id=wd); ok('끊으면 PC가 못 봄',call(w,'sync')[0]==401)
    t0=time.time(); s,r=call(a,'sync',push=[{'id':u(),'type':'item','patch':{'text':f'많은 것 {n}','note':'가'*200}} for n in range(500)]); ok('500개 한 번에 10초 안',s==200 and time.time()-t0<10,(s,time.time()-t0)); print('500개',round(time.time()-t0,1),'초')
    ok('모두 지우기',call(a,'wipe')[0]==200 and call(b,'wipe')[0]==200 and call(a,'sync')[0]==401)
    print('문제',bad); sys.exit(bool(bad))
