package com.jizza.platform.usecase.device;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.authz.PermissionEvaluator;
import com.jizza.engine.api.authz.Permissions;
import com.jizza.engine.api.device.DeviceActionCatalog;
import com.jizza.engine.api.device.DeviceActionSpec;
import com.jizza.engine.api.device.DeviceCommandDto;
import com.jizza.engine.api.device.DeviceCommands;
import com.jizza.engine.api.device.DeviceDto;
import com.jizza.engine.api.device.Devices;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.error.NotFoundException;
import com.jizza.engine.api.error.StepUpRequiredException;
import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.util.Json;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.springframework.stereotype.Service;

/**
 * Settings › Devices: pairing a device, seeing and changing the ones paired, enrollment tokens for
 * machines nobody sits at, and the commands and logs of each.
 *
 * <p>What is decided here: a person sees and changes their own devices, and the account's shared
 * ones; someone with {@code device_manage} sees and changes every device of the account; a device
 * of another account reads as missing.
 *
 * <p>On a shared device, the commands (their input and output), their files and cancelling them
 * belong to whoever sent them: other members see and touch only their own, unless they manage the
 * account's devices (JZ-29). Another member's command reads as missing, and the log lines about
 * it are left out.
 */
@Service
public class DeviceUseCase {

  static final int MAX_ENROLLMENT_USES = 1000;
  static final Duration MAX_ENROLLMENT_VALIDITY = Duration.ofDays(90);

  private final Devices devices;
  private final DeviceCommands commands;
  private final DeviceActionCatalog catalog;
  private final PermissionEvaluator permissions;
  private final AuditLog audit;

  public DeviceUseCase(Devices devices, DeviceCommands commands, DeviceActionCatalog catalog,
                       PermissionEvaluator permissions, AuditLog audit) {
    this.devices = devices;
    this.commands = commands;
    this.catalog = catalog;
    this.permissions = permissions;
    this.audit = audit;
  }

  public List<DeviceDto> list(Access access) {
    return manager(access) ? devices.listAll(access.workspaceId())
        : devices.list(access.workspaceId(), access.userId());
  }

  public DeviceDto get(Access access, UUID deviceId) {
    return visible(access, deviceId);
  }

  public Devices.PairingCode startPairing(Access access, String serverUrl) {
    return devices.startPairing(access.userId(), access.workspaceId(), serverUrl);
  }

  public Devices.PairingStatus pairingStatus(Access access, UUID pairingId) {
    Devices.PairingStatus status = devices.pairingStatus(access.userId(), pairingId)
        .orElseThrow(() -> new NotFoundException("Pairing", pairingId));
    DeviceDto device = status.device();
    if (device != null && !device.workspaceId().equals(access.workspaceId())) {
      throw new NotFoundException("Pairing", pairingId);
    }
    return status;
  }

  public Map<String, String> installers() {
    return devices.installers();
  }

  /** Changes a device. Loosening its guardrails needs a fresh step-up, which this cannot see. */
  public DeviceDto update(Access access, UUID deviceId, Devices.DeviceChanges changes) {
    return update(access, deviceId, changes, () -> false);
  }

  /**
   * Changes a device. Unblocking an action or turning shell on widens what the device can be told
   * to do, so either needs a fresh step-up (JZ-08); renaming, tagging or blocking more does not.
   */
  public DeviceDto update(Access access, UUID deviceId, Devices.DeviceChanges changes,
                          BooleanSupplier stepUpFresh) {
    DeviceDto device = writable(access, deviceId);
    if (changes.name() != null && changes.name().isBlank()) {
      throw new ValidationException("Give the device a name");
    }
    if (loosens(device, changes) && !stepUpFresh.getAsBoolean()) {
      throw new StepUpRequiredException();
    }
    DeviceDto updated = devices.update(device.id(), changes);
    audit.record(access.userId(), ActorType.USER, null, "device.updated", updated.name(),
        Json.obj().put("deviceId", device.id().toString())
            .put("shellEnabled", updated.shellEnabled()).put("autoUpdate", updated.autoUpdate())
            .set("toolTypes", changes.toolTypes() == null ? null : Json.toNode(changes.toolTypes())));
    return updated;
  }

