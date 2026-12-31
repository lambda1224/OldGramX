/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;

import me.vkryl.annotation.MadeByLLM;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

@MadeByLLM(value = "gpt-5", id = "websocket-frame-tests")
public final class WebSocketFrameTest {
  private final ByteArrayOutputStream output = new ByteArrayOutputStream();

  private RawWebSocket socket (int... bytes) {
    ByteArrayOutputStream input = new ByteArrayOutputStream();
    for (int value : bytes) {
      input.write(value);
    }
    return new RawWebSocket(new Socket(), new ByteArrayInputStream(input.toByteArray()), output);
  }

  private void reject (int... bytes) {
    try (RawWebSocket socket = socket(bytes)) {
      assertThrows(IOException.class, socket::recv);
    }
  }

  @Test
  public void rejectsInvalidServerFrames () {
    reject(0x82, 0x80, 1, 2, 3, 4);
    reject(0xc2, 0);
    reject(0x83, 0);
    reject(0x09, 0);
    reject(0x88, 1, 0);
    reject(0x82, 126, 0, 1, 42);
    reject(0x82, 127, 0, 0, 0, 0, 0, 0, 0, 1, 42);
  }

  @Test
  @MadeByLLM(value = "gpt-5", id = "websocket-close-payload")
  public void rejectsInvalidCloseCodesAndReasons () {
    for (int code : new int[] {999, 1004, 1005, 1006, 1015, 2999, 5000}) {
      reject(0x88, 2, code >> 8, code);
    }
    reject(0x88, 4, 3, 232, 0xe2, 0x82);
    reject(0x88, 3, 3, 232, 0xff);
  }

  @Test
  @MadeByLLM(value = "gpt-5", id = "websocket-close-payload")
  public void acceptsAnEmptyCloseAndPrivateCodesWithUtf8Reasons () throws IOException {
    try (RawWebSocket socket = socket(0x88, 0)) {
      assertNull(socket.recv());
    }
    try (RawWebSocket socket = socket(0x88, 5, 0x0f, 0xa0, 0xe2, 0x82, 0xac)) {
      assertNull(socket.recv());
    }
  }

  @Test
  public void requiresAContinuationEvenAfterAnEmptyFragment () {
    reject(0x80, 0);
    reject(0x02, 0, 0x82, 0);
    reject(0x02, 1, 42);
    reject(0x82);
  }

  @Test
  public void limitsTheWholeMessageBeforeReadingThePayload () {
    try (RawWebSocket socket = socket(0x02, 1, 42, 0x80, 127, 0, 0, 0, 0, 1, 0, 0, 0)) {
      IOException error = assertThrows(IOException.class, socket::recv);
      assertFalse(error instanceof EOFException);
    }
  }

  @Test
  public void handlesPingBetweenFragments () throws IOException {
    try (RawWebSocket socket = socket(0x02, 1, 1, 0x89, 1, 42, 0x80, 1, 2, 0x82, 1, 3)) {
      assertArrayEquals(new byte[] {1, 2}, socket.recv());
      byte[] pong = output.toByteArray();
      assertEquals(7, pong.length);
      assertEquals(0x8a, pong[0] & 0xff);
      assertEquals(0x81, pong[1] & 0xff);
      assertEquals(42, pong[6] ^ pong[2]);
      assertArrayEquals(new byte[] {3}, socket.recv());
    }
  }
}
