/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import me.vkryl.annotation.MadeByLLM;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

@MadeByLLM(value = "gpt-5", id = "websocket-upgrade-tests")
public final class WebSocketUpgradeTest {
  // RFC 6455 section 1.3
  private static final String KEY = "dGhlIHNhbXBsZSBub25jZQ==";
  private static final String STATUS = "HTTP/1.1 101 Switching Protocols\r\n";
  private static final String UPGRADE = "Upgrade: websocket\r\n";
  private static final String CONNECTION = "Connection: Upgrade\r\n";
  private static final String ACCEPT = "Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo=\r\n";
  private static final String RESPONSE = STATUS + UPGRADE + CONNECTION + ACCEPT;

  private static ByteArrayInputStream validate (String response) throws IOException {
    ByteArrayInputStream input = new ByteArrayInputStream(response.getBytes("ISO-8859-1"));
    RawWebSocket.validateUpgrade(input, KEY);
    return input;
  }

  private static void reject (String response) {
    assertThrows(IOException.class, () -> validate(response));
  }

  @Test
  public void leavesTheFirstFrameUnread () throws IOException {
    assertEquals(0x82, validate(RESPONSE + "\r\n\u0082").read());
    assertEquals(0x82, validate(
      STATUS + "uPgrade: WebSocket\r\nConnection: keep-alive, UPGRADE\r\n" +
        ACCEPT + "Sec-WebSocket-Protocol: binary\r\n\r\n\u0082"
    ).read());
  }

  @Test
  public void requiresCompleteUpgrade () {
    reject(STATUS + "\r\n");
    reject(STATUS + UPGRADE + CONNECTION + "\r\n");
    reject(STATUS + ACCEPT + CONNECTION + "\r\n");
    reject(STATUS + UPGRADE + ACCEPT + "\r\n");
    reject(RESPONSE);
    reject(RESPONSE.replace("Connection: Upgrade", "Connection: NotUpgrade") + "\r\n");
    reject(RESPONSE.replace("s3pP", "s3pp") + "\r\n");
    reject(RESPONSE + ACCEPT + "\r\n");
  }

  @Test
  public void rejectsUnsupportedNegotiation () {
    reject(RESPONSE + "Sec-WebSocket-Extensions: permessage-deflate\r\n\r\n");
    reject(RESPONSE + "Sec-WebSocket-Protocol: chat\r\n\r\n");
  }

  @Test
  public void limitsTheEntireResponse () {
    StringBuilder headers = new StringBuilder(RESPONSE);
    for (int i = 0; i < 8192; i++) {
      headers.append("X-Info: 1\r\n");
    }
    reject(headers.append("\r\n").toString());
  }

  @Test
  public void preservesHttpErrors () {
    RawWebSocket.HandshakeException error = assertThrows(
      RawWebSocket.HandshakeException.class,
      () -> validate("HTTP/1.1 429 Too Many Requests\r\n\r\n")
    );
    assertEquals(429, error.statusCode);
  }
}
