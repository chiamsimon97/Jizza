package com.jizza.engine.persistence.entity;

import com.jizza.engine.api.enums.PlatformRole;
import com.jizza.engine.api.enums.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
public class UserEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  // citext, so email comparison is case-insensitive in the database rather than only in
  // the queries that remember to lower-case.
  @Column(nullable = false, unique = true, columnDefinition = "citext")
  private String email;

  @Column(nullable = false, columnDefinition = "text")
  private String passwordHash;

  private byte[] mfaSecret;

  private boolean mfaEnabled;

  @Column(columnDefinition = "text")
  private String recoveryHash;

  @Column(nullable = false)
  private UserStatus status;

  private int failedLogins;

  private Instant lockedUntil;

  private Instant lastLoginAt;

  private byte[] mfaPendingSecret;

  private Long mfaLastStep;

  private Instant mfaEnabledAt;

  /** When the person proved they receive mail at {@link #email}; null until then (JZ-14). */
  private Instant emailVerifiedAt;

  /** Set only by configuration at startup; no request can change it. */
  @Column(nullable = false)
  private PlatformRole platformRole = PlatformRole.NONE;

  private UUID lastActiveWorkspaceId;

  private Instant createdAt;

  private Instant updatedAt;

  public UUID getId() { return id; }
  public void setId(UUID id) { this.id = id; }

  public String getEmail() { return email; }
  public void setEmail(String email) { this.email = email; }

  public String getPasswordHash() { return passwordHash; }
  public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

  public byte[] getMfaSecret() { return mfaSecret; }
  public void setMfaSecret(byte[] mfaSecret) { this.mfaSecret = mfaSecret; }

  public boolean isMfaEnabled() { return mfaEnabled; }
  public void setMfaEnabled(boolean mfaEnabled) { this.mfaEnabled = mfaEnabled; }

  public String getRecoveryHash() { return recoveryHash; }
  public void setRecoveryHash(String recoveryHash) { this.recoveryHash = recoveryHash; }

  public UserStatus getStatus() { return status; }
  public void setStatus(UserStatus status) { this.status = status; }

  public byte[] getMfaPendingSecret() { return mfaPendingSecret; }
  public void setMfaPendingSecret(byte[] mfaPendingSecret) { this.mfaPendingSecret = mfaPendingSecret; }

  public Long getMfaLastStep() { return mfaLastStep; }
  public void setMfaLastStep(Long mfaLastStep) { this.mfaLastStep = mfaLastStep; }

  public Instant getMfaEnabledAt() { return mfaEnabledAt; }
  public void setMfaEnabledAt(Instant mfaEnabledAt) { this.mfaEnabledAt = mfaEnabledAt; }

  public PlatformRole getPlatformRole() { return platformRole; }
  public void setPlatformRole(PlatformRole platformRole) { this.platformRole = platformRole; }

  public UUID getLastActiveWorkspaceId() { return lastActiveWorkspaceId; }
  public void setLastActiveWorkspaceId(UUID lastActiveWorkspaceId) { this.lastActiveWorkspaceId = lastActiveWorkspaceId; }

  public int getFailedLogins() { return failedLogins; }
  public void setFailedLogins(int failedLogins) { this.failedLogins = failedLogins; }

  public Instant getLockedUntil() { return lockedUntil; }
  public void setLockedUntil(Instant lockedUntil) { this.lockedUntil = lockedUntil; }

  public Instant getLastLoginAt() { return lastLoginAt; }
  public void setLastLoginAt(Instant lastLoginAt) { this.lastLoginAt = lastLoginAt; }

  public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
  public void setEmailVerifiedAt(Instant emailVerifiedAt) { this.emailVerifiedAt = emailVerifiedAt; }

  public Instant getCreatedAt() { return createdAt; }
  public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

  public Instant getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

  @PrePersist
  void onCreate() {
    Instant now = Instant.now();
    if (createdAt == null) createdAt = now;
    if (updatedAt == null) updatedAt = now;
  }

  @PreUpdate
  void onUpdate() { updatedAt = Instant.now(); }
}
