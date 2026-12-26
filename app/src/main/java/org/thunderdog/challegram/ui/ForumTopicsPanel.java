package org.thunderdog.challegram.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.view.animation.DecelerateInterpolator;

import androidx.recyclerview.widget.RecyclerView;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.component.chat.ChatHeaderView;
import org.thunderdog.challegram.component.chat.MessagesManager;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.data.ContentPreview;
import org.thunderdog.challegram.component.dialogs.ChatView;
import org.thunderdog.challegram.unsorted.Settings;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibUi;
import org.thunderdog.challegram.theme.Theme;
import org.thunderdog.challegram.widget.CustomEmojiTextView;
import me.vkryl.core.lambda.Destroyable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

import tgx.td.MessageId;

import static org.thunderdog.challegram.tool.Screen.dp;

final class ForumTopicsPanel extends FrameLayout {
  private final ChatsController owner;
  private final Tdlib tdlib;
  private final RecyclerView chats;
  private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final List<CustomEmojiTextView> icons = new ArrayList<>();
  private final List<TdApi.ForumTopic> topics = new ArrayList<>();
  private final HashSet<Integer> ids = new HashSet<>();
  private TdApi.Chat chat;
  final ChatHeaderView header;
  private final ListView list;
  private TdApi.ForumTopics cursor;
  private boolean loading, failed, closing, dragging, vertical;
  private float downX, downY;
  private final int slop;
  private int generation;

  static boolean canShow (Tdlib tdlib, TdApi.Chat chat) {
    return chat != null && tdlib.isForum(chat.id) && !tdlib.hasPasscode(chat) &&
      !tdlib.chatRestricted(chat) && tdlib.chatAccessState(chat) >= Tdlib.CHAT_ACCESS_OK;
  }

  ForumTopicsPanel (ChatsController owner, RecyclerView chats, TdApi.Chat chat) {
    super(owner.context());
    this.owner = owner;
    this.tdlib = owner.tdlib();
    this.chats = chats;
    this.chat = chat;
    slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
    header = new ChatHeaderView(getContext(), tdlib, owner);
    header.initWithController(owner, false);
    header.setChat(tdlib, chat, null);
    list = new ListView(getContext());
    list.setBackgroundColor(Theme.fillingColor());
    list.setElevation(dp(4));
    list.setDivider(null);
    list.setAdapter(topicRows);
    list.setOnItemClickListener((parent, view, position, id) -> {
      if (position < topics.size()) openTopic(owner, this.chat, topics.get(position));
      else if (position == topics.size()) tdlib.ui().openChat(owner, this.chat, new TdlibUi.ChatOpenParameters().keepStack());
      else if (!loading) loadPage();
    });
    LayoutParams params = new LayoutParams(-1, -1);
    params.setMarginStart(ChatView.getLeftPadding(Settings.instance().getChatListMode()) - dp(4));
    addView(list, params);
    chats.addItemDecoration(selection);
    list.setTranslationX(direction() * chats.getWidth());
    slideTo(0, null);
    refresh();
  }

  private final RecyclerView.ItemDecoration selection = new RecyclerView.ItemDecoration() {
    @Override public void onDrawOver (Canvas canvas, RecyclerView parent, RecyclerView.State state) {
      marker.setColor(Theme.textLinkColor());
      for (int i = 0; i < parent.getChildCount(); i++) {
        if (parent.getChildAt(i) instanceof ChatView row && row.getChatId() == chat.id) {
          float x = direction() > 0 ? 0 : parent.getWidth() - dp(4);
          canvas.drawRoundRect(x, row.getY() + dp(8), x + dp(4), row.getY() + row.getHeight() - dp(8), dp(2), dp(2), marker);
          break;
        }
      }
    }
  };

  void select (TdApi.Chat next) {
    if (chat.id == next.id) {
      owner.closeForum();
      return;
    }
    chat = next;
    header.setChat(tdlib, chat, null);
    chats.invalidate();
    refresh();
  }

  private int direction () { return Lang.rtl() ? -1 : 1; }

  private void slideTo (float x, Runnable end) {
    list.animate().translationX(x).setDuration(220).setInterpolator(new DecelerateInterpolator())
      .setUpdateListener(a -> invalidate()).withEndAction(end).start();
  }

  @Override protected void dispatchDraw (Canvas canvas) {
    float offset = Math.abs(list.getTranslationX());
    if (offset > 0 && list.getWidth() > 0) {
      int save = canvas.save();
      canvas.clipRect(list.getLeft(), 0, list.getRight(), getHeight());
      canvas.drawColor((int) (90 * Math.min(1f, offset / list.getWidth())) << 24);
      canvas.restoreToCount(save);
    }
    super.dispatchDraw(canvas);
  }

