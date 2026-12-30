/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import me.vkryl.annotation.MadeByLLM;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@MadeByLLM(value = "gpt-5", id = "proxy-domain-selection")
public final class ProxyDomainTest {
  @Test
  public void acceptsBlankSettingsAndNormalizesDomains () {
    assertTrue(TgWsProxyManager.isValidDomainListInput("  "));
    assertTrue(TgWsProxyManager.parseDomainList("").isEmpty());
    String input = "HTTP://Example.org/path, example.org; b\u00fccher.example";
    assertTrue(TgWsProxyManager.isValidDomainListInput(input));
    assertEquals(
      Arrays.asList("example.org", "xn--bcher-kva.example"),
      TgWsProxyManager.parseDomainList(input)
    );
  }

  @Test
  public void rejectsMalformedInputBeforeSaving () {
    assertFalse(TgWsProxyManager.isValidDomainListInput(",,,"));
    assertFalse(TgWsProxyManager.isValidDomainListInput("https://"));
    assertFalse(TgWsProxyManager.isValidDomainListInput("user@example.org"));
    assertFalse(TgWsProxyManager.isValidDomainListInput("-bad.example"));
    assertFalse(TgWsProxyManager.isValidDomainListInput("example.org:443"));
  }

  @Test
  public void keepsValidEntriesInOlderSettings () {
    String mixed = "example.org invalid";
    assertFalse(TgWsProxyManager.isValidDomainListInput(mixed));
    assertEquals(Collections.singletonList("example.org"), TgWsProxyManager.parseDomainList(mixed));
  }
}
