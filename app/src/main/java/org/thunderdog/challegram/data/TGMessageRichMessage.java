/*
 * This file is part of OldGramX, licensed under GPLv3.
 */
package org.thunderdog.challegram.data;

import androidx.annotation.NonNull;

import org.drinkless.tdlib.TdApi;
import org.oldgramx.ogx.utils.RichMessageConverter;
import org.thunderdog.challegram.component.chat.MessagesManager;

/**
 * Renders Telegram {@link TdApi.MessageRichMessage} (Markdown / structured rich messages)
 * natively inline using {@link RichMessageConverter} and fetches full content via
 * {@link TdApi.GetFullRichMessage} when truncated.
 */
public class TGMessageRichMessage extends TGMessageText {
  private TdApi.RichMessage currentRichMessage;
  private boolean fullLoadRequested;

  private static TdApi.FormattedText toDisplayText (TdApi.RichMessage richMessage) {
    TdApi.FormattedText formatted = RichMessageConverter.toFormattedText(richMessage);
    if ((formatted.text == null || formatted.text.isEmpty()) && richMessage != null && !richMessage.isFull) {
      return new TdApi.FormattedText("…", new TdApi.TextEntity[0]);
    }
    return formatted;
  }

  public TGMessageRichMessage (MessagesManager context, TdApi.Message msg, @NonNull TdApi.MessageRichMessage content) {
    super(context, msg, toDisplayText(content.message));
    this.currentRichMessage = content.message;
    maybeLoadFullRichMessage();
  }

  private void maybeLoadFullRichMessage () {
    if (fullLoadRequested || currentRichMessage == null || currentRichMessage.isFull || msg.id == 0) {
      return;
    }
    fullLoadRequested = true;
    final long chatId = msg.chatId;
    final long messageId = msg.id;
    tdlib.send(new TdApi.GetFullRichMessage(chatId, messageId), (fullRichMessage, error) -> {
      if (fullRichMessage != null && !isDestroyed()) {
        tdlib.ui().post(() -> {
          if (isDestroyed() || msg.id != messageId) {
            return;
          }
          currentRichMessage = fullRichMessage;
          if (msg.content != null && msg.content.getConstructor() == TdApi.MessageRichMessage.CONSTRUCTOR) {
            ((TdApi.MessageRichMessage) msg.content).message = fullRichMessage;
          }
          TdApi.FormattedText converted = RichMessageConverter.toFormattedText(fullRichMessage);
          if (setText(converted, false)) {
            rebuildAndUpdateContent();
          }
        });
      }
    });
  }

  @Override
  protected boolean isSupportedMessageContent (TdApi.Message message, TdApi.MessageContent messageContent) {
    if (messageContent.getConstructor() == TdApi.MessageRichMessage.CONSTRUCTOR) {
      return true;
    }
    return super.isSupportedMessageContent(message, messageContent);
  }

  @Override
  protected boolean onMessageContentChanged (TdApi.Message message, TdApi.MessageContent oldContent, TdApi.MessageContent newContent, boolean isBottomMessage) {
    if (newContent.getConstructor() == TdApi.MessageRichMessage.CONSTRUCTOR) {
      updateMessageContent(message, newContent, isBottomMessage);
      return true;
    }
    return super.onMessageContentChanged(message, oldContent, newContent, isBottomMessage);
  }

  @Override
  protected boolean updateMessageContent (TdApi.Message message, TdApi.MessageContent newContent, boolean isBottomMessage) {
    if (newContent.getConstructor() == TdApi.MessageRichMessage.CONSTRUCTOR) {
      this.msg.content = newContent;
      TdApi.RichMessage newRich = ((TdApi.MessageRichMessage) newContent).message;
      this.currentRichMessage = newRich;
      this.fullLoadRequested = newRich != null && newRich.isFull;
      TdApi.FormattedText converted = toDisplayText(newRich);
      if (setText(converted, false)) {
        rebuildAndUpdateContent();
      }
      maybeLoadFullRichMessage();
      return true;
    }
    return super.updateMessageContent(message, newContent, isBottomMessage);
  }
}
