package org.oldgramx.ogx.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.telegram.Tdlib;
import org.thunderdog.challegram.tool.UI;

import me.vkryl.core.StringUtils;
import me.vkryl.core.lambda.RunnableData;

public class ChatUtils {
  private static final long SCRAPER_BOT_ID = 7424190611L;

  public record AuthorInfo(long id, @Nullable String name, @Nullable String username) {
    public @NonNull String displayText () {
      if (name == null) return String.valueOf(id);
      if (username != null) {
        return String.join("\n", String.valueOf(id), name, '@' + username);
      }
      return String.join("\n", String.valueOf(id), name);
    }
  }

  @Nullable
  public static AuthorInfo resolveUserLocal (@NonNull Tdlib tdlib, long userId) {
    TdApi.MessageSender sender = tdlib.sender(userId);
    // region @MadeByLLM("gpt-6.3-astra", id = "author-cache")
    if (sender instanceof TdApi.MessageSenderUser user && tdlib.cache().user(user.userId) == null) return null;
    if (sender instanceof TdApi.MessageSenderChat chat && tdlib.chat(chat.chatId) == null) return null;
    // endregion
    String username = tdlib.senderUsername(sender);
    return new AuthorInfo(userId, tdlib.senderName(sender), StringUtils.isEmptyOrBlank(username) ? null : username);
  }

  public static void processAuthorRequest (@NonNull Tdlib tdlib, long authorId, @NonNull RunnableData<AuthorInfo> after) {
    // region @MadeByLLM("gpt-6.3-astra", id = "author-query-results")
    Runnable unavailable = () -> UI.post(() -> after.runWithData(new AuthorInfo(authorId, null, null)));
    Runnable request = () ->
      tdlib.client().send(new TdApi.GetInlineQueryResults(SCRAPER_BOT_ID, tdlib.selfChatId(), null, String.valueOf(authorId), null), object -> {
        if (!(object instanceof TdApi.InlineQueryResults results) || results.results.length == 0 ||
            !(results.results[0] instanceof TdApi.InlineQueryResultArticle article)) {
          unavailable.run();
          return;
        }
        TdApi.MessageSendOptions preview = new TdApi.MessageSendOptions();
        preview.onlyPreview = true;
        tdlib.client().send(new TdApi.SendInlineQueryResultMessage(tdlib.selfChatId(), null, null, preview, results.inlineQueryId, article.id, false), result -> {
          if (result instanceof TdApi.Message message && message.content instanceof TdApi.MessageText text) {
            AuthorInfo parsed = parseAuthorResponse(text.text.text);
            if (parsed != null && parsed.id() == authorId) {
              UI.post(() -> after.runWithData(parsed));
              return;
            }
          }
          unavailable.run();
        });
      });
    // endregion
    if (tdlib.cache().user(SCRAPER_BOT_ID) == null) {
      tdlib.client().send(new TdApi.SearchPublicChat("tgdb_search_bot"), result -> {
        if (result instanceof TdApi.Chat chat && chat.type instanceof TdApi.ChatTypePrivate type && type.userId == SCRAPER_BOT_ID) {
          request.run();
        } else {
          unavailable.run();
        }
      });
    } else {
      request.run();
    }
  }

  private static AuthorInfo parseAuthorResponse (@NonNull String text) {
    long id = 0;
    String name = null;
    String username = null;
    for (String line : text.split("\n")) {
      if (line.startsWith("\uD83C\uDD94")) {
        // region @MadeByLLM("gpt-6.3-astra", id = "author-query-results")
        try {
          id = Long.parseLong(line.replaceAll("^.+?: ?", "").trim());
        } catch (NumberFormatException ignored) {
          return null;
        }
        // endregion
      } else if (line.startsWith("\uD83C\uDFF7")) {
        name = line.replaceAll("^.+?: ?", "");
      } else if (line.startsWith("\uD83D\uDCE7")) {
        username = line.replaceAll("^.+?: @?", "");
      }
    }
    if (id == 0) return null;
    return new AuthorInfo(id, name, username);
  }

  public static long extractAuthorId (long setId) {
    long authorId = setId >> 32;

    if (((setId >> 16) & 0xff) == 0x3f) {
      authorId |= 0x800000000L;
    }
    if (((setId >> 24) & 0xff) != 0) {
      authorId += 0x100000000L;
    }
    return authorId;
  }

  public static String getDCName (int dc) {
    return switch (dc) {
      case 1, 3 -> "Miami FL, USA";
      case 2, 4 -> "Amsterdam, NL";
      case 5 -> "Singapore, SG";
      default -> null;
    };
  }
}
