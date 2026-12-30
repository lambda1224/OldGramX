/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import org.junit.Test;

import me.vkryl.annotation.MadeByLLM;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@MadeByLLM(value = "gpt-5", id = "redirect-ipv4")
public final class ProxyRedirectTest {
  @Test
  public void acceptsFourDecimalOctets () {
    String redirects = "2:0.1.254.255, 4:192.0.2.1";
    assertTrue(TgWsProxyManager.isValidDcRedirectsInput(redirects));
    assertEquals("0.1.254.255", TgWsProxyManager.parseDcRedirects(redirects).get(2));
    assertEquals("192.0.2.1", TgWsProxyManager.parseDcRedirects(redirects).get(4));
  }

  @Test
  public void rejectsMalformedRedirectsInNewAndSavedSettings () {
    for (String address : new String[] {
      "1.2.3.4.", "+1.2.3.4", "1.2.-0.3", "001.2.3.4", "1.2.3.\u0664", "1.2.3.256"
    }) {
      String input = "2:" + address;
      assertFalse(input, TgWsProxyManager.isValidDcRedirectsInput(input));
      assertTrue(input, TgWsProxyManager.parseDcRedirects(input).isEmpty());
    }
  }
}
