"""Run against the real Compose deployment; no third-party Python packages."""
import json,uuid,time,urllib.request,urllib.error,os
base=os.getenv('TASKGRID_URL','http://localhost:3000')+'/api/v1'
def call(method,path,data=None,token=None,key=None,expect=None):
    headers={'Content-Type':'application/json'}
    if token: headers['Authorization']='Bearer '+token
    if key: headers['Idempotency-Key']=key
    req=urllib.request.Request(base+path,data=json.dumps(data).encode() if data is not None else None,headers=headers,method=method)
    try:
        with urllib.request.urlopen(req,timeout=20) as r:
            if expect is not None: raise AssertionError(f"{path}: expected {expect}, got {r.status}")
            return json.loads(r.read()) if r.status!=204 else None
    except urllib.error.HTTPError as e:
        if e.code==expect:return None
        raise RuntimeError(f'{path}: {e.code} {e.read().decode()}') from e
def new_user():
    credentials={'email':str(uuid.uuid4())+'@example.test','password':'SmokeTestPass123'}
    call('POST','/auth/register',credentials)
    return call('POST','/auth/login',credentials)['token']
a,b=new_user(),new_user()
payload={'name':'Smoke prime computation','description':'Automated integration smoke','type':'PRIMES','payload':{'limit':20},'priority':5,'timeoutSeconds':30,'maxRetries':1}
key=str(uuid.uuid4())
t=call('POST','/tasks',payload,a,key)
assert call('POST','/tasks',payload,a,key)['id']==t['id']
call('GET','/tasks/'+t['id'],token=b,expect=404)
call('GET','/workers',token=b,expect=403)
bad={**payload,'payload':{'limit':999999999}}
call('POST','/tasks',bad,a,expect=400)
for _ in range(60):
    task=call('GET','/tasks/'+t['id'],token=a)
    if task['status']=='COMPLETED':break
    if task['status'] in ('FAILED','DEAD_LETTERED'):raise RuntimeError(task)
    time.sleep(1)
else:raise RuntimeError('Task did not complete')
assert task['result']['primeCount']==8
scheduled=call('POST','/tasks',{**payload,'scheduledAt':'2099-01-01T00:00:00Z'},a)
assert call('POST','/tasks/'+scheduled['id']+'/cancel',token=a)['status']=='CANCELLED'
print('PASS: register, authorization, input limits, idempotent submission, task execution, cancellation')
