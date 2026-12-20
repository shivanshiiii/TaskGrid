package io.taskgrid.scheduler;
import io.taskgrid.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.concurrent.TimeUnit;
@Service @Profile("scheduler")
public class OutboxPublisher {
 private final TaskStore store;private final RabbitTemplate rabbit;
 public OutboxPublisher(TaskStore store,RabbitTemplate rabbit){this.store=store;this.rabbit=rabbit;}
 @Scheduled(fixedDelay=250) @Transactional public void publish(){
  if(!Boolean.TRUE.equals(store.db.queryForObject("SELECT pg_try_advisory_xact_lock(529185)",Boolean.class)))return;
  var rows=store.db.queryForList("SELECT id,routing_key,payload FROM outbox_events WHERE published_at IS NULL ORDER BY seq LIMIT 16 FOR UPDATE SKIP LOCKED");
  for(var r:rows){var cd=new CorrelationData(r.get("id").toString());boolean success=false;
   try{rabbit.convertAndSend(Messaging.EXCHANGE,r.get("routing_key").toString(),r.get("payload").toString(),m->{m.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);return m;},cd);success=cd.getFuture().get(3,TimeUnit.SECONDS).isAck()&&cd.getReturned()==null;}catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();}
   store.db.update("UPDATE outbox_events SET attempts=attempts+1,published_at=CASE WHEN ? THEN now() ELSE NULL END WHERE id=?",success,r.get("id"));if(!success)break;
  }
 }
}
