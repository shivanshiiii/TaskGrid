package io.taskgrid.core;
import java.time.*;
import java.util.*;
import java.util.random.RandomGenerator;
public final class Policy {
 private Policy(){}
 public enum State { PENDING,SCHEDULED,QUEUED,RUNNING,RETRYING,COMPLETED,FAILED,CANCELLED,DEAD_LETTERED }
 public record Candidate(UUID id,int priority,Instant ready,Instant created){}
 public static boolean allows(State from,State to) {
  return switch(from) {
   case PENDING,SCHEDULED,RETRYING -> to==State.QUEUED || to==State.CANCELLED;
   case QUEUED -> to==State.RUNNING || to==State.CANCELLED;
   case RUNNING -> EnumSet.of(State.COMPLETED,State.RETRYING,State.FAILED,State.DEAD_LETTERED,State.CANCELLED).contains(to);
   case FAILED,DEAD_LETTERED -> to==State.PENDING;
   default -> false;
  };
 }
 public static long effective(Candidate c,Instant now){return c.priority()+Math.max(0,Duration.between(c.ready(),now).toSeconds()/60);}
 public static PriorityQueue<Candidate> heap(Collection<Candidate> entries, Instant now){
  var heap=new PriorityQueue<Candidate>(Comparator.<Candidate>comparingLong(c->effective(c,now)).reversed().thenComparing(Candidate::ready).thenComparing(Candidate::created).thenComparing(Candidate::id));
  for(var c:entries) if(!c.ready().isAfter(now)) heap.add(c);
  return heap;
 }
 public static long retryDelay(int retry, RandomGenerator rng){long base=Math.min(300,1L<<Math.min(8,Math.max(0,retry)));return base+rng.nextLong(base/2+1);}
}
