package io.taskgrid;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication
@EnableScheduling
public class TaskGridApplication {
 public static void main(String[] args){SpringApplication.run(TaskGridApplication.class,args);}
}
