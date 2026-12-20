import io.taskgrid.core.Policy;
import java.time.Instant;
import java.util.*;
/** Local in-process algorithm microbenchmark. Not a distributed-system throughput test. */
public class HeapBenchmark {
 public static void main(String[] args){
  System.out.println("candidates,iteration,build_ms,drain_ms");
  Instant now=Instant.parse("2026-01-01T00:00:00Z");Random rng=new Random(42);
  for(int size:new int[]{1000,10000,100000}){
   var candidates=new ArrayList<Policy.Candidate>(size);
   for(int i=0;i<size;i++)candidates.add(new Policy.Candidate(new UUID(0,i),1+rng.nextInt(10),now.minusSeconds(rng.nextInt(1200)),now.minusSeconds(1201+i)));
   for(int i=-3;i<5;i++){long start=System.nanoTime();var heap=Policy.heap(candidates,now);long built=System.nanoTime();int n=0;while(heap.poll()!=null)n++;long end=System.nanoTime();if(n!=size)throw new AssertionError();if(i>=0)System.out.printf(Locale.ROOT,"%d,%d,%.3f,%.3f%n",size,i+1,(built-start)/1e6,(end-built)/1e6);}
  }
 }
}
