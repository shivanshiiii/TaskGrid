package io.taskgrid.api;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import org.springframework.context.annotation.*;
@Configuration @Profile("scheduler")
public class OpenApiConfig {
 @Bean OpenAPI taskgridOpenApi(){
  return new OpenAPI().info(new Info().title("TaskGrid API").version("1.0")).components(new Components().addSecuritySchemes("bearer",new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))).addSecurityItem(new SecurityRequirement().addList("bearer"));
 }
}
