package com.jizza.engine.api.crypto;

/**
 * Envelope encryption (R7): a fresh AES-GCM data key per value, wrapped by the master key from
 * {@link KeyProvider}. Ciphertext is self-describing so rotation does not break old rows.
 *
 * <p>The {@code context} variants bind a value to where it is stored, such as
 * {@code "connections.access_token:<userId>"}. The ciphertext then decrypts only with that same
 * context, so someone able to write to the database cannot copy one person's token or key into
 * another person's row. Values written before binding existed carry no context and still decrypt;
 * they are bound the next time they are saved.
 */
public interface EncryptionService {

  byte[] encrypt(byte[] plain);

  byte[] decrypt(byte[] ciphertext);

  /** As {@link #encrypt(byte[])}, bound to {@code context}; a null context writes an unbound value. */
  default byte[] encrypt(byte[] plain, String context) {
    return encrypt(plain);
  }

  /** As {@link #decrypt(byte[])}, for a value written with {@link #encrypt(byte[], String)}. */
  default byte[] decrypt(byte[] ciphertext, String context) {
    return decrypt(ciphertext);
  }

  default byte[] encryptString(String s) {
    return s == null ? null : encrypt(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  default String decryptString(byte[] ct) {
    return ct == null ? null : new String(decrypt(ct), java.nio.charset.StandardCharsets.UTF_8);
  }

  default byte[] encryptString(String s, String context) {
    return s == null ? null : encrypt(s.getBytes(java.nio.charset.StandardCharsets.UTF_8), context);
  }

  default String decryptString(byte[] ct, String context) {
    return ct == null ? null
        : new String(decrypt(ct, context), java.nio.charset.StandardCharsets.UTF_8);
  }

  /** The usual context: the column a value lives in, and whose it is. */
  static String context(String column, Object owner) {
    return column + ":" + owner;
  }
}
