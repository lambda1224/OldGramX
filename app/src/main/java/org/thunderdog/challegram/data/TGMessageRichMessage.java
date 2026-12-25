/*
 * This file is part of OldGramX, licensed under GPLv3.
 */
package org.thunderdog.challegram.data;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;
import org.oldgramx.ogx.utils.RichMessageConverter;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.component.chat.MessageView;
import org.thunderdog.challegram.component.chat.MessagesManager;
import org.thunderdog.challegram.config.Config;
import org.thunderdog.challegram.loader.ComplexReceiver;
import org.thunderdog.challegram.loader.DoubleImageReceiver;
import org.thunderdog.challegram.loader.gif.GifReceiver;
import org.thunderdog.challegram.loader.ImageReceiver;
import org.thunderdog.challegram.loader.Receiver;
import org.thunderdog.challegram.mediaview.MediaViewThumbLocation;
import org.thunderdog.challegram.theme.ColorId;
import org.thunderdog.challegram.theme.Theme;
import org.thunderdog.challegram.tool.Fonts;
import org.thunderdog.challegram.tool.Paints;
import org.thunderdog.challegram.tool.Screen;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.unsorted.Settings;
import org.thunderdog.challegram.util.text.Text;
import org.thunderdog.challegram.util.text.TextColorSet;
import org.thunderdog.challegram.util.text.TextEntity;
import org.thunderdog.challegram.util.text.TextStyleProvider;
import org.thunderdog.challegram.util.text.TextWrapper;

import java.util.ArrayList;
import java.util.List;

import me.vkryl.core.ColorUtils;
import me.vkryl.core.StringUtils;

/**
 * Native block-based renderer for Telegram {@link TdApi.MessageRichMessage}:
 * renders embedded photos/videos/animations via {@link MediaWrapper}, scaled bold headings,
 * crisp horizontal dividers, full formatted text/quotes/code/lists/tables, and colored
 * interactive pill buttons ({@link TdApi.PageBlockButtonRow}) with custom emoji support.
 */
public class TGMessageRichMessage extends TGMessage {
  private static TextStyleProvider heading1StyleProvider;
  private static TextStyleProvider heading2StyleProvider;
  private static TextStyleProvider heading3StyleProvider;
  private static TextStyleProvider buttonTextStyleProvider;

  private static TextStyleProvider getHeadingStyleProvider (int level) {
    float fontSize = Settings.instance().getChatFontSize();
    if (level <= 1) {
      if (heading1StyleProvider == null) {
        heading1StyleProvider = new TextStyleProvider(Fonts.newRobotoStorage()).setTextSizeDiff(3f).setAllowSp(true);
      }
      heading1StyleProvider.setTextSize(fontSize);
      return heading1StyleProvider;
    } else if (level == 2) {
      if (heading2StyleProvider == null) {
        heading2StyleProvider = new TextStyleProvider(Fonts.newRobotoStorage()).setTextSizeDiff(2f).setAllowSp(true);
      }
      heading2StyleProvider.setTextSize(fontSize);
      return heading2StyleProvider;
    } else {
      if (heading3StyleProvider == null) {
        heading3StyleProvider = new TextStyleProvider(Fonts.newRobotoStorage()).setTextSizeDiff(1f).setAllowSp(true);
      }
      heading3StyleProvider.setTextSize(fontSize);
      return heading3StyleProvider;
    }
  }

  private static TextStyleProvider getButtonTextStyleProvider () {
    if (buttonTextStyleProvider == null) {
      buttonTextStyleProvider = new TextStyleProvider(Fonts.newRobotoStorage()).setTextSize(14f).setAllowSp(true);
    }
    return buttonTextStyleProvider;
  }

  private static final class RenderedButton {
    final TdApi.InlineButton button;
    final TextWrapper label;
    final int styleConstructor;
    final boolean isExternalUrl;
    final RectF bounds = new RectF();

    RenderedButton (TdApi.InlineButton button, TextWrapper label, int styleConstructor, boolean isExternalUrl) {
      this.button = button;
      this.label = label;
      this.styleConstructor = styleConstructor;
      this.isExternalUrl = isExternalUrl;
    }
  }

