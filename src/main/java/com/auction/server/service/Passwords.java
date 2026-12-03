package com.auction.server.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Băm mật khẩu bằng PBKDF2 với giá trị ngẫu nhiên riêng cho từng mật khẩu. */
final class Passwords {
  private Passwords() {}

  static String hash(String password) {
    byte[] salt = new byte[16];
    SecureRandom random = new SecureRandom();
    random.nextBytes(salt);
    String encodedSalt = Base64.getEncoder().encodeToString(salt);
    String derivedPassword = derive(password, salt);
    return encodedSalt + ":" + derivedPassword;
  }

  static boolean verify(String password, String storedHash) {
    if (password == null || storedHash == null || storedHash.isEmpty()) {
      return false;
    }

    String[] parts = storedHash.split(":", -1);
    if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
      return false;
    }

    byte[] salt;
    try {
      salt = Base64.getDecoder().decode(parts[0]);
    } catch (IllegalArgumentException e) {
      return false;
    }

    if (salt.length == 0) {
      return false;
    }

    String calculatedResult = derive(password, salt);
    byte[] calculatedBytes = calculatedResult.getBytes(StandardCharsets.UTF_8);
    byte[] storedBytes = parts[1].getBytes(StandardCharsets.UTF_8);
    return MessageDigest.isEqual(calculatedBytes, storedBytes);
  }

  private static String derive(String password, byte[] salt) {
    int iterations = 120_000;
    int keyLengthBits = 256;

    PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, keyLengthBits);

    try {
      SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
      byte[] derivedKey = factory.generateSecret(spec).getEncoded();
      return Base64.getEncoder().encodeToString(derivedKey);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    } finally {
      spec.clearPassword();
    }
  }
}
