package org.thunderdog.challegram.telegram;

import org.drinkless.tdlib.TdApi;

public interface ForumTopicInfoListener {
  // region @MadeByLLM("gpt-6.3-astra", id = "forum-draft-updates")
  default void onForumDraftUpdated (long chatId, int topicId, TdApi.DraftMessage draft) { }
  // endregion
  default void onForumTopicInfoChanged (TdApi.ForumTopicInfo info) { }
  default void onForumTopicUpdated (long chatId, long messageThreadId, boolean isPinned, long lastReadInboxMessageId, long lastReadOutboxMessageId, TdApi.ChatNotificationSettings notificationSettings) { }
}
