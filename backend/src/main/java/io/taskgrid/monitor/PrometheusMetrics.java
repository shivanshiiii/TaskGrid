package io.taskgrid.monitor;
import io.taskgrid.core.TaskStore;
import io.micrometer.core.instrument.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import jakarta.annotation.PostConstruct;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.scheduling.annotation.Scheduled;
@Component @Profile("monitor")
public class PrometheusMetrics {
 private final TaskStore store;private final MeterRegistry registry;
 private final java.util.Map<String,AtomicLong> values=new java.util.HashMap<>();
 public PrometheusMetrics(TaskStore store,MeterRegistry registry){this.store=store;this.registry=registry;}
 @PostConstruct void init(){for(String key:java.util.List.of("tasks","completed","failed","retries","dead_lettered","queued","running","active_workers")){var v=new AtomicLong();values.put(key,v);Gauge.builder("taskgrid."+key,v,AtomicLong::get).register(registry);}}
 @Scheduled(fixedDelay=5000) void read(){
  var counts=store.db.queryForMap("SELECT count(*) AS tasks,count(*) FILTER(WHERE status='COMPLETED') AS completed,count(*) FILTER(WHERE status='FAILED') AS failed,count(*) FILTER(WHERE status='DEAD_LETTERED') AS dead_lettered,count(*) FILTER(WHERE status='QUEUED') AS queued,count(*) FILTER(WHERE status='RUNNING') AS running FROM tasks");
  counts.forEach((k,v)->values.get(k).set(((Number)v).longValue()));values.get("retries").set(store.db.queryForObject("SELECT count(*) FROM retry_history",Long.class));values.get("active_workers").set(store.db.queryForObject("SELECT count(*) FROM workers WHERE status='ACTIVE' AND heartbeat_at>now()-interval '15 seconds'",Long.class));
 }
}
