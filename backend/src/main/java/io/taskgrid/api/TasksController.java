package io.taskgrid.api;
import io.taskgrid.auth.Identity;
import io.taskgrid.core.*;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.sql.Timestamp;
import java.security.MessageDigest;
import java.util.*;
import java.nio.charset.StandardCharsets;
@RestController @Profile("scheduler") @RequestMapping("/api/v1")
public class TasksController {
 private final TaskStore store;private final Json json;private final Handlers handlers;
 public TasksController(TaskStore store,Json json,Handlers handlers){this.store=store;this.json=json;this.handlers=handlers;}
 private Map<String,Object> owned(Jwt jwt,UUID id,boolean lock){
  Identity who=Identity.of(jwt);
  var row=store.one("SELECT "+TaskStore.PUBLIC_COLUMNS+" FROM tasks WHERE id=? AND (owner_id=? OR ?)"+(lock?" FOR UPDATE":""),id,who.id(),who.admin());
  return store.present(row);
 }
 private String hash(TaskInput input){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.write(input).getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalArgumentException();}}
 @PostMapping("/tasks") @ResponseStatus(HttpStatus.CREATED) @Transactional
 public Map<String,Object> create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody TaskInput input,@RequestHeader(value="Idempotency-Key",required=false)String key){
  handlers.validate(input.type(),input.payload());
  if(key!=null&&(key.isBlank()||key.length()>128))throw new IllegalArgumentException();
  CronExpression cron=input.cron()==null||input.cron().isBlank()?null:CronExpression.parse(input.cron());
  UUID owner=Identity.of(jwt).id(),id=UUID.randomUUID();Instant now=Instant.now(),ready=input.scheduledAt()==null?now:input.scheduledAt();
  if(cron!=null&&cron.next(ZonedDateTime.ofInstant(now,ZoneOffset.UTC))==null)throw new IllegalArgumentException();
  String digest=hash(input);
  int n=store.db.update("INSERT INTO tasks(id,owner_id,name,description,type,payload,priority,status,scheduled_at,max_retries,timeout_seconds,idempotency_key,request_hash) VALUES(?,?,?,?,?,CAST(? AS jsonb),?,?,?,?,?,?,?) ON CONFLICT(owner_id,idempotency_key) DO NOTHING",id,owner,input.name(),Objects.toString(input.description(),""),input.type(),json.write(input.payload()),input.priority(),ready.isAfter(now)?"SCHEDULED":"PENDING",Timestamp.from(ready),input.maxRetries(),input.timeoutSeconds(),key,digest);
  if(n==0){var existing=store.one("SELECT id,request_hash FROM tasks WHERE owner_id=? AND idempotency_key=?",owner,key);if(!digest.equals(existing.get("request_hash")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Idempotency key reused with a different request");return owned(jwt,(UUID)existing.get("id"),false);}
  if(cron!=null){var next=cron.next(ZonedDateTime.ofInstant(ready.isAfter(now)?ready:now,ZoneOffset.UTC));if(next==null)throw new IllegalArgumentException();store.db.update("INSERT INTO recurring_task_definitions(id,owner_id,template,cron,next_at) VALUES(?,?,CAST(? AS jsonb),?,?)",UUID.randomUUID(),owner,json.write(input),input.cron(),Timestamp.from(next.toInstant()));}
  store.audit(owner,id,"CREATE");return owned(jwt,id,false);
 }
 @GetMapping("/tasks")
 public Map<String,Object> list(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="")String status,@RequestParam(defaultValue="")String type,@RequestParam(defaultValue="")String search,@RequestParam(defaultValue="0")int priority,@RequestParam(defaultValue="0")int page,@RequestParam(defaultValue="20")int size,@RequestParam(defaultValue="newest")String sort){
  Identity who=Identity.of(jwt);if(page<0||page>10000||size<1||size>100)throw new IllegalArgumentException();
  String where=" WHERE (owner_id=? OR ?) AND (?='' OR status=?) AND (?='' OR type=?) AND (?=0 OR priority=?) AND name ILIKE ?";
  Object[] params={who.id(),who.admin(),status,status,type,type,priority,priority,"%"+search+"%"};
  long total=store.db.queryForObject("SELECT count(*) FROM tasks"+where,Long.class,params);
  List<Object> args=new ArrayList<>(Arrays.asList(params));args.add(size);args.add(page*size);
  String order=switch(sort){case "oldest"->"created_at ASC";case "priority"->"priority DESC,created_at ASC";default->"created_at DESC";};
  var rows=store.db.queryForList("SELECT "+TaskStore.PUBLIC_COLUMNS+" FROM tasks"+where+" ORDER BY "+order+",id LIMIT ? OFFSET ?",args.toArray()).stream().map(store::present).toList();
  return Map.of("items",rows,"total",total,"page",page,"size",size);
 }
 @GetMapping("/tasks/{id}") public Map<String,Object> get(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return owned(jwt,id,false);}
 record Edit(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=120) String name,@jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(10) int priority,@jakarta.validation.constraints.NotNull Instant scheduledAt,long version){}
 @PatchMapping("/tasks/{id}") @Transactional public Map<String,Object> edit(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@Valid @RequestBody Edit edit){
  owned(jwt,id,true);int n=store.db.update("UPDATE tasks SET name=?,priority=?,scheduled_at=?,status=CASE WHEN ? > now() THEN 'SCHEDULED' ELSE 'PENDING' END,version=version+1 WHERE id=? AND status IN ('PENDING','SCHEDULED') AND version=?",edit.name(),edit.priority(),Timestamp.from(edit.scheduledAt()),Timestamp.from(edit.scheduledAt()),id,edit.version());
  if(n==0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Task already dispatched or version changed");store.audit(Identity.of(jwt).id(),id,"EDIT");return owned(jwt,id,false);
 }
 @PostMapping("/tasks/{id}/cancel") @Transactional public Map<String,Object> cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){
  var row=owned(jwt,id,true);if(!Policy.allows(Policy.State.valueOf(row.get("status").toString()),Policy.State.CANCELLED))throw new ResponseStatusException(HttpStatus.CONFLICT,"Task cannot be cancelled");
  store.db.update("UPDATE tasks SET status='CANCELLED',completed_at=now(),lease_until=NULL,version=version+1 WHERE id=?",id);store.db.update("UPDATE task_executions SET status='CANCELLED',finished_at=now() WHERE task_id=? AND status='RUNNING'",id);store.audit(Identity.of(jwt).id(),id,"CANCEL");return owned(jwt,id,false);
 }
 @PostMapping({"/tasks/{id}/retry","/admin/dead-letter/{id}/replay"}) @Transactional public Map<String,Object> retry(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){
  var row=owned(jwt,id,true);var state=Policy.State.valueOf(row.get("status").toString());
  if(!Policy.allows(state,Policy.State.PENDING)||(state==Policy.State.DEAD_LETTERED&&!Identity.of(jwt).admin()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Task cannot be replayed by this account");
  store.db.update("UPDATE tasks SET status='PENDING',retry_count=0,scheduled_at=now(),completed_at=NULL,started_at=NULL,error=NULL,result=NULL,worker_id=NULL,attempt_token=NULL,dispatch_token=NULL,version=version+1 WHERE id=?",id);store.audit(Identity.of(jwt).id(),id,"RETRY");return owned(jwt,id,false);
 }
 @GetMapping("/tasks/{id}/executions") public List<Map<String,Object>> executions(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){
  owned(jwt,id,false);return store.db.queryForList("SELECT id,worker_id,started_at,finished_at,status,error FROM task_executions WHERE task_id=? ORDER BY started_at DESC LIMIT 100",id);
 }
 @GetMapping("/tasks/{id}/result") public Object result(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return Optional.ofNullable(owned(jwt,id,false).get("result")).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"No result yet"));}
 @GetMapping("/tasks/{id}/artifact") public ResponseEntity<byte[]> artifact(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){owned(jwt,id,false);var r=store.one("SELECT content FROM task_artifacts WHERE task_id=?",id);if(r==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"No artifact");return ResponseEntity.ok().header("Content-Disposition","attachment; filename=report.csv").contentType(MediaType.parseMediaType("text/csv")).body((byte[])r.get("content"));}
 @GetMapping("/admin/dead-letter") public Map<String,Object> dead(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0")int page){return list(jwt,"DEAD_LETTERED","","",0,page,20,"newest");}
 @GetMapping("/recurrences") public List<Map<String,Object>> recurrence(@AuthenticationPrincipal Jwt jwt){var who=Identity.of(jwt);return store.db.queryForList("SELECT id,cron,next_at,active,template->>'name' AS name FROM recurring_task_definitions WHERE owner_id=? OR ? ORDER BY next_at LIMIT 100",who.id(),who.admin());}
 @DeleteMapping("/recurrences/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void stopRecurrence(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){var who=Identity.of(jwt);if(store.db.update("UPDATE recurring_task_definitions SET active=false WHERE id=? AND (owner_id=? OR ?)",id,who.id(),who.admin())==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Recurrence not found");}
}
