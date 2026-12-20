package io.taskgrid.gateway;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController @Profile("gateway")
public class Gateway {
 private final String scheduler,monitor;private final StringRedisTemplate redis;
 private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
 private static final DefaultRedisScript<Long> LIMIT=new DefaultRedisScript<>("local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],ARGV[1]) end; return n",Long.class);
 public Gateway(@Value("${taskgrid.scheduler-url}")String scheduler,@Value("${taskgrid.monitoring-url}")String monitor,StringRedisTemplate redis){this.scheduler=scheduler;this.monitor=monitor;this.redis=redis;}
 @RequestMapping("/api/v1/**")
 public ResponseEntity<byte[]> proxy(HttpServletRequest req,@AuthenticationPrincipal Jwt jwt)throws Exception{
  String path=req.getRequestURI();boolean auth=path.startsWith("/api/v1/auth/");
  String identity=auth?req.getRemoteAddr():jwt.getSubject();
  // Only the gateway is public; forwarding header is overwritten by our reverse proxy.
  if(auth&&req.getHeader("X-Real-IP")!=null)identity=req.getHeader("X-Real-IP");
  try{Long count=redis.execute(LIMIT,List.of("tg:rate:"+(auth?"auth:":"api:")+identity),"60");if(count!=null&&count>(auth?20:600))throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Rate limit exceeded; retry in one minute");}
  catch(org.springframework.dao.DataAccessException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Rate limiter unavailable");}
  byte[] body=req.getInputStream().readNBytes(262145);if(body.length>262144)throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"Request exceeds 256 KiB");
  String base=path.startsWith("/api/v1/metrics/")||path.startsWith("/api/v1/workers")?monitor:scheduler;
  String query=req.getQueryString();var request=HttpRequest.newBuilder(URI.create(base+path+(query==null?"":"?"+query))).timeout(Duration.ofSeconds(15));
  for(String name:List.of("Authorization","Content-Type","Idempotency-Key","X-Request-ID","Accept")){String v=req.getHeader(name);if(v!=null)request.header(name,v);}
  if(req.getHeader("X-Request-ID")==null&&org.slf4j.MDC.get("requestId")!=null)request.header("X-Request-ID",org.slf4j.MDC.get("requestId"));
  try{
   var response=client.send(request.method(req.getMethod(),body.length==0?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(body)).build(),HttpResponse.BodyHandlers.ofByteArray());
   var result=ResponseEntity.status(response.statusCode());for(String name:List.of("Content-Type","Content-Disposition","X-Request-ID"))response.headers().firstValue(name).ifPresent(v->result.header(name,v));return result.body(response.body());
  }catch(java.io.IOException e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Service unavailable");}
 }
}
