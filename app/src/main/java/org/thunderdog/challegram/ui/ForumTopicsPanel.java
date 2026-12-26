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
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
import org.thunderdog.challegram.component.chat.MediaPreview;
import org.thunderdog.challegram.loader.ComplexReceiver;
import org.thunderdog.challegram.navigation.HeaderView;
import org.thunderdog.challegram.navigation.MenuMoreWrap;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.data.ContentPreview;
import org.thunderdog.challegram.data.TD;
import org.thunderdog.challegram.component.dialogs.ChatView;
import org.thunderdog.challegram.unsorted.Settings;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.telegram.TdlibUi;
import org.thunderdog.challegram.theme.Theme;
import org.thunderdog.challegram.theme.ColorId;
import org.thunderdog.challegram.theme.ThemeDeprecated;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.util.HapticMenuHelper;
import org.thunderdog.challegram.util.SenderPickerDelegate;
import org.thunderdog.challegram.widget.CircleButton;
import org.thunderdog.challegram.widget.CustomEmojiTextView;
import org.thunderdog.challegram.widget.SparseDrawableView;
import me.vkryl.core.lambda.Destroyable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

import tgx.td.MessageId;
import tgx.td.Td;

import static org.thunderdog.challegram.tool.Screen.dp;

final class ForumTopicsPanel extends FrameLayout {
  private final ChatsController owner;
  private final Tdlib tdlib;
  private final RecyclerView chats;
  private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final List<CustomEmojiTextView> icons = new ArrayList<>();
  private final List<TopicThumbnail> thumbnails = new ArrayList<>();
  private int bottomInset;
  private final List<TdApi.ForumTopic> topics = new ArrayList<>();
  private final HashSet<Integer> ids = new HashSet<>();
  private TdApi.Chat chat;
  final FrameLayout header;
  private final ChatHeaderView chatHeader;
  private final CircleButton create;
  private final HapticMenuHelper menu;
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
    header = new FrameLayout(getContext());
    // HeaderView already applies the status bar offset to this wrapper.
    header.setLayoutParams(new LayoutParams(-1, HeaderView.getSize(false)));
    chatHeader = new ChatHeaderView(getContext(), tdlib, owner);
    chatHeader.initWithController(owner, false);
    chatHeader.setInnerRightMargin(dp(100));
    chatHeader.setChat(tdlib, chat, null);
    header.addView(chatHeader);
    menu = new HapticMenuHelper(new HapticMenuHelper.Provider() {
      @Override public List<HapticMenuHelper.MenuItem> onCreateHapticMenu (View view) { return menuItems(); }
      @Override public int getAnchorMode (View view) { return MenuMoreWrap.ANCHOR_MODE_HEADER; }
    }, (v, parent, item) -> {
      handleAction(item.id);
      return true;
    }, null, null);
    addHeaderAction(R.drawable.baseline_search_24, R.string.Search, 48, v -> openAll(true));
    addHeaderAction(R.drawable.baseline_more_vert_24, R.string.MoreChatOptions, 0, menu::openMenu);
    list = new ListView(getContext());
    list.setBackgroundColor(Theme.fillingColor());
    list.setElevation(dp(4));
    list.setDivider(null);
    list.setAdapter(topicRows);
    list.setOnScrollListener(new AbsListView.OnScrollListener() {
      @Override public void onScrollStateChanged (AbsListView view, int state) { }

      @Override public void onScroll (AbsListView view, int first, int visible, int total) {
        if (cursor != null && !loading && !failed && first + visible >= topics.size() - 5) {
          list.post(ForumTopicsPanel.this::loadNextIfNeeded);
        }
      }
    });
    list.setOnItemClickListener((parent, view, position, id) -> {
      if (position < topics.size()) openTopic(owner, this.chat, topics.get(position));
      else if (!loading && (failed || topics.isEmpty())) loadPage();
    });
    LayoutParams params = new LayoutParams(-1, -1);
    params.setMarginStart(ChatView.getLeftPadding(Settings.instance().getChatListMode()) - dp(4));
    addView(list, params);
    create = new CircleButton(getContext());
    create.setElevation(dp(6));
    create.init(R.drawable.ogx_topic_add_24, 48f, 4f, ColorId.circleButtonRegular, ColorId.circleButtonRegularIcon);
    create.setContentDescription(Lang.getString(R.string.OgxForumCreate));
    create.setOnClickListener(v -> createTopic());
    LayoutParams fab = new LayoutParams(dp(56), dp(56), Gravity.END | Gravity.BOTTOM);
    fab.setMarginEnd(dp(12));
    fab.bottomMargin = dp(12);
    addView(create, fab);
    list.setClipToPadding(false);
    chats.addItemDecoration(selection);
    list.setTranslationX(direction() * chats.getWidth());
    syncSlide();
    slideTo(0, null);
    refresh();
  }

  private void addHeaderAction (int icon, int label, int end, OnClickListener listener) {
    ImageView button = new ImageView(getContext());
    button.setImageResource(icon);
    button.setScaleType(ImageView.ScaleType.CENTER);
    button.setColorFilter(Theme.getColor(ColorId.headerIcon));
    button.setBackgroundResource(ThemeDeprecated.headerSelector());
    button.setContentDescription(Lang.getString(label));
    button.setOnClickListener(listener);
    LayoutParams params = new LayoutParams(dp(48), dp(48), Gravity.CENTER_VERTICAL | Gravity.END);
    params.setMarginEnd(dp(end));
    header.addView(button, params);
  }

  private boolean canCreate () {
    TdApi.ChatMemberStatus status = tdlib.chatStatus(chat.id);
    if (!TD.isMember(status, false)) return false;
    if (status instanceof TdApi.ChatMemberStatusCreator) return true;
    if (status instanceof TdApi.ChatMemberStatusAdministrator admin && admin.rights.canManageTopics) return true;
    if (status instanceof TdApi.ChatMemberStatusRestricted restricted && !restricted.permissions.canCreateTopics) return false;
    return chat.permissions.canCreateTopics;
  }

  private void updateActions () {
    TdApi.Chat current = tdlib.chat(chat.id);
    if (current != null) chat = current;
    boolean visible = canCreate();
    create.setVisibility(visible ? VISIBLE : GONE);
    setBottomInset(bottomInset);
  }

  void setBottomInset (int inset) {
    // Keep the list background opaque behind the navigation bar.
    bottomInset = inset;
    list.setPadding(0, 0, 0, inset + (create.getVisibility() == VISIBLE ? dp(72) : 0));
    LayoutParams params = (LayoutParams) create.getLayoutParams();
    if (params.bottomMargin != dp(12) + inset) {
      params.bottomMargin = dp(12) + inset;
      create.setLayoutParams(params);
    }
  }

  private List<HapticMenuHelper.MenuItem> menuItems () {
    updateActions();
    List<HapticMenuHelper.MenuItem> items = new ArrayList<>();
    items.add(new HapticMenuHelper.MenuItem(R.string.OgxForumAll, Lang.getString(R.string.OgxForumAll), R.drawable.baseline_chat_bubble_24));
    if (tdlib.canInviteUsers(chat)) {
      items.add(new HapticMenuHelper.MenuItem(R.string.AddMember, Lang.getString(R.string.AddMember), R.drawable.baseline_person_add_24));
    }
    items.add(new HapticMenuHelper.MenuItem(R.string.OgxForumBoosts, Lang.getString(R.string.OgxForumBoosts), R.drawable.baseline_flash_on_24));
    if (canCreate()) {
      items.add(new HapticMenuHelper.MenuItem(R.string.OgxForumCreate, Lang.getString(R.string.OgxForumCreate), R.drawable.ogx_topic_add_24));
    }
    if (TD.isMember(tdlib.chatStatus(chat.id), false)) {
      items.add(new HapticMenuHelper.MenuItem(R.string.LeaveMegaMenu, Lang.getString(R.string.LeaveMegaMenu), R.drawable.baseline_exit_to_app_24));
    }
    return items;
  }

  private void handleAction (int id) {
    if (closing) return;
    if (id == R.string.OgxForumAll) openAll(false);
    else if (id == R.string.AddMember) addMember();
    else if (id == R.string.OgxForumBoosts) showBoosts();
    else if (id == R.string.OgxForumCreate) createTopic();
    else if (id == R.string.LeaveMegaMenu) {
      long chatId = chat.id;
      String prompt = Lang.getString(R.string.OgxForumLeaveConfirm, chat.title);
      if (tdlib.chatStatus(chatId) instanceof TdApi.ChatMemberStatusAdministrator) {
        prompt += "\n\n" + Lang.getString(R.string.LeaveChatAdminHint);
      }
      owner.showConfirm(prompt, Lang.getString(R.string.LeaveDoneGroup), () -> {
        tdlib.send(new TdApi.LeaveChat(chatId), (ok, error) -> owner.runOnUiThreadOptional(() -> {
          if (error != null) UI.showError(error);
          else if (!closing && chat.id == chatId) owner.closeForum();
        }));
      });
    }
  }

  private void openAll (boolean search) {
    TdlibUi.ChatOpenParameters params = new TdlibUi.ChatOpenParameters().keepStack();
    params.openInSearchMode = search;
    tdlib.ui().openChat(owner, chat, params);
  }

  private void createTopic () {
    if (closing || !canCreate()) return;
    long chatId = chat.id;
    owner.openInputAlert(Lang.getString(R.string.OgxForumCreate), Lang.getString(R.string.OgxForumName),
      R.string.OgxForumCreate, R.string.Cancel, null, (input, value) -> {
        String name = value.trim();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 128) {
          UI.showToast(R.string.OgxForumNameLimit, android.widget.Toast.LENGTH_SHORT);
          return false;
        }
        if (closing || chat.id != chatId || !canCreate()) return true;
        tdlib.send(new TdApi.CreateForumTopic(chatId, name, false, new TdApi.ForumTopicIcon(0x6FB9F0, 0)),
          (info, error) -> owner.runOnUiThreadOptional(() -> {
            if (error != null) UI.showError(error);
            else if (!closing && chat.id == chatId) refresh();
          }));
        return true;
      }, true);
  }

  private void addMember () {
    long chatId = chat.id;
    ContactsController picker = new ContactsController(getContext(), tdlib);
    picker.initWithMode(ContactsController.MODE_ADD_MEMBER);
    picker.setChatTitle(R.string.AddMember, chat.title);
    picker.setAllowChats(false, false);
    picker.setAllowBots(true);
    picker.setArguments(new ContactsController.Args((SenderPickerDelegate) (context, view, sender) -> {
      if (sender instanceof TdApi.MessageSenderUser user) {
        context.showConfirm(Lang.getString(R.string.AddToTheGroup, tdlib.senderName(sender)), Lang.getString(R.string.Add), () -> {
          tdlib.send(new TdApi.AddChatMember(chatId, user.userId, 0), (result, error) -> context.runOnUiThreadOptional(() -> {
            if (error != null) UI.showError(error);
            else if (result.failedToAddMembers.length > 0) context.openAlert(R.string.AddMember, R.string.OgxForumInviteFailed);
            else if (context.isFocused()) context.navigateBack();
          }));
        });
      }
      return false;
    }));
    owner.navigateTo(picker);
  }

  private void showBoosts () {
    long chatId = chat.id;
    tdlib.send(new TdApi.GetChatBoostStatus(chatId), (status, error) -> owner.runOnUiThreadOptional(() -> {
      if (closing || chat.id != chatId || !owner.isFocused()) return;
      if (error != null) {
        UI.showError(error);
        return;
      }
      String summary = Lang.getString(R.string.OgxForumBoostStatus, status.level, status.boostCount, status.appliedSlotIds.length);
      tdlib.send(new TdApi.GetAvailableChatBoostSlots(), (slots, slotError) -> owner.runOnUiThreadOptional(() -> {
        if (closing || chat.id != chatId || !owner.isFocused()) return;
        if (slotError != null) {
          UI.showError(slotError);
          return;
        }
        for (TdApi.ChatBoostSlot slot : slots.slots) {
          if (slot.currentlyBoostedChatId != 0) continue;
          owner.showConfirm(summary + "\n\n" + Lang.getString(R.string.OgxForumBoostConfirm, chat.title), Lang.getString(R.string.OgxForumBoost), () -> {
            tdlib.send(new TdApi.BoostChat(chatId, new int[]{slot.slotId}), (result, boostError) -> owner.runOnUiThreadOptional(() -> {
              if (boostError != null) UI.showError(boostError);
              else UI.showToast(R.string.OgxForumBoostDone, android.widget.Toast.LENGTH_SHORT);
            }));
          });
          return;
        }
        owner.openAlert(R.string.OgxForumBoosts, summary + "\n\n" + Lang.getString(R.string.OgxForumNoBoosts));
      }));
    }));
  }

  private final RecyclerView.ItemDecoration selection = new RecyclerView.ItemDecoration() {
    @Override public void onDrawOver (Canvas canvas, RecyclerView parent, RecyclerView.State state) {
      marker.setColor(Theme.textLinkColor());
      for (int i = 0; i < parent.getChildCount(); i++) {
        if (!(parent.getChildAt(i) instanceof ChatView row) || row.getChat() == null) continue;
        if (row.getChatId() == chat.id) {
          float x = direction() > 0 ? 0 : parent.getWidth() - dp(4);
          canvas.drawRoundRect(x, row.getY() + dp(8), x + dp(4), row.getY() + row.getHeight() - dp(8), dp(2), dp(2), marker);
        }
        int mode = row.getChat().getListMode();
        int radius = ChatView.getCounterRadius();
        float right = ChatView.getAvatarLeft(mode) + ChatView.getAvatarSize(mode) + dp(2) - radius;
        float y = row.getY() + ChatView.getAvatarTopFull(mode) + ChatView.getAvatarRadius(mode) - radius + dp(2);
        boolean rtl = Lang.rtl();
        if (row.getChat().getCounter().getVisibility() > 0) {
          row.getChat().getCounter().draw(canvas, rtl ? parent.getWidth() - right : right, y,
            rtl ? Gravity.LEFT : Gravity.RIGHT, 1f);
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
    chatHeader.setChat(tdlib, chat, null);
    chats.invalidate();
    refresh();
  }

  private int direction () { return Lang.rtl() ? -1 : 1; }

  private void slideTo (float x, Runnable end) {
    list.animate().translationX(x).setDuration(220).setInterpolator(new DecelerateInterpolator())
      .setUpdateListener(a -> syncSlide()).withEndAction(end).start();
  }

  private void syncSlide () {
    create.setTranslationX(list.getTranslationX());
    invalidate();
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
      syncSlide();
    } else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
      dragging = false;
      if (e.getActionMasked() != MotionEvent.ACTION_UP || distance < list.getWidth() / 4f || !owner.closeForum()) slideTo(0, null);
    }
    return true;
  }

  void dismiss (boolean animated) {
    if (closing) return;
    closing = true;
    menu.hideMenu();
    generation++;
    chats.removeItemDecoration(selection);
    Runnable finish = () -> {
      if (getParent() instanceof ViewGroup parent) parent.removeView(this);
      list.setAdapter(null);
      for (CustomEmojiTextView icon : icons) icon.performDestroy();
      icons.clear();
      for (TopicThumbnail thumbnail : thumbnails) thumbnail.receiver.performDestroy();
      thumbnails.clear();
      create.performDestroy();
      chatHeader.performDestroy();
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
    updateActions();
    if (!loading && cursor == null && topics.size() <= 50) loadPage();
  }

  private void refresh () {
    updateActions();
    generation++;
    topics.clear();
    ids.clear();
    cursor = null;
    list.setSelection(0);
    loadPage();
  }

  private void loadNextIfNeeded () {
    if (!closing && !loading && !failed && cursor != null &&
        (topics.isEmpty() || list.getLastVisiblePosition() >= topics.size() - 6)) {
      loadPage();
    }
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
        int previousCount = ids.size();
        for (TdApi.ForumTopic topic : page.topics) {
          if (ids.add(topic.info.forumTopicId) && !topic.info.isHidden) topics.add(topic);
        }
        boolean advanced = start == null || start.nextOffsetDate != page.nextOffsetDate ||
          start.nextOffsetMessageId != page.nextOffsetMessageId || start.nextOffsetForumTopicId != page.nextOffsetForumTopicId;
        cursor = advanced && ids.size() > previousCount && page.nextOffsetForumTopicId != 0 ? page : null;
        if (cursor != null) list.post(this::loadNextIfNeeded);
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
      return topics.size() + (failed || topics.isEmpty() ? 1 : 0);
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
      if (loading || (!failed && cursor != null)) return new ProgressBar(getContext());
      TextView link = label(15, Theme.textLinkColor());
      link.setSingleLine(false);
      link.setPadding(dp(14), dp(14), dp(14), dp(14));
      link.setText(Lang.getString(failed ? R.string.OgxForumRetry : R.string.OgxForumEmpty));
      return link;
    }
  };

  private final class TopicThumbnail extends SparseDrawableView {
    private final ComplexReceiver receiver = new ComplexReceiver(this);
    private MediaPreview media;

    TopicThumbnail () {
      super(ForumTopicsPanel.this.getContext());
      thumbnails.add(this);
    }

    void bind (MediaPreview next) {
      media = next;
      if (next != null) next.requestFiles(receiver, false);
      else receiver.clear();
      setVisibility(next != null ? VISIBLE : GONE);
      invalidate();
    }

    @Override protected void onAttachedToWindow () {
      super.onAttachedToWindow();
      receiver.attach();
    }

    @Override protected void onDetachedFromWindow () {
      receiver.detach();
      super.onDetachedFromWindow();
    }

    @Override protected void onDraw (Canvas canvas) {
      super.onDraw(canvas);
      if (media != null) media.draw(this, canvas, receiver, 0, 0, 1f);
    }
  }

  private final class TopicRow extends LinearLayout {
    final CustomEmojiTextView icon = new CustomEmojiTextView(getContext(), tdlib);
    final TextView title = label(17, Theme.textAccentColor());
    final TextView time = label(12, Theme.textDecentColor());
    final ImageView pin = statusIcon(R.drawable.deproko_baseline_pin_16, R.string.OgxForumPinned);
    final ImageView lock = statusIcon(R.drawable.baseline_lock_14, R.string.OgxForumClosed);
    final ImageView checks = statusIcon(R.drawable.deproko_baseline_check_single_24, 0);
    final TextView author = label(16, Theme.textAccentColor());
    final TopicThumbnail thumbnail = new TopicThumbnail();
    final TextView preview = label(16, Theme.textDecentColor());
    final TextView unread = badge();

    private ImageView statusIcon (int drawable, int description) {
      ImageView image = new ImageView(getContext());
      image.setImageResource(drawable);
      image.setScaleType(ImageView.ScaleType.CENTER);
      image.setColorFilter(Theme.textDecentColor());
      if (description != 0) image.setContentDescription(Lang.getString(description));
      return image;
    }

    TopicRow () {
      super(ForumTopicsPanel.this.getContext());
      icons.add(icon);
      icon.setGravity(Gravity.CENTER);
      icon.setTextSize(15);
      icon.setSingleLine();
      icon.setIncludeFontPadding(false);
      setOrientation(VERTICAL);
      setPadding(dp(14), dp(8), dp(12), 0);
      title.setTypeface(Typeface.DEFAULT_BOLD);
      LinearLayout top = new LinearLayout(getContext());
      top.setBaselineAligned(false);
      top.addView(icon, dp(23), -1);
      title.setPaddingRelative(dp(4), 0, dp(4), 0);
      top.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
      top.addView(checks, dp(26), -1);
      top.addView(pin, dp(20), -1);
      top.addView(lock, dp(18), -1);
      top.addView(time, -2, -1);
      addView(top, -1, dp(24));
      LinearLayout bottom = new LinearLayout(getContext());
      bottom.setBaselineAligned(false);
      bottom.setGravity(Gravity.CENTER_VERTICAL);
      bottom.addView(author, -2, -1);
      LinearLayout.LayoutParams thumbParams = new LinearLayout.LayoutParams(dp(18), dp(18));
      thumbParams.setMarginEnd(dp(4));
      bottom.addView(thumbnail, thumbParams);
      bottom.addView(preview, new LinearLayout.LayoutParams(0, -1, 1));
      bottom.addView(unread, -2, dp(20));
      addView(bottom, -1, dp(24));
      View line = new View(getContext());
      line.setBackgroundColor(Theme.separatorColor());
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
      lp.topMargin = dp(8);
      addView(line, lp);
    }

    @Override protected void onMeasure (int widthMeasureSpec, int heightMeasureSpec) {
      int max = MeasureSpec.getSize(widthMeasureSpec) / 2;
      if (author.getMaxWidth() != max) author.setMaxWidth(max);
      super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    void bind (TdApi.ForumTopic topic) {
      TdApi.Message last = topic.lastMessage;
      bindIcon(topic.info);
      title.setText(topic.info.name);
      pin.setVisibility(topic.isPinned ? VISIBLE : GONE);
      lock.setVisibility(topic.info.isClosed ? VISIBLE : GONE);
      boolean sent = last != null && last.isOutgoing && last.sendingState == null;
      checks.setVisibility(sent ? VISIBLE : GONE);
      if (sent) {
        boolean read = last.id <= topic.lastReadOutboxMessageId;
        checks.setImageResource(read ? R.drawable.deproko_baseline_check_double_24 : R.drawable.deproko_baseline_check_single_24);
        checks.setColorFilter(Theme.getColor(read ? ColorId.ticksRead : ColorId.ticks));
      }
      time.setText(last == null ? "" : Lang.timeOrDateShort(last.date, TimeUnit.SECONDS));
      unread.setVisibility(topic.unreadCount > 0 ? VISIBLE : GONE);
      unread.setText(String.valueOf(topic.unreadCount));
      if (last == null) {
        author.setText("");
        thumbnail.bind(null);
        preview.setText("");
      } else {
        ContentPreview content = ContentPreview.getChatListPreview(tdlib, last.chatId, last, true);
        String sender = content.hideAuthor ? null : last.isOutgoing ? Lang.getString(R.string.FromYou) : tdlib.senderName(last.senderId, true);
        author.setText(TextUtils.isEmpty(sender) ? "" : sender + ": ");
        MediaPreview media = Td.hasRestriction(last.restrictionInfo, Settings.instance().needRestrictContent()) ? null :
          MediaPreview.valueOf(tdlib, last, content, dp(18), dp(3), true);
        thumbnail.bind(media);
        preview.setTextColor(content.isTranslatable || (content.placeholderText != 0 && Td.isEmpty(content.formattedText)) ?
          Theme.textLinkColor() : Theme.textDecentColor());
        preview.setText(content.buildText(media != null));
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
