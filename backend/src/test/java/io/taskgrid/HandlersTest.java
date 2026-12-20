package io.taskgrid;
import io.taskgrid.core.Handlers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import static org.junit.jupiter.api.Assertions.*;
class HandlersTest {
 private final Handlers handlers=new Handlers(new JavaMailSenderImpl(),false);
 private final ObjectMapper mapper=new ObjectMapper();
 @Test void primes()throws Exception{var result=handlers.run("PRIMES",mapper.readTree("{\"limit\":20}")).result();assertEquals(8,result.get("primeCount"));assertEquals(19,result.get("largestPrime"));}
 @Test void checksum()throws Exception{assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",handlers.run("CHECKSUM",mapper.readTree("{\"content\":\"abc\"}")).result().get("sha256"));}
 @Test void csv()throws Exception{var p=mapper.createObjectNode().put("csv","name,value\na,10\nb,20\nc,bad").put("column","value");var r=handlers.run("CSV",p).result();assertEquals(2,r.get("validRows"));assertEquals(1,r.get("invalidRows"));assertEquals(15.0,r.get("mean"));}
 @Test void reportEscapesSpreadsheetFormula(){var p=mapper.createObjectNode().put("csv","value\n=1+1");assertTrue(new String(handlers.run("REPORT",p).artifact(),java.nio.charset.StandardCharsets.UTF_8).contains("'=1+1"));}
 @Test void rejectsUnboundedPrimeInput(){assertThrows(IllegalArgumentException.class,()->handlers.run("PRIMES",mapper.createObjectNode().put("limit",5000001)));}
 @Test void rejectsUnknownHandler(){assertThrows(IllegalArgumentException.class,()->handlers.run("SHELL",mapper.createObjectNode()));}
 @Test void devFailureDisabled(){assertThrows(IllegalArgumentException.class,()->handlers.run("FAIL",mapper.createObjectNode()));}
 @Test void emailRestricted(){assertThrows(IllegalArgumentException.class,()->handlers.validate("EMAIL",mapper.createObjectNode().put("to","someone@example.com").put("subject","x").put("body","y")));}
}
