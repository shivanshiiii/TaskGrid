package io.taskgrid;
import io.taskgrid.core.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
@Testcontainers(disabledWithoutDocker=true)
class PersistenceTest {
 @Container static final PostgreSQLContainer<?> pg=new PostgreSQLContainer<>("postgres:16.8-alpine");
 JdbcTemplate db;TaskStore store;TransactionTemplate tx;
 UUID user,worker,task,dispatch;
 @BeforeEach void setup(){
  var ds=new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
  Flyway.configure().dataSource(ds).load().migrate();db=new JdbcTemplate(ds);store=new TaskStore(db,new Json(new ObjectMapper()));tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  user=UUID.randomUUID();worker=UUID.randomUUID();task=UUID.randomUUID();dispatch=UUID.randomUUID();
  db.update("INSERT INTO users(id,email,password_hash,role) VALUES(?,?,?,'USER')",user,user+"@test.local","unused");
  db.update("INSERT INTO workers(id,hostname,capacity) VALUES(?,'test',4)",worker);
  db.update("INSERT INTO tasks(id,owner_id,name,type,payload,priority,status,scheduled_at,max_retries,timeout_seconds,dispatch_token) VALUES(?,?,'task','PRIMES','{\"limit\":20}',5,'QUEUED',now(),1,30,?)",task,user,dispatch);
 }
 @Test void duplicateClaimsAndStaleResults(){
  var first=tx.execute(s->store.claim(new Wire(task,dispatch),worker));assertNotNull(first);
  assertNull(tx.execute(s->store.claim(new Wire(task,dispatch),worker)));
  UUID attempt=(UUID)first.get("attempt_token");
  assertTrue(Boolean.TRUE.equals(tx.execute(s->store.fail(task,attempt,"lease expired",true))));
  assertFalse(Boolean.TRUE.equals(tx.execute(s->store.complete(task,attempt,new Handlers.Output(Map.of("count",8),null)))));
  assertEquals("RETRYING",db.queryForObject("SELECT status FROM tasks WHERE id=?",String.class,task));
 }
 @Test void exhaustionCreatesOutboxAtomically(){
  db.update("UPDATE tasks SET max_retries=0 WHERE id=?",task);
  var claim=tx.execute(s->store.claim(new Wire(task,dispatch),worker));UUID attempt=(UUID)claim.get("attempt_token");
  tx.executeWithoutResult(s->store.fail(task,attempt,"failure",true));
  assertEquals("DEAD_LETTERED",db.queryForObject("SELECT status FROM tasks WHERE id=?",String.class,task));
  assertEquals(Messaging.DEAD,db.queryForObject("SELECT routing_key FROM outbox_events WHERE task_id=?",String.class,task));
 }
 @Test void outboxRollback(){
  assertThrows(RuntimeException.class,()->tx.executeWithoutResult(s->{store.outbox(task,dispatch,Messaging.WORK);throw new RuntimeException("simulated crash");}));
  assertEquals(0,db.queryForObject("SELECT count(*) FROM outbox_events WHERE task_id=?",Integer.class,task));
 }
}
