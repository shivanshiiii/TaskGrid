package io.taskgrid.core;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.commons.csv.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Function;
@Component @org.springframework.context.annotation.Profile({"scheduler","worker"})
public class Handlers {
 public record Output(Map<String,Object> result,byte[] artifact){}
 public static class Retryable extends RuntimeException {public Retryable(String message){super(message);}}
 private final Map<String,Function<JsonNode,Output>> registry;
 private final boolean dev;
 public Handlers(JavaMailSender mail,@Value("${taskgrid.development}")boolean dev){
  this.dev=dev;
  registry=Map.of("CSV",Handlers::csv,"CHECKSUM",Handlers::checksum,"REPORT",Handlers::report,"EMAIL",p->{
   var m=new SimpleMailMessage();m.setFrom("taskgrid@local.test");m.setTo(text(p,"to",254));m.setSubject(text(p,"subject",120));m.setText(text(p,"body",8000));
   try{mail.send(m);}catch(org.springframework.mail.MailException e){throw new Retryable("SMTP unavailable");}
   return new Output(Map.of("deliveredToLocalSmtp",true),null);
  },"PRIMES",Handlers::primes,"FAIL",p->{throw new Retryable("Controlled transient failure");});
 }
 public void validate(String type,JsonNode p){
  if(p==null||!p.isObject()||p.toString().length()>180000)throw new IllegalArgumentException();
  switch(type){
   case "CSV","REPORT" -> {text(p,"csv",120000);if(type.equals("CSV"))text(p,"column",100);}
   case "CHECKSUM" -> text(p,"content",120000);
   case "EMAIL" -> {if(!text(p,"to",254).matches("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.test"))throw new IllegalArgumentException();text(p,"subject",120);text(p,"body",8000);}
   case "PRIMES" -> {if(!p.path("limit").isIntegralNumber()||!p.path("limit").canConvertToInt()||p.path("limit").asInt()<2||p.path("limit").asInt()>5000000)throw new IllegalArgumentException();}
   case "FAIL" -> {if(!dev)throw new IllegalArgumentException();}
   default -> throw new IllegalArgumentException();
  }
 }
 static String text(JsonNode p,String key,int max){var n=p.path(key);if(!n.isTextual()||n.asText().length()>max||n.asText().isBlank())throw new IllegalArgumentException();return n.asText();}
 public Output run(String type,JsonNode p){validate(type,p);return registry.get(type).apply(p);}
 static Output csv(JsonNode p){
  var format=CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get();
  int valid=0,invalid=0;double sum=0,min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
  try(var parser=CSVParser.parse(text(p,"csv",120000),format)){
   String col=text(p,"column",100);if(!parser.getHeaderMap().containsKey(col))throw new IllegalArgumentException("Unknown numeric column");
   for(var row:parser){interrupt();try{if(!row.isConsistent())throw new IllegalArgumentException();double number=Double.parseDouble(row.get(col));if(!Double.isFinite(number)||Math.abs(number)>1e100)throw new IllegalArgumentException();valid++;sum+=number;min=Math.min(min,number);max=Math.max(max,number);}catch(IllegalArgumentException e){invalid++;}}
  }catch(IOException e){throw new IllegalArgumentException("Invalid CSV");}
  Map<String,Object> result=new LinkedHashMap<>();result.put("validRows",valid);result.put("invalidRows",invalid);result.put("sum",sum);result.put("mean",valid==0?null:sum/valid);result.put("min",valid==0?null:min);result.put("max",valid==0?null:max);return new Output(result,null);
 }
 static Output checksum(JsonNode p){byte[] data=text(p,"content",120000).getBytes(StandardCharsets.UTF_8);try{return new Output(Map.of("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)),"bytes",data.length),null);}catch(Exception e){throw new IllegalStateException(e);}}
 static Output report(JsonNode p){
  StringWriter out=new StringWriter();int count=0;
  try(var parser=CSVParser.parse(text(p,"csv",120000),CSVFormat.DEFAULT);var writer=new CSVPrinter(out,CSVFormat.DEFAULT)){
   for(var row:parser){interrupt();List<String> values=new ArrayList<>();for(String cell:row){String trimmed=cell.stripLeading();values.add(!trimmed.isEmpty()&&"=+-@\t\r".indexOf(trimmed.charAt(0))>=0?"'"+cell:cell);}writer.printRecord(values);count++;}
  }catch(IOException e){throw new IllegalArgumentException("Invalid CSV");}
  byte[] bytes=out.toString().getBytes(StandardCharsets.UTF_8);return new Output(Map.of("rows",count,"bytes",bytes.length,"filename","report.csv"),bytes);
 }
 static Output primes(JsonNode p){int max=p.path("limit").asInt();int count=0,last=0;boolean[] composite=new boolean[max+1];
  for(int i=2;i<=max;i++){if((i&4095)==0)interrupt();if(!composite[i]){count++;last=i;if((long)i*i<=max)for(int j=i*i;j<=max;j+=i){composite[j]=true;if((j&65535)==0)interrupt();}}}
  return new Output(Map.of("limit",max,"primeCount",count,"largestPrime",last),null);
 }
 static void interrupt(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();}
}
