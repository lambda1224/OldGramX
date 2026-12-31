/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.wsproxy;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.oldgramx.ogx.OgxConfig;
import org.thunderdog.challegram.Log;

import java.io.IOException;
import java.net.IDN;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import me.vkryl.core.StringUtils;

/**
 * Coordinates the lifecycle of the embedded local TG WS Proxy server,
 * builds its configuration from {@link OgxConfig}, and exposes a ready-to-use
 * {@link TdApi.Proxy} pointing at 127.0.0.1 for TDLib.
 */
public final class TgWsProxyManager {
  public static final int DEFAULT_PORT = 1443;

  public interface StateListener {
    void onTgWsProxyStateChanged ();
  }

  private static volatile TgWsProxyManager instance;

  private final CopyOnWriteArrayList<StateListener> listeners = new CopyOnWriteArrayList<>();
  private volatile TgWsProxyServer server;
  private volatile String activeSecretHex;

  private TgWsProxyManager () { }

  @NonNull
  public static TgWsProxyManager instance () {
    if (instance == null) {
      synchronized (TgWsProxyManager.class) {
        if (instance == null) {
          instance = new TgWsProxyManager();
        }
      }
    }
    return instance;
  }

  public void addListener (@NonNull StateListener listener) {
    listeners.addIfAbsent(listener);
  }

  public void removeListener (@NonNull StateListener listener) {
    listeners.remove(listener);
  }

  private void notifyListeners () {
    for (StateListener listener : listeners) {
      listener.onTgWsProxyStateChanged();
    }
  }

  public boolean isRunning () {
    TgWsProxyServer s = server;
    return s != null && s.isRunning();
  }

  public int getBoundPort () {
    TgWsProxyServer s = server;
    return s != null ? s.getBoundPort() : -1;
  }

  @Nullable
  public TgWsProxyServer.Stats getStats () {
    TgWsProxyServer s = server;
    return s != null ? s.getStats() : null;
  }

  @NonNull
  public synchronized String getOrCreateSecretHex () {
    String secret = OgxConfig.instance().getTgWsProxySecret();
    if (TgWsCrypto.parseSecretHex(secret) == null) {
      secret = TgWsCrypto.generateRandomSecretHex();
      OgxConfig.instance().setTgWsProxySecret(secret);
    }
    return secret;
  }

  /**
   * Ensures the local TG WS Proxy is running when enabled (and not bypassed by VPN)
   * and returns the {@link TdApi.Proxy} for TDLib, or {@code null} if disabled/bypassed.
   */
  @Nullable
  public synchronized TdApi.Proxy getActiveTdApiProxy () {
    if (!OgxConfig.tgWsProxyEnabled || OgxConfig.shouldBypassProxyForVpn()) {
      stopInternal();
      return null;
    }
    if (!ensureStartedInternal()) {
      return null;
    }
    int port = getBoundPort();
    String secret = activeSecretHex;
    if (port <= 0 || StringUtils.isEmpty(secret)) {
      return null;
    }
    return new TdApi.Proxy("127.0.0.1", port, new TdApi.ProxyTypeMtproto(secret));
  }

  public synchronized void restart () {
    stopInternal();
    if (OgxConfig.tgWsProxyEnabled && !OgxConfig.shouldBypassProxyForVpn()) {
      ensureStartedInternal();
    }
    notifyListeners();
  }

  public synchronized void stop () {
    stopInternal();
    notifyListeners();
  }

  private boolean ensureStartedInternal () {
    TgWsProxyServer existing = server;
    if (existing != null && existing.isRunning()) {
      return true;
    }
    stopInternal();
    try {
      String secretHex = getOrCreateSecretHex();
      byte[] secretBytes = TgWsCrypto.parseSecretHex(secretHex);
      if (secretBytes == null) {
        return false;
      }
      // region @MadeByLLM("gpt-5", id = "proxy-domain-selection")
      String rawDomains = OgxConfig.instance().getTgWsProxyCfDomains();
      List<String> domains = parseDomainList(rawDomains);
      // Only a blank setting opts into the built-in pool.
      boolean useFallback = OgxConfig.tgWsProxyCfFallback &&
        (rawDomains.trim().isEmpty() || !domains.isEmpty());
      TgWsProxyServer.Config cfg = new TgWsProxyServer.Config(
        secretBytes,
        parseDcRedirects(OgxConfig.instance().getTgWsProxyDcIps()),
        useFallback,
        domains,
        parseDomainList(OgxConfig.instance().getTgWsProxyCfWorkers()),
        OgxConfig.tgWsProxyCfTls,
        OgxConfig.tgWsProxyTcpFallback
      );
      // endregion
      TgWsProxyServer newServer = new TgWsProxyServer(cfg, this::notifyListeners);
      newServer.start(DEFAULT_PORT);
      activeSecretHex = secretHex;
      server = newServer;
      notifyListeners();
      return true;
    } catch (IOException e) {
      Log.e("[TgWsProxyManager] Failed to start local TG WS Proxy", e);
      stopInternal();
      return false;
    }
  }

