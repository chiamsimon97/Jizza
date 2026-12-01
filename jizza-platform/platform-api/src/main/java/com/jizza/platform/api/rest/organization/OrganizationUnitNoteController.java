package com.jizza.platform.api.rest.organization;

import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentWorkspace;
import com.jizza.platform.usecase.organization.OrgUnitNoteUseCase;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Unit notes (spec 2.12). Who may read or write is decided per unit in the use case; a unit out of reach is not found. */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/organization/units/{unitId}/notes")
@ConditionalOnProperty(name = "jizza.org-blueprints.enabled", havingValue = "true")
public class OrganizationUnitNoteController {

  public record NoteRequest(String body) {}

  private final OrgUnitNoteUseCase notes;

  public OrganizationUnitNoteController(OrgUnitNoteUseCase notes) {
    this.notes = notes;
  }

  @GetMapping
  public OrgUnitNoteUseCase.NotePage list(@PathVariable UUID unitId) {
    return notes.list(CurrentWorkspace.access(), unitId);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public OrgUnitNoteUseCase.NoteView add(@PathVariable UUID unitId, @RequestBody NoteRequest r) {
    return notes.add(CurrentWorkspace.access(), unitId, r.body());
  }

  @DeleteMapping("/{noteId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable UUID unitId, @PathVariable UUID noteId) {
    notes.delete(CurrentWorkspace.access(), unitId, noteId);
  }
}
