/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import android.os.Build;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import okio.ByteString;

/**
 * Lightweight RFC 6455 binary WebSocket client over raw TCP/TLS sockets with custom SNI support
 * (for direct-IP Telegram WS endpoints and domain fronting).
 */
public final class RawWebSocket implements Closeable {
  private static final int OP_CONT = 0x0;
  private static final int OP_TEXT = 0x1;
  private static final int OP_BINARY = 0x2;
  private static final int OP_CLOSE = 0x8;
  private static final int OP_PING = 0x9;
  private static final int OP_PONG = 0xA;

  private static final int MAX_MESSAGE_LEN = 16 * 1024 * 1024;
  private static final int SOCKET_BUFFER_SIZE = 256 * 1024;
  private static final SecureRandom RANDOM = new SecureRandom();

  public static final class HandshakeException extends IOException {
    public final int statusCode;

    public HandshakeException (int statusCode, String statusLine) {
      super("HTTP " + statusCode + ": " + statusLine);
      this.statusCode = statusCode;
    }
  }

  private final Socket socket;
  private final InputStream in;
  private final OutputStream out;
  private final Object writeLock = new Object();
  private volatile boolean closed;

  RawWebSocket (Socket socket, InputStream in, OutputStream out) { // @MadeByLLM("gpt-5")
    this.socket = socket;
    this.in = in;
    this.out = out;
  }

