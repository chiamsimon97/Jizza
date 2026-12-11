package com.jizza.engine.security.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import com.jizza.engine.security.config.SecurityProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalKeyProviderTest {

  @TempDir Path dir;

  @Test
  void aNewKeyFileAndItsFolderAreOwnerOnly() throws Exception {
    SecurityProperties props = new SecurityProperties();
    Path file = dir.resolve("fresh/master.key");
    props.setMasterKeyFile(file.toString());

    new LocalKeyProvider(props);

    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------");
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file.getParent())))
        .isEqualTo("rwx------");
  }

  @Test
  void anExistingKeyFileOthersCanReadIsMadeOwnerOnly() throws Exception {
    SecurityProperties props = new SecurityProperties();
    Path file = dir.resolve("master.key");
    props.setMasterKeyFile(file.toString());
    new LocalKeyProvider(props);
    Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));

    new LocalKeyProvider(props);

    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------");
  }

  @Test
  void theEnvironmentKeyIsUsedWhenTheDefaultKeyFileDoesNotExistInsteadOfMintingANewOne() {
    SecurityProperties props = new SecurityProperties();
    Path file = dir.resolve("absent/master.key");
    props.setMasterKeyFile(file.toString());
    props.setMasterKey(Base64.getEncoder().encodeToString(new byte[32]));
    props.setAllowEnvMasterKey(true);

    LocalKeyProvider keys = new LocalKeyProvider(props);

    assertThat(keys.activeKeyId()).isEqualTo("env");
    assertThat(Files.exists(file)).isFalse();
  }

  @Test
  void keystoreAliasesCountByTheirNumber() {
    assertThat(LocalKeyProvider.newerAlias("jizza-master10", "jizza-master9")).isTrue();
    assertThat(LocalKeyProvider.newerAlias("jizza-master9", "jizza-master10")).isFalse();
    assertThat(LocalKeyProvider.newerAlias("jizza-master", "jizza-mastex")).isFalse();
  }
}
