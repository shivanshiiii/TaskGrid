package io.taskgrid.scheduler;
import io.taskgrid.core.*;
import java.time.*;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @Profile("scheduler")
public class Scheduler {
 private final TaskStore store;private final Json json;
 public Scheduler(TaskStore store,Json json){this.store=store;this.json=json;}
 @Scheduled(fixedDelay=500) @Transactional public void dispatch(){
  if(!Boolean.TRUE.equals(store.db.queryForObject("SELECT pg_try_advisory_xact_lock(529184)",Boolean.class)))return;
  int queued=store.db.queryForObject("SELECT count(*) FROM tasks WHERE status='QUEUED'",Integer.class);
  int slots=Math.min(32,Math.max(0,256-queued));if(slots==0)return;
  Instant now=Instant.now();
  var candidates=store.db.query("SELECT id,priority,scheduled_at,created_at FROM tasks WHERE status IN "+TaskStore.READY+" AND scheduled_at<=? ORDER BY priority+floor(extract(epoch from (? - scheduled_at))/60) DESC,scheduled_at,created_at,id LIMIT 1000 FOR UPDATE SKIP LOCKED", (rs,i)->new Policy.Candidate(rs.getObject(1,UUID.class),rs.getInt(2),rs.getTimestamp(3).toInstant(),rs.getTimestamp(4).toInstant()),Timestamp.from(now),Timestamp.from(now));
  var heap=Policy.heap(candidates,now);
  while(slots-->0&&!heap.isEmpty()){
   var item=heap.poll();UUID dispatch=UUID.randomUUID();
   int n=store.db.update("UPDATE tasks SET status='QUEUED',dispatch_token=?,version=version+1 WHERE id=? AND status IN "+TaskStore.READY+" AND scheduled_at<=?",dispatch,item.id(),Timestamp.from(now));
   if(n==1)store.outbox(item.id(),dispatch,Messaging.WORK);
  }
 }
 @Scheduled(fixedDelay=1000) @Transactional public void recurring(){
  var rows=store.db.queryForList("SELECT id,owner_id,template::text AS template,cron,next_at FROM recurring_task_definitions WHERE active AND next_at<=now() ORDER BY next_at LIMIT 20 FOR UPDATE SKIP LOCKED");
  for(var r:rows){var t=json.read(r.get("template").toString(),TaskInput.class);Instant due=((Timestamp)r.get("next_at")).toInstant();
   store.db.update("INSERT INTO tasks(id,owner_id,name,description,type,payload,priority,status,scheduled_at,max_retries,timeout_seconds) VALUES(?,?,?,?,?,CAST(? AS jsonb),?,'PENDING',?,?,?)",UUID.randomUUID(),r.get("owner_id"),t.name(),Objects.toString(t.description(),""),t.type(),json.write(t.payload()),t.priority(),Timestamp.from(due),t.maxRetries(),t.timeoutSeconds());
   var next=CronExpression.parse(r.get("cron").toString()).next(ZonedDateTime.ofInstant(Instant.now(),ZoneOffset.UTC));
   if(next==null)store.db.update("UPDATE recurring_task_definitions SET active=false WHERE id=?",r.get("id"));else store.db.update("UPDATE recurring_task_definitions SET next_at=? WHERE id=?",Timestamp.from(next.toInstant()),r.get("id"));
  }
 }
 @Scheduled(fixedDelay=3000) public void recover(){
  store.db.update("UPDATE workers SET status='OFFLINE' WHERE status='ACTIVE' AND heartbeat_at<now()-interval '15 seconds'");
  var stale=store.db.queryForList("SELECT t.id,t.attempt_token FROM tasks t JOIN workers w ON w.id=t.worker_id WHERE t.status='RUNNING' AND (t.lease_until<now() OR w.status='OFFLINE') LIMIT 100");
  for(var r:stale)store.fail((UUID)r.get("id"),(UUID)r.get("attempt_token"),"Worker lease or heartbeat expired",true);
 }
}
