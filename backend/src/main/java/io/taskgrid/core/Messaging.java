package io.taskgrid.core;
import org.springframework.amqp.core.*;
import org.springframework.context.annotation.*;
@Configuration @Profile("!gateway")
public class Messaging {
 public static final String EXCHANGE="taskgrid.events", WORK="taskgrid.work", DEAD="taskgrid.dead";
 @Bean DirectExchange taskExchange(){return new DirectExchange(EXCHANGE);}
 @Bean Queue workQueue(){return QueueBuilder.durable(WORK).deadLetterExchange(EXCHANGE).deadLetterRoutingKey(DEAD).build();}
 @Bean Queue deadQueue(){return QueueBuilder.durable(DEAD).build();}
 @Bean Binding workBinding(){return BindingBuilder.bind(workQueue()).to(taskExchange()).with(WORK);}
 @Bean Binding deadBinding(){return BindingBuilder.bind(deadQueue()).to(taskExchange()).with(DEAD);}
}
