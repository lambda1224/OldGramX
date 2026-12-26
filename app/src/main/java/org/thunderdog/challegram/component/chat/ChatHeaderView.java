/*
 * This file is a part of Telegram X
 * Copyright © 2014 (tgx-android@pm.me)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * File created on 10/08/2015 at 19:56
 */
package org.thunderdog.challegram.component.chat;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.data.ThreadInfo;
import org.thunderdog.challegram.loader.AvatarReceiver;
import org.thunderdog.challegram.navigation.ComplexHeaderView;
import org.thunderdog.challegram.navigation.HeaderView;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.widget.ForumIconView;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.theme.ThemeDeprecated;
import org.thunderdog.challegram.tool.Screen;

import me.vkryl.core.StringUtils;
import tgx.td.ChatId;

public class ChatHeaderView extends ComplexHeaderView {
  public interface Callback {
    void onChatHeaderClick ();
  }

  private Callback callback;

  public ChatHeaderView (Context context, Tdlib tdlib, @Nullable ViewController<?> parent) {
    super(context, tdlib, parent);
    this.tdlib = tdlib;
    setPhotoOpenDisabled(true);
    setOnClickListener(v -> {
      if (callback != null) {
        callback.onChatHeaderClick();
      }
    });
    setUseDefaultClickListener(true);
    setBackgroundResource(ThemeDeprecated.headerSelector());
    setInnerMargins(Screen.dp(56f), Screen.dp(49f));
  }

  private CharSequence forcedSubtitle;
  private ForumIconView forumIcon;
  private TdApi.ForumTopic topic;

  public void setForumTopic (TdApi.ForumTopic next) {
    topic = next;
    if (next == null) {
      if (forumIcon != null) forumIcon.performDestroy();
      forumIcon = null;
    } else {
      if (forumIcon == null) {
        final int iconSize = 40;
        forumIcon = new ForumIconView(getContext(), tdlib, iconSize, this);
        // Drawn directly on the header canvas, so no parent supplies the LayoutParams
        // TextView needs when setText() runs again after the first layout.
        int side = Screen.dp(iconSize);
        forumIcon.setLayoutParams(new ViewGroup.LayoutParams(side, side));
      }
      forumIcon.bind(next.info);
      setTitle(next.info.name);
      setShowMute(next.notificationSettings.useDefaultMuteFor ? tdlib.chatNeedsMuteIcon(next.info.chatId) : next.notificationSettings.muteFor > 0);
    }
    invalidate();
  }

  @Override protected boolean drawCustomAvatar (android.graphics.Canvas canvas, AvatarReceiver avatar) {
    if (forumIcon == null) return false;
    int size = avatar.getRight() - avatar.getLeft();
    if (size <= 0) return true;
    if (forumIcon.isLayoutRequested() || forumIcon.getWidth() != size) {
      int spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
      forumIcon.measure(spec, spec);
      forumIcon.layout(0, 0, size, size);
    }
    canvas.save();
    canvas.translate(avatar.getLeft(), avatar.getTop());
    if (topic.info.icon != null && topic.info.icon.customEmojiId != 0) {
      forumIcon.draw(canvas);
    } else {
      // This detached view has no window to resolve TextView's scrolling and text layout.
      android.graphics.drawable.Drawable background = forumIcon.getBackground();
      if (background != null) {
        background.setBounds(0, 0, size, size);
        background.draw(canvas);
      }
      android.graphics.Paint paint = forumIcon.getPaint();
      paint.setColor(forumIcon.getCurrentTextColor());
      String initial = forumIcon.getText().toString();
      canvas.drawText(initial, (size - paint.measureText(initial)) / 2f, (size - paint.ascent() - paint.descent()) / 2f, paint);
    }
    canvas.restore();
    return true;
  }

  @Override protected void onAttachedToWindow () {
    super.onAttachedToWindow();
    if (forumIcon != null) forumIcon.setMediaAttached(true);
  }

