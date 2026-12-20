package io.taskgrid;
import io.taskgrid.core.*;
import io.taskgrid.scheduler.Scheduler;
import io.taskgrid.api.TasksController;
import io.taskgrid.monitor.MetricsController;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
/** Optional existing-database contract. Use an isolated, freshly migrated test DB only. */
@EnabledIfEnvironmentVariable(named="TASKGRID_TEST_DB_URL",matches=".+")
class LocalPostgresContractTest {
 JdbcTemplate db;TaskStore store;TransactionTemplate tx;Scheduler scheduler;
 UUID user,worker;
 @BeforeEach void setup(){
  var ds=new DriverManagerDataSource(System.getenv("TASKGRID_TEST_DB_URL"),System.getenv().getOrDefault("TASKGRID_TEST_DB_USER","taskgrid"),System.getenv().getOrDefault("TASKGRID_TEST_DB_PASSWORD",""));
  db=new JdbcTemplate(ds);Json json=new Json(new ObjectMapper());store=new TaskStore(db,json);scheduler=new Scheduler(store,json);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  user=UUID.randomUUID();worker=UUID.randomUUID();
  db.update("INSERT INTO users(id,email,password_hash,role) VALUES(?,?,?,'USER')",user,user+"@local.test","unused");
  db.update("INSERT INTO workers(id,hostname,capacity) VALUES(?,'contract',4)",worker);
 }
 @AfterEach void cleanup(){
  db.update("DELETE FROM outbox_events WHERE task_id IN (SELECT id FROM tasks WHERE owner_id=?)",user);
  db.update("DELETE FROM retry_history WHERE task_id IN (SELECT id FROM tasks WHERE owner_id=?)",user);
  db.update("DELETE FROM task_artifacts WHERE task_id IN (SELECT id FROM tasks WHERE owner_id=?)",user);
  db.update("DELETE FROM task_executions WHERE task_id IN (SELECT id FROM tasks WHERE owner_id=?)",user);
  db.update("DELETE FROM audit_logs WHERE user_id=?",user);
  db.update("DELETE FROM tasks WHERE owner_id=?",user);
  db.update("DELETE FROM users WHERE id=?",user);
  db.update("DELETE FROM workers WHERE id=?",worker);
 }
 UUID insert(int priority,int readySeconds,int maxRetries){
  UUID task=UUID.randomUUID();db.update("INSERT INTO tasks(id,owner_id,name,type,payload,priority,status,scheduled_at,max_retries,timeout_seconds) VALUES(?,?,'contract','PRIMES','{\"limit\":20}',?,'PENDING',now()+make_interval(secs=>?),?,30)",task,user,priority,readySeconds,maxRetries);return task;
 }
 Wire dispatch(UUID task){tx.executeWithoutResult(s->scheduler.dispatch());UUID token=db.queryForObject("SELECT dispatch_token FROM tasks WHERE id=?",UUID.class,task);return new Wire(task,token);}
 @Test void realHeapDispatchAndFutureEligibility(){
  UUID low=insert(1,0,1),high=insert(10,0,1),future=insert(10,3600,1);
  tx.executeWithoutResult(s->scheduler.dispatch());
  assertEquals("PENDING",db.queryForObject("SELECT status FROM tasks WHERE id=?",String.class,future));
  var ordered=db.queryForList("SELECT task_id FROM outbox_events WHERE task_id IN (?,?) ORDER BY seq",UUID.class,low,high);
  // The durable sequence must preserve priority order within the dispatch transaction.
  assertEquals(List.of(high,low),ordered);
 }
 @Test void successAndDuplicateClaim(){
  UUID task=insert(5,0,1);Wire event=dispatch(task);assertNotNull(event.dispatchToken());
  var claim=tx.execute(s->store.claim(event,worker));assertNotNull(claim);assertNull(tx.execute(s->store.claim(event,worker)));
  UUID attempt=(UUID)claim.get("attempt_token");
  assertTrue(Boolean.TRUE.equals(tx.execute(s->store.complete(task,attempt,new Handlers.Output(Map.of("primeCount",8),null)))));
  assertEquals("COMPLETED",db.queryForObject("SELECT status FROM tasks WHERE id=?",String.class,task));
  assertEquals("8",db.queryForObject("SELECT result->>'primeCount' FROM tasks WHERE id=?",String.class,task));
 }
 @Test void recoveryAndStaleFence(){
  UUID task=insert(5,0,1);var event=dispatch(task);var claim=tx.execute(s->store.claim(event,worker));UUID attempt=(UUID)claim.get("attempt_token");
  db.update("UPDATE tasks SET lease_until=now()-interval '1 second' WHERE id=?",task);
  // Direct invocation uses explicit transaction wrappers because there is no Spring proxy here.
  tx.executeWithoutResult(s->scheduler.recover());
  assertEquals("RETRYING",db.queryForObject("SELECT status FROM tasks WHERE id=?",String.class,task));
  assertFalse(Boolean.TRUE.equals(tx.execute(s->store.complete(task,attempt,new Handlers.Output(Map.of("primeCount",99),null)))));
  db.update("UPDATE tasks SET scheduled_at=now() WHERE id=?",task);
  var next=dispatch(task);assertNotEquals(event.dispatchToken(),next.dispatchToken());
  assertNull(tx.execute(s->store.claim(event,worker)));
  var second=tx.execute(s->store.claim(next,worker));assertNotNull(second);assertNotEquals(attempt,second.get("attempt_token"));
 }
 @Test void retriesExhaustAndCreateDeadLetterEvent(){
  UUID task=insert(5,0,0);var event=dispatch(task);var claim=tx.execute(s->store.claim(event,worker));UUID attempt=(UUID)claim.get("attempt_token");
  assertTrue(Boolean.TRUE.equals(tx.execute(s->store.fail(task,attempt,"controlled failure",true))));
  assertEquals("DEAD_LETTERED",db.queryForObject("SELECT status FROM tasks WHERE id=?",String.class,task));
  assertEquals(1,db.queryForObject("SELECT count(*) FROM outbox_events WHERE task_id=? AND routing_key=?",Integer.class,task,Messaging.DEAD));
 }
 @Test void admissionOwnershipIdempotencyAndCancellation(){
  var handler=new Handlers(new JavaMailSenderImpl(),false);
  var json=new Json(new ObjectMapper().findAndRegisterModules());
  var api=new TasksController(store,json,handler);
  Jwt owner=Jwt.withTokenValue("test").header("alg","HS256").subject(user.toString()).claim("role","USER").build();
  Jwt outsider=Jwt.withTokenValue("test").header("alg","HS256").subject(UUID.randomUUID().toString()).claim("role","USER").build();
  var input=new TaskInput("Contract admission","", "PRIMES",json.tree("{\"limit\":20}"),5,1,30,Instant.now().plusSeconds(3600),null);
  var first=tx.execute(s->api.create(owner,input,"contract-key"));UUID task=(UUID)first.get("id");
  var repeated=tx.execute(s->api.create(owner,input,"contract-key"));assertEquals(task,repeated.get("id"));
  assertEquals(404,assertThrows(ResponseStatusException.class,()->api.get(outsider,task)).getStatusCode().value());
  assertEquals(409,assertThrows(ResponseStatusException.class,()->tx.execute(s->api.create(owner,new TaskInput("Different","", "PRIMES",json.tree("{\"limit\":20}"),5,1,30,input.scheduledAt(),null),"contract-key"))).getStatusCode().value());
  var result=tx.execute(s->api.cancel(owner,task));assertEquals("CANCELLED",result.get("status"));
  assertEquals(1L,api.list(owner,"CANCELLED","","",0,0,20,"newest").get("total"));
  var metrics=new MetricsController(store);assertEquals(1L,metrics.overview(owner).get("cancelled"));assertEquals(30,metrics.throughput(owner).size());assertTrue(metrics.latency(owner).isEmpty());
 }
 @Test void rollbackOutbox(){
  UUID task=insert(5,0,1);
  assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{store.outbox(task,UUID.randomUUID(),Messaging.WORK);throw new IllegalStateException("simulated failure");}));
  assertEquals(0,db.queryForObject("SELECT count(*) FROM outbox_events WHERE task_id=?",Integer.class,task));
 }
}
