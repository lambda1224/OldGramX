package org.thunderdog.challegram.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.data.ComplexMediaItemCustomEmoji;
import org.thunderdog.challegram.loader.ComplexReceiver;
import org.thunderdog.challegram.loader.gif.GifFile;
import org.thunderdog.challegram.telegram.TdlibEmojiManager;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.theme.Theme;

import java.util.Locale;
import me.vkryl.core.lambda.Destroyable;
import static org.thunderdog.challegram.tool.Screen.dp;

public final class ForumIconView extends View implements TdlibEmojiManager.Watcher, Destroyable {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private String initial = "";
  private final int size;
  private final Tdlib account;
  private final View host;
  private final Rect bounds = new Rect();
  private ComplexReceiver receiver;
  private ComplexMediaItemCustomEmoji media;
  private long emojiId;

  public ForumIconView (Context context, Tdlib tdlib, int size) {
    this(context, tdlib, size, null);
  }

  public ForumIconView (Context context, Tdlib tdlib, int size, View host) {
    super(context);
    this.account = tdlib;
    this.host = host != null ? host : this;
    this.size = size;
    paint.setTypeface(Typeface.DEFAULT_BOLD);
    paint.setTextAlign(Paint.Align.CENTER);
  }

  public void bind (TdApi.ForumTopicInfo info) {
    long id = info.icon != null ? info.icon.customEmojiId : 0;
    if (id != 0 && id == emojiId) return;
    releaseMedia();
    emojiId = id;
    setBackground(null);
    paint.setColor(Theme.iconColor());
    paint.setTextSize(dp(size * .68f));
    initial = "";
    if (id != 0) {
      TdlibEmojiManager.Entry entry = account.emoji().findOrPostponeRequest(id, this);
      if (entry == null) account.emoji().performPostponedRequestsDelayed();
      else showEmoji(entry);
    } else if (info.isGeneral) {
      initial = "#";
    } else {
      GradientDrawable bubble = new GradientDrawable();
      bubble.setColor(info.icon == null ? Theme.textLinkColor() : 0xff000000 | info.icon.color);
      float r = dp(size * .44f);
      bubble.setCornerRadii(new float[]{r,r,r,r,r,r,0,0});
      setBackground(new InsetDrawable(bubble, dp(size * .08f)));
      paint.setTextSize(dp(size * .41f));
      paint.setColor(0xffffffff);
      initial = TextUtils.isEmpty(info.name) ? "" : info.name.substring(0, info.name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
    }
    host.invalidate();
  }

  @Override public void onCustomEmojiLoaded (TdlibEmojiManager manager, TdlibEmojiManager.Entry entry) {
    account.ui().post(() -> showEmoji(entry));
  }

  private void showEmoji (TdlibEmojiManager.Entry entry) {
    if (entry.customEmojiId != emojiId || entry.value == null) return;
    media = new ComplexMediaItemCustomEmoji(account, entry.value, dp(size));
    if (size >= 40 && media.gifFile != null) {
      // Inline emoji frames are capped at 20dp. Keep larger frames out of that cache.
      media.gifFile.setOptimizationMode(GifFile.OptimizationMode.NONE);
      media.gifFile.setUnique(true);
    }
    // region @MadeByLLM("gpt-5", id = "legacy-forum-drawing")
    boolean attached = Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT ?
      host.isAttachedToWindow() : host.getWindowToken() != null;
    if (attached) {
      setMediaAttached(true);
    }
    // endregion
    host.invalidate();
  }

  @Override protected void onDraw (Canvas canvas) {
    if (media == null || receiver == null) {
      canvas.drawText(initial, getWidth() / 2f, (getHeight() - paint.ascent() - paint.descent()) / 2f, paint);
      return;
    }
    bounds.set(0, 0, getWidth(), getHeight());
    media.draw(canvas, bounds, 255, receiver, 1, false);
  }

  public void setMediaAttached (boolean attached) {
    if (attached && media != null && receiver == null) {
      receiver = new ComplexReceiver(host);
      media.requestComplexMedia(receiver, 1);
      host.invalidate();
    } else if (receiver != null) {
      if (attached) receiver.attach();
      else receiver.detach();
    }
  }

  @Override protected void onAttachedToWindow () {
    super.onAttachedToWindow();
    setMediaAttached(true);
  }

  @Override protected void onDetachedFromWindow () {
    setMediaAttached(false);
    super.onDetachedFromWindow();
  }

  private void releaseMedia () {
    if (emojiId != 0) account.emoji().forgetWatcher(emojiId, this);
    emojiId = 0;
    if (receiver != null) receiver.performDestroy();
    receiver = null;
    media = null;
  }

  @Override public void performDestroy () {
    releaseMedia();
  }
}
