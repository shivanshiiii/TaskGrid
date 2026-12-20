package io.taskgrid;
import io.taskgrid.core.Policy;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class PolicyTest {
 Instant now=Instant.parse("2025-01-01T12:00:00Z");
 Policy.Candidate job(int priority,long age){return new Policy.Candidate(UUID.randomUUID(),priority,now.minusSeconds(age),now.minusSeconds(age));}
 @Test void higherPriorityFirst(){var low=job(2,0);var high=job(9,0);assertEquals(high,Policy.heap(List.of(low,high),now).poll());}
 @Test void fifoForTies(){var older=job(5,30);var newer=job(5,10);assertEquals(older,Policy.heap(List.of(newer,older),now).poll());}
 @Test void futureExcluded(){assertTrue(Policy.heap(List.of(job(10,-10)),now).isEmpty());}
 @Test void agingPreventsStarvation(){var old=job(1,600);var recent=job(10,0);assertEquals(old,Policy.heap(List.of(recent,old),now).poll());}
 @Test void allowedTransitions(){assertTrue(Policy.allows(Policy.State.RUNNING,Policy.State.RETRYING));assertTrue(Policy.allows(Policy.State.QUEUED,Policy.State.RUNNING));}
 @Test void invalidTransitions(){assertFalse(Policy.allows(Policy.State.COMPLETED,Policy.State.RUNNING));assertFalse(Policy.allows(Policy.State.PENDING,Policy.State.COMPLETED));}
 @Test void retryJitterBounded(){for(int i=0;i<20;i++){long delay=Policy.retryDelay(3,new Random(i));assertTrue(delay>=8&&delay<=12);}}
 @Test void retryCapped(){assertTrue(Policy.retryDelay(100,new Random(1))<=384);}
}
