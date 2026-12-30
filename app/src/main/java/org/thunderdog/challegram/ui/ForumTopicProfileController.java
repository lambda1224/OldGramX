package org.thunderdog.challegram.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.BackHeaderButton;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.navigation.ViewPagerController;
import org.thunderdog.challegram.support.RippleSupport;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.theme.Theme;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.widget.ForumIconView;
import org.thunderdog.challegram.widget.ViewPager;

import me.vkryl.android.widget.FrameLayoutFix;
import static org.thunderdog.challegram.tool.Screen.dp;

final class ForumTopicProfileController extends ViewPagerController<Void> implements // @MadeByLLM("gpt-6.3-astra", id = "live-forum-profile")
    org.thunderdog.challegram.telegram.ForumTopicInfoListener, org.thunderdog.challegram.telegram.TdlibCache.ChatMemberStatusChangeListener {
  private final TdApi.Chat chat;
  private final TdApi.ForumTopic topic;
  private final TdApi.MessageTopicForum topicId;
  private final TdApi.SearchMessagesFilter[] filters = ProfileController.getFiltersOrder();
  private final TextView[] tabs = new TextView[filters.length];
  private final SharedBaseController<?>[] pages = new SharedBaseController<?>[filters.length];
  private ForumIconView icon;
  private TextView title, mute, link, search;
  private HorizontalScrollView strip;
  private LinearLayout details;
  private boolean changingMute;

  ForumTopicProfileController (Context context, Tdlib tdlib, TdApi.Chat chat, TdApi.ForumTopic topic) {
    super(context, tdlib);
    this.chat = chat;
    this.topic = topic;
    topicId = new TdApi.MessageTopicForum(topic.info.forumTopicId);
  }

  @Override public int getId () { return R.id.controller_forumTopicProfile; }
  @Override public CharSequence getName () { return Lang.getString(R.string.OgxForumProfile); }
  @Override protected int getBackButton () { return BackHeaderButton.TYPE_BACK; }
  @Override public boolean supportsBottomInset () { return true; }
  @Override protected int getPagerItemCount () { return filters.length; }
  @Override protected CharSequence[] getPagerSections () { return null; }
  @Override protected boolean overridePagerParent () { return true; }

  @Override protected ViewController<?> onCreatePagerItemForPosition (Context context, int position) {
    SharedBaseController<?> page = pages[position];
    page.setArguments(new SharedBaseController.Args(chat.id, topicId));
    page.setPrepared();
    return page;
  }

  private TextView text (int size, int color, CharSequence label, View.OnClickListener action) {
    TextView view = new TextView(context);
    view.setGravity(Gravity.CENTER);
    view.setTextSize(size);
    view.setTextColor(color);
    view.setText(label);
    view.setPadding(dp(10), dp(4), dp(10), dp(4));
    if (action != null) {
      view.setOnClickListener(action);
      view.setMinHeight(dp(40));
      RippleSupport.setTransparentSelector(view);
    }
    return view;
  }

  @Override protected void onCreateView (Context context, FrameLayoutFix content, ViewPager pager) {
    LinearLayout root = new LinearLayout(context);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(Theme.fillingColor());
    content.addView(root, -1, -1);
    details = new LinearLayout(context);
    details.setOrientation(LinearLayout.VERTICAL);
    details.setGravity(Gravity.CENTER_HORIZONTAL);
    details.setPadding(dp(12), dp(10), dp(12), dp(8));
    ScrollView scroll = new ScrollView(context) {
      @Override protected void onMeasure (int w, int h) {
        int max = MeasureSpec.getSize(h);
        super.onMeasure(w, MeasureSpec.makeMeasureSpec((int) (max * .55f), MeasureSpec.AT_MOST));
      }
    };
    scroll.addView(details, -1, -2);
    root.addView(scroll, -1, -2);
    icon = new ForumIconView(context, tdlib, 84);
    icon.bind(topic.info);
    details.addView(icon, dp(84), dp(84));
    title = text(21, Theme.textAccentColor(), topic.info.name, null);
    title.setTypeface(Typeface.DEFAULT_BOLD);
    title.setMaxLines(2);
    title.setEllipsize(TextUtils.TruncateAt.END);
    details.addView(title, -1, -2);
    details.addView(text(15, Theme.textLinkColor(), chat.title + " ›", v ->
      tdlib.ui().openChatProfile(this, chat.id, null, null)), -1, -2);

    LinearLayout actions = new LinearLayout(context);
    details.addView(actions, -1, -2);
    actions.addView(text(15, Theme.textLinkColor(), Lang.getString(R.string.OpenChat), v -> navigateBack()), new LinearLayout.LayoutParams(0, -2, 1));
    mute = text(15, Theme.textLinkColor(), null, v -> toggleMute());
    actions.addView(mute, new LinearLayout.LayoutParams(0, -2, 1));
    updateMute();
    // region @MadeByLLM("gpt-6.3-astra", id = "live-forum-profile")
    more = new ImageView(context);
    more.setImageResource(R.drawable.baseline_more_vert_24);
    more.setScaleType(ImageView.ScaleType.CENTER);
    more.setColorFilter(Theme.textAccentColor());
    RippleSupport.setTransparentSelector(more, 24f, this);
    more.setOnClickListener(v -> manage());
    more.setContentDescription(Lang.getString(R.string.MoreChatOptions));
    actions.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
    tdlib.listeners().subscribeToForumTopicUpdates(chat.id, topicId.forumTopicId, this);
    tdlib.cache().addChatMemberStatusListener(chat.id, this);
    updateActions();
    // endregion
    link = text(16, Theme.textLinkColor(), null, null);
    link.setVisibility(View.GONE);
    details.addView(link, -1, -2);
    tdlib.send(new TdApi.GetForumTopicLink(chat.id, topicId.forumTopicId), (result, error) -> runOnUiThreadOptional(() -> {
      if (result == null) return;
      link.setText(result.link);
      link.setOnClickListener(v -> UI.copyText(result.link, R.string.CopiedLink));
      RippleSupport.setTransparentSelector(link);
      link.setMinHeight(dp(40));
      link.setVisibility(View.VISIBLE);
      if (!result.isPublic) details.addView(text(13, Theme.textDecentColor(), Lang.getString(R.string.OgxForumPrivateLink), null), -1, -2);
    }));

    LinearLayout row = new LinearLayout(context);
    row.setBackgroundColor(Theme.backgroundColor());
    root.addView(row, -1, dp(46));
    strip = new HorizontalScrollView(context);
    strip.setHorizontalScrollBarEnabled(false);
    row.addView(strip, new LinearLayout.LayoutParams(0, -1, 1));
    LinearLayout names = new LinearLayout(context);
    strip.addView(names, -2, -1);
    for (int i = 0; i < tabs.length; i++) {
      int position = i;
      SharedBaseController<?> page = pages[i] = SharedBaseController.valueOf(context, tdlib, filters[i]);
      tabs[i] = text(14, Theme.textDecentColor(), page.getName(), v -> onPagerItemClick(position));
      tabs[i].setSingleLine();
      names.addView(tabs[i], -2, -1);
    }
    search = text(14, Theme.textLinkColor(), Lang.getString(R.string.Search), v -> searchMedia());
    row.addView(search, -2, -1);
    root.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
    selectTab(0);
  }

  @Override public void onPageSelected (int position, int actualPosition) {
    if (strip != null) selectTab(position);
  }

  private void selectTab (int position) {
    for (int i = 0; i < tabs.length; i++) {
      tabs[i].setTextColor(i == position ? Theme.textLinkColor() : Theme.textDecentColor());
      tabs[i].setSelected(i == position);
    }
    strip.post(() -> strip.smoothScrollTo(tabs[position].getLeft() - (strip.getWidth() - tabs[position].getWidth()) / 2, 0));
  }

  private void searchMedia () {
    if (getCachedControllerForPosition(getCurrentPagerItemPosition()) instanceof SharedBaseController<?> page) {
      openInputAlert(page.getName(), Lang.getString(R.string.Search), R.string.Search, R.string.Cancel, page.getCurrentQuery(), (input, value) -> {
        page.search(value.trim());
        return true;
      }, true);
    }
  }

  private boolean muted () {
    return topic.notificationSettings.useDefaultMuteFor ? tdlib.chatNeedsMuteIcon(chat) : topic.notificationSettings.muteFor > 0;
  }

  private void updateMute () {
    mute.setText(Lang.getString(muted() ? R.string.Unmute : R.string.Mute));
  }

  private void toggleMute () {
    if (changingMute) return;
    changingMute = true;
    TdApi.ChatNotificationSettings s = topic.notificationSettings;
    TdApi.ChatNotificationSettings next = new TdApi.ChatNotificationSettings(false, muted() ? 0 : Integer.MAX_VALUE,
      s.useDefaultSound, s.soundId, s.useDefaultShowPreview, s.showPreview, s.useDefaultMuteStories, s.muteStories,
      s.useDefaultStorySound, s.storySoundId, s.useDefaultShowStoryPoster, s.showStoryPoster,
      s.useDefaultDisablePinnedMessageNotifications, s.disablePinnedMessageNotifications,
      s.useDefaultDisableMentionNotifications, s.disableMentionNotifications);
    tdlib.send(new TdApi.SetForumTopicNotificationSettings(chat.id, topicId.forumTopicId, next), (ok, error) -> runOnUiThreadOptional(() -> {
      changingMute = false;
      if (error != null) UI.showError(error);
      else {
        topic.notificationSettings = next;
        updateMute();
      }
    }));
  }

  // region @MadeByLLM("gpt-6.3-astra", id = "live-forum-profile")
  private ImageView more;

  private void updateActions () {
    TdApi.ChatMemberStatus status = tdlib.chatStatus(chat.id);
    boolean canManage = topic.info.isOutgoing || status instanceof TdApi.ChatMemberStatusCreator ||
      (status instanceof TdApi.ChatMemberStatusAdministrator admin && admin.rights.canManageTopics);
    more.setVisibility(canManage ? View.VISIBLE : View.GONE);
  }

  @Override public void onChatMemberStatusChange (long chatId, TdApi.ChatMember member) {
    runOnUiThreadOptional(this::updateActions);
  }

  @Override public void onForumTopicInfoChanged (TdApi.ForumTopicInfo info) {
    runOnUiThreadOptional(() -> {
      topic.info = info;
      title.setText(info.name);
      icon.bind(info);
      updateActions();
    });
  }

  @Override public void onForumTopicUpdated (long chatId, long id, boolean pinned, long inbox, long outbox, TdApi.ChatNotificationSettings settings) {
    runOnUiThreadOptional(() -> {
      topic.notificationSettings = settings;
      updateMute();
    });
  }

  // endregion
  private void manage () {
    int toggle = topic.info.isClosed ? R.string.OgxForumReopen : R.string.OgxForumClose;
    showOptions(topic.info.name, new int[]{R.string.OgxForumRename, toggle},
      new String[]{Lang.getString(R.string.OgxForumRename), Lang.getString(toggle)}, (view, id) -> {
        if (id == R.string.OgxForumRename) rename();
        else if (id == toggle) {
          // region @MadeByLLM("gpt-6.3-astra", id = "live-forum-profile")
          boolean close = toggle == R.string.OgxForumClose;
          if (topic.info.isClosed == close) return true;
          // endregion
          tdlib.send(new TdApi.ToggleForumTopicIsClosed(chat.id, topicId.forumTopicId, close), (ok, error) -> runOnUiThreadOptional(() -> {
            if (error != null) UI.showError(error);
            else topic.info.isClosed = close;
          }));
        }
        return true;
      });
  }

  private void rename () {
    ForumTopicEditor.show(this, topic.info, (name, emojiId) -> {
        long previous = topic.info.icon != null ? topic.info.icon.customEmojiId : 0;
        boolean changeIcon = !topic.info.isGeneral && previous != emojiId;
        if (changeIcon || !name.equals(topic.info.name)) {
          tdlib.send(new TdApi.EditForumTopic(chat.id, topicId.forumTopicId, name, changeIcon, emojiId), (ok, error) -> runOnUiThreadOptional(() -> {
            if (error != null) UI.showError(error);
            else {
              topic.info.name = name;
              if (changeIcon) topic.info.icon = new TdApi.ForumTopicIcon(topic.info.icon != null ? topic.info.icon.color : 0x6FB9F0, emojiId);
              title.setText(name);
              icon.bind(topic.info);
            }
          }));
        }
      });
  }

  @Override public void destroy () {
    // region @MadeByLLM("gpt-6.3-astra", id = "live-forum-profile")
    tdlib.listeners().unsubscribeFromForumTopicUpdates(chat.id, topicId.forumTopicId, this);
    tdlib.cache().removeChatMemberStatusListener(chat.id, this);
    // endregion
    if (icon != null) icon.performDestroy();
    for (SharedBaseController<?> page : pages) {
      if (page != null && !page.isPrepared()) page.destroy();
    }
    super.destroy();
  }
}
