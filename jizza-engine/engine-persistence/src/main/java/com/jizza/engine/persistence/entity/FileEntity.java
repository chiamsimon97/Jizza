package com.jizza.engine.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "files")
public class FileEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  /** Null once the uploader deleted their account, for a file that belongs to an organization. */
  private UUID userId;

  /** The organization a job file belongs to; null for a person's own file. */
  private UUID workspaceId;

  @Column(nullable = false, columnDefinition = "text")
  private String storageRef;

  private String filename;

  private String contentType;

  private Long sizeBytes;

  private String scanStatus;

  private String sha256;

  /** The agent whose memory this file belongs to; null for files that are not agent memory. */
  private UUID agentId;

  /** The knowledge entry holding this file's readable text, when it has any. */
  private UUID knowledgeEntryId;

  private Instant createdAt;

  public UUID getId() { return id; }
  public void setId(UUID id) { this.id = id; }

  public UUID getWorkspaceId() { return workspaceId; }
  public void setWorkspaceId(UUID workspaceId) { this.workspaceId = workspaceId; }

  public UUID getUserId() { return userId; }
  public void setUserId(UUID userId) { this.userId = userId; }

  public String getStorageRef() { return storageRef; }
  public void setStorageRef(String storageRef) { this.storageRef = storageRef; }

  public String getFilename() { return filename; }
  public void setFilename(String filename) { this.filename = filename; }

  public String getContentType() { return contentType; }
  public void setContentType(String contentType) { this.contentType = contentType; }

  public Long getSizeBytes() { return sizeBytes; }
  public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }

  public String getScanStatus() { return scanStatus; }
  public void setScanStatus(String scanStatus) { this.scanStatus = scanStatus; }

  public String getSha256() { return sha256; }
  public void setSha256(String sha256) { this.sha256 = sha256; }

  public UUID getAgentId() { return agentId; }
  public void setAgentId(UUID agentId) { this.agentId = agentId; }

  public UUID getKnowledgeEntryId() { return knowledgeEntryId; }
  public void setKnowledgeEntryId(UUID knowledgeEntryId) { this.knowledgeEntryId = knowledgeEntryId; }

  public Instant getCreatedAt() { return createdAt; }
  public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

  @PrePersist
  void onCreate() {
    Instant now = Instant.now();
    if (createdAt == null) createdAt = now;
  }
}
