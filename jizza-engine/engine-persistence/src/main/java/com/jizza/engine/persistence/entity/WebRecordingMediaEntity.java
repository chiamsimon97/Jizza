package com.jizza.engine.persistence.entity;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Record with Jizza: the video and pictures of one recording, and what the AI made of them. The
 * bytes live in {@code device_files}; {@code segments} and {@code frames} point at them.
 */
@Entity
@Table(name = "web_recording_media")
public class WebRecordingMediaEntity {

  @Id
  private UUID recordingId;

  @Column(nullable = false)
  private UUID ownerId;

  @Column(nullable = false)
  private String status;

  private int maxMinutes;
  private Long durationMs;
  private long videoBytes;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb", nullable = false)
  private JsonNode segments;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb", nullable = false)
  private JsonNode frames;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb", nullable = false)
  private JsonNode cut;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb", nullable = false)
  private JsonNode hidden;

  private String reason;

  /** What the analysis found apart from the suggestions: left-out parts, counts. No values. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb")
  private JsonNode analysis;

  private String model;
  private BigDecimal costUnits;
  private String errorKind;

  @Column(nullable = false)
  private Instant createdAt;

  private Instant receivedAt;
  private Instant analysedAt;

  @Column(nullable = false)
  private Instant expiresAt;

  public UUID getRecordingId() { return recordingId; }
  public void setRecordingId(UUID recordingId) { this.recordingId = recordingId; }
  public UUID getOwnerId() { return ownerId; }
  public void setOwnerId(UUID ownerId) { this.ownerId = ownerId; }
  public String getStatus() { return status; }
  public void setStatus(String status) { this.status = status; }
  public int getMaxMinutes() { return maxMinutes; }
  public void setMaxMinutes(int maxMinutes) { this.maxMinutes = maxMinutes; }
  public Long getDurationMs() { return durationMs; }
  public void setDurationMs(Long durationMs) { this.durationMs = durationMs; }
  public long getVideoBytes() { return videoBytes; }
  public void setVideoBytes(long videoBytes) { this.videoBytes = videoBytes; }
  public JsonNode getSegments() { return segments; }
  public void setSegments(JsonNode segments) { this.segments = segments; }
  public JsonNode getFrames() { return frames; }
  public void setFrames(JsonNode frames) { this.frames = frames; }
  public JsonNode getCut() { return cut; }
  public void setCut(JsonNode cut) { this.cut = cut; }
  public JsonNode getHidden() { return hidden; }
  public void setHidden(JsonNode hidden) { this.hidden = hidden; }
  public String getReason() { return reason; }
  public void setReason(String reason) { this.reason = reason; }
  public JsonNode getAnalysis() { return analysis; }
  public void setAnalysis(JsonNode analysis) { this.analysis = analysis; }
  public String getModel() { return model; }
  public void setModel(String model) { this.model = model; }
  public BigDecimal getCostUnits() { return costUnits; }
  public void setCostUnits(BigDecimal costUnits) { this.costUnits = costUnits; }
  public String getErrorKind() { return errorKind; }
  public void setErrorKind(String errorKind) { this.errorKind = errorKind; }
  public Instant getCreatedAt() { return createdAt; }
  public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
  public Instant getReceivedAt() { return receivedAt; }
  public void setReceivedAt(Instant receivedAt) { this.receivedAt = receivedAt; }
  public Instant getAnalysedAt() { return analysedAt; }
  public void setAnalysedAt(Instant analysedAt) { this.analysedAt = analysedAt; }
  public Instant getExpiresAt() { return expiresAt; }
  public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
