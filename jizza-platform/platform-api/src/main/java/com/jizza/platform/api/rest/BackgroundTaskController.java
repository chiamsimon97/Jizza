package com.jizza.platform.api.rest;

import com.jizza.engine.api.background.BackgroundTasks;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** G18: background tasks under Tasks. One the person starts here runs at once; Jizza's wait for approval. */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/background-tasks")
public class BackgroundTaskController {

  public record NewTask(String title, String ask, List<String> parts, Integer maxMinutes, Double spendLimit) {}

  private final BackgroundTasks tasks;

  public BackgroundTaskController(BackgroundTasks tasks) {
    this.tasks = tasks;
  }

  @GetMapping
  public List<BackgroundTasks.Task> list() {
    return tasks.list(CurrentUser.userId());
  }

  @GetMapping("/{id}")
  public BackgroundTasks.Task get(@PathVariable UUID id) {
    return tasks.get(CurrentUser.userId(), id);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public BackgroundTasks.Task create(@RequestBody NewTask t) {
    return tasks.create(CurrentUser.userId(), t.title(), t.ask(), t.parts(), t.maxMinutes(),
        t.spendLimit(), null, true);
  }

  @PostMapping("/{id}/pause")
  public BackgroundTasks.Task pause(@PathVariable UUID id) {
    return tasks.pause(CurrentUser.userId(), id);
  }

  @PostMapping("/{id}/resume")
  public BackgroundTasks.Task resume(@PathVariable UUID id) {
    return tasks.resume(CurrentUser.userId(), id);
  }

  @PostMapping("/{id}/stop")
  public BackgroundTasks.Task stop(@PathVariable UUID id) {
    return tasks.stop(CurrentUser.userId(), id);
  }
}
