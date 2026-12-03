package com.jizza.engine.workflow.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.util.Json;
import com.jizza.engine.persistence.entity.WorkflowEntity;
import com.jizza.engine.persistence.repository.WorkflowRepository;
import com.jizza.engine.persistence.repository.WorkflowVersionRepository;
import com.jizza.engine.workflow.engine.WorkflowValidator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Deleting a recording deletes the steps it repeats for each item, and nothing else. */
class RecordedLoopDeleteTest {

  private static WorkflowEntity workflow(UUID user, String graph) {
    WorkflowEntity w = new WorkflowEntity();
    w.setId(UUID.randomUUID());
    w.setUserId(user);
    w.setGraph(Json.read(graph));
    return w;
  }

  @Test
  void deletingARecordingDeletesTheStepsItRepeats() {
    UUID user = UUID.randomUUID();
    WorkflowEntity child = workflow(user, "{\"nodes\":[{\"id\":\"start\",\"type\":\"TRIGGER\","
        + "\"config\":{\"recordedEach\":true}}],\"edges\":[]}");
    // A module run by a For each step the person built is theirs to keep.
    WorkflowEntity module = workflow(user, "{\"nodes\":[{\"id\":\"start\",\"type\":\"TRIGGER\"}],\"edges\":[]}");
    WorkflowEntity parent = workflow(user, "{\"nodes\":["
        + "{\"id\":\"each\",\"type\":\"FOR_EACH\",\"config\":{\"workflowId\":\"" + child.getId()
        + "\",\"recordedEach\":true}},"
        + "{\"id\":\"other\",\"type\":\"FOR_EACH\",\"config\":{\"workflowId\":\"" + module.getId()
        + "\"}}],\"edges\":[]}");
    List<WorkflowEntity> rows = List.of(child, module, parent);
    WorkflowRepository workflows = mock(WorkflowRepository.class);
    when(workflows.findById(any())).thenAnswer(i -> rows.stream()
        .filter(w -> w.getId().equals(i.getArgument(0))).findFirst());
    var registry = new DefaultWorkflowRegistry(workflows, mock(WorkflowVersionRepository.class),
        new WorkflowValidator());

    registry.delete(parent.getId());

    assertThat(parent.getDeletedAt()).isNotNull();
    assertThat(child.getDeletedAt()).isNotNull();
    assertThat(child.isDisabled()).isTrue();
    assertThat(module.getDeletedAt()).isNull();
  }
}