  @NonNull
  public static RawWebSocket connect (
    @NonNull String host,
    @NonNull String domain,
    @NonNull String path,
    @Nullable String sni,
    boolean secure,
    int timeoutMs
  ) throws IOException {
    int port = secure ? 443 : 80;
    // region @MadeByLLM("gpt-5", id = "proxy-tls-hostname")
    String effectiveSni = sni != null && !sni.isEmpty() ? sni : domain;
    // endregion

    Socket rawSocket = new Socket();
    Socket activeSocket = rawSocket;
    try {
      rawSocket.connect(new InetSocketAddress(host, port), timeoutMs);
      configureSocket(rawSocket);
      rawSocket.setSoTimeout(timeoutMs);

      if (secure) {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket sslSocket = (SSLSocket) factory.createSocket(rawSocket, effectiveSni, port, true);
        activeSocket = sslSocket;
        configureSni(sslSocket, effectiveSni);
        sslSocket.setSoTimeout(timeoutMs);
        sslSocket.startHandshake();
        // region @MadeByLLM("gpt-5", id = "proxy-tls-hostname")
        HostnameVerifier verifier = HttpsURLConnection.getDefaultHostnameVerifier();
        if (!verifier.verify(effectiveSni, sslSocket.getSession())) {
          throw new SSLPeerUnverifiedException("Hostname verification failed for " + effectiveSni);
        }
        // endregion
      }

      InputStream in = new BufferedInputStream(activeSocket.getInputStream(), 65536);
      OutputStream out = new BufferedOutputStream(activeSocket.getOutputStream(), 65536);

      byte[] keyBytes = new byte[16];
      RANDOM.nextBytes(keyBytes);
      String wsKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP);

      String req = "GET " + path + " HTTP/1.1\r\n"
        + "Host: " + domain + "\r\n"
        + "Upgrade: websocket\r\n"
        + "Connection: Upgrade\r\n"
        + "Sec-WebSocket-Key: " + wsKey + "\r\n"
        + "Sec-WebSocket-Version: 13\r\n"
        + "Sec-WebSocket-Protocol: binary\r\n"
        + "\r\n";

      out.write(req.getBytes(StandardCharsets.US_ASCII));
      out.flush();

      validateUpgrade(in, wsKey); // @MadeByLLM("gpt-5")

      // Remove handshake read timeout for long-lived streaming sessions
      activeSocket.setSoTimeout(0);
      return new RawWebSocket(activeSocket, in, out);
    } catch (Throwable t) {
      try {
        activeSocket.close();
      } catch (IOException ignored) { }
      if (t instanceof IOException) {
        throw (IOException) t;
      }
      throw new IOException(t);
    }
  }

  private static void configureSocket (Socket socket) {
    try {
      socket.setTcpNoDelay(true);
    } catch (IOException ignored) { }
    try {
      socket.setReceiveBufferSize(SOCKET_BUFFER_SIZE);
      socket.setSendBufferSize(SOCKET_BUFFER_SIZE);
    } catch (IOException ignored) { }
  }

  private static void configureSni (SSLSocket sslSocket, String hostname) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      try {
        SSLParameters params = sslSocket.getSSLParameters();
        params.setServerNames(Collections.singletonList(new SNIHostName(hostname)));
        sslSocket.setSSLParameters(params);
        return;
      } catch (Throwable ignored) { }
    }
    try {
      Method setHostname = sslSocket.getClass().getMethod("setHostname", String.class);
      setHostname.invoke(sslSocket, hostname);
    } catch (Throwable ignored) { }
  }

  // region @MadeByLLM("gpt-5", id = "websocket-upgrade")
  private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");

  static void validateUpgrade (InputStream in, String key) throws IOException {
    String status = readAsciiLine(in);
    if (!status.startsWith("HTTP/1.1 ") || status.length() < 12 ||
        (status.length() > 12 && status.charAt(12) != ' ')) {
      throw new IOException("Invalid WebSocket status line");
    }
    int statusCode;
    try {
      statusCode = Integer.parseInt(status.substring(9, 12));
    } catch (NumberFormatException e) {
      throw new IOException("Invalid WebSocket status code", e);
    }
    if (statusCode != 101) {
      throw new HandshakeException(statusCode, status);
    }

    // RFC 6455 section 4.1 binds the upgrade response to this connection's key.
    String expected = ByteString.encodeUtf8(key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
      .sha1()
      .base64();
    boolean upgrade = false;
    boolean connection = false;
    boolean accepted = false;
    boolean protocol = false;
    int remaining = 64 * 1024;
    while (true) {
      String header = readAsciiLine(in);
      remaining -= header.length() + 2;
      if (remaining < 0) {
        throw new IOException("WebSocket headers too large");
      }
      if (header.isEmpty()) {
        break;
      }
      int colon = header.indexOf(':');
      if (colon <= 0 || !HEADER_NAME.matcher(header).region(0, colon).matches()) {
        throw new IOException("Malformed WebSocket header");
      }
      String name = header.substring(0, colon);
      String value = header.substring(colon + 1).trim();
      if ("Upgrade".equalsIgnoreCase(name)) {
        upgrade |= containsToken(value, "websocket");
      } else if ("Connection".equalsIgnoreCase(name)) {
        connection |= containsToken(value, "Upgrade");
      } else if ("Sec-WebSocket-Accept".equalsIgnoreCase(name)) {
        if (accepted || !expected.equals(value)) {
          throw new IOException("Invalid Sec-WebSocket-Accept");
        }
        accepted = true;
      } else if ("Sec-WebSocket-Protocol".equalsIgnoreCase(name)) {
        if (protocol || !"binary".equals(value)) {
          throw new IOException("Unexpected WebSocket subprotocol");
        }
        protocol = true;
      } else if ("Sec-WebSocket-Extensions".equalsIgnoreCase(name)) {
        throw new IOException("Unrequested WebSocket extension");
      }
    }
    if (!upgrade || !connection || !accepted) {
      throw new IOException("Incomplete WebSocket upgrade");
    }
  }

  private static boolean containsToken (String value, String token) {
    for (String item : value.split(",")) {
      if (token.equalsIgnoreCase(item.trim())) {
        return true;
      }
    }
    return false;
  }

  private static String readAsciiLine (InputStream in) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
    while (true) {
      int b = in.read();
      if (b == -1) {
        throw new EOFException("Incomplete WebSocket handshake");
      }
      if (b == '\r') {
        if (in.read() != '\n') {
          throw new IOException("Invalid HTTP line ending");
        }
        return buf.toString("ISO-8859-1");
      }
      if ((b < ' ' && b != '\t') || b == 0x7f) {
        throw new IOException("Invalid HTTP control character");
      }
      buf.write(b);
      if (buf.size() > 16384) {
        throw new IOException("HTTP header line too long");
      }
    }
  }
  // endregion

  public boolean isClosed () {
    return closed || socket.isClosed() || socket.isInputShutdown() || socket.isOutputShutdown();
  }

  public void sendBinary (@NonNull byte[] data) throws IOException {
    synchronized (writeLock) {
      if (closed) {
        throw new IOException("WebSocket is closed");
      }
      writeFrame(OP_BINARY, data, 0, data.length);
      out.flush();
    }
  }

  public void sendBatch (@NonNull List<byte[]> parts) throws IOException {
    synchronized (writeLock) {
      if (closed) {
        throw new IOException("WebSocket is closed");
      }
      for (byte[] part : parts) {
        writeFrame(OP_BINARY, part, 0, part.length);
      }
      out.flush();
    }
  }

  @Nullable
  public byte[] recv () throws IOException {
    // region @MadeByLLM("gpt-5", id = "websocket-frame-validation")
    ByteArrayOutputStream fragments = null;
    while (!closed) {
      int b0 = in.read();
      if (b0 == -1) {
        if (fragments != null) {
          throw new EOFException("Incomplete WebSocket message");
        }
        return null;
      }
      int b1 = in.read();
      if (b1 == -1) {
        throw new EOFException("Incomplete WebSocket frame header");
      }

      boolean fin = (b0 & 0x80) != 0;
      int opcode = b0 & 0x0F;
      if ((b0 & 0x70) != 0 || (b1 & 0x80) != 0) {
        throw new IOException("Reserved bits or mask in WebSocket server frame");
      }
      long length = b1 & 0x7F;
      boolean control = (opcode & 0x08) != 0;
      if (control) {
        if (!fin || length > 125 || (opcode == OP_CLOSE && length == 1) ||
            (opcode != OP_CLOSE && opcode != OP_PING && opcode != OP_PONG)) {
          throw new IOException("Invalid WebSocket control frame");
        }
      } else if (fragments == null ? opcode != OP_BINARY && opcode != OP_TEXT : opcode != OP_CONT) {
        throw new IOException("Unexpected WebSocket data opcode: " + opcode);
      }
      if (length == 126) {
        byte[] ext = readExact(2);
        length = ((ext[0] & 0xFF) << 8) | (ext[1] & 0xFF);
        if (length < 126) {
          throw new IOException("Non-minimal WebSocket frame length");
        }
      } else if (length == 127) {
        byte[] ext = readExact(8);
        length = 0;
        for (int i = 0; i < 8; i++) {
          length = (length << 8) | (ext[i] & 0xFFL);
        }
        if (length < 65536) {
          throw new IOException("Invalid 64-bit WebSocket frame length");
        }
      }
      int buffered = !control && fragments != null ? fragments.size() : 0;
      if (length > MAX_MESSAGE_LEN - buffered) {
        throw new IOException("WebSocket message too large");
      }

      byte[] payload = readExact((int) length);
      // endregion

      if (opcode == OP_CLOSE) {
        validateClose(payload); // @MadeByLLM("gpt-5")
        closed = true;
        try {
          synchronized (writeLock) {
            byte[] reply = payload.length >= 2 ? new byte[] {payload[0], payload[1]} : new byte[0];
            writeFrame(OP_CLOSE, reply, 0, reply.length);
            out.flush();
          }
        } catch (IOException ignored) { }
        return null;
      }

      if (opcode == OP_PING) {
        try {
          synchronized (writeLock) {
            if (!closed) {
              writeFrame(OP_PONG, payload, 0, payload.length);
              out.flush();
            }
          }
        } catch (IOException ignored) { }
        continue;
      }

      if (opcode == OP_PONG) {
        continue;
      }

      // region @MadeByLLM("gpt-5", id = "websocket-frame-validation")
      if (fragments == null) {
        if (fin) {
          return payload;
        }
        fragments = new ByteArrayOutputStream(payload.length);
      }
      fragments.write(payload, 0, payload.length);
      if (fin) {
        return fragments.toByteArray();
      }
      // endregion
    }
    return null;
  }

  // region @MadeByLLM("gpt-5", id = "websocket-close-payload")
  private static void validateClose (byte[] payload) throws IOException {
    if (payload.length == 0) {
      return;
    }
    // RFC 6455 sections 7.4 and 8.1. No extensions were negotiated.
    int code = ((payload[0] & 0xff) << 8) | (payload[1] & 0xff);
    if (code < 1000 || (code >= 1004 && code <= 1006) ||
        (code >= 1015 && code < 3000) || code >= 5000) {
      throw new IOException("Invalid WebSocket close code: " + code);
    }
    if (payload.length > 2) {
      StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload, 2, payload.length - 2));
    }
  }
  // endregion

  private byte[] readExact (int len) throws IOException {
    byte[] buf = new byte[len];
    int offset = 0;
    while (offset < len) {
      int read = in.read(buf, offset, len - offset);
      if (read == -1) {
        throw new EOFException("Unexpected EOF while reading WS frame");
      }
      offset += read;
    }
    return buf;
  }

  private void writeFrame (int opcode, byte[] data, int offset, int length) throws IOException {
    out.write(0x80 | opcode);
    if (length < 126) {
      out.write(0x80 | length);
    } else if (length < 65536) {
      out.write(0x80 | 126);
      out.write((length >>> 8) & 0xFF);
      out.write(length & 0xFF);
    } else {
      out.write(0x80 | 127);
      long len64 = length;
      for (int shift = 56; shift >= 0; shift -= 8) {
        out.write((int) ((len64 >>> shift) & 0xFF));
      }
    }

    byte[] mask = new byte[4];
    RANDOM.nextBytes(mask);
    out.write(mask);

    if (length > 0) {
      byte[] masked = new byte[length];
      for (int i = 0; i < length; i++) {
        masked[i] = (byte) (data[offset + i] ^ mask[i & 3]);
      }
      out.write(masked);
    }
  }

  @Override
  public void close () {
    if (!closed) {
      closed = true;
      try {
        synchronized (writeLock) {
          writeFrame(OP_CLOSE, new byte[0], 0, 0);
          out.flush();
        }
      } catch (IOException ignored) { }
    }
    try {
      socket.close();
    } catch (IOException ignored) { }
  }
}
