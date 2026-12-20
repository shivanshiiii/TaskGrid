import http from 'k6/http';
import {check,sleep} from 'k6';
import {Rate,Trend} from 'k6/metrics';
const base=__ENV.BASE_URL||'http://localhost:3000';
const token=__ENV.TOKEN;
export const options={scenarios:{mixed:{executor:'constant-vus',vus:Number(__ENV.VUS||5),duration:__ENV.DURATION||'30s'}},thresholds:{http_req_failed:['rate<0.05']}};
const errors=new Rate('taskgrid_submission_errors');
const submitLatency=new Trend('taskgrid_submit_ms',true);
export default function(){
 if(!token)throw new Error('Set TOKEN to an authenticated JWT');
 const headers={Authorization:'Bearer '+token,'Content-Type':'application/json','Idempotency-Key':`k6-${__VU}-${__ITER}-${Date.now()}`};
 const response=http.post(base+'/api/v1/tasks',JSON.stringify({name:'Benchmark prime task',type:'PRIMES',payload:{limit:Number(__ENV.PRIME_LIMIT||500000)},priority:5,maxRetries:0,timeoutSeconds:30}),{headers});
 submitLatency.add(response.timings.duration);errors.add(response.status!==201);
 if(check(response,{'submitted':r=>r.status===201})){http.get(base+'/api/v1/tasks/'+response.json('id'),{headers});}
 sleep(Number(__ENV.THINK_TIME||1));
}
