package io.taskgrid.monitor;
import io.taskgrid.auth.Identity;
import io.taskgrid.core.TaskStore;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@RestController @Profile("monitor") @RequestMapping("/api/v1")
public class MetricsController {
 private final TaskStore store;
 public MetricsController(TaskStore store){this.store=store;}
 @GetMapping("/metrics/overview") public Map<String,Object> overview(@AuthenticationPrincipal Jwt jwt){
  var who=Identity.of(jwt);
  var counts=store.db.queryForMap("""
  SELECT count(*) AS total,count(*) FILTER(WHERE status IN ('PENDING','SCHEDULED','RETRYING')) AS pending,
  count(*) FILTER(WHERE status='QUEUED') AS queued,count(*) FILTER(WHERE status='RUNNING') AS running,
  count(*) FILTER(WHERE status='COMPLETED') AS completed,count(*) FILTER(WHERE status IN ('FAILED','DEAD_LETTERED')) AS failed,
  count(*) FILTER(WHERE status='CANCELLED') AS cancelled FROM tasks WHERE owner_id=? OR ?
  """,who.id(),who.admin());
  var result=new LinkedHashMap<>(counts);
  result.putAll(store.db.queryForMap("""
  SELECT coalesce(avg(extract(epoch from (e.finished_at-e.started_at))*1000),0) AS avg_latency,
  coalesce(percentile_cont(.95) WITHIN GROUP (ORDER BY extract(epoch from (e.finished_at-e.started_at))*1000),0) AS p95_latency,
  count(*) FILTER(WHERE e.finished_at>=now()-interval '1 minute' AND e.status='COMPLETED') AS throughput
  FROM task_executions e JOIN tasks t ON e.task_id=t.id WHERE (t.owner_id=? OR ?) AND e.finished_at IS NOT NULL AND e.status='COMPLETED'
  """,who.id(),who.admin()));
  long completed=((Number)counts.get("completed")).longValue(),failed=((Number)counts.get("failed")).longValue();
  result.put("success_rate",completed+failed==0?0:100.0*completed/(completed+failed));result.put("active_workers",who.admin()?store.db.queryForObject("SELECT count(*) FROM workers WHERE status='ACTIVE' AND heartbeat_at>now()-interval '15 seconds'",Long.class):null);
  result.put("priorities",store.db.queryForList("SELECT priority,count(*) AS count FROM tasks WHERE owner_id=? OR ? GROUP BY priority ORDER BY priority",who.id(),who.admin()));return result;
 }
 @GetMapping("/metrics/throughput") public List<Map<String,Object>> throughput(@AuthenticationPrincipal Jwt jwt){
  var who=Identity.of(jwt);return store.db.queryForList("""
  WITH bins AS (SELECT generate_series(date_trunc('minute',now())-interval '29 minutes',date_trunc('minute',now()),interval '1 minute') AS minute),
  stats AS (SELECT date_trunc('minute',e.finished_at) AS minute,count(*) FILTER(WHERE e.status='COMPLETED') AS completed,count(*) FILTER(WHERE e.status IN ('FAILED','DEAD_LETTERED','RETRYING')) AS failed
  FROM task_executions e JOIN tasks t ON t.id=e.task_id WHERE (t.owner_id=? OR ?) AND e.finished_at>now()-interval '31 minutes' GROUP BY 1)
  SELECT bins.minute,coalesce(stats.completed,0) AS completed,coalesce(stats.failed,0) AS failed FROM bins LEFT JOIN stats USING(minute) ORDER BY minute
  """,who.id(),who.admin());
 }
 @GetMapping("/metrics/latency") public List<Map<String,Object>> latency(@AuthenticationPrincipal Jwt jwt){
  var who=Identity.of(jwt);return store.db.queryForList("""
  SELECT date_trunc('minute',e.finished_at) AS minute,avg(extract(epoch from (e.finished_at-e.started_at))*1000) AS average,
  percentile_cont(.95) WITHIN GROUP(ORDER BY extract(epoch from (e.finished_at-e.started_at))*1000) AS p95
  FROM task_executions e JOIN tasks t ON t.id=e.task_id WHERE (t.owner_id=? OR ?) AND e.status='COMPLETED' AND e.finished_at>=now()-interval '30 minutes' GROUP BY 1 ORDER BY 1
  """,who.id(),who.admin());
 }
 private static final String WORKERS="""
 SELECT w.id,w.hostname,w.capacity,w.registered_at,w.heartbeat_at,CASE WHEN w.heartbeat_at<now()-interval '15 seconds' THEN 'OFFLINE' ELSE w.status END AS status,w.completed,w.failed,
 (SELECT count(*) FROM tasks t WHERE t.worker_id=w.id AND t.status='RUNNING') AS running FROM workers w
 """;
 @GetMapping("/workers") public List<Map<String,Object>> workers(){return store.db.queryForList(WORKERS+" ORDER BY heartbeat_at DESC LIMIT 100");}
 @GetMapping("/workers/{id}") public Map<String,Object> worker(@PathVariable UUID id){var r=store.one(WORKERS+" WHERE w.id=?",id);if(r==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Worker not found");return r;}
}
