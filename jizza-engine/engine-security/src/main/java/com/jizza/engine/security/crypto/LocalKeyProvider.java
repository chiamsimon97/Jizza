package com.jizza.engine.security.crypto;

import com.jizza.engine.api.crypto.KeyProvider;
import com.jizza.engine.security.config.SecurityProperties;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Resolves the master key for local-first running, in order of preference: a PKCS12 keystore, a
 * key file outside the repository, then a dev-only environment variable. Nothing here ever reads a
 * key from the source tree.
 *
 * <p>The key file supports rotation: it holds {@code <keyId>=<base64>} lines plus {@code active=},
 * so ciphertext written under a retired key still decrypts.
 */
@Component
public class LocalKeyProvider implements KeyProvider {

  private static final Logger log = LoggerFactory.getLogger(LocalKeyProvider.class);
  private static final String ACTIVE = "active";

  private final Map<String, SecretKey> keys = new HashMap<>();
  private final String activeKeyId;

  public LocalKeyProvider(SecurityProperties props) {
    if (props.getKeystorePath() != null && !props.getKeystorePath().isBlank()) {
      activeKeyId = loadFromKeystore(props);
    } else if (hasFile(props) && (Files.exists(Path.of(props.getMasterKeyFile())) || !hasEnvKey(props))) {
      if (hasEnvKey(props)) {
        log.warn("Both a master key file ({}) and JIZZA_MASTER_KEY are set; the key file is used and "
            + "the environment key is ignored.", props.getMasterKeyFile());
      }
      activeKeyId = loadFromFile(Path.of(props.getMasterKeyFile()));
    } else if (hasEnvKey(props)) {
      // The key file is only a default location and does not exist yet: the key the operator
      // supplied is used rather than silently minting a new one beside it, which would leave
      // everything written under the environment key unreadable.
      if (!props.isAllowEnvMasterKey()) {
        throw new IllegalStateException(
            "An environment-supplied master key is dev-only; configure jizza.security.keystore-path "
                + "or master-key-file for this profile");
      }
      log.warn("Using the environment-supplied master key. This is intended for development only; "
          + "configure a keystore or key file before handling real credentials.");
      keys.put("env", new SecretKeySpec(Base64.getDecoder().decode(props.getMasterKey()), "AES"));
      activeKeyId = "env";
    } else {
      throw new IllegalStateException(
          "No master key configured. Set jizza.security.keystore-path, master-key-file, or "
              + "(development only) JIZZA_MASTER_KEY. See README.md.");
    }
  }

  private static boolean hasFile(SecurityProperties props) {
    return props.getMasterKeyFile() != null && !props.getMasterKeyFile().isBlank();
  }

  private static boolean hasEnvKey(SecurityProperties props) {
    return props.getMasterKey() != null && !props.getMasterKey().isBlank();
  }

  @Override
  public SecretKey masterKey() { return keyById(activeKeyId); }

  @Override
  public String activeKeyId() { return activeKeyId; }

  @Override
  public SecretKey keyById(String keyId) {
    SecretKey key = keys.get(keyId);
    if (key == null) {
      throw new IllegalStateException("Master key '" + keyId + "' is not available; ciphertext "
          + "written under it cannot be read until the key is restored");
    }
    return key;
  }

  private String loadFromKeystore(SecurityProperties props) {
    try {
      KeyStore ks = KeyStore.getInstance("PKCS12");
      char[] password = props.getKeystorePassword() == null
          ? new char[0] : props.getKeystorePassword().toCharArray();
      Path path = Path.of(props.getKeystorePath());
      if (!Files.exists(path)) {
        throw new IllegalStateException("Keystore " + path + " does not exist. Create it with "
            + "`keytool -genseckey` or point jizza.security.keystore-path elsewhere.");
      }
      try (InputStream in = Files.newInputStream(path)) {
        ks.load(in, password);
      }
      String active = null;
      var aliases = ks.aliases();
      while (aliases.hasMoreElements()) {
        String alias = aliases.nextElement();
        if (!alias.startsWith(props.getKeystoreAlias())) continue;
        var entry = ks.getKey(alias, password);
        if (entry instanceof SecretKey sk) {
          keys.put(alias, sk);
          if (active == null || newerAlias(alias, active)) active = alias;
        }
      }
      String chosen = props.getKeystoreActiveAlias();
      if (chosen != null && !chosen.isBlank()) {
        if (!keys.containsKey(chosen)) {
          throw new IllegalStateException("Keystore " + path + " has no secret key '" + chosen
              + "' (jizza.security.keystore-active-alias)");
        }
        active = chosen;
      }
      if (active == null) {
        throw new IllegalStateException("Keystore " + path + " has no secret key with alias prefix "
            + props.getKeystoreAlias());
      }
      return active;
    } catch (IllegalStateException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("Unable to read the master key from the keystore", e);
    }
  }

