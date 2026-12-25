/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * MTProto obfuscated2 handshake parser, relay init generator, AES-256-CTR stream cipher context,
 * and transport-frame message splitter for tunneling MTProto over WebSocket frames.
 */
public final class TgWsCrypto {
  public static final int HANDSHAKE_LEN = 64;
  private static final int SKIP_LEN = 8;
  private static final int PREKEY_LEN = 32;
  private static final int KEY_LEN = 32;
  private static final int IV_LEN = 16;
  private static final int PROTO_TAG_POS = 56;
  private static final int DC_IDX_POS = 60;

  private static final byte[] ZERO_64 = new byte[HANDSHAKE_LEN];

  public static final byte[] PROTO_TAG_ABRIDGED = {(byte) 0xEF, (byte) 0xEF, (byte) 0xEF, (byte) 0xEF};
  public static final byte[] PROTO_TAG_INTERMEDIATE = {(byte) 0xEE, (byte) 0xEE, (byte) 0xEE, (byte) 0xEE};
  public static final byte[] PROTO_TAG_SECURE = {(byte) 0xDD, (byte) 0xDD, (byte) 0xDD, (byte) 0xDD};

  public static final int PROTO_ABRIDGED_INT = 0xEFEFEFEF;
  public static final int PROTO_INTERMEDIATE_INT = 0xEEEEEEEE;
  public static final int PROTO_PADDED_INTERMEDIATE_INT = 0xDDDDDDDD;

  private static final byte[][] RESERVED_STARTS = {
    {0x48, 0x45, 0x41, 0x44}, // HEAD
    {0x50, 0x4F, 0x53, 0x54}, // POST
    {0x47, 0x45, 0x54, 0x20}, // GET 
    {0x4F, 0x50, 0x54, 0x49}, // OPTI
    {(byte) 0xEE, (byte) 0xEE, (byte) 0xEE, (byte) 0xEE},
    {(byte) 0xDD, (byte) 0xDD, (byte) 0xDD, (byte) 0xDD},
    {0x16, 0x03, 0x01, 0x02},
  };

  private static final SecureRandom RANDOM = new SecureRandom();

  private TgWsCrypto () { }

  public static final class HandshakeResult {
    public final int dcId;
    public final boolean isMedia;
    public final boolean isTestDc;
    public final byte[] protoTag;
    public final int protoInt;
    public final byte[] clientDecPrekeyAndIv;

    HandshakeResult (int dcId, boolean isMedia, boolean isTestDc, byte[] protoTag, int protoInt, byte[] clientDecPrekeyAndIv) {
      this.dcId = dcId;
      this.isMedia = isMedia;
      this.isTestDc = isTestDc;
      this.protoTag = protoTag;
      this.protoInt = protoInt;
      this.clientDecPrekeyAndIv = clientDecPrekeyAndIv;
    }

    public int relayDcIdx () {
      return isMedia ? -dcId : dcId;
    }
  }

  public static final class CryptoCtx {
    private final Cipher cltDec;
    private final Cipher cltEnc;
    private final Cipher tgEnc;
    private final Cipher tgDec;

    CryptoCtx (Cipher cltDec, Cipher cltEnc, Cipher tgEnc, Cipher tgDec) {
      this.cltDec = cltDec;
      this.cltEnc = cltEnc;
      this.tgEnc = tgEnc;
      this.tgDec = tgDec;
    }

    public byte[] decryptFromClient (byte[] data, int offset, int length) {
      byte[] out = cltDec.update(data, offset, length);
      return out != null ? out : new byte[0];
    }

    public byte[] encryptToClient (byte[] data, int offset, int length) {
      byte[] out = cltEnc.update(data, offset, length);
      return out != null ? out : new byte[0];
    }

    public byte[] encryptToTelegram (byte[] data, int offset, int length) {
      byte[] out = tgEnc.update(data, offset, length);
      return out != null ? out : new byte[0];
    }

    public byte[] decryptFromTelegram (byte[] data, int offset, int length) {
      byte[] out = tgDec.update(data, offset, length);
      return out != null ? out : new byte[0];
    }
  }