  private void stopInternal () {
    TgWsProxyServer existing = server;
    server = null;
    activeSecretHex = null;
    if (existing != null) {
      existing.stop();
    }
  }

  @NonNull
  public static Map<Integer, String> parseDcRedirects (@Nullable String raw) {
    if (StringUtils.isEmpty(raw)) {
      return Collections.emptyMap();
    }
    Map<Integer, String> out = new LinkedHashMap<>();
    String[] tokens = raw.replace(',', ' ').replace(';', ' ').trim().split("\\s+");
    for (String token : tokens) {
      int colon = token.indexOf(':');
      if (colon <= 0 || colon >= token.length() - 1) {
        continue;
      }
      String dcStr = token.substring(0, colon).trim();
      String ipStr = token.substring(colon + 1).trim();
      try {
        int dc = Integer.parseInt(dcStr);
        if (dc > 0 && isValidIpv4(ipStr)) {
          out.put(dc, ipStr);
        }
      } catch (NumberFormatException ignored) { }
    }
    return out;
  }

  public static boolean isValidDcRedirectsInput (@Nullable String raw) {
    if (raw == null || raw.trim().isEmpty()) {
      return true;
    }
    String[] tokens = raw.replace(',', ' ').replace(';', ' ').trim().split("\\s+");
    for (String token : tokens) {
      int colon = token.indexOf(':');
      if (colon <= 0 || colon >= token.length() - 1) {
        return false;
      }
      try {
        int dc = Integer.parseInt(token.substring(0, colon).trim());
        String ip = token.substring(colon + 1).trim();
        if (dc <= 0 || !isValidIpv4(ip)) {
          return false;
        }
      } catch (NumberFormatException e) {
        return false;
      }
    }
    return true;
  }

  // region @MadeByLLM("gpt-5", id = "proxy-domain-selection")
  public static boolean isValidDomainListInput (String raw) {
    return parseDomainList(raw, true) != null;
  }

  @NonNull
  public static List<String> parseDomainList (@Nullable String raw) {
    List<String> domains = parseDomainList(raw, false);
    return domains != null ? domains : Collections.emptyList();
  }

  @Nullable
  private static List<String> parseDomainList (@Nullable String raw, boolean strict) {
    if (raw == null || raw.trim().isEmpty()) {
      return Collections.emptyList();
    }
    Set<String> seen = new LinkedHashSet<>();
    String[] tokens = raw.replace(',', ' ').replace(';', ' ').trim().split("\\s+");
    for (String token : tokens) {
      String clean = token.trim().toLowerCase(Locale.US);
      if (clean.startsWith("https://")) {
        clean = clean.substring("https://".length());
      } else if (clean.startsWith("http://")) {
        clean = clean.substring("http://".length());
      }
      int slash = clean.indexOf('/');
      if (slash != -1) {
        clean = clean.substring(0, slash);
      }
      try {
        String domain = IDN.toASCII(clean, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.US);
        if (CfDomainBalancer.isValidDomain(domain)) {
          seen.add(domain);
          continue;
        }
      } catch (IllegalArgumentException ignored) {
        // Older settings may contain invalid entries alongside usable domains.
      }
      if (strict) {
        return null;
      }
    }
    return new ArrayList<>(seen);
  }
  // endregion

  // region @MadeByLLM("gpt-5", id = "redirect-ipv4")
  private static boolean isValidIpv4 (String ip) {
    String[] parts = ip.split("\\.", 5);
    if (parts.length != 4) {
      return false;
    }
    for (String part : parts) {
      if (part.isEmpty() || part.length() > 3 || (part.length() > 1 && part.charAt(0) == '0')) {
        return false;
      }
      int value = 0;
      for (int i = 0; i < part.length(); i++) {
        char digit = part.charAt(i);
        if (digit < '0' || digit > '9') {
          return false;
        }
        value = value * 10 + (digit - '0');
      }
      if (value > 255) {
        return false;
      }
    }
    return true;
  }
  // endregion

  @NonNull
  public static String formatBytes (long bytes) {
    if (bytes < 1024L) {
      return bytes + " B";
    }
    double val = bytes;
    String[] units = {"KB", "MB", "GB", "TB"};
    int idx = -1;
    while (val >= 1024.0 && idx + 1 < units.length) {
      val /= 1024.0;
      idx++;
    }
    return String.format(Locale.US, "%.1f %s", val, units[Math.max(0, idx)]);
  }
}
