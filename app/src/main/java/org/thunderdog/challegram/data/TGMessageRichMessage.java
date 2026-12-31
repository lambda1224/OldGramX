/*
 * This file is part of OldGramX, licensed under GPLv3.
 */
package org.thunderdog.challegram.data;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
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
import org.thunderdog.challegram.loader.ImageFile;
import org.thunderdog.challegram.loader.ImageFileRemote;
import org.thunderdog.challegram.loader.ImageReceiver;
import org.thunderdog.challegram.loader.Receiver;
import org.thunderdog.challegram.loader.gif.GifReceiver;
import org.thunderdog.challegram.mediaview.MediaViewThumbLocation;
import org.thunderdog.challegram.theme.ColorId;
import org.thunderdog.challegram.theme.Theme;
import org.thunderdog.challegram.tool.Fonts;
import org.thunderdog.challegram.tool.Intents;
import org.thunderdog.challegram.tool.Paints;
import org.thunderdog.challegram.tool.Screen;
import org.thunderdog.challegram.tool.UI;
import org.thunderdog.challegram.ui.MapController;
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
 * renders collages/mosaics, photos/videos/animations, 6-level bold headings, native checklists,
 * interactive collapsible details, centered pull quotes, bordered tables, map previews,
 * centered serif math formulas, dividers, colored full-width & inline pill buttons, and footers.
 */
public class TGMessageRichMessage extends TGMessage {
  private static final float[] HEADING_DIFFS = new float[] {5.5f, 4f, 2.5f, 1.5f, 0.5f, 0f};
  private static final TextStyleProvider[] headingStyleProviders = new TextStyleProvider[6];
  private static TextStyleProvider buttonTextStyleProvider;
  private static TextStyleProvider compactButtonTextStyleProvider;
  private static TextStyleProvider mathStyleProvider;
  private static TextStyleProvider tableTextStyleProvider;

  private static TextStyleProvider getHeadingStyleProvider (int level) {
    int idx = Math.max(0, Math.min(HEADING_DIFFS.length - 1, level - 1));
    float fontSize = Settings.instance().getChatFontSize();
    if (headingStyleProviders[idx] == null) {
      headingStyleProviders[idx] = new TextStyleProvider(Fonts.newRobotoStorage())
        .setTextSizeDiff(HEADING_DIFFS[idx])
        .setAllowSp(true);
    }
    headingStyleProviders[idx].setTextSize(fontSize);
    return headingStyleProviders[idx];
  }

  private static TextStyleProvider getButtonTextStyleProvider () {
    if (buttonTextStyleProvider == null) {
      buttonTextStyleProvider = new TextStyleProvider(Fonts.newRobotoStorage()).setTextSize(14f).setAllowSp(true);
    }
    return buttonTextStyleProvider;
  }

  private static TextStyleProvider getCompactButtonTextStyleProvider () {
    if (compactButtonTextStyleProvider == null) {
      compactButtonTextStyleProvider = new TextStyleProvider(Fonts.newRobotoStorage()).setTextSize(13f).setAllowSp(true);
    }
    return compactButtonTextStyleProvider;
  }

  private static TextStyleProvider getMathStyleProvider () {
    float fontSize = Settings.instance().getChatFontSize();
    if (mathStyleProvider == null) {
      Fonts.TextPaintStorage serifItalic = new Fonts.TextPaintStorage(
        Typeface.create(Typeface.SERIF, Typeface.ITALIC),
        Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG
      );
      mathStyleProvider = new TextStyleProvider(serifItalic).setTextSizeDiff(4f).setAllowSp(true);
    }
    mathStyleProvider.setTextSize(fontSize);
    return mathStyleProvider;
  }

  private static TextStyleProvider getTableTextStyleProvider () {
    float fontSize = Math.max(12f, Settings.instance().getChatFontSize() - 2f);
    if (tableTextStyleProvider == null) {
      tableTextStyleProvider = new TextStyleProvider(Fonts.newRobotoStorage()).setAllowSp(true);
    }
    tableTextStyleProvider.setTextSize(fontSize);
    return tableTextStyleProvider;
  }

  private static final TextColorSet CAPTION_COLOR_SET = () -> Theme.getColor(ColorId.textLight);
  private static final TextColorSet ACCENT_COLOR_SET = () -> Theme.getColor(ColorId.textLink);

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

  private static final class RenderedCollageTile {
    final MediaWrapper mediaWrapper;
    final int mediaReceiverKey;
    final boolean isGif;
    int leftOffset;
    int topOffset;
    int width;
    int height;

    RenderedCollageTile (MediaWrapper mediaWrapper, int mediaReceiverKey, boolean isGif) {
      this.mediaWrapper = mediaWrapper;
      this.mediaReceiverKey = mediaReceiverKey;
      this.isGif = isGif;
    }
  }

  private static final class RenderedChecklistItem {
    final boolean isChecked;
    final TextWrapper textWrapper;
    int topOffset;
    int height;

    RenderedChecklistItem (boolean isChecked, TextWrapper textWrapper) {
      this.isChecked = isChecked;
      this.textWrapper = textWrapper;
    }
  }

  private static final class RenderedTableCell {
    final TextWrapper textWrapper;
    final boolean isHeader;
    final int colspan;
    int colIndex;
    int cellLeft;
    int cellWidth;

    RenderedTableCell (TextWrapper textWrapper, boolean isHeader, int colspan) {
      this.textWrapper = textWrapper;
      this.isHeader = isHeader;
      this.colspan = Math.max(1, colspan);
    }
  }

  private static final class RenderedTableRow {
    final List<RenderedTableCell> cells;
    int topOffset;
    int height;
    boolean isHeaderRow;

    RenderedTableRow (List<RenderedTableCell> cells, boolean isHeaderRow) {
      this.cells = cells;
      this.isHeaderRow = isHeaderRow;
    }
  }

  private static final class RenderedBlock {
    final int type;
    @Nullable TextWrapper textWrapper;
    @Nullable TextWrapper creditWrapper;
    @Nullable MediaWrapper mediaWrapper;
    @Nullable TextWrapper captionWrapper;
    @Nullable String mediaUrl;
    int mediaReceiverKey = -1;
    boolean isGif;
    int mediaWidth;
    int mediaHeight;

    // Button row
    @Nullable List<RenderedButton> buttons;
    boolean compactButtons;

    // Collage
    @Nullable List<RenderedCollageTile> collageTiles;
    int collageHeight;

    // Checklist
    @Nullable List<RenderedChecklistItem> checklistItems;

    // Details
    boolean isOpen;
    @Nullable List<RenderedBlock> childBlocks;
    final RectF headerBounds = new RectF();
    int headerHeight;

    // Table
    @Nullable List<RenderedTableRow> tableRows;
    boolean tableBordered;
    boolean tableStriped;
    int tableColCount;
    int[] tableColWidths;
    int tableTopOffset;
    int tableTotalHeight;

    // Map
    @Nullable TdApi.Location mapLocation;
    @Nullable ImageFileRemote mapFile;
    final RectF mapBounds = new RectF();

    int topOffset;
    int width;
    int height;

    RenderedBlock (int type) {
      this.type = type;
    }
  }

  private final List<RenderedBlock> blocks = new ArrayList<>();
  private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint quoteMarkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path tempPath = new Path();
  private final RectF tempRect = new RectF();

  private TdApi.RichMessage currentRichMessage;
  private boolean fullLoadRequested;
  private int contentWidth;
  private int contentHeight;
  private int lastLineWidth = BOTTOM_LINE_EXPAND_HEIGHT;
  private @Nullable RenderedButton pressedButton;
  private @Nullable RenderedBlock pressedDetails;
  private @Nullable RenderedBlock pressedMap;
  private float touchDownX, touchDownY;

  public TGMessageRichMessage (MessagesManager context, TdApi.Message msg, @NonNull TdApi.MessageRichMessage content) {
    super(context, msg);
    strokePaint.setStyle(Paint.Style.STROKE);
    strokePaint.setStrokeCap(Paint.Cap.ROUND);
    strokePaint.setStrokeJoin(Paint.Join.ROUND);
    quoteMarkPaint.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
    quoteMarkPaint.setTextSize(Screen.dp(24f));
    this.currentRichMessage = content.message;
    rebuildRenderedBlocks(content.message);
    maybeLoadFullRichMessage();
  }

  // region @MadeByLLM("gpt-6.3-astra", id = "retry-rich-message")
  @Override
  protected void onMessageAttachedToView (@NonNull MessageView view, boolean attached) {
    if (attached) {
      maybeLoadFullRichMessage();
    }
  }