  @NonNull
  public static String generateRandomSecretHex () {
    byte[] raw = new byte[16];
    RANDOM.nextBytes(raw);
    return toHex(raw);
  }

  @Nullable
  public static byte[] parseSecretHex (@Nullable String secretHex) {
    if (secretHex == null) {
      return null;
    }
    String s = secretHex.trim();
    if (s.length() == 34 && (s.startsWith("dd") || s.startsWith("DD"))) {
      s = s.substring(2);
    }
    if (s.length() != 32) {
      return null;
    }
    byte[] out = new byte[16];
    for (int i = 0; i < 16; i++) {
      int hi = Character.digit(s.charAt(i * 2), 16);
      int lo = Character.digit(s.charAt(i * 2 + 1), 16);
      if (hi < 0 || lo < 0) {
        return null;
      }
      out[i] = (byte) ((hi << 4) | lo);
    }
    return out;
  }

  @NonNull
  public static String toHex (@NonNull byte[] bytes) {
    char[] hex = new char[bytes.length * 2];
    final char[] digits = "0123456789abcdef".toCharArray();
    for (int i = 0; i < bytes.length; i++) {
      int v = bytes[i] & 0xFF;
      hex[i * 2] = digits[v >>> 4];
      hex[i * 2 + 1] = digits[v & 0x0F];
    }
    return new String(hex);
  }

  @Nullable
  public static HandshakeResult tryHandshake (@NonNull byte[] handshake, @NonNull byte[] secret) {
    if (handshake.length != HANDSHAKE_LEN) {
      return null;
    }
    try {
      byte[] decPrekeyAndIv = Arrays.copyOfRange(handshake, SKIP_LEN, SKIP_LEN + PREKEY_LEN + IV_LEN);
      byte[] decPrekey = Arrays.copyOfRange(decPrekeyAndIv, 0, PREKEY_LEN);
      byte[] decIv = Arrays.copyOfRange(decPrekeyAndIv, PREKEY_LEN, PREKEY_LEN + IV_LEN);

      byte[] decKey = sha256Concat(decPrekey, secret);
      Cipher decryptor = newAesCtrCipher(decKey, decIv);
      byte[] decrypted = decryptor.update(handshake);
      if (decrypted == null || decrypted.length < HANDSHAKE_LEN) {
        return null;
      }

      byte[] protoTag = Arrays.copyOfRange(decrypted, PROTO_TAG_POS, PROTO_TAG_POS + 4);
      final int protoInt;
      if (Arrays.equals(protoTag, PROTO_TAG_ABRIDGED)) {
        protoInt = PROTO_ABRIDGED_INT;
      } else if (Arrays.equals(protoTag, PROTO_TAG_INTERMEDIATE)) {
        protoInt = PROTO_INTERMEDIATE_INT;
      } else if (Arrays.equals(protoTag, PROTO_TAG_SECURE)) {
        protoInt = PROTO_PADDED_INTERMEDIATE_INT;
      } else {
        return null;
      }

      short dcIdxSigned = (short) ((decrypted[DC_IDX_POS] & 0xFF) | ((decrypted[DC_IDX_POS + 1] & 0xFF) << 8));
      if (dcIdxSigned == 0) {
        return null;
      }
      boolean isMedia = dcIdxSigned < 0;
      int dcId = Math.abs((int) dcIdxSigned);
      boolean isTestDc = dcId >= 10000;
      if (isTestDc) {
        dcId -= 10000;
      }
      if (dcId <= 0) {
        return null;
      }

      return new HandshakeResult(dcId, isMedia, isTestDc, protoTag, protoInt, decPrekeyAndIv);
    } catch (GeneralSecurityException e) {
      return null;
    }
  }

