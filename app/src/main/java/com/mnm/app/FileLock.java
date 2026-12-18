package com.mnm.app;
import java.io.*;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Zero-Knowledge Password-Authenticated File Encryption (NXENC001).
 * Byte-for-byte compatible with Nortix Talk+ Desktop (src/core/filelock.js).
 * Without the exact password, PBKDF2-HMAC-SHA256 + AES-256-GCM rejects decryption immediately.
 */
final class FileLock {
  static final byte[] MAGIC = {'N','X','E','N','C','0','0','1'};
  static final int SALT_LEN = 16, IV_LEN = 12, TAG_LEN = 16, KDF_ITERS = 100000, CHUNK_SIZE = 1024 * 1024;

  static SecretKeySpec deriveKey(String password, byte[] salt) throws Exception {
    if (password == null || password.isEmpty()) throw new IOException("empty-password");
    PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, KDF_ITERS, 256);
    try {
      byte[] kb = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
      return new SecretKeySpec(kb, "AES");
    } finally {
      spec.clearPassword();
    }
  }

  static byte[] makeChunkIv(byte[] baseIv, int idx) {
    byte[] iv = Arrays.copyOf(baseIv, IV_LEN);
    iv[8] ^= (byte) ((idx >>> 24) & 0xff);
    iv[9] ^= (byte) ((idx >>> 16) & 0xff);
    iv[10] ^= (byte) ((idx >>> 8) & 0xff);
    iv[11] ^= (byte) (idx & 0xff);
    return iv;
  }

  static byte[] makeAad(int idx, boolean isLast) {
    ByteBuffer bb = ByteBuffer.allocate(13);
    bb.put(MAGIC);
    bb.putInt(idx);
    bb.put((byte) (isLast ? 1 : 0));
    return bb.array();
  }

  static boolean isLocked(File f) {
    if (f == null || !f.exists() || f.length() < 36) return false;
    try (FileInputStream in = new FileInputStream(f)) {
      byte[] hdr = new byte[8];
      return in.read(hdr) == 8 && Arrays.equals(hdr, MAGIC);
    } catch (Exception e) {
      return false;
    }
  }

  static void encryptStream(InputStream in, File dst, String password, long maxBytes) throws Exception {
    SecureRandom sr = new SecureRandom();
    byte[] salt = new byte[SALT_LEN], baseIv = new byte[IV_LEN];
    sr.nextBytes(salt); sr.nextBytes(baseIv);
    SecretKeySpec key = deriveKey(password, salt);

    try (FileOutputStream out = new FileOutputStream(dst)) {
      out.write(MAGIC);
      out.write(salt);
      out.write(baseIv);

      byte[] cur = new byte[CHUNK_SIZE];
      int curLen = readChunk(in, cur);
      if (curLen <= 0) {
        writeEncChunk(out, key, baseIv, 0, new byte[0], 0, true);
        return;
      }
      long total = 0;
      int idx = 0;
      byte[] next = new byte[CHUNK_SIZE];
      while (curLen > 0) {
        total += curLen;
        if (total > maxBytes) throw new IOException("big");
        int nextLen = readChunk(in, next);
        boolean isLast = nextLen <= 0;
        writeEncChunk(out, key, baseIv, idx, cur, curLen, isLast);
        idx++;
        byte[] swap = cur; cur = next; next = swap;
        curLen = nextLen;
      }
    }
  }

  private static int readChunk(InputStream in, byte[] buf) throws IOException {
    int off = 0;
    while (off < buf.length) {
      int n = in.read(buf, off, buf.length - off);
      if (n <= 0) break;
      off += n;
    }
    return off;
  }

  private static void writeEncChunk(OutputStream out, SecretKeySpec key, byte[] baseIv, int idx, byte[] plain, int len, boolean isLast) throws Exception {
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, makeChunkIv(baseIv, idx)));
    c.updateAAD(makeAad(idx, isLast));
    byte[] encAndTag = c.doFinal(plain, 0, len);
    byte[] lb = ByteBuffer.allocate(4).putInt(len).array();
    out.write(lb);
    out.write(encAndTag);
  }

  static void decryptToStream(File src, OutputStream out, String password) throws Exception {
    if (src == null || !src.exists() || src.length() < 8 + SALT_LEN + IV_LEN + 4 + TAG_LEN)
      throw new IOException("corrupt");
    long fileLen = src.length();
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(src), 65536))) {
      byte[] m = new byte[8], salt = new byte[SALT_LEN], baseIv = new byte[IV_LEN];
      in.readFully(m);
      if (!Arrays.equals(m, MAGIC)) throw new IOException("not-encrypted");
      in.readFully(salt);
      in.readFully(baseIv);
      SecretKeySpec key = deriveKey(password, salt);

      long pos = 8 + SALT_LEN + IV_LEN;
      int idx = 0;
      boolean sawLast = false;
      while (pos < fileLen) {
        if (pos + 4 > fileLen) throw new IOException("corrupt");
        int plainLen = in.readInt();
        pos += 4;
        if (plainLen < 0 || plainLen > CHUNK_SIZE || pos + plainLen + TAG_LEN > fileLen)
          throw new IOException("corrupt");
        byte[] encAndTag = new byte[plainLen + TAG_LEN];
        in.readFully(encAndTag);
        pos += encAndTag.length;
        boolean isLast = (pos == fileLen);

        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, makeChunkIv(baseIv, idx)));
        c.updateAAD(makeAad(idx, isLast));
        final byte[] plain;
        try {
          plain = c.doFinal(encAndTag);
        } catch (Exception authEx) {
          throw new SecurityException("wrong-password");
        }
        if (plain.length > 0) out.write(plain);
        if (isLast) sawLast = true;
        idx++;
      }
      if (!sawLast) throw new SecurityException("wrong-password");
    }
  }
}
