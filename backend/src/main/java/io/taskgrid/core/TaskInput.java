package io.taskgrid.core;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;
import java.time.Instant;
public record TaskInput(@NotBlank @Size(max=120) String name,@Size(max=1000) String description,@NotBlank String type,@NotNull JsonNode payload,@Min(1) @Max(10) int priority,@Min(0) @Max(10) int maxRetries,@Min(1) @Max(300) int timeoutSeconds,Instant scheduledAt,@Size(max=120) String cron){}
