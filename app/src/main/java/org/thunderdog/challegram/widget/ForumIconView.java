package org.thunderdog.challegram.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.Gravity;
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

public class ForumIconView extends CustomEmojiTextView implements TdlibEmojiManager.Watcher {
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
    super(context, tdlib);
    this.account = tdlib;
    this.host = host != null ? host : this;
    this.size = size;
    setGravity(Gravity.CENTER);
    setSingleLine();
    setIncludeFontPadding(false);
    setTypeface(Typeface.DEFAULT_BOLD);
  }

  public void bind (TdApi.ForumTopicInfo info) {
    long id = info.icon != null ? info.icon.customEmojiId : 0;
    if (id != 0 && id == emojiId) return;
    if (getText() instanceof Spanned old) {
      for (Destroyable span : old.getSpans(0, old.length(), Destroyable.class)) span.performDestroy();
    }
    releaseMedia();
    emojiId = id;
    setBackground(null);
    setTextColor(Theme.iconColor());
    setTextSize(size * .68f);
    if (id != 0 && size >= 40) {
      setText(null);
      TdlibEmojiManager.Entry entry = account.emoji().findOrPostponeRequest(id, this);
      if (entry == null) account.emoji().performPostponedRequestsDelayed();
      else showEmoji(entry);
    } else if (id != 0) {
      SpannableString emoji = new SpannableString("💬");
      emoji.setSpan(onCreateNewSpan(emoji, null, id), 0, emoji.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      setText(emoji);
    } else if (info.isGeneral) {
      setText("#");
    } else {
      GradientDrawable bubble = new GradientDrawable();
      bubble.setColor(info.icon == null ? Theme.textLinkColor() : 0xff000000 | info.icon.color);
      float r = dp(size * .44f);
      bubble.setCornerRadii(new float[]{r,r,r,r,r,r,0,0});
      setBackground(new InsetDrawable(bubble, dp(size * .08f)));
      setTextSize(size * .41f);
      setTextColor(0xffffffff);
      setText(TextUtils.isEmpty(info.name) ? "" : info.name.substring(0, info.name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT));
    }
  }

  @Override public void onCustomEmojiLoaded (TdlibEmojiManager manager, TdlibEmojiManager.Entry entry) {
    account.ui().post(() -> showEmoji(entry));
  }

  private void showEmoji (TdlibEmojiManager.Entry entry) {
    if (entry.customEmojiId != emojiId || entry.value == null) return;
    media = new ComplexMediaItemCustomEmoji(account, entry.value, dp(size));
    if (media.gifFile != null) {
      // Inline emoji frames are capped at 20dp. Keep larger frames out of that cache.
      media.gifFile.setOptimizationMode(GifFile.OptimizationMode.NONE);
      media.gifFile.setUnique(true);
    }
    receiver = new ComplexReceiver(host);
    if (!host.isAttachedToWindow()) receiver.detach();
    media.requestComplexMedia(receiver, 1);
    host.invalidate();
  }

  @Override protected void onDraw (Canvas canvas) {
    if (media == null) {
      super.onDraw(canvas);
      return;
    }
    bounds.set(0, 0, getWidth(), getHeight());
    media.draw(canvas, bounds, 255, receiver, 1, false);
  }

  public void setMediaAttached (boolean attached) {
    if (receiver == null) return;
    if (attached) receiver.attach();
    else receiver.detach();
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
    if (emojiId != 0 && size >= 40) account.emoji().forgetWatcher(emojiId, this);
    emojiId = 0;
    if (receiver != null) receiver.performDestroy();
    receiver = null;
    media = null;
  }

  @Override public void performDestroy () {
    releaseMedia();
    super.performDestroy();
  }
}