  private String loadFromFile(Path path) {
    try {
      if (!Files.exists(path)) generate(path);
      else tightenPermissions(path);
      Properties p = new Properties();
      try (InputStream in = Files.newInputStream(path)) {
        p.load(in);
      }
      String active = p.getProperty(ACTIVE);
      if (active == null) throw new IllegalStateException("Key file " + path + " has no 'active' entry");
      for (String name : p.stringPropertyNames()) {
        if (ACTIVE.equals(name)) continue;
        keys.put(name, new SecretKeySpec(Base64.getDecoder().decode(p.getProperty(name)), "AES"));
      }
      if (!keys.containsKey(active)) {
        throw new IllegalStateException("Key file " + path + " names active key '" + active
            + "' but does not contain it");
      }
      return active;
    } catch (IllegalStateException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("Unable to read the master key file " + path, e);
    }
  }

  /** First run on a fresh machine: mint a key at 0600 rather than making the operator do it. */
  private void generate(Path path) throws Exception {
    Path dir = path.toAbsolutePath().getParent();
    if (!Files.exists(dir)) {
      try {
        Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(
            PosixFilePermissions.fromString("rwx------")));
      } catch (UnsupportedOperationException e) {
        Files.createDirectories(dir);
      }
    }
    KeyGenerator gen = KeyGenerator.getInstance("AES");
    gen.init(256, SecureRandom.getInstanceStrong());
    Properties p = new Properties();
    p.setProperty(ACTIVE, "k1");
    p.setProperty("k1", Base64.getEncoder().encodeToString(gen.generateKey().getEncoded()));
    // Created owner-only from the start, so there is no moment when the key is readable by others;
    // CREATE_NEW refuses to write over a file that appeared in the meantime.
    try (OutputStream out = Channels.newOutputStream(createOwnerOnly(path))) {
      p.store(out, "Jizza master keys — keep this file out of the repository and off backups you "
          + "would not trust with every stored credential.");
    }
    log.warn("Generated a new master key at {}. Back it up: without it every stored credential "
        + "becomes unreadable.", path);
  }

  private static SeekableByteChannel createOwnerOnly(Path path) throws IOException {
    Set<StandardOpenOption> options = Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    try {
      return Files.newByteChannel(path, options,
          PosixFilePermissions.asFileAttribute(Set.of(PosixFilePermission.OWNER_READ,
              PosixFilePermission.OWNER_WRITE)));
    } catch (UnsupportedOperationException e) {
      // Non-POSIX filesystem; the operator owns file permissions there.
      return Files.newByteChannel(path, options);
    }
  }

  /**
   * A key file others can read is made owner-only again, with a warning, rather than refusing to
   * start: an existing install keeps working and is no longer exposed.
   */
  static void tightenPermissions(Path path) {
    try {
      Set<PosixFilePermission> perms = Files.getPosixFilePermissions(path);
      Set<PosixFilePermission> loose = EnumSet.of(PosixFilePermission.GROUP_READ,
          PosixFilePermission.GROUP_WRITE, PosixFilePermission.GROUP_EXECUTE,
          PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_WRITE,
          PosixFilePermission.OTHERS_EXECUTE);
      loose.retainAll(perms);
      if (loose.isEmpty()) return;
      Files.setPosixFilePermissions(path,
          EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
      log.warn("The master key file {} was readable by other users ({}); it is now owner-only (0600).",
          path, PosixFilePermissions.toString(perms));
    } catch (UnsupportedOperationException e) {
      // Non-POSIX filesystem; the operator owns file permissions there.
    } catch (IOException e) {
      log.warn("Could not check or tighten the permissions of the master key file {}: {}", path,
          e.getMessage());
    }
  }

  /**
   * Whether keystore alias {@code a} is newer than {@code b}: aliases are compared by the number
   * they end in, so jizza-master10 is newer than jizza-master9.
   */
  static boolean newerAlias(String a, String b) {
    java.util.regex.Matcher ma = TRAILING_NUMBER.matcher(a);
    java.util.regex.Matcher mb = TRAILING_NUMBER.matcher(b);
    if (ma.matches() && mb.matches() && ma.group(1).equals(mb.group(1))) {
      return new java.math.BigInteger(ma.group(2)).compareTo(new java.math.BigInteger(mb.group(2))) > 0;
    }
    return a.compareTo(b) > 0;
  }

  private static final java.util.regex.Pattern TRAILING_NUMBER =
      java.util.regex.Pattern.compile("(.*?)(\\d+)");
}