  // endregion
  private void maybeLoadFullRichMessage () {
    if (fullLoadRequested || currentRichMessage == null || currentRichMessage.isFull || msg.id == 0) {
      return;
    }
    // region @MadeByLLM("gpt-6.3-astra", id = "rich-message-revision")
    TdApi.RichMessage requestedVersion = currentRichMessage;
    // endregion
    fullLoadRequested = true;
    final long chatId = msg.chatId;
    final long messageId = msg.id;
    // region @MadeByLLM("gpt-6.3-astra", id = "retry-rich-message")
    TdApi.RichMessage pending = currentRichMessage;
    // endregion
    tdlib.send(new TdApi.GetFullRichMessage(chatId, messageId), (fullRichMessage, error) -> {
      // region @MadeByLLM("gpt-6.3-astra", id = "retry-rich-message")
      if (fullRichMessage == null) {
        tdlib.ui().post(() -> {
          if (!isDestroyed() && currentRichMessage == pending) {
            fullLoadRequested = false;
          }
        });
      }
      // endregion
      if (fullRichMessage != null && !isDestroyed()) {
        tdlib.ui().post(() -> {
          if (isDestroyed() || msg.id != messageId) {
            return;
          }
          // region @MadeByLLM("gpt-6.3-astra", id = "rich-message-revision")
          if (currentRichMessage != requestedVersion) {
            return;
          }
          // endregion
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

  private void destroyBlockList (@Nullable List<RenderedBlock> list) {
    if (list == null) {
      return;
    }
    for (RenderedBlock block : list) {
      if (block.textWrapper != null) {
        block.textWrapper.performDestroy();
      }
      if (block.creditWrapper != null) {
        block.creditWrapper.performDestroy();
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
      if (block.collageTiles != null) {
        for (RenderedCollageTile tile : block.collageTiles) {
          tile.mediaWrapper.destroy();
        }
      }
      if (block.checklistItems != null) {
        for (RenderedChecklistItem item : block.checklistItems) {
          item.textWrapper.performDestroy();
        }
      }
      if (block.tableRows != null) {
        for (RenderedTableRow row : block.tableRows) {
          for (RenderedTableCell cell : row.cells) {
            cell.textWrapper.performDestroy();
          }
        }
      }
      if (block.childBlocks != null) {
        destroyBlockList(block.childBlocks);
      }
    }
    list.clear();
  }

  private void destroyRenderedBlocks () {
    destroyBlockList(blocks);
    pressedButton = null;
    pressedDetails = null;
    pressedMap = null;
  }

  private void rebuildRenderedBlocks (@Nullable TdApi.RichMessage richMessage) {
    destroyRenderedBlocks();
    List<RichMessageConverter.RichBlock> parsed = RichMessageConverter.toVisualBlocks(richMessage);
    if (parsed.isEmpty()) {
      String placeholder = (richMessage != null && !richMessage.isFull) ? "…" : "";
      if (!placeholder.isEmpty()) {
        RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_TEXT);
        rb.textWrapper = createTextWrapper(new TdApi.FormattedText(placeholder, new TdApi.TextEntity[0]), getTextStyleProvider(), getTextColorSet(), 0);
        blocks.add(rb);
      }
      return;
    }

    int[] mediaKeyCounter = new int[] {0};
    buildRenderedBlockList(parsed, blocks, mediaKeyCounter);
  }

  private void buildRenderedBlockList (
    @NonNull List<RichMessageConverter.RichBlock> parsed,
    @NonNull List<RenderedBlock> target,
    int[] mediaKeyCounter
  ) {
    for (RichMessageConverter.RichBlock item : parsed) {
      switch (item.type) {
        case RichMessageConverter.RichBlock.TYPE_HEADING: {
          if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_HEADING);
            rb.textWrapper = createTextWrapper(item.text, getHeadingStyleProvider(item.headingLevel), getTextColorSet(), 0);
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_TEXT: {
          if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_TEXT);
            rb.textWrapper = createTextWrapper(item.text, getTextStyleProvider(), getTextColorSet(), 0);
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_FOOTER: {
          if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_FOOTER);
            rb.textWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), CAPTION_COLOR_SET, 0);
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_PHOTO: {
          if (item.photo != null) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_PHOTO);
            rb.mediaWrapper = new MediaWrapper(context(), tdlib, item.photo, msg.chatId, msg.id, this, false);
            rb.mediaWrapper.setRevealOnTap(item.hasSpoiler);
            rb.mediaWrapper.setViewProvider(currentViews);
            rb.mediaReceiverKey = mediaKeyCounter[0]++;
            rb.isGif = false;
            rb.mediaUrl = item.url;
            if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
              rb.captionWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), CAPTION_COLOR_SET, 0);
            }
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_VIDEO: {
          if (item.video != null) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_VIDEO);
            rb.mediaWrapper = new MediaWrapper(context(), tdlib, item.video, null, msg.chatId, msg.id, this, false);
            rb.mediaWrapper.setRevealOnTap(item.hasSpoiler);
            rb.mediaWrapper.setViewProvider(currentViews);
            rb.mediaReceiverKey = mediaKeyCounter[0]++;
            rb.isGif = false;
            if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
              rb.captionWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), CAPTION_COLOR_SET, 0);
            }
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_ANIMATION: {
          if (item.animation != null) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_ANIMATION);
            rb.mediaWrapper = new MediaWrapper(context(), tdlib, item.animation, msg.chatId, msg.id, this, false);
            rb.mediaWrapper.setRevealOnTap(item.hasSpoiler);
            rb.mediaWrapper.setViewProvider(currentViews);
            rb.mediaReceiverKey = mediaKeyCounter[0]++;
            rb.isGif = true;
            if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
              rb.captionWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), CAPTION_COLOR_SET, 0);
            }
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_COLLAGE: {
          if (item.children != null && !item.children.isEmpty()) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_COLLAGE);
            rb.collageTiles = new ArrayList<>(item.children.size());
            for (RichMessageConverter.RichBlock child : item.children) {
              MediaWrapper mw = null;
              boolean isGif = false;
              if (child.type == RichMessageConverter.RichBlock.TYPE_PHOTO && child.photo != null) {
                mw = new MediaWrapper(context(), tdlib, child.photo, msg.chatId, msg.id, this, false);
              } else if (child.type == RichMessageConverter.RichBlock.TYPE_VIDEO && child.video != null) {
                mw = new MediaWrapper(context(), tdlib, child.video, null, msg.chatId, msg.id, this, false);
              } else if (child.type == RichMessageConverter.RichBlock.TYPE_ANIMATION && child.animation != null) {
                mw = new MediaWrapper(context(), tdlib, child.animation, msg.chatId, msg.id, this, false);
                isGif = true;
              }
              if (mw != null) {
                mw.setRevealOnTap(child.hasSpoiler);
                mw.setViewProvider(currentViews);
                rb.collageTiles.add(new RenderedCollageTile(mw, mediaKeyCounter[0]++, isGif));
              }
            }
            if (!rb.collageTiles.isEmpty()) {
              if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
                rb.captionWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), CAPTION_COLOR_SET, 0);
              }
              target.add(rb);
            }
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_CHECKLIST: {
          if (item.checklistItems != null && !item.checklistItems.isEmpty()) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_CHECKLIST);
            rb.checklistItems = new ArrayList<>(item.checklistItems.size());
            for (RichMessageConverter.ChecklistItem ci : item.checklistItems) {
              TextWrapper tw = createTextWrapper(ci.text, getTextStyleProvider(), getTextColorSet(), 0);
              rb.checklistItems.add(new RenderedChecklistItem(ci.isChecked, tw));
            }
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_DETAILS: {
          RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_DETAILS);
          rb.isOpen = item.isOpen;
          TdApi.FormattedText header = item.text != null ? item.text : new TdApi.FormattedText("Details", new TdApi.TextEntity[0]);
          rb.textWrapper = createTextWrapper(header, getTextStyleProvider(), getTextColorSet(), 0);
          rb.childBlocks = new ArrayList<>();
          if (item.children != null && !item.children.isEmpty()) {
            buildRenderedBlockList(item.children, rb.childBlocks, mediaKeyCounter);
          }
          target.add(rb);
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_PULL_QUOTE: {
          RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_PULL_QUOTE);
          if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
            rb.textWrapper = createTextWrapper(item.text, getTextStyleProvider(), getTextColorSet(), Text.FLAG_ALIGN_CENTER);
          }
          if (item.credit != null && !StringUtils.isEmpty(item.credit.text)) {
            rb.creditWrapper = createTextWrapper(item.credit, getSmallerTextStyleProvider(), ACCENT_COLOR_SET, Text.FLAG_ALIGN_CENTER);
          }
          if (rb.textWrapper != null || rb.creditWrapper != null) {
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_TABLE: {
          if (item.table != null && !item.table.rows.isEmpty()) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_TABLE);
            rb.tableBordered = item.table.isBordered;
            rb.tableStriped = item.table.isStriped;
            if (item.table.caption != null && !StringUtils.isEmpty(item.table.caption.text)) {
              rb.captionWrapper = createTextWrapper(item.table.caption, getSmallerTextStyleProvider(), getTextColorSet(), 0);
            }
            int maxCols = 0;
            rb.tableRows = new ArrayList<>(item.table.rows.size());
            for (List<RichMessageConverter.TableCell> rawRow : item.table.rows) {
              List<RenderedTableCell> cells = new ArrayList<>(rawRow.size());
              int colCursor = 0;
              boolean rowHasHeader = false;
              for (RichMessageConverter.TableCell rawCell : rawRow) {
                int extraFlags = 0;
                if (rawCell.align != null) {
                  if (rawCell.align.getConstructor() == TdApi.PageBlockHorizontalAlignmentCenter.CONSTRUCTOR) {
                    extraFlags = Text.FLAG_ALIGN_CENTER;
                  } else if (rawCell.align.getConstructor() == TdApi.PageBlockHorizontalAlignmentRight.CONSTRUCTOR) {
                    extraFlags = Text.FLAG_ALIGN_RIGHT;
                  }
                }
                TextWrapper tw = createTextWrapper(rawCell.text, getTableTextStyleProvider(), getTextColorSet(), extraFlags);
                RenderedTableCell cell = new RenderedTableCell(tw, rawCell.isHeader, rawCell.colspan);
                cell.colIndex = colCursor;
                colCursor += cell.colspan;
                if (rawCell.isHeader) {
                  rowHasHeader = true;
                }
                cells.add(cell);
              }
              maxCols = Math.max(maxCols, colCursor);
              rb.tableRows.add(new RenderedTableRow(cells, rowHasHeader));
            }
            rb.tableColCount = Math.max(1, maxCols);
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_MAP: {
          if (item.location != null) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_MAP);
            rb.mapLocation = item.location;
            rb.mediaReceiverKey = mediaKeyCounter[0]++;
            int zoom = item.mapZoom > 0 ? Math.max(13, Math.min(20, item.mapZoom)) : 15;
            int scale = Screen.density() >= 2.0f ? 2 : 1;
            int reqW = item.mapWidth > 0 ? Math.min(1024, Math.max(128, item.mapWidth)) : 512;
            int reqH = item.mapHeight > 0 ? Math.min(1024, Math.max(128, item.mapHeight)) : 280;
            reqW = Math.max(16, reqW / scale);
            reqH = Math.max(16, reqH / scale);
            rb.mapFile = new ImageFileRemote(
              tdlib,
              new TdApi.GetMapThumbnailFile(item.location, zoom, reqW, reqH, scale, msg.chatId),
              "telegram_map_" + item.location.latitude + "," + item.location.longitude + "_" + zoom
            );
            rb.mapFile.setScaleType(ImageFile.CENTER_CROP);
            if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
              rb.captionWrapper = createTextWrapper(item.text, getSmallerTextStyleProvider(), CAPTION_COLOR_SET, 0);
            }
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_MATH: {
          if (item.text != null && !StringUtils.isEmpty(item.text.text)) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_MATH);
            rb.textWrapper = createTextWrapper(item.text, getMathStyleProvider(), getTextColorSet(), Text.FLAG_ALIGN_CENTER);
            target.add(rb);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_DIVIDER: {
          target.add(new RenderedBlock(RichMessageConverter.RichBlock.TYPE_DIVIDER));
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_BUTTON_ROW: {
          if (item.buttons != null && item.buttons.length > 0) {
            RenderedBlock rb = new RenderedBlock(RichMessageConverter.RichBlock.TYPE_BUTTON_ROW);
            rb.compactButtons = item.compactButtons;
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
              TextWrapper label = createButtonTextWrapper(btnText, styleCtor, item.compactButtons);
              rb.buttons.add(new RenderedButton(btn, label, styleCtor, isUrl));
            }
            if (!rb.buttons.isEmpty()) {
              target.add(rb);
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
    @NonNull TextColorSet colorSet,
    int extraFlags
  ) {
    TextWrapper wrapper = new TextWrapper(text.text, styleProvider, colorSet)
      .setEntities(TextEntity.valueOf(tdlib, text, openParameters()), (w, updatedText, specificMedia) -> invalidateTextMediaReceiver(updatedText, specificMedia))
      .setClickCallback(clickCallback());
    wrapper.addTextFlags(Text.FLAG_BIG_EMOJI);
    wrapper.setTextFlagEnabled(Text.FLAG_WRAP_CODE_BLOCKS, true);
    if (extraFlags != 0) {
      wrapper.addTextFlags(extraFlags);
    }
    if (useBubbles()) {
      wrapper.addTextFlags(Text.FLAG_ADJUST_TO_CURRENT_WIDTH);
    }
    if (Config.USE_NONSTRICT_TEXT_ALWAYS || !useBubbles()) {
      wrapper.addTextFlags(Text.FLAG_BOUNDS_NOT_STRICT);
    }
    wrapper.setViewProvider(currentViews);
    return wrapper;
  }

  private TextWrapper createButtonTextWrapper (@NonNull TdApi.FormattedText text, int styleCtor, boolean compact) {
    TextColorSet colorSet = () -> getButtonTextColor(styleCtor);
    TextStyleProvider sp = compact ? getCompactButtonTextStyleProvider() : getButtonTextStyleProvider();
    TextWrapper wrapper = new TextWrapper(text.text, sp, colorSet)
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
        return ColorUtils.alphaColor(pressed ? 0.34f : 0.22f, base);
      case TdApi.ButtonStyleSuccess.CONSTRUCTOR:
        base = Theme.getColor(ColorId.textSecure);
        return ColorUtils.alphaColor(pressed ? 0.34f : 0.22f, base);
      case TdApi.ButtonStyleLink.CONSTRUCTOR:
        return pressed ? ColorUtils.alphaColor(0.12f, Theme.getColor(ColorId.textLink)) : 0;
      case TdApi.ButtonStyleDefault.CONSTRUCTOR:
      default:
        base = Theme.getColor(ColorId.text);
        return ColorUtils.alphaColor(pressed ? 0.22f : 0.12f, base);
    }
  }

  @Override
  protected void buildContent (int maxWidth) {
    int[] outMetrics = new int[2]; // [maxUsedWidth, totalHeight]
    TextWrapper lastTextWrapper = layoutBlockList(blocks, maxWidth, outMetrics);
    contentWidth = outMetrics[0];
    contentHeight = outMetrics[1];
    int lastType = blocks.isEmpty() ? -1 : blocks.get(blocks.size() - 1).type;
    if (lastTextWrapper != null && (lastType == RichMessageConverter.RichBlock.TYPE_TEXT || lastType == RichMessageConverter.RichBlock.TYPE_HEADING || lastType == RichMessageConverter.RichBlock.TYPE_FOOTER)) {
      lastLineWidth = lastTextWrapper.endsWithCodeBlock() || lastTextWrapper.endsWithExpandableQuote()
        ? BOTTOM_LINE_EXPAND_HEIGHT
        : lastTextWrapper.getLastLineWidth();
    } else {
      lastLineWidth = BOTTOM_LINE_EXPAND_HEIGHT;
    }
  }

  @Nullable
  private TextWrapper layoutBlockList (List<RenderedBlock> list, int maxWidth, int[] outMetrics) {
    int y = 0;
    int maxUsedWidth = 0;
    int lastBlockType = -1;
    TextWrapper lastTextWrapper = null;

    final int buttonHeight = Screen.dp(40f);
    final int compactButtonHeight = Screen.dp(30f);
    final int buttonGapH = Screen.dp(6f);
    final int buttonGapV = Screen.dp(6f);
    final int defaultBlockGap = Screen.dp(8f);
    final int headingTopGap = Screen.dp(8f);
    final int captionGap = Screen.dp(5f);
    final int dividerPadV = Screen.dp(8f);
    final int minMediaHeight = Screen.dp(80f);
    final int maxMediaHeight = Math.min(Screen.dp(320f), Math.max(maxWidth, Screen.dp(200f)));

    for (int i = 0; i < list.size(); i++) {
      RenderedBlock block = list.get(i);
      if (i > 0) {
        if (block.type == RichMessageConverter.RichBlock.TYPE_BUTTON_ROW && lastBlockType == RichMessageConverter.RichBlock.TYPE_BUTTON_ROW) {
          y += buttonGapV;
        } else if (block.type == RichMessageConverter.RichBlock.TYPE_DIVIDER || lastBlockType == RichMessageConverter.RichBlock.TYPE_DIVIDER) {
          y += Screen.dp(2f);
        } else if (block.type == RichMessageConverter.RichBlock.TYPE_HEADING) {
          y += headingTopGap;
        } else if (block.type == RichMessageConverter.RichBlock.TYPE_FOOTER) {
          y += Screen.dp(4f);
        } else {
          y += defaultBlockGap;
        }
      }

      block.topOffset = y;
      switch (block.type) {
        case RichMessageConverter.RichBlock.TYPE_HEADING:
        case RichMessageConverter.RichBlock.TYPE_TEXT:
        case RichMessageConverter.RichBlock.TYPE_FOOTER: {
          if (block.textWrapper != null) {
            block.textWrapper.prepare(maxWidth);
            block.width = block.textWrapper.getWidth();
            block.height = block.textWrapper.getHeight();
            lastTextWrapper = block.textWrapper;
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_MATH: {
          if (block.textWrapper != null) {
            int padV = Screen.dp(8f);
            block.textWrapper.prepare(maxWidth);
            block.width = maxWidth;
            block.height = block.textWrapper.getHeight() + padV * 2;
            lastTextWrapper = null;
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
        case RichMessageConverter.RichBlock.TYPE_COLLAGE: {
          int totalH = layoutCollageTiles(block, maxWidth);
          block.collageHeight = totalH;
          if (block.captionWrapper != null) {
            block.captionWrapper.prepare(maxWidth);
            totalH += captionGap + block.captionWrapper.getHeight();
          }
          block.width = maxWidth;
          block.height = totalH;
          lastTextWrapper = null;
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_CHECKLIST: {
          int checkIndent = Screen.dp(28f);
          int checkSize = Screen.dp(20f);
          int itemGap = Screen.dp(6f);
          int textAvail = Math.max(Screen.dp(40f), maxWidth - checkIndent);
          int cy = 0;
          int maxItemW = 0;
          if (block.checklistItems != null) {
            for (int j = 0; j < block.checklistItems.size(); j++) {
              RenderedChecklistItem ci = block.checklistItems.get(j);
              if (j > 0) {
                cy += itemGap;
              }
              ci.topOffset = cy;
              ci.textWrapper.prepare(textAvail);
              ci.height = Math.max(checkSize, ci.textWrapper.getHeight());
              maxItemW = Math.max(maxItemW, checkIndent + ci.textWrapper.getWidth());
              cy += ci.height;
            }
          }
          block.width = maxItemW;
          block.height = cy;
          lastTextWrapper = null;
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_DETAILS: {
          int chevronIndent = Screen.dp(26f);
          int padV = Screen.dp(8f);
          int headerAvail = Math.max(Screen.dp(40f), maxWidth - chevronIndent);
          int hh = Screen.dp(24f);
          if (block.textWrapper != null) {
            block.textWrapper.prepare(headerAvail);
            hh = Math.max(hh, block.textWrapper.getHeight());
          }
          block.headerHeight = hh + padV * 2;
          int totalH = block.headerHeight;
          if (block.isOpen && block.childBlocks != null && !block.childBlocks.isEmpty()) {
            int childIndent = Screen.dp(14f);
            int[] childMetrics = new int[2];
            layoutBlockList(block.childBlocks, Math.max(Screen.dp(60f), maxWidth - childIndent), childMetrics);
            totalH += Screen.dp(4f) + childMetrics[1] + Screen.dp(4f);
          }
          block.width = maxWidth;
          block.height = totalH;
          lastTextWrapper = null;
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_PULL_QUOTE: {
          int padH = Screen.dp(24f);
          int padV = Screen.dp(12f);
          int innerMaxW = Math.max(Screen.dp(80f), maxWidth - padH * 2);
          int innerH = 0;
          int maxInnerW = 0;
          if (block.textWrapper != null) {
            block.textWrapper.prepare(innerMaxW);
            innerH += block.textWrapper.getHeight();
            maxInnerW = Math.max(maxInnerW, block.textWrapper.getWidth());
          }
          if (block.creditWrapper != null) {
            block.creditWrapper.prepare(innerMaxW);
            if (innerH > 0) {
              innerH += Screen.dp(4f);
            }
            innerH += block.creditWrapper.getHeight();
            maxInnerW = Math.max(maxInnerW, block.creditWrapper.getWidth());
          }
          int cardW = Math.min(maxWidth, Math.max(Screen.dp(140f), maxInnerW + padH * 2 + Screen.dp(16f)));
          int cardInnerW = Math.max(Screen.dp(80f), cardW - padH * 2);
          if (cardInnerW != innerMaxW) {
            innerH = 0;
            if (block.textWrapper != null) {
              block.textWrapper.prepare(cardInnerW);
              innerH += block.textWrapper.getHeight();
            }
            if (block.creditWrapper != null) {
              block.creditWrapper.prepare(cardInnerW);
              if (innerH > 0) {
                innerH += Screen.dp(4f);
              }
              innerH += block.creditWrapper.getHeight();
            }
          }
          block.mediaWidth = cardW;
          block.width = maxWidth;
          block.height = innerH + padV * 2;
          lastTextWrapper = null;
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_TABLE: {
          int curY = 0;
          if (block.captionWrapper != null) {
            block.captionWrapper.prepare(maxWidth);
            curY += block.captionWrapper.getHeight() + Screen.dp(6f);
          }
          block.tableTopOffset = curY;
          int cols = Math.max(1, block.tableColCount);
          int cellPadH = Screen.dp(8f);
          int cellPadV = Screen.dp(7f);
          int[] colWidths = computeTableColumnWidths(block, cols, maxWidth, cellPadH);
          block.tableColWidths = colWidths;

          int tableY = 0;
          if (block.tableRows != null) {
            for (RenderedTableRow row : block.tableRows) {
              row.topOffset = tableY;
              int rowH = Screen.dp(24f);
              for (RenderedTableCell cell : row.cells) {
                int left = 0;
                for (int c = 0; c < cell.colIndex && c < cols; c++) {
                  left += colWidths[c];
                }
                int cw = 0;
                for (int c = cell.colIndex; c < cell.colIndex + cell.colspan && c < cols; c++) {
                  cw += colWidths[c];
                }
                cell.cellLeft = left;
                cell.cellWidth = Math.max(Screen.dp(24f), cw);
                int textW = Math.max(Screen.dp(12f), cell.cellWidth - cellPadH * 2);
                cell.textWrapper.prepare(textW);
                rowH = Math.max(rowH, cell.textWrapper.getHeight() + cellPadV * 2);
              }
              row.height = rowH;
              tableY += rowH;
            }
          }
          block.tableTotalHeight = tableY;
          block.width = maxWidth;
          block.height = curY + tableY;
          lastTextWrapper = null;
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_MAP: {
          int mapW = maxWidth;
          int mapH = Screen.dp(156f);
          block.mediaWidth = mapW;
          block.mediaHeight = mapH;
          int totalH = mapH;
          if (block.captionWrapper != null) {
            block.captionWrapper.prepare(maxWidth);
            totalH += captionGap + block.captionWrapper.getHeight();
          }
          block.width = mapW;
          block.height = totalH;
          lastTextWrapper = null;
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
            if (block.compactButtons) {
              int padH = Screen.dp(14f);
              int usedW = 0;
              for (int j = 0; j < count; j++) {
                RenderedButton btn = block.buttons.get(j);
                int arrowW = btn.isExternalUrl ? Screen.dp(14f) : 0;
                int avail = Math.max(Screen.dp(36f), maxWidth - padH * 2 - arrowW);
                btn.label.prepare(avail);
                int pillW = Math.min(maxWidth, btn.label.getWidth() + padH * 2 + arrowW);
                usedW += pillW + (j > 0 ? buttonGapH : 0);
              }
              block.width = Math.min(maxWidth, usedW);
              block.height = compactButtonHeight;
            } else {
              int availPerBtn = (maxWidth - buttonGapH * (count - 1)) / count;
              int labelPadH = Screen.dp(24f);
              for (RenderedButton btn : block.buttons) {
                int labelMaxW = Math.max(Screen.dp(24f), availPerBtn - labelPadH - (btn.isExternalUrl ? Screen.dp(14f) : 0));
                btn.label.prepare(labelMaxW);
              }
              block.width = maxWidth;
              block.height = buttonHeight;
            }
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

    outMetrics[0] = maxUsedWidth;
    outMetrics[1] = y;
    return lastTextWrapper;
  }

  private int layoutCollageTiles (RenderedBlock block, int maxWidth) {
    List<RenderedCollageTile> tiles = block.collageTiles;
    if (tiles == null || tiles.isEmpty()) {
      return 0;
    }
    int n = tiles.size();
    int gap = Screen.dp(2f);
    if (n == 1) {
      RenderedCollageTile t = tiles.get(0);
      int h = Screen.dp(200f);
      int cw = t.mediaWrapper.getContentWidth();
      int ch = t.mediaWrapper.getContentHeight();
      if (cw > 0 && ch > 0) {
        h = Math.max(Screen.dp(100f), Math.min(Screen.dp(320f), Math.round((float) maxWidth * ((float) ch / (float) cw))));
      }
      t.leftOffset = 0;
      t.topOffset = 0;
      t.width = maxWidth;
      t.height = h;
      t.mediaWrapper.buildContent(t.width, t.height);
      return h;
    }
    if (n == 2) {
      int w1 = (maxWidth - gap) / 2;
      int w2 = maxWidth - gap - w1;
      int h = Math.min(Screen.dp(220f), Math.round(maxWidth * 0.62f));
      tiles.get(0).leftOffset = 0;
      tiles.get(0).topOffset = 0;
      tiles.get(0).width = w1;
      tiles.get(0).height = h;
      tiles.get(0).mediaWrapper.buildContent(w1, h);

      tiles.get(1).leftOffset = w1 + gap;
      tiles.get(1).topOffset = 0;
      tiles.get(1).width = w2;
      tiles.get(1).height = h;
      tiles.get(1).mediaWrapper.buildContent(w2, h);
      return h;
    }
    if (n == 3 || n == 4) {
      // Telegram-style mosaic: 1 tall feature tile on left (~62%), 2 or 3 stacked tiles on right (~38%)
      int rightCount = n - 1;
      int leftW = Math.round((maxWidth - gap) * 0.62f);
      int rightW = maxWidth - gap - leftW;
      int rightTileH = Math.max(Screen.dp(74f), Math.round(rightW * 0.92f));
      int totalH = rightTileH * rightCount + gap * (rightCount - 1);
      int maxTotalH = Screen.dp(360f);
      if (totalH > maxTotalH) {
        rightTileH = (maxTotalH - gap * (rightCount - 1)) / rightCount;
        totalH = rightTileH * rightCount + gap * (rightCount - 1);
      }

      RenderedCollageTile mainTile = tiles.get(0);
      mainTile.leftOffset = 0;
      mainTile.topOffset = 0;
      mainTile.width = leftW;
      mainTile.height = totalH;
      mainTile.mediaWrapper.buildContent(leftW, totalH);

      int ry = 0;
      for (int i = 1; i < n; i++) {
        RenderedCollageTile rt = tiles.get(i);
        int th = (i == n - 1) ? (totalH - ry) : rightTileH;
        rt.leftOffset = leftW + gap;
        rt.topOffset = ry;
        rt.width = rightW;
        rt.height = th;
        rt.mediaWrapper.buildContent(rightW, th);
        ry += th + gap;
      }
      return totalH;
    }
    // 5+ items: 2-column top row + 3-column subsequent rows
    int y = 0;
    int idx = 0;
    while (idx < n) {
      int rem = n - idx;
      int rowCols = (idx == 0 && rem != 3) ? 2 : Math.min(3, rem);
      int tileW = (maxWidth - gap * (rowCols - 1)) / rowCols;
      int tileH = Math.max(Screen.dp(80f), Math.round(tileW * (rowCols == 2 ? 0.85f : 1.0f)));
      int x = 0;
      for (int c = 0; c < rowCols; c++) {
        RenderedCollageTile t = tiles.get(idx++);
        int w = (c == rowCols - 1) ? (maxWidth - x) : tileW;
        t.leftOffset = x;
        t.topOffset = y;
        t.width = w;
        t.height = tileH;
        t.mediaWrapper.buildContent(w, tileH);
        x += w + gap;
      }
      y += tileH + (idx < n ? gap : 0);
    }
    return y;
  }

  private int[] computeTableColumnWidths (RenderedBlock block, int cols, int maxWidth, int cellPadH) {
    int[] colWidths = new int[cols];
    if (cols == 1) {
      colWidths[0] = maxWidth;
      return colWidths;
    }
    int[] natural = new int[cols];
    int minColW = Math.min(Screen.dp(48f), maxWidth / cols);
    if (block.tableRows != null) {
      for (RenderedTableRow row : block.tableRows) {
        for (RenderedTableCell cell : row.cells) {
          if (cell.colspan == 1 && cell.colIndex < cols) {
            cell.textWrapper.prepare(maxWidth);
            int w = cell.textWrapper.getWidth() + cellPadH * 2;
            natural[cell.colIndex] = Math.max(natural[cell.colIndex], w);
          }
        }
      }
    }
    int sum = 0;
    for (int c = 0; c < cols; c++) {
      natural[c] = Math.max(minColW, natural[c]);
      sum += natural[c];
    }
    int assigned = 0;
    for (int c = 0; c < cols; c++) {
      if (c == cols - 1) {
        colWidths[c] = Math.max(minColW, maxWidth - assigned);
      } else {
        int w = Math.max(minColW, Math.round((float) maxWidth * ((float) natural[c] / (float) sum)));
        colWidths[c] = w;
        assigned += w;
      }
    }
    return colWidths;
  }

  @Override
  public boolean needComplexReceiver () {
    return true;
  }

  @Override
  public void requestMediaContent (ComplexReceiver receiver, boolean invalidate, int invalidateArg) {
    long[] maxKey = new long[] {0};
    requestMediaForBlocks(blocks, receiver, maxKey);
    receiver.clearReceiversWithHigherKey(maxKey[0]);
  }

  private void requestMediaForBlocks (List<RenderedBlock> list, ComplexReceiver receiver, long[] maxKey) {
    int radius = Screen.dp(8f);
    int tileRadius = Screen.dp(4f);
    for (RenderedBlock block : list) {
      if (block.mediaWrapper != null && block.mediaReceiverKey >= 0) {
        int key = block.mediaReceiverKey;
        maxKey[0] = Math.max(maxKey[0], key + 1L);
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
      if (block.collageTiles != null) {
        for (RenderedCollageTile tile : block.collageTiles) {
          int key = tile.mediaReceiverKey;
          maxKey[0] = Math.max(maxKey[0], key + 1L);
          DoubleImageReceiver preview = receiver.getPreviewReceiver(key);
          preview.setRadius(tileRadius);
          tile.mediaWrapper.requestPreview(preview);
          if (tile.isGif) {
            GifReceiver gif = receiver.getGifReceiver(key);
            gif.setRadius(tileRadius);
            tile.mediaWrapper.requestGif(gif);
          } else {
            ImageReceiver img = receiver.getImageReceiver(key);
            img.setRadius(tileRadius);
            tile.mediaWrapper.requestImage(img);
          }
        }
      }
      if (block.type == RichMessageConverter.RichBlock.TYPE_MAP && block.mapFile != null && block.mediaReceiverKey >= 0) {
        int key = block.mediaReceiverKey;
        maxKey[0] = Math.max(maxKey[0], key + 1L);
        ImageReceiver img = receiver.getImageReceiver(key);
        img.setRadius(Screen.dp(10f));
        img.requestFile(block.mapFile);
      }
      if (block.type == RichMessageConverter.RichBlock.TYPE_DETAILS && block.isOpen && block.childBlocks != null) {
        requestMediaForBlocks(block.childBlocks, receiver, maxKey);
      }
    }
  }

  @Override
  public void requestTextMedia (ComplexReceiver textMediaReceiver) {
    long[] startKey = new long[] {0};
    requestTextMediaForBlocks(blocks, textMediaReceiver, startKey);
    textMediaReceiver.clearReceiversWithHigherKey(startKey[0]);
  }

  private void requestTextMediaForWrapper (@Nullable TextWrapper wrapper, ComplexReceiver receiver, long[] startKey) {
    if (wrapper != null && wrapper.hasMedia()) {
      int count = Math.max(1, wrapper.getMaxMediaCount());
      wrapper.requestMedia(receiver, startKey[0], count);
      startKey[0] += count;
    }
  }

  private void requestTextMediaForBlocks (List<RenderedBlock> list, ComplexReceiver receiver, long[] startKey) {
    for (RenderedBlock block : list) {
      requestTextMediaForWrapper(block.textWrapper, receiver, startKey);
      requestTextMediaForWrapper(block.creditWrapper, receiver, startKey);
      requestTextMediaForWrapper(block.captionWrapper, receiver, startKey);
      if (block.buttons != null) {
        for (RenderedButton btn : block.buttons) {
          requestTextMediaForWrapper(btn.label, receiver, startKey);
        }
      }
      if (block.checklistItems != null) {
        for (RenderedChecklistItem item : block.checklistItems) {
          requestTextMediaForWrapper(item.textWrapper, receiver, startKey);
        }
      }
      if (block.tableRows != null) {
        for (RenderedTableRow row : block.tableRows) {
          for (RenderedTableCell cell : row.cells) {
            requestTextMediaForWrapper(cell.textWrapper, receiver, startKey);
          }
        }
      }
      if (block.type == RichMessageConverter.RichBlock.TYPE_DETAILS && block.isOpen && block.childBlocks != null) {
        requestTextMediaForBlocks(block.childBlocks, receiver, startKey);
      }
    }
  }

  @Override
  public void autoDownloadContent (TdApi.ChatType type) {
    autoDownloadBlocks(blocks, type);
  }

  private void autoDownloadBlocks (List<RenderedBlock> list, TdApi.ChatType type) {
    for (RenderedBlock block : list) {
      if (block.mediaWrapper != null) {
        block.mediaWrapper.getFileProgress().downloadAutomatically(type);
      }
      if (block.collageTiles != null) {
        for (RenderedCollageTile tile : block.collageTiles) {
          tile.mediaWrapper.getFileProgress().downloadAutomatically(type);
        }
      }
      if (block.childBlocks != null) {
        autoDownloadBlocks(block.childBlocks, type);
      }
    }
  }

  @Override
  protected void drawContent (MessageView view, Canvas c, int startX, int startY, int maxWidth, ComplexReceiver complexReceiver) {
    ComplexReceiver textMediaReceiver = view.getTextMediaReceiver();
    int codeBlockEnd = useBubbles() ? getActualRightContentEdge() - getBubbleContentPadding() : Text.NO_CODE_BLOCK_END;
    drawBlockList(view, c, blocks, startX, startY, maxWidth, codeBlockEnd, complexReceiver, textMediaReceiver);
  }

  private void drawBlockList (
    MessageView view,
    Canvas c,
    List<RenderedBlock> list,
    int startX,
    int startY,
    int maxWidth,
    int codeBlockEnd,
    ComplexReceiver complexReceiver,
    ComplexReceiver textMediaReceiver
  ) {
    final int endX = startX + maxWidth;
    final int buttonHeight = Screen.dp(40f);
    final int compactButtonHeight = Screen.dp(30f);
    final int buttonGapH = Screen.dp(6f);
    final float buttonRadius = Screen.dp(20f);
    final float compactButtonRadius = Screen.dp(15f);
    final int captionGap = Screen.dp(5f);

    for (RenderedBlock block : list) {
      int blockY = startY + block.topOffset;
      switch (block.type) {
        case RichMessageConverter.RichBlock.TYPE_HEADING:
        case RichMessageConverter.RichBlock.TYPE_TEXT:
        case RichMessageConverter.RichBlock.TYPE_FOOTER: {
          if (block.textWrapper != null) {
            block.textWrapper.setCodeBlockEnd(codeBlockEnd);
            block.textWrapper.draw(c, startX, endX, 0, blockY, null, 1f, textMediaReceiver);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_MATH: {
          if (block.textWrapper != null) {
            int padV = Screen.dp(8f);
            block.textWrapper.draw(c, startX, endX, 0, blockY + padV, null, 1f, textMediaReceiver);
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
        case RichMessageConverter.RichBlock.TYPE_COLLAGE: {
          if (block.collageTiles != null) {
            int saveCount = c.save();
            tempPath.reset();
            tempRect.set(startX, blockY, startX + maxWidth, blockY + block.collageHeight);
            float outerRadius = Screen.dp(8f);
            tempPath.addRoundRect(tempRect, outerRadius, outerRadius, Path.Direction.CW);
            c.clipPath(tempPath);
            for (RenderedCollageTile tile : block.collageTiles) {
              DoubleImageReceiver preview = complexReceiver.getPreviewReceiver(tile.mediaReceiverKey);
              Receiver target = tile.isGif
                ? complexReceiver.getGifReceiver(tile.mediaReceiverKey)
                : complexReceiver.getImageReceiver(tile.mediaReceiverKey);
              tile.mediaWrapper.draw(view, c, startX + tile.leftOffset, blockY + tile.topOffset, preview, target, 1f);
            }
            c.restoreToCount(saveCount);
          }
          if (block.captionWrapper != null) {
            block.captionWrapper.draw(c, startX, endX, 0, blockY + block.collageHeight + captionGap, null, 1f, textMediaReceiver);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_CHECKLIST: {
          if (block.checklistItems != null) {
            int boxSize = Screen.dp(18f);
            int boxRadius = Screen.dp(5f);
            int checkIndent = Screen.dp(28f);
            for (RenderedChecklistItem item : block.checklistItems) {
              int iy = blockY + item.topOffset;
              float boxTop = iy + Math.max(0f, (Math.min(item.height, Screen.dp(22f)) - boxSize) / 2f);
              tempRect.set(startX, boxTop, startX + boxSize, boxTop + boxSize);
              if (item.isChecked) {
                int fill = Theme.getColor(ColorId.fillingPositive);
                c.drawRoundRect(tempRect, boxRadius, boxRadius, Paints.fillingPaint(fill));
                strokePaint.setColor(Color.WHITE);
                strokePaint.setStrokeWidth(Screen.dp(2f));
                float cx = startX + boxSize * 0.25f;
                float cy = boxTop + boxSize * 0.52f;
                float mx = startX + boxSize * 0.43f;
                float my = boxTop + boxSize * 0.70f;
                float ex = startX + boxSize * 0.76f;
                float ey = boxTop + boxSize * 0.32f;
                c.drawLine(cx, cy, mx, my, strokePaint);
                c.drawLine(mx, my, ex, ey, strokePaint);
              } else {
                strokePaint.setColor(ColorUtils.alphaColor(0.55f, Theme.getColor(ColorId.textLight)));
                strokePaint.setStrokeWidth(Screen.dp(1.6f));
                c.drawRoundRect(tempRect, boxRadius, boxRadius, strokePaint);
              }
              item.textWrapper.draw(c, startX + checkIndent, endX, 0, iy, null, 1f, textMediaReceiver);
            }
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_DETAILS: {
          int chevronIndent = Screen.dp(26f);
          int padV = Screen.dp(8f);
          block.headerBounds.set(startX, blockY, endX, blockY + block.headerHeight);
          if (pressedDetails == block) {
            tempRect.set(block.headerBounds);
            c.drawRoundRect(tempRect, Screen.dp(6f), Screen.dp(6f), Paints.fillingPaint(ColorUtils.alphaColor(0.10f, Theme.getColor(ColorId.text))));
          }
          // Draw chevron
          float cx = startX + Screen.dp(10f);
          float cy = blockY + block.headerHeight / 2f;
          float sz = Screen.dp(4.2f);
          strokePaint.setColor(Theme.getColor(ColorId.textLight));
          strokePaint.setStrokeWidth(Screen.dp(1.8f));
          if (block.isOpen) {
            c.drawLine(cx - sz, cy - sz * 0.45f, cx, cy + sz * 0.55f, strokePaint);
            c.drawLine(cx, cy + sz * 0.55f, cx + sz, cy - sz * 0.45f, strokePaint);
          } else {
            c.drawLine(cx - sz * 0.45f, cy - sz, cx + sz * 0.55f, cy, strokePaint);
            c.drawLine(cx + sz * 0.55f, cy, cx - sz * 0.45f, cy + sz, strokePaint);
          }
          if (block.textWrapper != null) {
            int textY = blockY + Math.max(padV, (block.headerHeight - block.textWrapper.getHeight()) / 2);
            block.textWrapper.draw(c, startX + chevronIndent, endX, 0, textY, null, 1f, textMediaReceiver);
          }
          int sepY = blockY + block.headerHeight - 1;
          c.drawRect(startX, sepY, endX, sepY + 1, Paints.fillingPaint(ColorUtils.alphaColor(0.18f, Theme.getColor(ColorId.textLight))));

          if (block.isOpen && block.childBlocks != null && !block.childBlocks.isEmpty()) {
            int childIndent = Screen.dp(14f);
            int childStartY = blockY + block.headerHeight + Screen.dp(4f);
            drawBlockList(view, c, block.childBlocks, startX + childIndent, childStartY, Math.max(Screen.dp(60f), maxWidth - childIndent), codeBlockEnd, complexReceiver, textMediaReceiver);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_PULL_QUOTE: {
          int cardW = block.mediaWidth > 0 ? block.mediaWidth : maxWidth;
          float cardLeft = startX + (maxWidth - cardW) / 2f;
          float cardRight = cardLeft + cardW;
          float cardTop = blockY;
          float cardBottom = blockY + block.height;
          int accent = Theme.getColor(ColorId.textLink);
          tempRect.set(cardLeft, cardTop, cardRight, cardBottom);
          c.drawRoundRect(tempRect, Screen.dp(10f), Screen.dp(10f), Paints.fillingPaint(ColorUtils.alphaColor(0.14f, accent)));

          quoteMarkPaint.setColor(accent);
          c.drawText("“", cardLeft + Screen.dp(8f), cardTop + Screen.dp(24f), quoteMarkPaint);
          float closeW = quoteMarkPaint.measureText("”");
          c.drawText("”", cardRight - Screen.dp(8f) - closeW, cardBottom - Screen.dp(6f), quoteMarkPaint);

          int padH = Screen.dp(24f);
          int curY = blockY + Screen.dp(12f);
          int textStartX = Math.round(cardLeft) + padH;
          int textEndX = Math.round(cardRight) - padH;
          if (block.textWrapper != null) {
            block.textWrapper.draw(c, textStartX, textEndX, 0, curY, null, 1f, textMediaReceiver);
            curY += block.textWrapper.getHeight() + Screen.dp(4f);
          }
          if (block.creditWrapper != null) {
            block.creditWrapper.draw(c, textStartX, textEndX, 0, curY, null, 1f, textMediaReceiver);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_TABLE: {
          if (block.captionWrapper != null) {
            block.captionWrapper.draw(c, startX, endX, 0, blockY, null, 1f, textMediaReceiver);
          }
          if (block.tableRows != null && !block.tableRows.isEmpty()) {
            int tTop = blockY + block.tableTopOffset;
            int tBottom = tTop + block.tableTotalHeight;
            int borderColor = ColorUtils.alphaColor(0.24f, Theme.getColor(ColorId.textLight));
            int headerBg = ColorUtils.alphaColor(0.08f, Theme.getColor(ColorId.text));
            int stripeBg = ColorUtils.alphaColor(0.04f, Theme.getColor(ColorId.text));
            int cellPadH = Screen.dp(8f);
            int cellPadV = Screen.dp(7f);
            float tableRadius = Screen.dp(8f);

            int saveCount = c.save();
            tempPath.reset();
            tempRect.set(startX, tTop, endX, tBottom);
            tempPath.addRoundRect(tempRect, tableRadius, tableRadius, Path.Direction.CW);
            c.clipPath(tempPath);

            for (int r = 0; r < block.tableRows.size(); r++) {
              RenderedTableRow row = block.tableRows.get(r);
              int ry = tTop + row.topOffset;
              if (row.isHeaderRow) {
                c.drawRect(startX, ry, endX, ry + row.height, Paints.fillingPaint(headerBg));
              } else if (block.tableStriped && (r % 2 == 1)) {
                c.drawRect(startX, ry, endX, ry + row.height, Paints.fillingPaint(stripeBg));
              }
              if (r > 0) {
                c.drawRect(startX, ry, endX, ry + 1, Paints.fillingPaint(borderColor));
              }
              for (int ci = 0; ci < row.cells.size(); ci++) {
                RenderedTableCell cell = row.cells.get(ci);
                int cx = startX + cell.cellLeft;
                if (ci > 0) {
                  c.drawRect(cx, ry, cx + 1, ry + row.height, Paints.fillingPaint(borderColor));
                }
                int textY = ry + Math.max(cellPadV, (row.height - cell.textWrapper.getHeight()) / 2);
                cell.textWrapper.draw(c, cx + cellPadH, cx + cell.cellWidth - cellPadH, 0, textY, null, 1f, textMediaReceiver);
              }
            }
            c.restoreToCount(saveCount);

            // Outer rounded border
            strokePaint.setColor(borderColor);
            strokePaint.setStrokeWidth(Math.max(1f, Screen.dp(1f)));
            tempRect.set(startX + 0.5f, tTop + 0.5f, endX - 0.5f, tBottom - 0.5f);
            c.drawRoundRect(tempRect, tableRadius, tableRadius, strokePaint);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_MAP: {
          int mapW = block.mediaWidth > 0 ? block.mediaWidth : maxWidth;
          int mapH = block.mediaHeight > 0 ? block.mediaHeight : Screen.dp(156f);
          block.mapBounds.set(startX, blockY, startX + mapW, blockY + mapH);
          float mapRadius = Screen.dp(10f);
          int cardBg = ColorUtils.alphaColor(0.14f, Theme.getColor(ColorId.text));
          c.drawRoundRect(block.mapBounds, mapRadius, mapRadius, Paints.fillingPaint(cardBg));

          if (block.mediaReceiverKey >= 0) {
            ImageReceiver img = complexReceiver.getImageReceiver(block.mediaReceiverKey);
            img.setBounds(startX, blockY, startX + mapW, blockY + mapH);
            img.draw(c);
          }
          // Draw crisp centered location pin icon
          drawMapPin(c, startX + mapW / 2f, blockY + mapH / 2f);

          if (pressedMap == block) {
            c.drawRoundRect(block.mapBounds, mapRadius, mapRadius, Paints.fillingPaint(0x22000000));
          }
          if (block.captionWrapper != null) {
            block.captionWrapper.draw(c, startX, endX, 0, blockY + mapH + captionGap, null, 1f, textMediaReceiver);
          }
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_DIVIDER: {
          int lineH = Math.max(1, Screen.dp(1f));
          int lineY = blockY + (block.height - lineH) / 2;
          int sepColor = ColorUtils.alphaColor(0.35f, Theme.getColor(ColorId.textLight));
          c.drawRect(startX, lineY, endX, lineY + lineH, Paints.fillingPaint(sepColor));
          break;
        }
        case RichMessageConverter.RichBlock.TYPE_BUTTON_ROW: {
          if (block.buttons == null || block.buttons.isEmpty()) {
            break;
          }
          int count = block.buttons.size();
          if (block.compactButtons) {
            int padH = Screen.dp(14f);
            float curX = startX;
            for (int i = 0; i < count; i++) {
              RenderedButton btn = block.buttons.get(i);
              int arrowW = btn.isExternalUrl ? Screen.dp(14f) : 0;
              int labelW = btn.label.getWidth();
              float pillW = Math.min(maxWidth - (curX - startX), labelW + padH * 2 + arrowW);
              if (pillW <= 0) {
                break;
              }
              float left = curX;
              float right = left + pillW;
              float top = blockY;
              float bottom = blockY + compactButtonHeight;
              btn.bounds.set(left, top, right, bottom);

              boolean isPressed = (pressedButton == btn);
              int bgColor = getButtonBgColor(btn.styleConstructor, isPressed);
              if (bgColor != 0) {
                tempRect.set(left, top, right, bottom);
                c.drawRoundRect(tempRect, compactButtonRadius, compactButtonRadius, Paints.fillingPaint(bgColor));
              }

              int labelH = btn.label.getHeight();
              int labelX = Math.round(left + padH);
              int labelY = Math.round(top + (compactButtonHeight - labelH) / 2f);
              btn.label.draw(c, labelX, labelX + labelW, 0, labelY, null, 1f, textMediaReceiver);

              if (btn.isExternalUrl) {
                drawExternalArrow(c, right - Screen.dp(13f), top + compactButtonHeight / 2f, getButtonTextColor(btn.styleConstructor));
              }
              curX = right + buttonGapH;
            }
          } else {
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
          }
          break;
        }
      }
    }
  }

  private void drawMapPin (Canvas c, float cx, float cy) {
    float r = Screen.dp(10f);
    float headY = cy - Screen.dp(5f);
    float tipY = cy + Screen.dp(12f);
    int pinColor = Color.WHITE;
    int shadowColor = 0x55000000;

    // Subtle dark circle backdrop for contrast over any map tile
    c.drawCircle(cx, cy, Screen.dp(18f), Paints.fillingPaint(shadowColor));

    // Teardrop outline
    strokePaint.setColor(pinColor);
    strokePaint.setStrokeWidth(Screen.dp(2f));
    tempPath.reset();
    tempPath.moveTo(cx, tipY);
    tempPath.cubicTo(cx - r * 1.15f, headY + r * 0.55f, cx - r, headY - r * 0.85f, cx, headY - r);
    tempPath.cubicTo(cx + r, headY - r * 0.85f, cx + r * 1.15f, headY + r * 0.55f, cx, tipY);
    tempPath.close();
    c.drawPath(tempPath, strokePaint);
    c.drawCircle(cx, headY - Screen.dp(1f), Screen.dp(3.2f), strokePaint);
  }

  private void drawExternalArrow (Canvas c, float cx, float cy, @ColorInt int color) {
    float size = Screen.dp(6f);
    float left = cx - size / 2f;
    float right = cx + size / 2f;
    float top = cy - size / 2f;
    float bottom = cy + size / 2f;
    strokePaint.setColor(ColorUtils.alphaColor(0.85f, color));
    strokePaint.setStrokeWidth(Screen.dp(1.5f));
    c.drawLine(left, bottom, right, top, strokePaint);
    c.drawLine(right - size * 0.65f, top, right, top, strokePaint);
    c.drawLine(right, top, right, top + size * 0.65f, strokePaint);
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
    return findMediaThumbInBlocks(blocks, view, viewTop, viewBottom, top);
  }

  @Nullable
  private MediaViewThumbLocation findMediaThumbInBlocks (List<RenderedBlock> list, View view, int viewTop, int viewBottom, int top) {
    for (RenderedBlock block : list) {
      if (block.mediaWrapper != null) {
        MediaViewThumbLocation loc = block.mediaWrapper.getMediaThumbLocation(view, viewTop, viewBottom, top);
        if (loc != null) {
          return loc;
        }
      }
      if (block.collageTiles != null) {
        for (RenderedCollageTile tile : block.collageTiles) {
          MediaViewThumbLocation loc = tile.mediaWrapper.getMediaThumbLocation(view, viewTop, viewBottom, top);
          if (loc != null) {
            return loc;
          }
        }
      }
      if (block.type == RichMessageConverter.RichBlock.TYPE_DETAILS && block.isOpen && block.childBlocks != null) {
        MediaViewThumbLocation loc = findMediaThumbInBlocks(block.childBlocks, view, viewTop, viewBottom, top);
        if (loc != null) {
          return loc;
        }
      }
    }
    return null;
  }

  @Nullable
  private RenderedButton findButtonAt (List<RenderedBlock> list, float x, float y) {
    for (RenderedBlock block : list) {
      if (block.buttons != null) {
        for (RenderedButton btn : block.buttons) {
          if (btn.bounds.contains(x, y)) {
            return btn;
          }
        }
      }
      if (block.type == RichMessageConverter.RichBlock.TYPE_DETAILS && block.isOpen && block.childBlocks != null) {
        RenderedButton found = findButtonAt(block.childBlocks, x, y);
        if (found != null) {
          return found;
        }
      }
    }
    return null;
  }

  @Nullable
  private RenderedBlock findDetailsHeaderAt (List<RenderedBlock> list, float x, float y) {
    for (RenderedBlock block : list) {
      if (block.type == RichMessageConverter.RichBlock.TYPE_DETAILS) {
        if (block.headerBounds.contains(x, y)) {
          return block;
        }
        if (block.isOpen && block.childBlocks != null) {
          RenderedBlock nested = findDetailsHeaderAt(block.childBlocks, x, y);
          if (nested != null) {
            return nested;
          }
        }
      }
    }
    return null;
  }

  @Nullable
  private RenderedBlock findMapAt (List<RenderedBlock> list, float x, float y) {
    for (RenderedBlock block : list) {
      if (block.type == RichMessageConverter.RichBlock.TYPE_MAP && block.mapLocation != null && block.mapBounds.contains(x, y)) {
        return block;
      }
      if (block.type == RichMessageConverter.RichBlock.TYPE_DETAILS && block.isOpen && block.childBlocks != null) {
        RenderedBlock nested = findMapAt(block.childBlocks, x, y);
        if (nested != null) {
          return nested;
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
      // region @MadeByLLM("gpt-6.3-astra", id = "rich-login-buttons")
      case TdApi.InlineKeyboardButtonTypeLoginUrl.CONSTRUCTOR: {
        TdApi.InlineKeyboardButton button = new TdApi.InlineKeyboardButton(renderedButton.label.getText(), 0, renderedButton.button.style, type);
        TGInlineKeyboard keyboard = new TGInlineKeyboard(this, true);
        keyboard.setViewProvider(currentViews);
        keyboard.set(msg.id, new TdApi.ReplyMarkupInlineKeyboard(new TdApi.InlineKeyboardButton[][] {{button}}, false), getContentWidth(), getContentWidth());
        keyboard.clickFirstButton(view);
        break;
      }
      case TdApi.InlineKeyboardButtonTypeWebApp.CONSTRUCTOR: {
        String url = ((TdApi.InlineKeyboardButtonTypeWebApp) type).url;
        if (!StringUtils.isEmpty(url) && controller() != null) {
          controller().showConfirm(org.thunderdog.challegram.core.Lang.getString(R.string.WebAppBrowserFallback),
            org.thunderdog.challegram.core.Lang.getString(R.string.Open), () -> {
              if (!isDestroyed() && controller() != null) {
                controller().openLinkAlert(url, openParameters());
              }
            });
        }
        break;
      }
      // endregion
      case TdApi.InlineKeyboardButtonTypeCopyText.CONSTRUCTOR: {
        String text = ((TdApi.InlineKeyboardButtonTypeCopyText) type).text;
        if (!StringUtils.isEmpty(text)) {
          UI.copyText(text, R.string.CopiedText);
        }
        break;
      }
      // region @MadeByLLM("gpt-6.3-astra", id = "rich-inline-actions")
      case TdApi.InlineKeyboardButtonTypeSwitchInline.CONSTRUCTOR:
      case TdApi.InlineKeyboardButtonTypeCallbackWithPassword.CONSTRUCTOR: {
        TdApi.InlineKeyboardButton button = new TdApi.InlineKeyboardButton(renderedButton.label.getText(), 0, renderedButton.button.style, type);
        TGInlineKeyboard keyboard = new TGInlineKeyboard(this, true);
        keyboard.setViewProvider(currentViews);
        keyboard.set(msg.id, new TdApi.ReplyMarkupInlineKeyboard(new TdApi.InlineKeyboardButton[][] {{button}}, false), getContentWidth(), getContentWidth());
        keyboard.clickFirstButton(view);
        break;
      }
      // endregion
      case TdApi.InlineKeyboardButtonTypeUser.CONSTRUCTOR: {
        long userId = ((TdApi.InlineKeyboardButtonTypeUser) type).userId;
        if (userId != 0) {
          tdlib.ui().openPrivateProfile(controller(), userId, openParameters());
        }
        break;
      }
      // region @MadeByLLM("gpt-6.3-astra", id = "rich-callback-answers")
      case TdApi.InlineKeyboardButtonTypeCallback.CONSTRUCTOR: {
        TdApi.InlineKeyboardButton button = new TdApi.InlineKeyboardButton(renderedButton.label.getText(), 0, renderedButton.button.style, type);
        TGInlineKeyboard keyboard = new TGInlineKeyboard(this, true);
        keyboard.setViewProvider(currentViews);
        keyboard.set(msg.id, new TdApi.ReplyMarkupInlineKeyboard(new TdApi.InlineKeyboardButton[][] {{button}}, false), getContentWidth(), getContentWidth());
        keyboard.clickFirstButton(view);
        break;
      }
      // endregion
    }
  }

  private void handleMapClick (@NonNull RenderedBlock mapBlock) {
    if (mapBlock.mapLocation == null) {
      return;
    }
    double lat = mapBlock.mapLocation.latitude;
    double lon = mapBlock.mapLocation.longitude;
    if (!tdlib.ui().openMap(controller(), new MapController.Args(lat, lon))) {
      Intents.openMap(lat, lon);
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
        RenderedButton btn = findButtonAt(blocks, x, y);
        if (btn != null) {
          pressedButton = btn;
          touchDownX = x;
          touchDownY = y;
          view.invalidate();
          return true;
        }
        RenderedBlock details = findDetailsHeaderAt(blocks, x, y);
        if (details != null) {
          pressedDetails = details;
          touchDownX = x;
          touchDownY = y;
          view.invalidate();
          return true;
        }
        RenderedBlock map = findMapAt(blocks, x, y);
        if (map != null) {
          pressedMap = map;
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
        if (pressedDetails != null) {
          if (!pressedDetails.headerBounds.contains(x, y) || Math.hypot(x - touchDownX, y - touchDownY) > Screen.getTouchSlop()) {
            pressedDetails = null;
            view.invalidate();
          }
          return true;
        }
        if (pressedMap != null) {
          if (!pressedMap.mapBounds.contains(x, y) || Math.hypot(x - touchDownX, y - touchDownY) > Screen.getTouchSlop()) {
            pressedMap = null;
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
        if (pressedDetails != null) {
          RenderedBlock clicked = pressedDetails;
          pressedDetails = null;
          if (clicked.headerBounds.contains(x, y)) {
            clicked.isOpen = !clicked.isOpen;
            rebuildAndUpdateContent();
            invalidateContentReceiver();
            invalidateTextMediaReceiver();
          } else {
            view.invalidate();
          }
          return true;
        }
        if (pressedMap != null) {
          RenderedBlock clicked = pressedMap;
          pressedMap = null;
          view.invalidate();
          if (clicked.mapBounds.contains(x, y)) {
            handleMapClick(clicked);
          }
          return true;
        }
        break;
      }
      case MotionEvent.ACTION_CANCEL: {
        if (pressedButton != null || pressedDetails != null || pressedMap != null) {
          pressedButton = null;
          pressedDetails = null;
          pressedMap = null;
          view.invalidate();
          return true;
        }
        break;
      }
    }

    return dispatchTouchToBlocks(blocks, view, e);
  }

  private boolean dispatchTouchToBlocks (List<RenderedBlock> list, MessageView view, MotionEvent e) {
    for (RenderedBlock block : list) {
      if (block.mediaWrapper != null && block.mediaWrapper.onTouchEvent(view, e)) {
        return true;
      }
      if (block.collageTiles != null) {
        for (RenderedCollageTile tile : block.collageTiles) {
          if (tile.mediaWrapper.onTouchEvent(view, e)) {
            return true;
          }
        }
      }
      if (block.textWrapper != null && block.type != RichMessageConverter.RichBlock.TYPE_DETAILS && block.textWrapper.onTouchEvent(view, e)) {
        return true;
      }
      if (block.creditWrapper != null && block.creditWrapper.onTouchEvent(view, e)) {
        return true;
      }
      if (block.captionWrapper != null && block.captionWrapper.onTouchEvent(view, e)) {
        return true;
      }
      if (block.checklistItems != null) {
        for (RenderedChecklistItem item : block.checklistItems) {
          if (item.textWrapper.onTouchEvent(view, e)) {
            return true;
          }
        }
      }
      if (block.tableRows != null) {
        for (RenderedTableRow row : block.tableRows) {
          for (RenderedTableCell cell : row.cells) {
            if (cell.textWrapper.onTouchEvent(view, e)) {
              return true;
            }
          }
        }
      }
      if (block.type == RichMessageConverter.RichBlock.TYPE_DETAILS && block.isOpen && block.childBlocks != null) {
        if (dispatchTouchToBlocks(block.childBlocks, view, e)) {
          return true;
        }
      }
    }
    return false;
  }

  @Override
  public boolean performLongPress (View view, float x, float y) {
    RenderedButton btn = pressedButton != null ? pressedButton : findButtonAt(blocks, x, y);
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
    if (dispatchLongPressToBlocks(blocks, view)) {
      return true;
    }
    return res;
  }

  private boolean dispatchLongPressToBlocks (List<RenderedBlock> list, View view) {
    for (RenderedBlock block : list) {
      if (block.mediaWrapper != null && block.mediaWrapper.performLongPress(view)) {
        return true;
      }
      if (block.collageTiles != null) {
        for (RenderedCollageTile tile : block.collageTiles) {
          if (tile.mediaWrapper.performLongPress(view)) {
            return true;
          }
        }
      }
      if (block.textWrapper != null && block.textWrapper.performLongPress(view)) {
        return true;
      }
      if (block.creditWrapper != null && block.creditWrapper.performLongPress(view)) {
        return true;
      }
      if (block.captionWrapper != null && block.captionWrapper.performLongPress(view)) {
        return true;
      }
      if (block.checklistItems != null) {
        for (RenderedChecklistItem item : block.checklistItems) {
          if (item.textWrapper.performLongPress(view)) {
            return true;
          }
        }
      }
      if (block.tableRows != null) {
        for (RenderedTableRow row : block.tableRows) {
          for (RenderedTableCell cell : row.cells) {
            if (cell.textWrapper.performLongPress(view)) {
              return true;
            }
          }
        }
      }
      if (block.type == RichMessageConverter.RichBlock.TYPE_DETAILS && block.isOpen && block.childBlocks != null) {
        if (dispatchLongPressToBlocks(block.childBlocks, view)) {
          return true;
        }
      }
    }
    return false;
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