  private static final class RenderedBlock {
    final int type;
    @Nullable TextWrapper textWrapper;
    @Nullable MediaWrapper mediaWrapper;
    @Nullable TextWrapper captionWrapper;
    @Nullable String mediaUrl;
    int mediaReceiverKey = -1;
    boolean isGif;
    int mediaWidth;
    int mediaHeight;
    @Nullable List<RenderedButton> buttons;

    int topOffset;
    int width;
    int height;

    RenderedBlock (int type) {
      this.type = type;
    }
  }

  private final List<RenderedBlock> blocks = new ArrayList<>();
  private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF tempRect = new RectF();

  private TdApi.RichMessage currentRichMessage;
  private boolean fullLoadRequested;
  private int contentWidth;
  private int contentHeight;
  private int lastLineWidth = BOTTOM_LINE_EXPAND_HEIGHT;
  private @Nullable RenderedButton pressedButton;
  private float touchDownX, touchDownY;

  public TGMessageRichMessage (MessagesManager context, TdApi.Message msg, @NonNull TdApi.MessageRichMessage content) {
    super(context, msg);
    arrowPaint.setStyle(Paint.Style.STROKE);
    arrowPaint.setStrokeCap(Paint.Cap.ROUND);
    arrowPaint.setStrokeJoin(Paint.Join.ROUND);
    arrowPaint.setStrokeWidth(Screen.dp(1.5f));
    this.currentRichMessage = content.message;
    rebuildRenderedBlocks(content.message);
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
          rebuildRenderedBlocks(fullRichMessage);
          rebuildAndUpdateContent();
          invalidateContentReceiver();
          invalidateTextMediaReceiver();
        });
      }
    });
  }

  private void destroyRenderedBlocks () {
    for (RenderedBlock block : blocks) {
      if (block.textWrapper != null) {
        block.textWrapper.performDestroy();
      }
      if (block.captionWrapper != null) {
        block.captionWrapper.performDestroy();
      }
      if (block.mediaWrapper != null) {
        block.mediaWrapper.destroy();
      }
      if (block.buttons != null) {
        for (RenderedButton btn : block.buttons) {
          btn.label.performDestroy();
        }
      }
    }
    blocks.clear();
    pressedButton = null;
  }

  private void rebuildRenderedBlocks (@Nullable TdApi.RichMessage richMessage) {
    destroyRenderedBlocks();
    List<RichMessageConverter.RichBlock> parsed = RichMessageConverter.toVisualBlocks(richMessage);
    if (parsed.isEmpty()) {
      String placeholder = (richMessage != null && !richMessage.isFull) ? "…" : "";
      if (!placeholder.isEmpty()) {
        RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_TEXT);
        rb.textWrapper = createTextWrapper(new TdApi.FormattedText(placeholder, new TdApi.TextEntity[0]), getTextStyleProvider(), getTextColorSet());
        blocks.add(rb);
      }
      return;
    }

    int mediaKey = 0;
    for (RichMessageConverter.RichBlock item : parsed) {
      switch (item.type) {
        case RichMessageConverter.RichBlock.TYPE_HEADING: {
          if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_HEADING);
            rb.textWrapper = createTextWrapper(item.text, getHeadingStyleProvider(item.headingLevel), getTextColorSet());
            blocks.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_TEXT: {
          if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_TEXT);
            rb.textWrapper = createTextWrapper(item.text, getTextStyleProvider(), getTextColorSet());
            blocks.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_PHOTO: {
          if (item.photo != null) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_PHOTO);
            rb.mediaWrapper = new MediaWrapper(context(), tdlib, item.photo, msg.chatId, msg.id, this, false);
            rb.mediaWrapper.setRevealOnTap(item.hasSpoiler);
            rb.mediaWrapper.setViewProvider(currentViews);
            rb.mediaReceiverKey = mediaKey++;
            rb.isGif = false;
            rb.mediaUrl = item.url;
            if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
              rb.captionWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), getTextColorSet());
            }
            blocks.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_VIDEO: {
          if (item.video != null) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_VIDEO);
            rb.mediaWrapper = new MediaWrapper(context(), tdlib, item.video, null, msg.chatId, msg.id, this, false);
            rb.mediaWrapper.setRevealOnTap(item.hasSpoiler);
            rb.mediaWrapper.setViewProvider(currentViews);
            rb.mediaReceiverKey = mediaKey++;
            rb.isGif = false;
            if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
              rb.captionWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), getTextColorSet());
            }
            blocks.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_ANIMATION: {
          if (item.animation != null) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_ANIMATION);
            rb.mediaWrapper = new MediaWrapper(context(), tdlib, item.animation, msg.chatId, msg.id, this, false);
            rb.mediaWrapper.setRevealOnTap(item.hasSpoiler);
            rb.mediaWrapper.setViewProvider(currentViews);
            rb.mediaReceiverKey = mediaKey++;
            rb.isGif = true;
            if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
              rb.captionWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), getTextColorSet());
            }
            blocks.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_DIVIDER: {
          blocks.add(new RenderedBlock(RichMessageConverter.RichBlock.TYPE_DIVIDER));
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_BUTTON_ROW: {
          if (item.buttons != null && item.buttons.length > 0) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_BUTTON_ROW);
            rb.buttons = new ArrayList<>(item.buttons.length);
            for (TdApi.InlineButton btn : item.buttons) {
              if (btn == null) {
                continue;
              }
              int styleCtor = btn.style != null ? btn.style.getConstructor() : TdApi.ButtonStyleDefault.CONSTRUCTOR;
              boolean isUrl = btn.type != null && (
                btn.type.getConstructor() == TdApi.InlineKeyboardButtonTypeUrl.CONSTRUCTOR ||
                btn.type.getConstructor() == TdApi.InlineKeyboardButtonTypeLoginUrl.CONSTRUCTOR ||
                btn.type.getConstructor() == TdApi.InlineKeyboardButtonTypeWebApp.CONSTRUCTOR
              );
              TdApi.FormattedText btnText = RichMessageConverter.richTextToFormattedText(btn.text, true);
              TextWrapper label = createButtonTextWrapper(btnText, styleCtor);
              rb.buttons.add(new RenderedButton(btn, label, styleCtor, isUrl));
            }
            if (!rb.buttons.isEmpty()) {
              blocks.add(rb);
            }
          }
          break;
        }
      }
    }
  }

  private TextWrapper createTextWrapper (
    @NonNull TdApi.FormattedText text,
    @NonNull TextStyleProvider styleProvider,
    @NonNull TextColorSet colorSet
  ) {
    TextWrapper wrapper = new TextWrapper(text.text, styleProvider, colorSet)
      .setEntities(TextEntity.valueOf(tdlib, text, openParameters()), (w, updatedText, specificMedia) -> invalidateTextMediaReceiver(updatedText, specificMedia))
      .setClickCallback(clickCallback());
    wrapper.addTextFlags(Text.FLAG_BIG_EMOJI);
    wrapper.setTextFlagEnabled(Text.FLAG_WRAP_CODE_BLOCKS, true);
    if (useBubbles()) {
      wrapper.addTextFlags(Text.FLAG_ADJUST_TO_CURRENT_WIDTH);
    }
    if (Config.USE_NONSTRICT_TEXT_ALWAYS || !useBubbles()) {
      wrapper.addTextFlags(Text.FLAG_BOUNDS_NOT_STRICT);
    }
    wrapper.setViewProvider(currentViews);
    return wrapper;
  }

  private TextWrapper createButtonTextWrapper (@NonNull TdApi.FormattedText text, int styleCtor) {
    TextColorSet colorSet = () -> getButtonTextColor(styleCtor);
    TextWrapper wrapper = new TextWrapper(text.text, getButtonTextStyleProvider(), colorSet)
      .setEntities(TextEntity.valueOf(tdlib, text, openParameters()), (w, updatedText, specificMedia) -> invalidateTextMediaReceiver(updatedText, specificMedia));
    wrapper.setMaxLines(1);
    wrapper.setViewProvider(currentViews);
    return wrapper;
  }

  @ColorInt
  private static int getButtonTextColor (int styleCtor) {
    switch (styleCtor) {
      case TdApi.ButtonStylePrimary.CONSTRUCTOR:
        return Color.WHITE;
      case TdApi.ButtonStyleDanger.CONSTRUCTOR:
        return Theme.getColor(ColorId.textNegative);
      case TdApi.ButtonStyleSuccess.CONSTRUCTOR:
        return Theme.getColor(ColorId.textSecure);
      case TdApi.ButtonStyleLink.CONSTRUCTOR:
        return Theme.getColor(ColorId.textLink);
      case TdApi.ButtonStyleDefault.CONSTRUCTOR:
      default:
        return Theme.getColor(ColorId.text);
    }
  }

  @ColorInt
  private static int getButtonBgColor (int styleCtor, boolean pressed) {
    final int base;
    switch (styleCtor) {
      case TdApi.ButtonStylePrimary.CONSTRUCTOR:
        base = Theme.getColor(ColorId.fillingPositive);
        return pressed ? ColorUtils.compositeColor(base, 0x28000000) : base;
      case TdApi.ButtonStyleDanger.CONSTRUCTOR:
        base = Theme.getColor(ColorId.textNegative);
        return ColorUtils.alphaColor(pressed ? 0.32f : 0.20f, base);
      case TdApi.ButtonStyleSuccess.CONSTRUCTOR:
        base = Theme.getColor(ColorId.textSecure);
        return ColorUtils.alphaColor(pressed ? 0.32f : 0.20f, base);
      case TdApi.ButtonStyleLink.CONSTRUCTOR:
        return pressed ? ColorUtils.alphaColor(0.12f, Theme.getColor(ColorId.textLink)) : 0;
      case TdApi.ButtonStyleDefault.CONSTRUCTOR:
      default:
        base = Theme.getColor(ColorId.text);
        return ColorUtils.alphaColor(pressed ? 0.20f : 0.11f, base);
    }
  }

  @Override
  protected void buildContent (int maxWidth) {
    int y = 0;
    int maxUsedWidth = 0;
    int lastBlockType = -1;
    TextWrapper lastTextWrapper = null;

    final int buttonHeight = Screen.dp(40f);
    final int buttonGapH = Screen.dp(6f);
    final int buttonGapV = Screen.dp(6f);
    final int defaultBlockGap = Screen.dp(8f);
    final int headingTopGap = Screen.dp(10f);
    final int captionGap = Screen.dp(6f);
    final int dividerPadV = Screen.dp(10f);
    final int minMediaHeight = Screen.dp(80f);
    final int maxMediaHeight = Math.min(Screen.dp(320f), Math.max(maxWidth, Screen.dp(200f)));

    for (int i = 0; i < blocks.size(); i++) {
      RenderedBlock block = blocks.get(i);
      if (i > 0) {
        if (block.type == RichMessageConverter.RichBlock.TYPE_BUTTON_ROW && lastBlockType == RichMessageConverter.RichBlock.TYPE_BUTTON_ROW) {
          y += buttonGapV;
        } else if (block.type == RichMessageConverter.RichBlock.TYPE_DIVIDER || lastBlockType == RichMessageConverter.RichBlock.TYPE_DIVIDER) {
          y += Screen.dp(2f);
        } else if (block.type == RichMessageConverter.RichBlock.TYPE_HEADING) {
          y += headingTopGap;
        } else {
          y += defaultBlockGap;
        }
      }

      block.topOffset = y;
      switch (block.type) {
        case RichMessageConverter.RichBlock.TYPE_HEADING:
        case RichMessageConverter.RichBlock.TYPE_TEXT: {
          if (block.textWrapper != null) {
            block.textWrapper.prepare(maxWidth);
            block.width = block.textWrapper.getWidth();
            block.height = block.textWrapper.getHeight();
            lastTextWrapper = block.textWrapper;
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_PHOTO:
        case RichMessageConverter.RichBlock.TYPE_VIDEO:
        case RichMessageConverter.RichBlock.TYPE_ANIMATION: {
          int w = maxWidth;
          int h = Screen.dp(180f);
          if (block.mediaWrapper != null) {
            int cw = block.mediaWrapper.getContentWidth();
            int ch = block.mediaWrapper.getContentHeight();
            if (cw > 0 && ch > 0) {
              h = Math.round((float) w * ((float) ch / (float) cw));
            }
            h = Math.max(minMediaHeight, Math.min(maxMediaHeight, h));
            block.mediaWrapper.buildContent(w, h);
          }
          block.mediaWidth = w;
          block.mediaHeight = h;
          int totalH = h;
          if (block.captionWrapper != null) {
            block.captionWrapper.prepare(maxWidth);
            totalH += captionGap + block.captionWrapper.getHeight();
            lastTextWrapper = block.captionWrapper;
          } else {
            lastTextWrapper = null;
          }
          block.width = w;
          block.height = totalH;
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_DIVIDER: {
          block.width = maxWidth;
          block.height = dividerPadV * 2 + Math.max(1, Screen.dp(1f));
          lastTextWrapper = null;
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_BUTTON_ROW: {
          int count = block.buttons != null ? block.buttons.size() : 0;
          if (count > 0) {
            int availPerBtn = (maxWidth - buttonGapH * (count - 1)) / count;
            int labelPadH = Screen.dp(24f);
            for (RenderedButton btn : block.buttons) {
              int labelMaxW = Math.max(Screen.dp(24f), availPerBtn - labelPadH - (btn.isExternalUrl ? Screen.dp(14f) : 0));
              btn.label.prepare(labelMaxW);
            }
            block.width = maxWidth;
            block.height = buttonHeight;
          } else {
            block.width = 0;
            block.height = 0;
          }
          lastTextWrapper = null;
          break;
        }
      }

      maxUsedWidth = Math.max(maxUsedWidth, block.width);
      y += block.height;
      lastBlockType = block.type;
    }

    contentWidth = maxUsedWidth;
    contentHeight = y;
    if (lastTextWrapper != null && (lastBlockType == RichMessageConverter.RichBlock.TYPE_TEXT || lastBlockType == RichMessageConverter.RichBlock.TYPE_HEADING)) {
      lastLineWidth = lastTextWrapper.endsWithCodeBlock() || lastTextWrapper.endsWithExpandableQuote()
        ? BOTTOM_LINE_EXPAND_HEIGHT
        : lastTextWrapper.getLastLineWidth();
    } else {
      lastLineWidth = BOTTOM_LINE_EXPAND_HEIGHT;
    }
  }

  @Override
  public boolean needComplexReceiver () {
    return true;
  }

  @Override
  public void requestMediaContent (ComplexReceiver receiver, boolean invalidate, int invalidateArg) {
    int radius = Screen.dp(8f);
    long maxKey = 0;
    for (RenderedBlock block : blocks) {
      if (block.mediaWrapper == null || block.mediaReceiverKey < 0) {
        continue;
      }
      int key = block.mediaReceiverKey;
      maxKey = Math.max(maxKey, key + 1L);
      DoubleImageReceiver preview = receiver.getPreviewReceiver(key);
      preview.setRadius(radius);
      block.mediaWrapper.requestPreview(preview);
      if (block.isGif) {
        GifReceiver gif = receiver.getGifReceiver(key);
        gif.setRadius(radius);
        block.mediaWrapper.requestGif(gif);
      } else {
        ImageReceiver img = receiver.getImageReceiver(key);
        img.setRadius(radius);
        block.mediaWrapper.requestImage(img);
      }
    }
    receiver.clearReceiversWithHigherKey(maxKey);
  }

  @Override
  public void requestTextMedia (ComplexReceiver textMediaReceiver) {
    long startKey = 0;
    for (RenderedBlock block : blocks) {
      if (block.textWrapper != null && block.textWrapper.hasMedia()) {
        int count = Math.max(1, block.textWrapper.getMaxMediaCount());
        block.textWrapper.requestMedia(textMediaReceiver, startKey, count);
        startKey += count;
      }
      if (block.captionWrapper != null && block.captionWrapper.hasMedia()) {
        int count = Math.max(1, block.captionWrapper.getMaxMediaCount());
        block.captionWrapper.requestMedia(textMediaReceiver, startKey, count);
        startKey += count;
      }
      if (block.buttons != null) {
        for (RenderedButton btn : block.buttons) {
          if (btn.label.hasMedia()) {
            int count = Math.max(1, btn.label.getMaxMediaCount());
            btn.label.requestMedia(textMediaReceiver, startKey, count);
            startKey += count;
          }
        }
      }
    }
    textMediaReceiver.clearReceiversWithHigherKey(startKey);
  }

  @Override
  public void autoDownloadContent (TdApi.ChatType type) {
    for (RenderedBlock block : blocks) {
      if (block.mediaWrapper != null) {
        block.mediaWrapper.getFileProgress().downloadAutomatically(type);
      }
    }
  }

  @Override
  protected void drawContent (MessageView view, Canvas c, int startX, int startY, int maxWidth, ComplexReceiver complexReceiver) {
    ComplexReceiver textMediaReceiver = view.getTextMediaReceiver();
    final int endX = startX + maxWidth;
    final int codeBlockEnd = useBubbles() ? getActualRightContentEdge() - getBubbleContentPadding() : Text.NO_CODE_BLOCK_END;
    final int buttonHeight = Screen.dp(40f);
    final int buttonGapH = Screen.dp(6f);
    final float buttonRadius = Screen.dp(20f);
    final int captionGap = Screen.dp(6f);

    for (RenderedBlock block : blocks) {
      int blockY = startY + block.topOffset;
      switch (block.type) {
        case RichMessageConverter.RichBlock.TYPE_HEADING:
        case RichMessageConverter.RichBlock.TYPE_TEXT: {
          if (block.textWrapper != null) {
            block.textWrapper.setCodeBlockEnd(codeBlockEnd);
            block.textWrapper.draw(c, startX, endX, 0, blockY, null, 1f, textMediaReceiver);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_PHOTO:
        case RichMessageConverter.RichBlock.TYPE_VIDEO:
        case RichMessageConverter.RichBlock.TYPE_ANIMATION: {
          if (block.mediaWrapper != null && block.mediaReceiverKey >= 0) {
            DoubleImageReceiver preview = complexReceiver.getPreviewReceiver(block.mediaReceiverKey);
            Receiver target = block.isGif
              ? complexReceiver.getGifReceiver(block.mediaReceiverKey)
              : complexReceiver.getImageReceiver(block.mediaReceiverKey);
            block.mediaWrapper.draw(view, c, startX, blockY, preview, target, 1f);
          }
          if (block.captionWrapper != null) {
            block.captionWrapper.draw(c, startX, endX, 0, blockY + block.mediaHeight + captionGap, null, 1f, textMediaReceiver);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_DIVIDER: {
          int lineH = Math.max(1, Screen.dp(1f));
          int lineY = blockY + (block.height - lineH) / 2;
          int sepColor = ColorUtils.alphaColor(0.35f, Theme.getColor(ColorId.textLight));
          c.drawRect(startX, lineY, startX + maxWidth, lineY + lineH, Paints.fillingPaint(sepColor));
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_BUTTON_ROW: {
          if (block.buttons == null || block.buttons.isEmpty()) {
            break;
          }
          int count = block.buttons.size();
          float btnW = (float) (maxWidth - buttonGapH * (count - 1)) / count;
          for (int i = 0; i < count; i++) {
            RenderedButton btn = block.buttons.get(i);
            float left = startX + i * (btnW + buttonGapH);
            float right = left + btnW;
            float top = blockY;
            float bottom = blockY + buttonHeight;
            btn.bounds.set(left, top, right, bottom);

            boolean isPressed = (pressedButton == btn);
            int bgColor = getButtonBgColor(btn.styleConstructor, isPressed);
            if (bgColor != 0) {
              tempRect.set(left, top, right, bottom);
              c.drawRoundRect(tempRect, buttonRadius, buttonRadius, Paints.fillingPaint(bgColor));
            }

            int labelW = btn.label.getWidth();
            int labelH = btn.label.getHeight();
            int labelX = Math.round(left + (btnW - labelW) / 2f);
            int labelY = Math.round(top + (buttonHeight - labelH) / 2f);
            btn.label.draw(c, labelX, labelX + labelW, 0, labelY, null, 1f, textMediaReceiver);

            if (btn.isExternalUrl) {
              drawExternalArrow(c, right - Screen.dp(14f), top + Screen.dp(12f), getButtonTextColor(btn.styleConstructor));
            }
          }
          break;
        }
      }
    }
  }

  private void drawExternalArrow (Canvas c, float cx, float cy, @ColorInt int color) {
    float size = Screen.dp(6f);
    float left = cx - size / 2f;
    float right = cx + size / 2f;
    float top = cy - size / 2f;
    float bottom = cy + size / 2f;
    arrowPaint.setColor(ColorUtils.alphaColor(0.85f, color));
    c.drawLine(left, bottom, right, top, arrowPaint);
    c.drawLine(right - size * 0.65f, top, right, top, arrowPaint);
    c.drawLine(right, top, right, top + size * 0.65f, arrowPaint);
  }

  @Override
  protected int getContentWidth () {
    return contentWidth;
  }

  @Override
  protected int getContentHeight () {
    return contentHeight;
  }

  @Override
  protected int getBottomLineContentWidth () {
    return lastLineWidth;
  }

  @Override
  protected int getBubbleContentPadding () {
    return xBubblePadding + xBubblePaddingSmall;
  }

  @Override
  public MediaViewThumbLocation getMediaThumbLocation (long messageId, View view, int viewTop, int viewBottom, int top) {
    for (RenderedBlock block : blocks) {
      if (block.mediaWrapper != null) {
        MediaViewThumbLocation loc = block.mediaWrapper.getMediaThumbLocation(view, viewTop, viewBottom, top);
        if (loc != null) {
          return loc;
        }
      }
    }
    return null;
  }

  @Nullable
  private RenderedButton findButtonAt (float x, float y) {
    for (RenderedBlock block : blocks) {
      if (block.buttons == null) {
        continue;
      }
      for (RenderedButton btn : block.buttons) {
        if (btn.bounds.contains(x, y)) {
          return btn;
        }
      }
    }
    return null;
  }

  private void handleButtonClick (View view, @NonNull RenderedButton renderedButton) {
    TdApi.InlineKeyboardButtonType type = renderedButton.button.type;
    if (type == null) {
      return;
    }
    switch (type.getConstructor()) {
      case TdApi.InlineKeyboardButtonTypeUrl.CONSTRUCTOR: {
        String url = ((TdApi.InlineKeyboardButtonTypeUrl) type).url;
        if (!StringUtils.isEmpty(url)) {
          tdlib.ui().openUrl(controller(), url, openParameters());
        }
        break;
      }
      case TdApi.InlineKeyboardButtonTypeLoginUrl.CONSTRUCTOR: {
        String url = ((TdApi.InlineKeyboardButtonTypeLoginUrl) type).url;
        if (!StringUtils.isEmpty(url)) {
          tdlib.ui().openUrl(controller(), url, openParameters());
        }
        break;
      }
      case TdApi.InlineKeyboardButtonTypeWebApp.CONSTRUCTOR: {
        String url = ((TdApi.InlineKeyboardButtonTypeWebApp) type).url;
        if (!StringUtils.isEmpty(url)) {
          tdlib.ui().openUrl(controller(), url, openParameters());
        }
        break;
      }
      case TdApi.InlineKeyboardButtonTypeCopyText.CONSTRUCTOR: {
        String text = ((TdApi.InlineKeyboardButtonTypeCopyText) type).text;
        if (!StringUtils.isEmpty(text)) {
          UI.copyText(text, R.string.CopiedText);
        }
        break;
      }
      case TdApi.InlineKeyboardButtonTypeUser.CONSTRUCTOR: {
        long userId = ((TdApi.InlineKeyboardButtonTypeUser) type).userId;
        if (userId != 0) {
          tdlib.ui().openPrivateProfile(controller(), userId, openParameters());
        }
        break;
      }
      case TdApi.InlineKeyboardButtonTypeCallback.CONSTRUCTOR: {
        byte[] data = ((TdApi.InlineKeyboardButtonTypeCallback) type).data;
        tdlib.send(new TdApi.GetCallbackQueryAnswer(msg.chatId, msg.id, new TdApi.CallbackQueryPayloadData(data)), (answer, error) -> {
          if (answer != null && !StringUtils.isEmpty(answer.text)) {
            UI.showToast(answer.text, android.widget.Toast.LENGTH_SHORT);
          } else if (answer != null && !StringUtils.isEmpty(answer.url)) {
            tdlib.ui().post(() -> tdlib.ui().openUrl(controller(), answer.url, openParameters()));
          }
        });
        break;
      }
      default:
        break;
    }
  }

  @Override
  public boolean onTouchEvent (MessageView view, MotionEvent e) {
    if (super.onTouchEvent(view, e)) {
      return true;
    }
    float x = e.getX();
    float y = e.getY();
    switch (e.getAction()) {
      case MotionEvent.ACTION_DOWN: {
        RenderedButton btn = findButtonAt(x, y);
        if (btn != null) {
          pressedButton = btn;
          touchDownX = x;
          touchDownY = y;
          view.invalidate();
          return true;
        }
        break;
      }
      case MotionEvent.ACTION_MOVE: {
        if (pressedButton != null) {
          if (!pressedButton.bounds.contains(x, y) || Math.hypot(x - touchDownX, y - touchDownY) > Screen.getTouchSlop()) {
            pressedButton = null;
            view.invalidate();
          }
          return true;
        }
        break;
      }
      case MotionEvent.ACTION_UP: {
        if (pressedButton != null) {
          RenderedButton clicked = pressedButton;
          pressedButton = null;
          view.invalidate();
          if (clicked.bounds.contains(x, y)) {
            handleButtonClick(view, clicked);
          }
          return true;
        }
        break;
      }
      case MotionEvent.ACTION_CANCEL: {
        if (pressedButton != null) {
          pressedButton = null;
          view.invalidate();
          return true;
        }
        break;
      }
    }

    for (RenderedBlock block : blocks) {
      if (block.mediaWrapper != null && block.mediaWrapper.onTouchEvent(view, e)) {
        return true;
      }
      if (block.textWrapper != null && block.textWrapper.onTouchEvent(view, e)) {
        return true;
      }
      if (block.captionWrapper != null && block.captionWrapper.onTouchEvent(view, e)) {
        return true;
      }
    }
    return false;
  }

  @Override
  public boolean performLongPress (View view, float x, float y) {
    RenderedButton btn = pressedButton != null ? pressedButton : findButtonAt(x, y);
    if (btn != null) {
      pressedButton = null;
      view.invalidate();
      if (btn.button.type != null) {
        String url = null;
        switch (btn.button.type.getConstructor()) {
          case TdApi.InlineKeyboardButtonTypeUrl.CONSTRUCTOR:
            url = ((TdApi.InlineKeyboardButtonTypeUrl) btn.button.type).url;
            break;
          case TdApi.InlineKeyboardButtonTypeLoginUrl.CONSTRUCTOR:
            url = ((TdApi.InlineKeyboardButtonTypeLoginUrl) btn.button.type).url;
            break;
          case TdApi.InlineKeyboardButtonTypeWebApp.CONSTRUCTOR:
            url = ((TdApi.InlineKeyboardButtonTypeWebApp) btn.button.type).url;
            break;
        }
        if (!StringUtils.isEmpty(url)) {
          controller().showCopyUrlOptions(url, openParameters(), null);
          return true;
        }
      }
    }
    boolean res = super.performLongPress(view, x, y);
    for (RenderedBlock block : blocks) {
      if (block.mediaWrapper != null && block.mediaWrapper.performLongPress(view)) {
        return true;
      }
      if (block.textWrapper != null && block.textWrapper.performLongPress(view)) {
        return true;
      }
      if (block.captionWrapper != null && block.captionWrapper.performLongPress(view)) {
        return true;
      }
    }
    return res;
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
      rebuildRenderedBlocks(newRich);
      rebuildAndUpdateContent();
      invalidateContentReceiver();
      invalidateTextMediaReceiver();
      maybeLoadFullRichMessage();
      return true;
    }
    return super.updateMessageContent(message, newContent, isBottomMessage);
  }

  @Nullable
  @Override
  public TdApi.FormattedText getTextToTranslateImpl () {
    return RichMessageConverter.toFormattedText(currentRichMessage);
  }

  @Override
  protected void onMessageContainerDestroyed () {
    destroyRenderedBlocks();
  }
}
