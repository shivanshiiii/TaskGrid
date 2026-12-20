package io.taskgrid.core;
import java.util.UUID;
public record Wire(UUID taskId,UUID dispatchToken){}
