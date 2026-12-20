export type Session={token:string;id:string;email:string;role:'ADMIN'|'USER'}
export type Task={id:string;owner_id:string;name:string;description:string;type:string;payload:Record<string,unknown>;priority:number;status:string;scheduled_at:string;created_at:string;started_at:string|null;completed_at:string|null;retry_count:number;max_retries:number;timeout_seconds:number;result:unknown;error:string|null;version:number;worker_id:string|null}
export type Worker={id:string;hostname:string;capacity:number;running:number;completed:number;failed:number;heartbeat_at:string;registered_at:string;status:string}
export type Overview={total:number;pending:number;queued:number;running:number;completed:number;failed:number;cancelled:number;active_workers:number|null;avg_latency:number;p95_latency:number;throughput:number;success_rate:number;priorities:{priority:number;count:number}[]}
export type Point={minute:string;completed:number;failed:number}
export type Latency={minute:string;average:number;p95:number}
export type PageData={items:Task[];total:number;page:number;size:number}
export type Execution={id:string;worker_id:string;started_at:string;finished_at:string|null;status:string;error:string|null}
export type Recurrence={id:string;name:string;cron:string;next_at:string;active:boolean}
export function session():Session|null{try{return JSON.parse(sessionStorage.getItem('taskgrid.session')||'null')}catch{return null}}
export function saveSession(value:Session|null){if(value)sessionStorage.setItem('taskgrid.session',JSON.stringify(value));else sessionStorage.removeItem('taskgrid.session')}
export async function request<T>(path:string,init:RequestInit={}):Promise<T>{
 const headers=new Headers(init.headers);if(init.body)headers.set('Content-Type','application/json')
 const token=session()?.token;if(token)headers.set('Authorization','Bearer '+token)
 const res=await fetch('/api/v1'+path,{...init,headers})
 if(res.status===401&&!path.startsWith('/auth')){saveSession(null);window.dispatchEvent(new Event('taskgrid:logout'))}
 if(!res.ok){const e=await res.json().catch(()=>({error:res.statusText}));throw new Error(e.error||e.message||'Request failed')}
 if(res.status===204)return undefined as T
 return res.json() as Promise<T>
}
export const date=(v:string|null)=>v?new Date(v).toLocaleString():'—'
export const time=(v:string)=>new Date(v).toLocaleTimeString([],{hour:'2-digit',minute:'2-digit'})
export const TYPES:Record<string,string>={PRIMES:'Prime computation',CSV:'CSV processing',CHECKSUM:'SHA-256 checksum',REPORT:'CSV report',EMAIL:'Local email',FAIL:'Failure simulation'}
export const STATES=['PENDING','SCHEDULED','QUEUED','RUNNING','RETRYING','COMPLETED','FAILED','CANCELLED','DEAD_LETTERED']
