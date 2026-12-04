package com.jizza.engine.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One workflow the AI suggested from a Record with Jizza recording. {@code proposal} is the
 * suggestion as Jizza checked it, sealed and frozen, so what was approved can be compared with it.
 */
@Entity
@Table(name = "web_recording_suggestions")
public class WebRecordingSuggestionEntity {

  @Id
  private UUID id;

  @Column(nullable = false)
  private UUID recordingId;

  @Column(nullable = false)
  private UUID ownerId;

  private int idx;

  @Column(nullable = false)
  private String name;

  private UUID draftId;

  @Column(nullable = false)
  private byte[] proposal;

  @Column(nullable = false)
  private String status;

  private UUID workflowId;

  @Column(nullable = false)
  private Instant createdAt;

  private Instant decidedAt;

  public UUID getId() { return id; }
  public void setId(UUID id) { this.id = id; }
  public UUID getRecordingId() { return recordingId; }
  public void setRecordingId(UUID recordingId) { this.recordingId = recordingId; }
  public UUID getOwnerId() { return ownerId; }
  public void setOwnerId(UUID ownerId) { this.ownerId = ownerId; }
  public int getIdx() { return idx; }
  public void setIdx(int idx) { this.idx = idx; }
  public String getName() { return name; }
  public void setName(String name) { this.name = name; }
  public UUID getDraftId() { return draftId; }
  public void setDraftId(UUID draftId) { this.draftId = draftId; }
  public byte[] getProposal() { return proposal; }
  public void setProposal(byte[] proposal) { this.proposal = proposal; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public UUID getWorkflowId() { return workflowId; }
  public void setWorkflowId(UUID workflowId) { this.workflowId = workflowId; }
  public Instant getCreatedAt() { return createdAt; }
  public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
  public Instant getDecidedAt() { return decidedAt; }
  public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
}