  @Override protected void onDetachedFromWindow () {
    if (forumIcon != null) forumIcon.setMediaAttached(false);
    super.onDetachedFromWindow();
  }

  @Override public void performDestroy () {
    setForumTopic(null);
    super.performDestroy();
  }

  public void setForcedSubtitle (CharSequence subtitle) {
    if (!StringUtils.equalsOrBothEmpty(forcedSubtitle, subtitle)) {
      this.forcedSubtitle = subtitle;
      setNoStatus(!StringUtils.isEmpty(subtitle));
      if (hasSubtitle()) {
        setSubtitle(subtitle);
      }
    }
  }

  public void setCallback (Callback callback) {
    this.callback = callback;
  }

  @Override
  protected void onMeasure (int widthMeasureSpec, int heightMeasureSpec) {
    setMeasuredDimension(widthMeasureSpec, HeaderView.getSize(scaleFactor != 0f, true));
  }

  @Override
  public void setScaleFactor (float scaleFactor, float fromFactor, float toScaleFactor, boolean byScroll) {
    if (this.scaleFactor != scaleFactor) {
      boolean layout = this.scaleFactor == 0f || scaleFactor == 0f;
      super.setScaleFactor(scaleFactor, fromFactor, toScaleFactor, byScroll);
      if (layout) {
        setEnabled(scaleFactor == 0f);
        requestLayout();
      }
    }
  }

  @Override
  public boolean onTouchEvent (MotionEvent e) {
    return callback != null && super.onTouchEvent(e);
  }

  public void setChat (Tdlib tdlib, TdApi.Chat chat, @Nullable ThreadInfo messageThread) {
    this.tdlib = tdlib;

    if (chat == null) {
      setText("Debug controller", "nobody should find this view");
      return;
    }

    getAvatarReceiver().requestChat(tdlib, chat.id, AvatarReceiver.Options.FULL_SIZE);
    setShowVerify(tdlib.chatVerified(chat));
    setShowScam(tdlib.chatScam(chat));
    setShowFake(tdlib.chatFake(chat));
    setShowMute(tdlib.chatNeedsMuteIcon(chat));
    setShowLock(ChatId.isSecret(chat.id));
    if (topic != null && topic.info.chatId == chat.id) {
      getAvatarReceiver().clear();
      setShowVerify(false);
      setShowScam(false);
      setShowFake(false);
      setEmojiStatus(null);
      setShowMute(topic.notificationSettings.useDefaultMuteFor ? tdlib.chatNeedsMuteIcon(chat) : topic.notificationSettings.muteFor > 0);
      setText(topic.info.name, forcedSubtitle);
      setExpandedSubtitle(null);
      setUseRedHighlight(false);
      attachChatStatus(chat.id, new TdApi.MessageTopicForum(topic.info.forumTopicId));
    } else if (messageThread != null) {
      setEmojiStatus(null);
      setText(messageThread.chatHeaderTitle(), !StringUtils.isEmpty(forcedSubtitle) ? forcedSubtitle : messageThread.chatHeaderSubtitle());
      setExpandedSubtitle(null);
      setUseRedHighlight(false);
      attachChatStatus(messageThread.getChatId(), messageThread.getMessageTopicId());
    } else {
      setEmojiStatus(tdlib.isSelfChat(chat) ? null : tdlib.chatUser(chat));
      setText(tdlib.chatTitle(chat), !StringUtils.isEmpty(forcedSubtitle) ? forcedSubtitle : tdlib.status().chatStatus(chat));
      setExpandedSubtitle(tdlib.status().chatStatusExpanded(chat));
      setUseRedHighlight(tdlib.isRedTeam(chat.id));
      attachChatStatus(chat.id, null);
    }
  }

  // Updates (new)

  private Tdlib tdlib;

  public void updateUserStatus (TdApi.Chat chat) {
    if (StringUtils.isEmpty(forcedSubtitle)) {
      setSubtitle(tdlib.status().chatStatus(chat));
      setExpandedSubtitle(tdlib.status().chatStatusExpanded(chat));
    }
  }
}
