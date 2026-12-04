package com.jizza.platform.api.rest;

import com.jizza.engine.api.webauto.RecordWithJizza;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.util.RequiresPermission;
import com.jizza.platform.usecase.webauto.RecordWithJizzaUseCase;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Record with Jizza: the video, pictures and AI suggestions of a recording. Absent (404) while
 * {@code jizza.webauto.record-with-jizza.enabled} is off, which is how the web app knows to hide it.
 * Review and saving use the ordinary recording routes.
 */
@RestController
@RequestMapping("/api/web")
@ConditionalOnProperty(name = "jizza.webauto.record-with-jizza.enabled", havingValue = "true")
public class RecordWithJizzaController {

  private final RecordWithJizzaUseCase jizza;

  public RecordWithJizzaController(RecordWithJizzaUseCase jizza) {
    this.jizza = jizza;
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/jizza-status")
  public RecordWithJizza.Status status() {
    return jizza.status();
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/recordings/{id}/jizza")
  public RecordWithJizza.Media media(@PathVariable UUID id) {
    return jizza.media(CurrentWorkspace.access(), id);
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/recordings/{id}/jizza/video/{idx}")
  public ResponseEntity<byte[]> segment(@PathVariable UUID id, @PathVariable int idx) {
    return ResponseEntity.ok().contentType(MediaType.parseMediaType("video/webm"))
        .cacheControl(CacheControl.noStore())
        .body(jizza.segment(CurrentWorkspace.access(), id, idx));
  }

  @RequiresPermission(Permissions.DEVICE_VIEW)
  @GetMapping("/recordings/{id}/jizza/frames/{idx}")
  public ResponseEntity<byte[]> frame(@PathVariable UUID id, @PathVariable int idx) {
    return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
        .cacheControl(CacheControl.noStore())
        .body(jizza.frame(CurrentWorkspace.access(), id, idx));
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @PostMapping("/recordings/{id}/jizza/analyse")
  public RecordWithJizza.Media analyse(@PathVariable UUID id) {
    return jizza.analyse(CurrentWorkspace.access(), id);
  }

  @RequiresPermission(Permissions.DEVICE_USE)
  @DeleteMapping("/recordings/{id}/jizza/suggestions/{suggestionId}")
  public RecordWithJizza.Media dismiss(@PathVariable UUID id, @PathVariable UUID suggestionId) {
    return jizza.dismiss(CurrentWorkspace.access(), id, suggestionId);
  }
}
