package org.thunderdog.challegram.widget;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.Gravity;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.theme.Theme;

import java.util.Locale;
import me.vkryl.core.lambda.Destroyable;
import static org.thunderdog.challegram.tool.Screen.dp;

public final class ForumIconView extends CustomEmojiTextView {
  private final int size;
  private long emojiId;

  public ForumIconView (Context context, Tdlib tdlib, int size) {
    super(context, tdlib);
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
    emojiId = id;
    setBackground(null);
    setTextColor(Theme.iconColor());
    setTextSize(size * .68f);
    if (id != 0) {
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
}
