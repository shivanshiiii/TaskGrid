package io.taskgrid.auth;
import java.util.*;
import java.time.*;
import java.nio.charset.StandardCharsets;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@RestController @Profile("scheduler") @RequestMapping("/api/v1/auth")
public class AuthController {
 record Credentials(@Email @NotBlank @Size(max=254) String email,@NotBlank @Size(min=8,max=72) String password){}
 private final JdbcTemplate db;private final BCryptPasswordEncoder password;private final JwtEncoder encoder;private final String dummy;
 public AuthController(JdbcTemplate db,BCryptPasswordEncoder password,JwtEncoder encoder){this.db=db;this.password=password;this.encoder=encoder;this.dummy=password.encode(UUID.randomUUID().toString());}
 @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
 public Map<String,Object> register(@Valid @RequestBody Credentials c){
  check(c);UUID id=UUID.randomUUID();String email=c.email().strip().toLowerCase(Locale.ROOT);
  int n=db.update("INSERT INTO users(id,email,password_hash,role) VALUES(?,?,?,'USER') ON CONFLICT(email) DO NOTHING",id,email,password.encode(c.password()));
  if(n==0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Email already registered");return token(id,email,"USER");
 }
 @PostMapping("/login") public Map<String,Object> login(@Valid @RequestBody Credentials c){
  check(c);var rows=db.queryForList("SELECT id,email,password_hash,role FROM users WHERE email=?",c.email().strip().toLowerCase(Locale.ROOT));
  var row=rows.isEmpty()?null:rows.getFirst();
  if(!password.matches(c.password(),row==null?dummy:row.get("password_hash").toString())||row==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials");
  return token((UUID)row.get("id"),row.get("email").toString(),row.get("role").toString());
 }
 private void check(Credentials c){if(c.password().getBytes(StandardCharsets.UTF_8).length>72)throw new IllegalArgumentException();}
 private Map<String,Object> token(UUID id,String email,String role){Instant now=Instant.now();var claims=JwtClaimsSet.builder().issuer("taskgrid").subject(id.toString()).issuedAt(now).expiresAt(now.plus(Duration.ofHours(2))).claim("role",role).claim("email",email).build();
  String token=encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
  return Map.of("token",token,"id",id,"email",email,"role",role);
 }
 @Bean ApplicationRunner seed(@Value("${taskgrid.development}")boolean dev,@Value("${taskgrid.demo-password}")String pw){return args->{
  if(dev&&!pw.isBlank()){if(pw.length()<8||pw.getBytes(StandardCharsets.UTF_8).length>72)throw new IllegalStateException("DEMO_PASSWORD must be 8-72 bytes");for(String role:List.of("USER","ADMIN"))db.update("INSERT INTO users(id,email,password_hash,role) VALUES(?,?,?,?) ON CONFLICT(email) DO NOTHING",UUID.randomUUID(),role.toLowerCase(Locale.ROOT)+"@taskgrid.local",password.encode(pw),role);}
 };}
}
