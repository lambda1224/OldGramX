package org.thunderdog.challegram.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.component.chat.ChatHeaderView;
import org.thunderdog.challegram.component.chat.MessagesManager;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.data.ContentPreview;
import org.thunderdog.challegram.data.TGChat;
import org.thunderdog.challegram.navigation.BackHeaderButton;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibUi;
import org.thunderdog.challegram.theme.Theme;
import org.thunderdog.challegram.widget.AvatarView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

import tgx.td.MessageId;

import static org.thunderdog.challegram.tool.Screen.dp;

final class ForumTopicsController extends ViewController<Void> {
  private final List<Long> chats = new ArrayList<>();
  private final List<AvatarView> avatars = new ArrayList<>();
  private final List<TdApi.ForumTopic> topics = new ArrayList<>();
  private final HashSet<Integer> ids = new HashSet<>();
  private TdApi.Chat chat;
  private ChatHeaderView header;
  private ListView rail, list;
  private TdApi.ForumTopics cursor;
  private boolean loading, failed, focusedBefore;
  private int generation;

  static boolean canShow (Tdlib tdlib, TdApi.Chat chat) {
    return chat != null && tdlib.isForum(chat.id) && !tdlib.hasPasscode(chat) &&
      !tdlib.chatRestricted(chat) && tdlib.chatAccessState(chat) >= Tdlib.CHAT_ACCESS_OK;
  }

  ForumTopicsController (Context context, Tdlib tdlib, TdApi.Chat chat, List<TGChat> source) {
    super(context, tdlib);
    this.chat = chat;
    for (TGChat item : source) {
      if (!item.isArchive() && item.getChat() != null) chats.add(item.getChatId());
    }
  }

  @Override public int getId () { return R.id.controller_forumTopics; }
  @Override protected int getBackButton () { return BackHeaderButton.TYPE_BACK; }
  @Override public View getCustomHeaderCell () { return header; }

  @Override
  protected View onCreateView (Context context) {
    header = new ChatHeaderView(context, tdlib, this);
    header.initWithController(this, true);
    header.setChat(tdlib, chat, null);
    LinearLayout root = new LinearLayout(context);
    root.setBackgroundColor(Theme.fillingColor());
    rail = new ListView(context);
    rail.setBackgroundColor(Theme.backgroundColor());
    rail.setDivider(null);
    rail.setVerticalScrollBarEnabled(false);
    rail.setAdapter(chatRows);
    rail.setSelection(Math.max(0, chats.indexOf(chat.id) - 3));
    rail.setOnItemClickListener((parent, view, position, id) -> {
      TdApi.Chat next = tdlib.chat(id);
      if (next == null) return;
      if (!canShow(tdlib, next)) {
        tdlib.ui().openChat(this, next, new TdlibUi.ChatOpenParameters().keepStack());
      } else if (chat.id != id) {
        chat = next;
        header.setChat(tdlib, chat, null);
        chatRows.notifyDataSetChanged();
        refresh();
      } else {
        list.smoothScrollToPosition(0);
      }
    });
    root.addView(rail, new LinearLayout.LayoutParams(dp(70), -1));
    list = new ListView(context);
    list.setDivider(null);
    list.setAdapter(topicRows);
    list.setOnItemClickListener((parent, view, position, id) -> {
      if (position < topics.size()) openTopic(topics.get(position));
      else if (position == topics.size()) tdlib.ui().openChat(this, chat, new TdlibUi.ChatOpenParameters().keepStack());
      else if (!loading) loadPage();
    });
    root.addView(list, new LinearLayout.LayoutParams(0, -1, 1));
    refresh();
    return root;
  }