  public DeviceDto setEnabled(Access access, UUID deviceId, boolean enabled) {
    DeviceDto device = writable(access, deviceId);
    DeviceDto changed = devices.setEnabled(device.id(), enabled);
    audit.record(access.userId(), ActorType.USER, null,
        enabled ? "device.enabled" : "device.disabled", device.name(),
        Json.obj().put("deviceId", device.id().toString()));
    return changed;
  }

  /** What the Jizza app on the caller's own phone may do. Only the person who paired it sees it. */
  public com.jizza.engine.api.device.PhoneAccess phoneAccess(Access access, UUID deviceId) {
    return devices.phoneAccess(ownPhone(access, deviceId).id());
  }

  public com.jizza.engine.api.device.PhoneAccess setPhoneAccess(
      Access access, UUID deviceId, com.jizza.engine.api.device.PhoneAccess level) {
    return devices.setPhoneAccess(ownPhone(access, deviceId).id(), level);
  }

  private DeviceDto ownPhone(Access access, UUID deviceId) {
    DeviceDto device = writable(access, deviceId);
    if (!access.userId().equals(device.ownerUserId())) {
      throw new ValidationException("Only the person who paired this device can change what it "
          + "may do with their account");
    }
    return device;
  }

  /**
   * The owner confirms a device they just paired, so it may approve smart sign-ins before its
   * probation ends (JZ-03). Only the person who paired it can vouch for it.
   */
  public DeviceDto confirm(Access access, UUID deviceId) {
    DeviceDto device = visible(access, deviceId);
    if (!access.userId().equals(device.ownerUserId())) {
      throw new ValidationException("Only the person who paired this device can confirm it");
    }
    return devices.confirm(device.id());
  }

  public void revoke(Access access, UUID deviceId) {
    DeviceDto device = writable(access, deviceId);
    devices.revoke(device.id(), "Removed in Settings");
  }

  public List<DeviceCommandDto> commands(Access access, UUID deviceId, int limit) {
    DeviceDto device = visible(access, deviceId);
    int capped = Math.max(1, Math.min(limit, 200));
    return seesEveryCommand(access, device) ? commands.recent(device.id(), capped)
        : commands.recentBy(device.id(), access.userId(), capped);
  }

  public DeviceCommandDto cancelCommand(Access access, UUID deviceId, UUID commandId) {
    DeviceDto device = visible(access, deviceId);
    boolean all = seesEveryCommand(access, device);
    DeviceCommandDto command = commands.find(commandId)
        .filter(c -> c.deviceId().equals(device.id()))
        .filter(c -> all || access.userId().equals(c.userId()))
        .orElseThrow(() -> new NotFoundException("Device command", commandId));
    commands.cancel(command.id(), "Cancelled in Settings");
    return commands.find(command.id()).orElse(command);
  }

  public List<Devices.DeviceLogLine> logs(Access access, UUID deviceId, int limit) {
    DeviceDto device = visible(access, deviceId);
    List<Devices.DeviceLogLine> lines = devices.logs(device.id(), Math.max(1, Math.min(limit, 500)));
    if (seesEveryCommand(access, device)) return lines;
    // On a shared device, a line about a command shows only to whoever sent that command; lines
    // about the device itself (connecting, updating) show to everyone who sees the device.
    Map<UUID, Boolean> mine = new java.util.HashMap<>();
    return lines.stream()
        .filter(l -> l.commandId() == null
            || mine.computeIfAbsent(l.commandId(), id -> sentBy(access, id)))
        .toList();
  }

  /** Sends a ping and waits a few seconds, so the person sees the round trip work. */
  public DeviceCommandDto testConnection(Access access, UUID deviceId) {
    DeviceDto device = visible(access, deviceId);
    DeviceCommandDto sent = devices.ping(access.userId(), access.workspaceId(), device.id());
    return commands.await(sent.id(), Duration.ofSeconds(8));
  }

  public Devices.DeviceFile file(Access access, UUID deviceId, UUID fileId) {
    DeviceDto device = visible(access, deviceId);
    boolean all = seesEveryCommand(access, device);
    return devices.file(fileId).filter(f -> f.deviceId().equals(device.id()))
        .filter(f -> all || sentBy(access, f.commandId()))
        .orElseThrow(() -> new NotFoundException("Device file", fileId));
  }

