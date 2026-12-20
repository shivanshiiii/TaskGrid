package io.taskgrid.auth;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.UUID;
public record Identity(UUID id,String role) {
 public static Identity of(Jwt jwt){return new Identity(UUID.fromString(jwt.getSubject()),jwt.getClaimAsString("role"));}
 public boolean admin(){return "ADMIN".equals(role);}
}