  private void openTopic (TdApi.ForumTopic topic) {
    TdlibUi.ChatOpenParameters params = new TdlibUi.ChatOpenParameters().keepStack();
    params.forumTopic = topic;
    params.messageTopicId = new TdApi.MessageTopicForum(topic.info.forumTopicId);
    if (topic.unreadCount > 0 && topic.lastReadInboxMessageId != 0) {
      params.highlightMessage(MessagesManager.HIGHLIGHT_MODE_UNREAD, new MessageId(chat.id, topic.lastReadInboxMessageId));
    } else {
      params.highlightMessage(MessagesManager.HIGHLIGHT_MODE_NONE, null);
    }
    tdlib.ui().openChat(this, chat, params);
  }

  @Override public void onFocus () {
    super.onFocus();
    if (focusedBefore) {
      chatRows.notifyDataSetChanged();
      refresh();
    }
    focusedBefore = true;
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
      start == null ? 0 : start.nextOffsetForumTopicId, 50), (page, error) -> runOnUiThreadOptional(() -> {
      if (request != generation || isDestroyed()) return;
      loading = false;
      failed = error != null || page == null;
      if (!failed) {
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
    TextView text = new TextView(context());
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

  private final BaseAdapter chatRows = new BaseAdapter() {
    @Override public int getCount () { return chats.size(); }
    @Override public TdApi.Chat getItem (int i) { return tdlib.chat(chats.get(i)); }
    @Override public long getItemId (int i) { return chats.get(i); }
    @Override public View getView (int i, View reuse, ViewGroup parent) {
      FrameLayout row = (FrameLayout) reuse;
      if (row == null) {
        row = new FrameLayout(context());
        row.setMinimumHeight(dp(64));
        AvatarView avatar = new AvatarView(context());
        avatars.add(avatar);
        row.addView(avatar, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
        View mark = new View(context());
        mark.setBackgroundColor(Theme.textLinkColor());
        row.addView(mark, new FrameLayout.LayoutParams(dp(4), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, dp(20), Gravity.BOTTOM | Gravity.END);
        lp.setMarginEnd(dp(5));
        lp.bottomMargin = dp(4);
        row.addView(badge(), lp);
      }
      TdApi.Chat item = getItem(i);
      ((AvatarView) row.getChildAt(0)).setChat(tdlib, item);
      row.setContentDescription(item == null ? null : item.title);
      row.getChildAt(1).setVisibility(getItemId(i) == chat.id ? View.VISIBLE : View.GONE);
      TextView count = (TextView) row.getChildAt(2);
      int unread = item == null || tdlib.hasPasscode(item) ? 0 : item.unreadCount;
      count.setVisibility(unread > 0 ? View.VISIBLE : View.GONE);
      count.setText(String.valueOf(unread));
      return row;
    }
  };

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
      if (i > topics.size() && loading) return new ProgressBar(context());
      TextView link = label(15, Theme.textLinkColor());
      link.setSingleLine(false);
      link.setPadding(dp(14), dp(14), dp(14), dp(14));
      link.setText(Lang.getString(i == topics.size() ? R.string.OgxForumAll : failed ? R.string.OgxForumRetry :
        cursor == null ? R.string.OgxForumEmpty : R.string.OgxForumMore));
      return link;
    }
  };

  private final class TopicRow extends LinearLayout {
    final TextView icon = label(16, Theme.textLinkColor());
    final TextView title = label(16, Theme.textAccentColor());
    final TextView time = label(12, Theme.textDecentColor());
    final TextView preview = label(15, Theme.textDecentColor());
    final TextView unread = badge();

    TopicRow () {
      super(ForumTopicsController.this.context());
      setOrientation(VERTICAL);
      setPadding(dp(12), dp(6), dp(12), 0);
      title.setTypeface(Typeface.DEFAULT_BOLD);
      LinearLayout top = new LinearLayout(getContext());
      top.addView(icon, dp(21), -1);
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
      icon.setText(topic.info.isGeneral ? "#" : "●");
      icon.setTextColor(topic.info.isGeneral ? Theme.iconColor() : 0xff000000 | topic.info.icon.color);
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
  }

  @Override public void destroy () {
    for (AvatarView avatar : avatars) avatar.performDestroy();
    super.destroy();
  }
}