  // A down outside the topic column falls through to the original ChatsRecyclerView.
  @Override public boolean dispatchTouchEvent (MotionEvent e) {
    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
      if (e.getX() < list.getLeft() || e.getX() >= list.getRight()) return false;
      downX = e.getX();
      downY = e.getY();
      dragging = vertical = false;
    }
    return closing || super.dispatchTouchEvent(e);
  }

  @Override public boolean onInterceptTouchEvent (MotionEvent e) {
    if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !vertical) {
      float dx = direction() * (e.getX() - downX);
      float dy = Math.abs(e.getY() - downY);
      if (dy > slop && dy > Math.abs(dx)) vertical = true;
      else if (dx > slop && dx > dy) {
        list.animate().cancel();
        dragging = true;
        return true;
      }
    }
    return false;
  }

  @Override public boolean onTouchEvent (MotionEvent e) {
    if (!dragging) return super.onTouchEvent(e);
    float distance = Math.max(0, (e.getX() - downX) * direction());
    if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
      list.setTranslationX(direction() * distance);
      invalidate();
    } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
      dragging = false;
      if (e.getActionMasked() != MotionEvent.ACTION_UP || distance < list.getWidth() / 4f || !owner.closeForum()) slideTo(0, null);
    }
    return true;
  }

  void dismiss (boolean animated) {
    if (closing) return;
    closing = true;
    generation++;
    chats.removeItemDecoration(selection);
    Runnable finish = () -> {
      if (getParent() instanceof ViewGroup parent) parent.removeView(this);
      list.setAdapter(null);
      for (CustomEmojiTextView icon : icons) icon.performDestroy();
      icons.clear();
      header.performDestroy();
    };
    if (animated) slideTo(direction() * list.getWidth(), finish);
    else {
      list.animate().cancel();
      finish.run();
    }
  }

  static void openTopic (ChatsController owner, TdApi.Chat chat, TdApi.ForumTopic topic) {
    TdlibUi.ChatOpenParameters params = new TdlibUi.ChatOpenParameters().keepStack();
    params.forumTopic = topic;
    params.messageTopicId = new TdApi.MessageTopicForum(topic.info.forumTopicId);
    if (topic.unreadCount > 0 && topic.lastReadInboxMessageId != 0) {
      params.highlightMessage(MessagesManager.HIGHLIGHT_MODE_UNREAD, new MessageId(chat.id, topic.lastReadInboxMessageId));
    } else {
      params.highlightMessage(MessagesManager.HIGHLIGHT_MODE_NONE, null);
    }
    owner.tdlib().ui().openChat(owner, chat, params);
  }

  void onReturn () {
    if (!loading && cursor == null && topics.size() <= 50) loadPage();
  }

  private void refresh () {
    generation++;
    topics.clear();
    ids.clear();
    cursor = null;
    list.setSelection(0);
    loadPage();
  }

  private void loadPage () {
    final int request = generation;
    final TdApi.ForumTopics start = cursor;
    failed = false;
    loading = true;
    topicRows.notifyDataSetChanged();
    tdlib.send(new TdApi.GetForumTopics(chat.id, "", 0, false, false,
      start == null ? 0 : start.nextOffsetDate, start == null ? 0 : start.nextOffsetMessageId,
      start == null ? 0 : start.nextOffsetForumTopicId, 50), (page, error) -> owner.runOnUiThreadOptional(() -> {
      if (request != generation || closing) return;
      loading = false;
      failed = error != null || page == null;
      if (!failed) {
        if (start == null) {
          ids.clear();
          topics.clear();
        }
        for (TdApi.ForumTopic topic : page.topics) {
          if (!topic.info.isHidden && ids.add(topic.info.forumTopicId)) topics.add(topic);
        }
        boolean advanced = start == null || start.nextOffsetDate != page.nextOffsetDate ||
          start.nextOffsetMessageId != page.nextOffsetMessageId || start.nextOffsetForumTopicId != page.nextOffsetForumTopicId;
        cursor = advanced && page.nextOffsetForumTopicId != 0 ? page : null;
      }
      topicRows.notifyDataSetChanged();
    }));
  }

  private TextView label (int size, int color) {
    TextView text = new TextView(getContext());
    text.setTextSize(size);
    text.setTextColor(color);
    text.setSingleLine();
    text.setEllipsize(TextUtils.TruncateAt.END);
    text.setGravity(Gravity.CENTER_VERTICAL);
    return text;
  }

  private TextView badge () {
    TextView badge = label(12, 0xffffffff);
    badge.setGravity(Gravity.CENTER);
    badge.setMinWidth(dp(20));
    badge.setPadding(dp(5), 0, dp(5), 0);
    GradientDrawable bg = new GradientDrawable();
    bg.setCornerRadius(dp(12));
    bg.setColor(Theme.getColor(org.thunderdog.challegram.theme.ColorId.badge));
    badge.setBackground(bg);
    return badge;
  }

  private final BaseAdapter topicRows = new BaseAdapter() {
    @Override public int getCount () {
      return topics.size() + (loading || failed || cursor != null || topics.isEmpty() ? 2 : 1);
    }
    @Override public TdApi.ForumTopic getItem (int i) { return i < topics.size() ? topics.get(i) : null; }
    @Override public long getItemId (int i) { return i; }
    @Override public int getViewTypeCount () { return 2; }
    @Override public int getItemViewType (int i) { return i < topics.size() ? 0 : 1; }
    @Override public View getView (int i, View reuse, ViewGroup parent) {
      if (i < topics.size()) {
        TopicRow row = reuse == null ? new TopicRow() : (TopicRow) reuse;
        row.bind(getItem(i));
        return row;
      }
      if (i > topics.size() && loading) return new ProgressBar(getContext());
      TextView link = label(15, Theme.textLinkColor());
      link.setSingleLine(false);
      link.setPadding(dp(14), dp(14), dp(14), dp(14));
      link.setText(Lang.getString(i == topics.size() ? R.string.OgxForumAll : failed ? R.string.OgxForumRetry :
        cursor == null ? R.string.OgxForumEmpty : R.string.OgxForumMore));
      return link;
    }
  };

  private final class TopicRow extends LinearLayout {
    final CustomEmojiTextView icon = new CustomEmojiTextView(getContext(), tdlib);
    final TextView title = label(16, Theme.textAccentColor());
    final TextView time = label(12, Theme.textDecentColor());
    final TextView preview = label(15, Theme.textDecentColor());
    final TextView unread = badge();

    TopicRow () {
      super(ForumTopicsPanel.this.getContext());
      icons.add(icon);
      icon.setGravity(Gravity.CENTER);
      icon.setTextSize(15);
      icon.setSingleLine();
      icon.setIncludeFontPadding(false);
      setOrientation(VERTICAL);
      setPadding(dp(12), dp(6), dp(12), 0);
      title.setTypeface(Typeface.DEFAULT_BOLD);
      LinearLayout top = new LinearLayout(getContext());
      top.addView(icon, dp(23), -1);
      top.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
      top.addView(time, -2, -1);
      addView(top, -1, dp(24));
      LinearLayout bottom = new LinearLayout(getContext());
      bottom.setGravity(Gravity.CENTER_VERTICAL);
      bottom.addView(preview, new LinearLayout.LayoutParams(0, -1, 1));
      bottom.addView(unread, -2, dp(20));
      addView(bottom, -1, dp(24));
      View line = new View(getContext());
      line.setBackgroundColor(Theme.separatorColor());
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
      lp.topMargin = dp(6);
      addView(line, lp);
    }

    void bind (TdApi.ForumTopic topic) {
      TdApi.Message last = topic.lastMessage;
      bindIcon(topic.info);
      title.setText(topic.info.name);
      time.setText((topic.isPinned ? "📌 " : "") + (topic.info.isClosed ? "🔒 " : "") +
        (last == null ? "" : Lang.timeOrDateShort(last.date, TimeUnit.SECONDS)));
      unread.setVisibility(topic.unreadCount > 0 ? VISIBLE : GONE);
      unread.setText(String.valueOf(topic.unreadCount));
      if (last == null) {
        preview.setText("");
      } else {
        String sender = last.isOutgoing ? Lang.getString(R.string.FromYou) : tdlib.senderName(last.senderId, true);
        preview.setText(sender + ": " + ContentPreview.getChatListPreview(tdlib, last.chatId, last, true));
      }
    }
    private long emojiId;
    private void bindIcon (TdApi.ForumTopicInfo info) {
      long id = info.icon != null ? info.icon.customEmojiId : 0;
      if (id != 0 && id == emojiId) return;
      if (icon.getText() instanceof Spanned old) {
        for (Destroyable span : old.getSpans(0, old.length(), Destroyable.class)) span.performDestroy();
      }
      emojiId = id;
      icon.setBackground(null);
      icon.setTextSize(15);
      icon.setTextColor(Theme.iconColor());
      if (id != 0) {
        SpannableString emoji = new SpannableString("💬");
        emoji.setSpan(icon.onCreateNewSpan(emoji, null, id), 0, emoji.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        icon.setText(emoji);
      } else if (info.isGeneral) {
        icon.setText("#");
      } else {
        GradientDrawable bubble = new GradientDrawable();
        bubble.setColor(info.icon == null ? Theme.textLinkColor() : 0xff000000 | info.icon.color);
        float r = dp(9);
        bubble.setCornerRadii(new float[]{r,r,r,r,r,r,0,0});
        icon.setBackground(new android.graphics.drawable.InsetDrawable(bubble, dp(3)));
        icon.setTextSize(11);
        icon.setTextColor(0xffffffff);
        icon.setText(TextUtils.isEmpty(info.name) ? "" : info.name.substring(0, info.name.offsetByCodePoints(0, 1)));
      }
    }
  }
}