  @NonNull
  public static byte[] generateRelayInit (@NonNull byte[] protoTag, int dcIdx) throws GeneralSecurityException {
    byte[] rnd = new byte[HANDSHAKE_LEN];
    while (true) {
      RANDOM.nextBytes(rnd);
      if ((rnd[0] & 0xFF) == 0xEF) {
        continue;
      }
      if (isReservedStart(rnd)) {
        continue;
      }
      if (rnd[4] == 0 && rnd[5] == 0 && rnd[6] == 0 && rnd[7] == 0) {
        continue;
      }
      break;
    }

    byte[] encKey = Arrays.copyOfRange(rnd, SKIP_LEN, SKIP_LEN + PREKEY_LEN);
    byte[] encIv = Arrays.copyOfRange(rnd, SKIP_LEN + PREKEY_LEN, SKIP_LEN + PREKEY_LEN + IV_LEN);

    Cipher encryptor = newAesCtrCipher(encKey, encIv);
    byte[] encryptedFull = encryptor.update(rnd);

    byte[] tailPlain = new byte[8];
    System.arraycopy(protoTag, 0, tailPlain, 0, 4);
    tailPlain[4] = (byte) (dcIdx & 0xFF);
    tailPlain[5] = (byte) ((dcIdx >> 8) & 0xFF);
    byte[] extra = new byte[2];
    RANDOM.nextBytes(extra);
    tailPlain[6] = extra[0];
    tailPlain[7] = extra[1];

    byte[] result = Arrays.copyOf(rnd, HANDSHAKE_LEN);
    for (int i = 0; i < 8; i++) {
      byte keystreamByte = (byte) (encryptedFull[PROTO_TAG_POS + i] ^ rnd[PROTO_TAG_POS + i]);
      result[PROTO_TAG_POS + i] = (byte) (tailPlain[i] ^ keystreamByte);
    }
    return result;
  }

  @NonNull
  public static CryptoCtx buildCryptoCtx (
    @NonNull byte[] clientDecPrekeyAndIv,
    @NonNull byte[] secret,
    @NonNull byte[] relayInit
  ) throws GeneralSecurityException {
    byte[] cltDecPrekey = Arrays.copyOfRange(clientDecPrekeyAndIv, 0, PREKEY_LEN);
    byte[] cltDecIv = Arrays.copyOfRange(clientDecPrekeyAndIv, PREKEY_LEN, PREKEY_LEN + IV_LEN);
    byte[] cltDecKey = sha256Concat(cltDecPrekey, secret);

    byte[] cltEncPrekeyIv = reverse(clientDecPrekeyAndIv);
    byte[] cltEncPrekey = Arrays.copyOfRange(cltEncPrekeyIv, 0, PREKEY_LEN);
    byte[] cltEncIv = Arrays.copyOfRange(cltEncPrekeyIv, PREKEY_LEN, PREKEY_LEN + IV_LEN);
    byte[] cltEncKey = sha256Concat(cltEncPrekey, secret);

    Cipher cltDec = newAesCtrCipher(cltDecKey, cltDecIv);
    Cipher cltEnc = newAesCtrCipher(cltEncKey, cltEncIv);
    cltDec.update(ZERO_64);

    byte[] relayEncKey = Arrays.copyOfRange(relayInit, SKIP_LEN, SKIP_LEN + PREKEY_LEN);
    byte[] relayEncIv = Arrays.copyOfRange(relayInit, SKIP_LEN + PREKEY_LEN, SKIP_LEN + PREKEY_LEN + IV_LEN);

    byte[] relayDecPrekeyIv = reverse(Arrays.copyOfRange(relayInit, SKIP_LEN, SKIP_LEN + PREKEY_LEN + IV_LEN));
    byte[] relayDecKey = Arrays.copyOfRange(relayDecPrekeyIv, 0, KEY_LEN);
    byte[] relayDecIv = Arrays.copyOfRange(relayDecPrekeyIv, KEY_LEN, KEY_LEN + IV_LEN);

    Cipher tgEnc = newAesCtrCipher(relayEncKey, relayEncIv);
    Cipher tgDec = newAesCtrCipher(relayDecKey, relayDecIv);
    tgEnc.update(ZERO_64);

    return new CryptoCtx(cltDec, cltEnc, tgEnc, tgDec);
  }

  private static boolean isReservedStart (byte[] rnd) {
    for (byte[] reserved : RESERVED_STARTS) {
      if (rnd[0] == reserved[0] && rnd[1] == reserved[1] && rnd[2] == reserved[2] && rnd[3] == reserved[3]) {
        return true;
      }
    }
    return false;
  }

