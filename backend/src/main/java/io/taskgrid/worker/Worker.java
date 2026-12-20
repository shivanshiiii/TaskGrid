package io.taskgrid.worker;
import io.taskgrid.core.*;
import com.rabbitmq.client.Channel;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import jakarta.annotation.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.IOException;
@Component @Profile("worker")
public class Worker {
 private final TaskStore store;private final Handlers handlers;private final Json json;private final int capacity;
 private final UUID id=UUID.randomUUID();private final ThreadPoolExecutor pool;
 private final ConcurrentMap<UUID,Future<?>> running=new ConcurrentHashMap<>();
 public Worker(TaskStore store,Handlers handlers,Json json,@Value("${taskgrid.worker-concurrency}")int capacity){
  if(capacity<1||capacity>64)throw new IllegalArgumentException("Worker concurrency must be 1-64");
  this.store=store;this.handlers=handlers;this.json=json;this.capacity=capacity;pool=new ThreadPoolExecutor(capacity,capacity,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(capacity));
 }
 @PostConstruct public void register(){store.db.update("INSERT INTO workers(id,hostname,capacity) VALUES(?,?,?)",id,System.getenv().getOrDefault("HOSTNAME","local"),capacity);}
 @Scheduled(fixedDelay=3000) public void heartbeat(){store.db.update("UPDATE workers SET heartbeat_at=now(),status='ACTIVE' WHERE id=?",id);}
 @RabbitListener(queues=Messaging.WORK)
 public void receive(Message message,Channel channel)throws IOException{
  long tag=message.getMessageProperties().getDeliveryTag();Wire wire;
  try{wire=json.read(new String(message.getBody(),java.nio.charset.StandardCharsets.UTF_8),Wire.class);if(wire.taskId()==null||wire.dispatchToken()==null)throw new IllegalArgumentException();}catch(Exception e){channel.basicReject(tag,false);return;}
  Map<String,Object> task;try{task=store.claim(wire,id);}catch(Exception e){channel.basicNack(tag,false,true);return;}
  if(task==null){channel.basicAck(tag,false);return;}
  UUID attempt=(UUID)task.get("attempt_token");Future<Handlers.Output> result=null;
  try{
   result=pool.submit(()->handlers.run(task.get("type").toString(),json.tree(task.get("payload").toString())));running.put(attempt,result);
   long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos((Integer)task.get("timeout_seconds"));
   while(true){
    long remain=deadline-System.nanoTime();if(remain<=0)throw new TimeoutException();
    try{var output=result.get(Math.min(remain,TimeUnit.MILLISECONDS.toNanos(250)),TimeUnit.NANOSECONDS);store.complete(wire.taskId(),attempt,output);break;}
    catch(TimeoutException e){if(!store.owns(wire.taskId(),attempt)){result.cancel(true);break;}}
   }
   channel.basicAck(tag,false);
  }catch(TimeoutException e){if(result!=null)result.cancel(true);persistFailure(channel,tag,wire,attempt,"Execution timed out",true);}
   catch(ExecutionException e){Throwable cause=e.getCause();persistFailure(channel,tag,wire,attempt,cause instanceof IllegalArgumentException?"Invalid handler input":"Handler execution failed",!(cause instanceof IllegalArgumentException));}
   catch(InterruptedException e){if(result!=null)result.cancel(true);Thread.currentThread().interrupt();channel.basicNack(tag,false,true);}
   catch(Exception e){if(result!=null)result.cancel(true);channel.basicNack(tag,false,true);}
  finally{running.remove(attempt);}
 }
 private void persistFailure(Channel ch,long tag,Wire wire,UUID attempt,String message,boolean retry)throws IOException{
  try{store.fail(wire.taskId(),attempt,message,retry);ch.basicAck(tag,false);}catch(Exception e){ch.basicNack(tag,false,true);}
 }
 @PreDestroy public void stop(){pool.shutdownNow();try{store.db.update("UPDATE workers SET status='OFFLINE' WHERE id=?",id);}catch(Exception ignored){}}
}
