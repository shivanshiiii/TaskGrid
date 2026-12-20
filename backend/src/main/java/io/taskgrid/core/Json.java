package io.taskgrid.core;
import com.fasterxml.jackson.databind.*;
import org.springframework.stereotype.Component;
@Component
public class Json {
 private final ObjectMapper mapper;
 public Json(ObjectMapper mapper){this.mapper=mapper;}
 public String write(Object value){try{return mapper.writeValueAsString(value);}catch(Exception e){throw new IllegalArgumentException("Invalid JSON",e);}}
 public <T>T read(String value,Class<T> type){try{return mapper.readValue(value,type);}catch(Exception e){throw new IllegalArgumentException("Invalid JSON",e);}}
 public JsonNode tree(String value){return read(value,JsonNode.class);}
}