  private static byte[] reverse (byte[] src) {
    byte[] dst = new byte[src.length];
    for (int i = 0; i < src.length; i++) {
      dst[i] = src[src.length - 1 - i];
    }
    return dst;
  }

  private static byte[] sha256Concat (byte[] a, byte[] b) throws GeneralSecurityException {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    md.update(a);
    md.update(b);
    return md.digest();
  }

  private static Cipher newAesCtrCipher (byte[] key, byte[] iv) throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
    return cipher;
  }

  /**
   * Splits TCP stream chunks along MTProto transport message boundaries so each MTProto packet
   * can be sent as an individual WebSocket binary frame.
   */
  public static final class MsgSplitter {
    private final int protoInt;
    private final ByteArrayOutputStream cipherBuf = new ByteArrayOutputStream();
    private final ByteArrayOutputStream plainBuf = new ByteArrayOutputStream();
    private boolean disabled;

    public MsgSplitter (int protoInt) {
      this.protoInt = protoInt;
    }

    @NonNull
    public List<byte[]> split (@NonNull byte[] cipherChunk, @NonNull byte[] plainChunk) {
      List<byte[]> parts = new ArrayList<>();
      if (cipherChunk.length == 0) {
        return parts;
      }
      if (disabled) {
        parts.add(cipherChunk);
        return parts;
      }

      cipherBuf.write(cipherChunk, 0, cipherChunk.length);
      plainBuf.write(plainChunk, 0, plainChunk.length);

      byte[] cipherBytes = cipherBuf.toByteArray();
      byte[] plainBytes = plainBuf.toByteArray();

      int offset = 0;
      int bufLen = cipherBytes.length;
      while (offset < bufLen) {
        int packetLen = nextPacketLen(plainBytes, offset, bufLen - offset);
        if (packetLen < 0) {
          break;
        }
        if (packetLen == 0) {
          parts.add(offset == 0 ? cipherBytes : Arrays.copyOfRange(cipherBytes, offset, bufLen));
          offset = bufLen;
          disabled = true;
          break;
        }
        if (offset == 0 && packetLen == bufLen) {
          parts.add(cipherBytes);
        } else {
          parts.add(Arrays.copyOfRange(cipherBytes, offset, offset + packetLen));
        }
        offset += packetLen;
      }

      if (offset > 0) {
        cipherBuf.reset();
        plainBuf.reset();
        if (offset < bufLen) {
          cipherBuf.write(cipherBytes, offset, bufLen - offset);
          plainBuf.write(plainBytes, offset, bufLen - offset);
        }
      }
      return parts;
    }

    private int nextPacketLen (byte[] plain, int offset, int avail) {
      if (avail <= 0) {
        return -1;
      }
      if (protoInt == PROTO_ABRIDGED_INT) {
        int first = plain[offset] & 0xFF;
        int payloadLen;
        int headerLen;
        if (first == 0x7F || first == 0xFF) {
          if (avail < 4) {
            return -1;
          }
          payloadLen = ((plain[offset + 1] & 0xFF)
            | ((plain[offset + 2] & 0xFF) << 8)
            | ((plain[offset + 3] & 0xFF) << 16)) * 4;
          headerLen = 4;
        } else {
          payloadLen = (first & 0x7F) * 4;
          headerLen = 1;
        }
        if (payloadLen <= 0) {
          return 0;
        }
        int packetLen = headerLen + payloadLen;
        return avail < packetLen ? -1 : packetLen;
      }
      if (protoInt == PROTO_INTERMEDIATE_INT || protoInt == PROTO_PADDED_INTERMEDIATE_INT) {
        if (avail < 4) {
          return -1;
        }
        int payloadLen = ((plain[offset] & 0xFF)
          | ((plain[offset + 1] & 0xFF) << 8)
          | ((plain[offset + 2] & 0xFF) << 16)
          | ((plain[offset + 3] & 0xFF) << 24)) & 0x7FFFFFFF;
        if (payloadLen <= 0) {
          return 0;
        }
        int packetLen = 4 + payloadLen;
        return avail < packetLen ? -1 : packetLen;
      }
      return 0;
    }
  }
}
