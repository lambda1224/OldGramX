/*
 * This file is part of OldGramX, licensed under GPLv3.
 * Protocol based on Flowseal/tg-ws-proxy.
 */
package org.oldgramx.ogx.ui;

import android.content.Context;
import android.view.View;
import android.widget.Toast;

import org.oldgramx.ogx.OgxConfig;
import org.oldgramx.ogx.wsproxy.TgWsProxyManager;
import org.oldgramx.ogx.wsproxy.TgWsProxyServer;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.component.base.SettingView;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.theme.ColorId;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.ui.ListItem;
import org.thunderdog.challegram.ui.RecyclerViewController;
import org.thunderdog.challegram.ui.SettingsAdapter;
import org.thunderdog.challegram.v.CustomRecyclerView;

import java.util.ArrayList;
import java.util.List;

import me.vkryl.core.StringUtils;
import me.vkryl.core.lambda.CancellableRunnable;

public class SettingsTgWsProxyController extends RecyclerViewController<Void>
  implements View.OnClickListener, TgWsProxyManager.StateListener {

  private SettingsAdapter adapter;
  private CancellableRunnable statsRefreshTask;

  public SettingsTgWsProxyController (Context context, Tdlib tdlib) {
    super(context, tdlib);
  }

  @Override
  public int getId () {
    return R.id.controller_tgWsProxy;
  }

  @Override
  public CharSequence getName () {
    return Lang.getString(R.string.TgWsProxy);
  }

  @Override
  protected void onCreateView (Context context, CustomRecyclerView recyclerView) {
    adapter = new SettingsAdapter(this) {
      @Override
      protected void setValuedSetting (ListItem item, SettingView view, boolean isUpdate) {
        int id = item.getId();
        if (id == R.id.btn_tgWsProxyToggle) {
          view.getToggler().setRadioEnabled(OgxConfig.tgWsProxyEnabled, isUpdate);
        } else if (id == R.id.btn_tgWsProxyStatus) {
          if (OgxConfig.tgWsProxyEnabled && OgxConfig.shouldBypassProxyForVpn()) {
            view.setDataColorId(ColorId.textNeutral);
            view.setData(R.string.TgWsProxyStatusVpnBypass);
          } else if (TgWsProxyManager.instance().isRunning()) {
            view.setDataColorId(ColorId.textSecure);
            view.setData(Lang.getString(R.string.TgWsProxyStatusRunning, TgWsProxyManager.instance().getBoundPort()));
          } else if (OgxConfig.tgWsProxyEnabled) {
            view.setDataColorId(ColorId.textNeutral);
            // region @MadeByLLM("gpt-6.3-astra", id = "proxy-restart-result")
            view.setData(R.string.ProxyError);
            // endregion
          } else {
            view.setDataColorId(ColorId.NONE);
            view.setData(R.string.TgWsProxyStatusStopped);
          }
        } else if (id == R.id.btn_tgWsProxyStats) {
          TgWsProxyServer.Stats s = TgWsProxyManager.instance().getStats();
          if (s == null) {
            view.setData(R.string.TgWsProxyStatsEmpty);
          } else {
            view.setData(Lang.getString(
              R.string.TgWsProxyStatsSummary,
              s.activeConnections.get(),
              s.wsConnections.get(),
              s.cfConnections.get(),
              s.tcpConnections.get()
            ));
          }
        } else if (id == R.id.btn_tgWsProxyTraffic) {
          TgWsProxyServer.Stats s = TgWsProxyManager.instance().getStats();
          if (s == null) {
            view.setData("0 B / 0 B");
          } else {
            view.setData("↑ " + TgWsProxyManager.formatBytes(s.bytesUp.get())
              + "  ↓ " + TgWsProxyManager.formatBytes(s.bytesDown.get()));
          }
        } else if (id == R.id.btn_tgWsProxyDcIps) {
          String val = OgxConfig.instance().getTgWsProxyDcIps();
          view.setData(StringUtils.isEmpty(val) ? Lang.getString(R.string.BioNone) : val);
        } else if (id == R.id.btn_tgWsProxyCfFallback) {
          view.getToggler().setRadioEnabled(OgxConfig.tgWsProxyCfFallback, isUpdate);
        } else if (id == R.id.btn_tgWsProxyCfDomains) {
          String val = OgxConfig.instance().getTgWsProxyCfDomains();
          view.setData(StringUtils.isEmpty(val) ? Lang.getString(R.string.TgWsProxyDomainsAuto) : val);
        } else if (id == R.id.btn_tgWsProxyCfWorkers) {
          String val = OgxConfig.instance().getTgWsProxyCfWorkers();
          view.setData(StringUtils.isEmpty(val) ? Lang.getString(R.string.BioNone) : val);
        } else if (id == R.id.btn_tgWsProxyCfTls) {
          view.getToggler().setRadioEnabled(OgxConfig.tgWsProxyCfTls, isUpdate);
        } else if (id == R.id.btn_tgWsProxyTcpFallback) {
          view.getToggler().setRadioEnabled(OgxConfig.tgWsProxyTcpFallback, isUpdate);
        }
      }
    };

    List<ListItem> items = new ArrayList<>();
    items.add(new ListItem(ListItem.TYPE_EMPTY_OFFSET_SMALL));

    items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_tgWsProxyToggle, 0, R.string.TgWsProxyEnable));
    items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));
    items.add(new ListItem(ListItem.TYPE_DESCRIPTION, 0, 0, R.string.TgWsProxyHint));

    items.add(new ListItem(ListItem.TYPE_HEADER, 0, 0, R.string.TgWsProxyStatusHeader));
    items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_tgWsProxyStatus, 0, R.string.ProxyAlertStatus));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_tgWsProxyStats, 0, R.string.TgWsProxyConnections));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_tgWsProxyTraffic, 0, R.string.TgWsProxyTraffic));
    items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));

    items.add(new ListItem(ListItem.TYPE_HEADER, 0, 0, R.string.TgWsProxyRoutingHeader));
    items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_tgWsProxyDcIps, 0, R.string.TgWsProxyDcIps));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_tgWsProxyCfFallback, 0, R.string.TgWsProxyCfFallback));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_tgWsProxyCfDomains, 0, R.string.TgWsProxyCfDomains));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_VALUED_SETTING_COMPACT, R.id.btn_tgWsProxyCfWorkers, 0, R.string.TgWsProxyCfWorkers));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_tgWsProxyCfTls, 0, R.string.TgWsProxyCfTls));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_RADIO_SETTING, R.id.btn_tgWsProxyTcpFallback, 0, R.string.TgWsProxyTcpFallback));
    items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));
    items.add(new ListItem(ListItem.TYPE_DESCRIPTION, 0, 0, R.string.TgWsProxyRoutingHint));

    items.add(new ListItem(ListItem.TYPE_SHADOW_TOP));
    items.add(new ListItem(ListItem.TYPE_SETTING, R.id.btn_tgWsProxyRestart, 0, R.string.TgWsProxyRestart));
    items.add(new ListItem(ListItem.TYPE_SEPARATOR_FULL));
    items.add(new ListItem(ListItem.TYPE_SETTING, R.id.btn_tgWsProxyReset, 0, R.string.TgWsProxyResetDefaults).setTextColorId(ColorId.textNegative));
    items.add(new ListItem(ListItem.TYPE_SHADOW_BOTTOM));

    adapter.setItems(items, false);
    recyclerView.setAdapter(adapter);

    TgWsProxyManager.instance().addListener(this);
    scheduleStatsRefresh();
  }

  private void scheduleStatsRefresh () {
    if (statsRefreshTask != null) {
      statsRefreshTask.cancel();
    }
    statsRefreshTask = new CancellableRunnable() {
      @Override
      public void act () {
        if (!isDestroyed() && adapter != null) {
          refreshStatusRows();
          tdlib.ui().postDelayed(this, 2000L);
        }
      }
    };
    tdlib.ui().postDelayed(statsRefreshTask, 2000L);
  }

  private void refreshStatusRows () {
    if (adapter == null) {
      return;
    }
    adapter.updateValuedSettingById(R.id.btn_tgWsProxyToggle);
    adapter.updateValuedSettingById(R.id.btn_tgWsProxyStatus);
    adapter.updateValuedSettingById(R.id.btn_tgWsProxyStats);
    adapter.updateValuedSettingById(R.id.btn_tgWsProxyTraffic);
  }

  @Override
  public void onTgWsProxyStateChanged () {
    runOnUiThreadOptional(this::refreshStatusRows);
  }

  @Override
  public void destroy () {
    super.destroy();
    TgWsProxyManager.instance().removeListener(this);
    if (statsRefreshTask != null) {
      statsRefreshTask.cancel();
      statsRefreshTask = null;
    }
  }

  @Override
  public void onClick (View v) {
    int id = v.getId();
    if (id == R.id.btn_tgWsProxyToggle) {
      OgxConfig.instance().toggleTgWsProxyEnabled();
      refreshStatusRows();
    } else if (id == R.id.btn_tgWsProxyDcIps) {
      String current = OgxConfig.instance().getTgWsProxyDcIps();
      openInputAlert(
        Lang.getString(R.string.TgWsProxyDcIps),
        Lang.getString(R.string.TgWsProxyDcIpsPlaceholder),
        R.string.Save,
        R.string.Cancel,
        current,
        (inputView, result) -> {
          String trimmed = result != null ? result.trim() : "";
          if (!TgWsProxyManager.isValidDcRedirectsInput(trimmed)) {
            UI.showToast(R.string.TgWsProxyDcIpsInvalid, Toast.LENGTH_SHORT);
            return false;
          }
          OgxConfig.instance().setTgWsProxyDcIps(trimmed);
          adapter.updateValuedSettingById(R.id.btn_tgWsProxyDcIps);
          return true;
        },
        false
      );
    } else if (id == R.id.btn_tgWsProxyCfFallback) {
      OgxConfig.instance().toggleTgWsProxyCfFallback();
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyCfFallback);
    } else if (id == R.id.btn_tgWsProxyCfDomains) {
      String current = OgxConfig.instance().getTgWsProxyCfDomains();
      openInputAlert(
        Lang.getString(R.string.TgWsProxyCfDomains),
        Lang.getString(R.string.TgWsProxyDomainsPlaceholder),
        R.string.Save,
        R.string.Cancel,
        current,
        (inputView, result) -> {
          String trimmed = result != null ? result.trim() : "";
          // region @MadeByLLM("gpt-5", id = "proxy-domain-selection")
          if (!validateDomains(trimmed)) {
            return false;
          }
          // endregion
          OgxConfig.instance().setTgWsProxyCfDomains(trimmed);
          adapter.updateValuedSettingById(R.id.btn_tgWsProxyCfDomains);
          return true;
        },
        false
      );
    } else if (id == R.id.btn_tgWsProxyCfWorkers) {
      String current = OgxConfig.instance().getTgWsProxyCfWorkers();
      openInputAlert(
        Lang.getString(R.string.TgWsProxyCfWorkers),
        Lang.getString(R.string.TgWsProxyWorkersPlaceholder),
        R.string.Save,
        R.string.Cancel,
        current,
        (inputView, result) -> {
          String trimmed = result != null ? result.trim() : "";
          // region @MadeByLLM("gpt-5", id = "proxy-domain-selection")
          if (!validateDomains(trimmed)) {
            return false;
          }
          // endregion
          OgxConfig.instance().setTgWsProxyCfWorkers(trimmed);
          adapter.updateValuedSettingById(R.id.btn_tgWsProxyCfWorkers);
          return true;
        },
        false
      );
    } else if (id == R.id.btn_tgWsProxyCfTls) {
      OgxConfig.instance().toggleTgWsProxyCfTls();
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyCfTls);
    } else if (id == R.id.btn_tgWsProxyTcpFallback) {
      OgxConfig.instance().toggleTgWsProxyTcpFallback();
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyTcpFallback);
    } else if (id == R.id.btn_tgWsProxyRestart) {
      if (OgxConfig.tgWsProxyEnabled) {
        OgxConfig.instance().notifyTgWsProxyRestart();
        // region @MadeByLLM("gpt-6.3-astra", id = "proxy-restart-result")
        int result = OgxConfig.shouldBypassProxyForVpn() ? R.string.TgWsProxyStatusVpnBypass :
          TgWsProxyManager.instance().isRunning() ? R.string.TgWsProxyRestarted : R.string.ProxyError;
        UI.showToast(result, Toast.LENGTH_SHORT);
        // endregion
      } else {
        OgxConfig.instance().setTgWsProxyEnabled(true);
      }
      refreshStatusRows();
    } else if (id == R.id.btn_tgWsProxyReset) {
      OgxConfig.instance().setTgWsProxyDcIps(OgxConfig.DEFAULT_TG_WS_PROXY_DC_IPS);
      OgxConfig.instance().setTgWsProxyCfDomains("");
      OgxConfig.instance().setTgWsProxyCfWorkers("");
      if (!OgxConfig.tgWsProxyCfFallback) {
        OgxConfig.instance().toggleTgWsProxyCfFallback();
      }
      if (!OgxConfig.tgWsProxyCfTls) {
        OgxConfig.instance().toggleTgWsProxyCfTls();
      }
      if (!OgxConfig.tgWsProxyTcpFallback) {
        OgxConfig.instance().toggleTgWsProxyTcpFallback();
      }
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyDcIps);
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyCfFallback);
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyCfDomains);
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyCfWorkers);
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyCfTls);
      adapter.updateValuedSettingById(R.id.btn_tgWsProxyTcpFallback);
      UI.showToast(R.string.TgWsProxyResetDone, Toast.LENGTH_SHORT);
    }
  }

  // region @MadeByLLM("gpt-5", id = "proxy-domain-selection")
  private static boolean validateDomains (String input) {
    if (TgWsProxyManager.isValidDomainListInput(input)) {
      return true;
    }
    UI.showToast(R.string.TgWsProxyDomainsInvalid, Toast.LENGTH_SHORT);
    return false;
  }
  // endregion
}