  public List<Devices.EnrollmentToken> enrollmentTokens(Access access) {
    return devices.enrollmentTokens(access.workspaceId());
  }

  public Devices.EnrollmentToken createEnrollmentToken(Access access, String name, Integer uses,
                                                       Integer validDays, List<String> tags) {
    if (name == null || name.isBlank()) throw new ValidationException("Give the token a name");
    int count = uses == null ? 1 : uses;
    if (count < 1 || count > MAX_ENROLLMENT_USES) {
      throw new ValidationException("A token can enroll between 1 and " + MAX_ENROLLMENT_USES
          + " machines");
    }
    Duration validFor = Duration.ofDays(validDays == null ? 7 : validDays);
    if (validFor.isNegative() || validFor.isZero() || validFor.compareTo(MAX_ENROLLMENT_VALIDITY) > 0) {
      throw new ValidationException("A token can be valid for 1 to 90 days");
    }
    return devices.createEnrollmentToken(access.userId(), access.workspaceId(), name.strip(), count,
        validFor, tags == null ? List.of() : tags);
  }

  public void revokeEnrollmentToken(Access access, UUID tokenId) {
    devices.revokeEnrollmentToken(access.workspaceId(), tokenId);
    audit.record(access.userId(), ActorType.USER, null, "device.enrollment_token_revoked", null,
        Json.obj().put("tokenId", tokenId.toString()));
  }

  public List<DeviceActionSpec> catalog() {
    return catalog.all().stream()
        .filter(action -> action.description() == null
            || !action.description().startsWith("Deprecated:"))
        .toList();
  }

  /**
   * Whether the caller sees every command on the device: it is their own device (only they send to
   * it), or they manage the account's devices. Otherwise, on a shared device, only their own.
   */
  private boolean seesEveryCommand(Access access, DeviceDto device) {
    return access.userId().equals(device.ownerUserId()) || manager(access);
  }

  /** Whether the caller sent the command a file belongs to. A file of no command is no one's. */
  private boolean sentBy(Access access, UUID commandId) {
    return commandId != null && commands.find(commandId)
        .map(c -> access.userId().equals(c.userId())).orElse(false);
  }

  /** Whether the change unblocks an action that is blocked now, or turns shell on. */
  static boolean loosens(DeviceDto device, Devices.DeviceChanges changes) {
    if (Boolean.TRUE.equals(changes.shellEnabled()) && !device.shellEnabled()) return true;
    if (changes.blockedActions() == null || device.blockedActions() == null) return false;
    java.util.Set<String> after = changes.blockedActions().stream()
        .filter(java.util.Objects::nonNull).map(String::trim)
        .collect(java.util.stream.Collectors.toSet());
    return device.blockedActions().stream().anyMatch(a -> !after.contains(a.trim()));
  }

  private boolean manager(Access access) {
    return permissions.isAllowed(access.userId(), access.workspaceId(), Permissions.DEVICE_MANAGE);
  }

  /**
   * A device the caller may change: their own, or a shared (ownerless) one only for someone who
   * manages the account's devices. Seeing a shared device is not enough to reconfigure it.
   */
  private DeviceDto writable(Access access, UUID deviceId) {
    DeviceDto device = visible(access, deviceId);
    boolean own = access.userId().equals(device.ownerUserId());
    if (!own && !manager(access)) {
      throw new com.jizza.engine.api.error.PermissionDeniedException(Permissions.DEVICE_MANAGE,
          "devices");
    }
    return device;
  }

  private DeviceDto visible(Access access, UUID deviceId) {
    DeviceDto device = devices.find(deviceId)
        .filter(d -> d.workspaceId().equals(access.workspaceId()))
        .filter(d -> d.status() != com.jizza.engine.api.device.DeviceStatus.REVOKED)
        .orElseThrow(() -> new NotFoundException("Device", deviceId));
    boolean mine = device.ownerUserId() == null || device.ownerUserId().equals(access.userId());
    if (!mine && !manager(access)) throw new NotFoundException("Device", deviceId);
    return device;
  }
}
