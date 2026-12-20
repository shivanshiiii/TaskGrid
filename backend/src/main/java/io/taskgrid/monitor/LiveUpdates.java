package io.taskgrid.monitor;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import io.taskgrid.core.TaskStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.config.annotation.*;
@Configuration @EnableWebSocket @Profile("monitor")
public class LiveUpdates implements WebSocketConfigurer {
 private final TaskStore store;private final JwtDecoder decoder;private final String origin;
 private record Client(WebSocketSession session,Jwt jwt,String snapshot){}
 private final Map<String,Client> clients=new ConcurrentHashMap<>();
 private final Map<String,WebSocketSession> pending=new ConcurrentHashMap<>();
 public LiveUpdates(TaskStore store,JwtDecoder decoder,@Value("${taskgrid.websocket-origin}")String origin){this.store=store;this.decoder=decoder;this.origin=origin;}
 public void registerWebSocketHandlers(WebSocketHandlerRegistry registry){registry.addHandler(new TextWebSocketHandler(){
  public void afterConnectionEstablished(WebSocketSession s)throws Exception{if(pending.size()+clients.size()>=200){s.close(CloseStatus.POLICY_VIOLATION);return;}s.setTextMessageSizeLimit(4096);s.getAttributes().put("connected",Instant.now());pending.put(s.getId(),s);}
  protected void handleTextMessage(WebSocketSession s,TextMessage message)throws Exception{if(!pending.containsKey(s.getId()))return;try{Jwt jwt=decoder.decode(message.getPayload());UUID.fromString(jwt.getSubject());clients.put(s.getId(),new Client(s,jwt,""));pending.remove(s.getId());}catch(Exception e){s.close(CloseStatus.POLICY_VIOLATION);}}
  public void afterConnectionClosed(WebSocketSession s,CloseStatus status){pending.remove(s.getId());clients.remove(s.getId());}
 }, "/ws").setAllowedOrigins(origin);}
 @Scheduled(fixedDelay=2000) public void refresh(){
  for(var s:pending.values())try{if(((Instant)s.getAttributes().get("connected")).plusSeconds(10).isBefore(Instant.now()))s.close(CloseStatus.POLICY_VIOLATION);}catch(Exception ignored){}
  Map<String,String> snapshots=new HashMap<>();
  for(var c:clients.values()){
   try{
    if(c.jwt().getExpiresAt()==null||c.jwt().getExpiresAt().isBefore(Instant.now())){c.session().close(CloseStatus.POLICY_VIOLATION);continue;}
    boolean admin="ADMIN".equals(c.jwt().getClaimAsString("role"));String key=admin?"admin":c.jwt().getSubject();
    String snapshot=snapshots.computeIfAbsent(key,k->store.db.queryForObject("SELECT count(*)::text||':'||coalesce(sum(version),0)::text FROM tasks WHERE owner_id=? OR ?",String.class,UUID.fromString(c.jwt().getSubject()),admin));
    if(admin)snapshot+=":"+store.db.queryForObject("SELECT count(*) FROM workers WHERE status='ACTIVE' AND heartbeat_at>now()-interval '15 seconds'",Long.class);
    if(!snapshot.equals(c.snapshot())){c.session().sendMessage(new TextMessage("{\"type\":\"changed\"}"));clients.replace(c.session().getId(),c,new Client(c.session(),c.jwt(),snapshot));}
   }catch(Exception e){try{c.session().close(CloseStatus.SERVER_ERROR);}catch(Exception ignored){}}
  }
 }
}
