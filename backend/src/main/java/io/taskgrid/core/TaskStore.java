package io.taskgrid.core;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@Service @org.springframework.context.annotation.Profile("!gateway")
public class TaskStore {
 public final JdbcTemplate db;
 private final Json json;
 public TaskStore(JdbcTemplate db,Json json){this.db=db;this.json=json;}
 public static final String READY="('PENDING','SCHEDULED','RETRYING')";
 public static final String PUBLIC_COLUMNS="id,owner_id,name,description,type,payload::text as payload,priority,status,scheduled_at,created_at,started_at,completed_at,retry_count,max_retries,timeout_seconds,result::text as result,error,version,worker_id";
 public Map<String,Object> one(String sql,Object... args){var rows=db.queryForList(sql,args);return rows.isEmpty()?null:rows.getFirst();}
 public Map<String,Object> present(Map<String,Object> row){
  if(row==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Task not found");
  var result=new LinkedHashMap<>(row);
  for(String key:List.of("payload","result"))if(result.get(key)!=null)result.put(key,json.tree(result.get(key).toString()));
  return result;
 }
 public void audit(UUID user,UUID task,String action){db.update("INSERT INTO audit_logs(user_id,task_id,action) VALUES(?,?,?)",user,task,action);}
 public void outbox(UUID task,UUID dispatch,String routing){db.update("INSERT INTO outbox_events(id,task_id,routing_key,payload) VALUES(?,?,?,?)",UUID.randomUUID(),task,routing,json.write(new Wire(task,dispatch)));}
 @Transactional
 public Map<String,Object> claim(Wire event,UUID worker){
  UUID attempt=UUID.randomUUID();
  var row=one("UPDATE tasks SET status='RUNNING',worker_id=?,attempt_token=?,started_at=now(),lease_until=now()+make_interval(secs=>timeout_seconds+15),version=version+1 WHERE id=? AND status='QUEUED' AND dispatch_token=? RETURNING id,type,payload::text as payload,timeout_seconds,attempt_token",worker,attempt,event.taskId(),event.dispatchToken());
  if(row!=null)db.update("INSERT INTO task_executions(id,task_id,worker_id,status) VALUES(?,?,?,'RUNNING')",attempt,event.taskId(),worker);
  return row;
 }
 public boolean owns(UUID task,UUID token){return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM tasks WHERE id=? AND status='RUNNING' AND attempt_token=?)",Boolean.class,task,token));}
 @Transactional
 public boolean complete(UUID task,UUID attempt,Handlers.Output output){
  int n=db.update("UPDATE tasks SET status='COMPLETED',result=CAST(? AS jsonb),error=NULL,completed_at=now(),lease_until=NULL,version=version+1 WHERE id=? AND status='RUNNING' AND attempt_token=?",json.write(output.result()),task,attempt);
  if(n==0)return false;
  if(output.artifact()!=null)db.update("INSERT INTO task_artifacts(task_id,filename,content_type,content) VALUES(?,'report.csv','text/csv',?) ON CONFLICT(task_id) DO UPDATE SET content=excluded.content",task,output.artifact());
  db.update("UPDATE task_executions SET status='COMPLETED',finished_at=now(),result=CAST(? AS jsonb) WHERE id=?",json.write(output.result()),attempt);
  db.update("UPDATE workers SET completed=completed+1 WHERE id=(SELECT worker_id FROM tasks WHERE id=?)",task);
  return true;
 }
 @Transactional
 public boolean fail(UUID task,UUID attempt,String error,boolean retryable){
  var row=one("SELECT retry_count,max_retries,worker_id,dispatch_token FROM tasks WHERE id=? AND status='RUNNING' AND attempt_token=? FOR UPDATE",task,attempt);
  if(row==null)return false;
  int count=(Integer)row.get("retry_count"),max=(Integer)row.get("max_retries");
  boolean retry=retryable&&count<max;String state=retry?"RETRYING":retryable?"DEAD_LETTERED":"FAILED";
  if(!Policy.allows(Policy.State.RUNNING,Policy.State.valueOf(state)))throw new IllegalStateException();
  Instant next=Instant.now().plusSeconds(Policy.retryDelay(count,ThreadLocalRandom.current()));
  db.update("UPDATE tasks SET status=?,error=?,retry_count=?,scheduled_at=CASE WHEN ? THEN ? ELSE scheduled_at END,completed_at=CASE WHEN ? THEN NULL ELSE now() END,lease_until=NULL,version=version+1 WHERE id=?",state,error,retry?count+1:count,retry,Timestamp.from(next),retry,task);
  db.update("UPDATE task_executions SET status=?,error=?,finished_at=now() WHERE id=?",state,error,attempt);
  db.update("UPDATE workers SET failed=failed+1 WHERE id=?",row.get("worker_id"));
  if(retry)db.update("INSERT INTO retry_history(task_id,attempt,reason,next_at) VALUES(?,?,?,?)",task,count+1,error,Timestamp.from(next));
  if(state.equals("DEAD_LETTERED"))outbox(task,(UUID)row.get("dispatch_token"),Messaging.DEAD);
  return true;
 }
}
