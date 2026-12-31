/*
 * This file is part of OldGramX, licensed under GPLv3.
 */
package org.oldgramx.ogx.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.drinkless.tdlib.TdApi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import me.vkryl.core.StringUtils;

/**
 * Converts Telegram {@link TdApi.RichMessage} ({@link TdApi.PageBlock} / {@link TdApi.RichText})
 * into either structured visual blocks ({@link RichBlock}) for rich native rendering
 * (collages, photos, videos, animations, 6-level headings, checklists, collapsible details,
 * pull quotes, bordered tables, maps, math formulas, dividers, colored full & inline pill buttons,
 * footers, formatted text/quotes/code/lists) or a flat {@link TdApi.FormattedText} for copy/preview.
 */
public final class RichMessageConverter {
  private static final String DIVIDER_LINE = "──────────";

  private RichMessageConverter () { }

  public static final class ChecklistItem {
    public final boolean isChecked;
    public final @NonNull TdApi.FormattedText text;

    public ChecklistItem (boolean isChecked, @NonNull TdApi.FormattedText text) {
      this.isChecked = isChecked;
      this.text = text;
    }
  }

  public static final class TableCell {
    public final @NonNull TdApi.FormattedText text;
    public final boolean isHeader;
    public final int colspan;
    public final int rowspan;
    public final @Nullable TdApi.PageBlockHorizontalAlignment align;

    public TableCell (
      @NonNull TdApi.FormattedText text,
      boolean isHeader,
      int colspan,
      int rowspan,
      @Nullable TdApi.PageBlockHorizontalAlignment align
    ) {
      this.text = text;
      this.isHeader = isHeader;
      this.colspan = Math.max(1, colspan);
      this.rowspan = Math.max(1, rowspan);
      this.align = align;
    }
  }

  public static final class TableData {
    public final @Nullable TdApi.FormattedText caption;
    public final boolean isBordered;
    public final boolean isStriped;
    public final boolean isCompact;
    public final @NonNull List<List<TableCell>> rows;

    public TableData (
      @Nullable TdApi.FormattedText caption,
      boolean isBordered,
      boolean isStriped,
      boolean isCompact,
      @NonNull List<List<TableCell>> rows
    ) {
      this.caption = caption;
      this.isBordered = isBordered;
      this.isStriped = isStriped;
      this.isCompact = isCompact;
      this.rows = rows;
    }
  }

  public static final class RichBlock {
    public static final int TYPE_TEXT = 0;
    public static final int TYPE_HEADING = 1;
    public static final int TYPE_PHOTO = 2;
    public static final int TYPE_VIDEO = 3;
    public static final int TYPE_ANIMATION = 4;
    public static final int TYPE_DIVIDER = 5;
    public static final int TYPE_BUTTON_ROW = 6;
    public static final int TYPE_COLLAGE = 7;
    public static final int TYPE_CHECKLIST = 8;
    public static final int TYPE_DETAILS = 9;
    public static final int TYPE_PULL_QUOTE = 10;
    public static final int TYPE_TABLE = 11;
    public static final int TYPE_MAP = 12;
    public static final int TYPE_MATH = 13;
    public static final int TYPE_FOOTER = 14;

    public final int type;
    public @Nullable TdApi.FormattedText text;
    public @Nullable TdApi.FormattedText credit;
    public int headingLevel; // 1..6 (1 = largest)
    public @Nullable TdApi.Photo photo;
    public @Nullable TdApi.Video video;
    public @Nullable TdApi.Animation animation;
    public @Nullable String url;
    public boolean hasSpoiler;
    public @Nullable TdApi.InlineButton[] buttons;
    public @Nullable TdApi.PageBlockHorizontalAlignment align;
    public boolean compactButtons;
    public @Nullable List<RichBlock> children;
    public @Nullable List<ChecklistItem> checklistItems;
    public boolean isOpen;
    public @Nullable TableData table;
    public @Nullable TdApi.Location location;
    public int mapZoom;
    public int mapWidth;
    public int mapHeight;

    private RichBlock (int type) {
      this.type = type;
    }

    static RichBlock text (@NonNull TdApi.FormattedText text) {
      RichBlock b = new RichBlock(TYPE_TEXT);
      b.text = text;
      return b;
    }

    static RichBlock heading (@NonNull TdApi.FormattedText text, int level) {
      RichBlock b = new RichBlock(TYPE_HEADING);
      b.text = text;
      b.headingLevel = Math.max(1, Math.min(6, level));
      return b;
    }

    static RichBlock photo (@NonNull TdApi.Photo photo, @Nullable TdApi.FormattedText caption, @Nullable String url, boolean hasSpoiler) {
      RichBlock b = new RichBlock(TYPE_PHOTO);
      b.photo = photo;
      b.text = caption;
      b.url = url;
      b.hasSpoiler = hasSpoiler;
      return b;
    }

    static RichBlock video (@NonNull TdApi.Video video, @Nullable TdApi.FormattedText caption, boolean hasSpoiler) {
      RichBlock b = new RichBlock(TYPE_VIDEO);
      b.video = video;
      b.text = caption;
      b.hasSpoiler = hasSpoiler;
      return b;
    }

    static RichBlock animation (@NonNull TdApi.Animation animation, @Nullable TdApi.FormattedText caption, boolean hasSpoiler) {
      RichBlock b = new RichBlock(TYPE_ANIMATION);
      b.animation = animation;
      b.text = caption;
      b.hasSpoiler = hasSpoiler;
      return b;
    }

    static RichBlock collage (@NonNull List<RichBlock> items, @Nullable TdApi.FormattedText caption) {
      RichBlock b = new RichBlock(TYPE_COLLAGE);
      b.children = items;
      b.text = caption;
      return b;
    }

    static RichBlock divider () {
      return new RichBlock(TYPE_DIVIDER);
    }

    static RichBlock buttonRow (@NonNull TdApi.InlineButton[] buttons, @Nullable TdApi.PageBlockHorizontalAlignment align, boolean compact) {
      RichBlock b = new RichBlock(TYPE_BUTTON_ROW);
      b.buttons = buttons;
      b.align = align;
      b.compactButtons = compact;
      return b;
    }

    static RichBlock checklist (@NonNull List<ChecklistItem> items) {
      RichBlock b = new RichBlock(TYPE_CHECKLIST);
      b.checklistItems = items;
      return b;
    }

    static RichBlock details (@NonNull TdApi.FormattedText header, @NonNull List<RichBlock> children, boolean isOpen) {
      RichBlock b = new RichBlock(TYPE_DETAILS);
      b.text = header;
      b.children = children;
      b.isOpen = isOpen;
      return b;
    }

    static RichBlock pullQuote (@Nullable TdApi.FormattedText text, @Nullable TdApi.FormattedText credit) {
      RichBlock b = new RichBlock(TYPE_PULL_QUOTE);
      b.text = text;
      b.credit = credit;
      return b;
    }

    static RichBlock table (@NonNull TableData table) {
      RichBlock b = new RichBlock(TYPE_TABLE);
      b.table = table;
      return b;
    }

    static RichBlock map (@NonNull TdApi.Location location, int zoom, int width, int height, @Nullable TdApi.FormattedText caption) {
      RichBlock b = new RichBlock(TYPE_MAP);
      b.location = location;
      b.mapZoom = zoom;
      b.mapWidth = width;
      b.mapHeight = height;
      b.text = caption;
      return b;
    }

    static RichBlock math (@NonNull TdApi.FormattedText formattedExpression) {
      RichBlock b = new RichBlock(TYPE_MATH);
      b.text = formattedExpression;
      return b;
    }

    static RichBlock footer (@NonNull TdApi.FormattedText text) {
      RichBlock b = new RichBlock(TYPE_FOOTER);
      b.text = text;
      return b;
    }
  }

  @NonNull
  public static TdApi.FormattedText richTextToFormattedText (@Nullable TdApi.RichText richText, boolean forceBold) {
    if (richText == null) {
      return new TdApi.FormattedText("", new TdApi.TextEntity[0]);
    }
    Builder b = new Builder();
    int start = 0;
    b.appendRichText(richText, false);
    if (forceBold && b.sb.length() > start) {
      b.addEntity(start, b.sb.length(), new TdApi.TextEntityTypeBold());
    }
    return b.build();
  }

  @NonNull
  public static List<RichBlock> toVisualBlocks (@Nullable TdApi.RichMessage richMessage) {
    List<RichBlock> out = new ArrayList<>();
    if (richMessage == null || richMessage.blocks == null || richMessage.blocks.length == 0) {
      return out;
    }
    Builder pendingText = new Builder();
    collectVisualBlocks(richMessage.blocks, out, pendingText);
    flushPendingText(out, pendingText);
    return out;
  }

  private static void flushPendingText (List<RichBlock> out, Builder pendingText) {
    TdApi.FormattedText text = pendingText.build();
    if (!StringUtils.isEmpty(text.text)) {
      out.add(RichBlock.text(text));
    }
    pendingText.reset();
  }

  // region @MadeByLLM("gpt-5", id = "rich-inline-buttons")
  private static boolean containsRichTextButton (@Nullable TdApi.RichText richText) {
    if (richText == null) {
      return false;
    }
    switch (richText.getConstructor()) {
      case TdApi.RichTextButton.CONSTRUCTOR:
        return ((TdApi.RichTextButton) richText).button != null;
      case TdApi.RichTexts.CONSTRUCTOR: {
        TdApi.RichText[] texts = ((TdApi.RichTexts) richText).texts;
        if (texts != null) {
          for (TdApi.RichText child : texts) {
            if (containsRichTextButton(child)) {
              return true;
            }
          }
        }
        return false;
      }
      case TdApi.RichTextBold.CONSTRUCTOR:
        return containsRichTextButton(((TdApi.RichTextBold) richText).text);
      case TdApi.RichTextItalic.CONSTRUCTOR:
        return containsRichTextButton(((TdApi.RichTextItalic) richText).text);
      case TdApi.RichTextUnderline.CONSTRUCTOR:
        return containsRichTextButton(((TdApi.RichTextUnderline) richText).text);
      case TdApi.RichTextStrikethrough.CONSTRUCTOR:
        return containsRichTextButton(((TdApi.RichTextStrikethrough) richText).text);
      case TdApi.RichTextSpoiler.CONSTRUCTOR:
        // A button row cannot conceal a spoiler. Keep its label in the formatted text.
        return false;
      default:
        return false;
    }
  }

  private static void collectInlineButtons (
    @Nullable TdApi.RichText richText,
    List<RichBlock> out,
    Builder pendingText,
    List<TdApi.InlineButton> pendingButtons,
    List<TdApi.TextEntity> styles
  ) {
    if (richText == null) {
      return;
    }
    if (richText.getConstructor() == TdApi.RichTextButton.CONSTRUCTOR) {
      TdApi.InlineButton button = ((TdApi.RichTextButton) richText).button;
      if (button != null) {
        // Split each enclosing style at the button and resume it in the next text block.
        for (TdApi.TextEntity style : styles) {
          pendingText.addEntity(style.offset, pendingText.sb.length(), style.type);
          style.offset = 0;
        }
        flushPendingText(out, pendingText);
        pendingButtons.add(button);
      }
      return;
    }
    if (richText.getConstructor() == TdApi.RichTexts.CONSTRUCTOR) {
      TdApi.RichText[] texts = ((TdApi.RichTexts) richText).texts;
      if (texts != null) {
        for (TdApi.RichText child : texts) {
          collectInlineButtons(child, out, pendingText, pendingButtons, styles);
        }
      }
      return;
    }
    TdApi.RichText inner;
    TdApi.TextEntityType type;
    if (richText instanceof TdApi.RichTextBold bold) {
      inner = bold.text;
      type = new TdApi.TextEntityTypeBold();
    } else if (richText instanceof TdApi.RichTextItalic italic) {
      inner = italic.text;
      type = new TdApi.TextEntityTypeItalic();
    } else if (richText instanceof TdApi.RichTextUnderline underline) {
      inner = underline.text;
      type = new TdApi.TextEntityTypeUnderline();
    } else if (richText instanceof TdApi.RichTextStrikethrough strikethrough) {
      inner = strikethrough.text;
      type = new TdApi.TextEntityTypeStrikethrough();
    } else {
      if (Builder.isRichTextEmpty(richText)) {
        return;
      }
      if (!pendingButtons.isEmpty()) {
        out.add(RichBlock.buttonRow(pendingButtons.toArray(new TdApi.InlineButton[0]), null, true));
        pendingButtons.clear();
      }
      pendingText.appendRichText(richText, false);
      return;
    }
    TdApi.TextEntity style = new TdApi.TextEntity(pendingText.sb.length(), 0, type);
    styles.add(style);
    collectInlineButtons(inner, out, pendingText, pendingButtons, styles);
    styles.remove(styles.size() - 1);
    pendingText.addEntity(style.offset, pendingText.sb.length(), type);
  }
  // endregion

  private static void collectMediaChildren (@Nullable TdApi.PageBlock[] blocks, List<RichBlock> mediaOut) {
    if (blocks == null) {
      return;
    }
    for (TdApi.PageBlock b : blocks) {
      if (b == null) {
        continue;
      }
      switch (b.getConstructor()) {
        case TdApi.PageBlockPhoto.CONSTRUCTOR: {
          TdApi.PageBlockPhoto p = (TdApi.PageBlockPhoto) b;
          if (p.photo != null) {
            mediaOut.add(RichBlock.photo(p.photo, buildCaptionFormattedText(p.caption, p.url), p.url, p.hasSpoiler));
          }
          break;
        }
        case TdApi.PageBlockVideo.CONSTRUCTOR: {
          TdApi.PageBlockVideo v = (TdApi.PageBlockVideo) b;
          if (v.video != null) {
            mediaOut.add(RichBlock.video(v.video, buildCaptionFormattedText(v.caption, null), v.hasSpoiler));
          }
          break;
        }
        case TdApi.PageBlockAnimation.CONSTRUCTOR: {
          TdApi.PageBlockAnimation a = (TdApi.PageBlockAnimation) b;
          if (a.animation != null) {
            mediaOut.add(RichBlock.animation(a.animation, buildCaptionFormattedText(a.caption, null), a.hasSpoiler));
          }
          break;
        }
        case TdApi.PageBlockCover.CONSTRUCTOR: {
          TdApi.PageBlock cover = ((TdApi.PageBlockCover) b).cover;
          if (cover != null) {
            collectMediaChildren(new TdApi.PageBlock[] {cover}, mediaOut);
          }
          break;
        }
        default:
          break;
      }
    }
  }

  private static void collectVisualBlocks (
    @Nullable TdApi.PageBlock[] blocks,
    List<RichBlock> out,
    Builder pendingText
  ) {
    if (blocks == null) {
      return;
    }
    for (TdApi.PageBlock block : blocks) {
      if (block == null) {
        continue;
      }
      switch (block.getConstructor()) {
        case TdApi.PageBlockCover.CONSTRUCTOR: {
          TdApi.PageBlock cover = ((TdApi.PageBlockCover) block).cover;
          if (cover != null) {
            collectVisualBlocks(new TdApi.PageBlock[] {cover}, out, pendingText);
          }
          break;
        }
        case TdApi.PageBlockPhoto.CONSTRUCTOR: {
          TdApi.PageBlockPhoto p = (TdApi.PageBlockPhoto) block;
          if (p.photo != null) {
            flushPendingText(out, pendingText);
            TdApi.FormattedText caption = buildCaptionFormattedText(p.caption, p.url);
            out.add(RichBlock.photo(p.photo, caption, p.url, p.hasSpoiler));
          } else {
            pendingText.appendBlock(block, 0, false);
          }
          break;
        }
        case TdApi.PageBlockVideo.CONSTRUCTOR: {
          TdApi.PageBlockVideo v = (TdApi.PageBlockVideo) block;
          if (v.video != null) {
            flushPendingText(out, pendingText);
            TdApi.FormattedText caption = buildCaptionFormattedText(v.caption, null);
            out.add(RichBlock.video(v.video, caption, v.hasSpoiler));
          } else {
            pendingText.appendBlock(block, 0, false);
          }
          break;
        }
        case TdApi.PageBlockAnimation.CONSTRUCTOR: {
          TdApi.PageBlockAnimation a = (TdApi.PageBlockAnimation) block;
          if (a.animation != null) {
            flushPendingText(out, pendingText);
            TdApi.FormattedText caption = buildCaptionFormattedText(a.caption, null);
            out.add(RichBlock.animation(a.animation, caption, a.hasSpoiler));
          } else {
            pendingText.appendBlock(block, 0, false);
          }
          break;
        }
        case TdApi.PageBlockCollage.CONSTRUCTOR: {
          TdApi.PageBlockCollage collage = (TdApi.PageBlockCollage) block;
          List<RichBlock> items = new ArrayList<>();
          collectMediaChildren(collage.blocks, items);
          TdApi.FormattedText cap = buildCaptionFormattedText(collage.caption, null);
          if (items.size() > 1) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.collage(items, cap));
          } else if (items.size() == 1) {
            flushPendingText(out, pendingText);
            RichBlock single = items.get(0);
            if (single.text == null && cap != null) {
              single.text = cap;
            }
            out.add(single);
          } else {
            collectVisualBlocks(collage.blocks, out, pendingText);
            if (cap != null && !StringUtils.isEmpty(cap.text)) {
              flushPendingText(out, pendingText);
              out.add(RichBlock.footer(cap));
            }
          }
          break;
        }
        case TdApi.PageBlockSlideshow.CONSTRUCTOR: {
          TdApi.PageBlockSlideshow slideshow = (TdApi.PageBlockSlideshow) block;
          List<RichBlock> items = new ArrayList<>();
          collectMediaChildren(slideshow.blocks, items);
          TdApi.FormattedText cap = buildCaptionFormattedText(slideshow.caption, null);
          if (items.size() > 1) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.collage(items, cap));
          } else if (items.size() == 1) {
            flushPendingText(out, pendingText);
            RichBlock single = items.get(0);
            if (single.text == null && cap != null) {
              single.text = cap;
            }
            out.add(single);
          } else {
            collectVisualBlocks(slideshow.blocks, out, pendingText);
            if (cap != null && !StringUtils.isEmpty(cap.text)) {
              flushPendingText(out, pendingText);
              out.add(RichBlock.footer(cap));
            }
          }
          break;
        }
        case TdApi.PageBlockTitle.CONSTRUCTOR: {
          TdApi.FormattedText t = richTextToFormattedText(((TdApi.PageBlockTitle) block).title, true);
          if (!StringUtils.isEmpty(t.text)) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.heading(t, 1));
          }
          break;
        }
        case TdApi.PageBlockSubtitle.CONSTRUCTOR: {
          TdApi.FormattedText t = richTextToFormattedText(((TdApi.PageBlockSubtitle) block).subtitle, true);
          if (!StringUtils.isEmpty(t.text)) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.heading(t, 2));
          }
          break;
        }
        case TdApi.PageBlockHeader.CONSTRUCTOR: {
          TdApi.FormattedText t = richTextToFormattedText(((TdApi.PageBlockHeader) block).header, true);
          if (!StringUtils.isEmpty(t.text)) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.heading(t, 2));
          }
          break;
        }
        case TdApi.PageBlockSubheader.CONSTRUCTOR: {
          TdApi.FormattedText t = richTextToFormattedText(((TdApi.PageBlockSubheader) block).subheader, true);
          if (!StringUtils.isEmpty(t.text)) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.heading(t, 3));
          }
          break;
        }
        case TdApi.PageBlockSectionHeading.CONSTRUCTOR: {
          TdApi.PageBlockSectionHeading sh = (TdApi.PageBlockSectionHeading) block;
          TdApi.FormattedText t = richTextToFormattedText(sh.text, true);
          if (!StringUtils.isEmpty(t.text)) {
            flushPendingText(out, pendingText);
            int level = Math.max(1, Math.min(6, sh.size));
            out.add(RichBlock.heading(t, level));
          }
          break;
        }
        case TdApi.PageBlockDivider.CONSTRUCTOR: {
          flushPendingText(out, pendingText);
          out.add(RichBlock.divider());
          break;
        }
        case TdApi.PageBlockButtonRow.CONSTRUCTOR: {
          TdApi.PageBlockButtonRow row = (TdApi.PageBlockButtonRow) block;
          if (row.buttons != null && row.buttons.length > 0) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.buttonRow(row.buttons, row.align, false));
          }
          break;
        }
        case TdApi.PageBlockParagraph.CONSTRUCTOR: {
          TdApi.RichText text = ((TdApi.PageBlockParagraph) block).text;
          if (containsRichTextButton(text)) {
            flushPendingText(out, pendingText);
            List<TdApi.InlineButton> inlineButtons = new ArrayList<>();
            // region @MadeByLLM("gpt-5", id = "rich-inline-buttons")
            collectInlineButtons(text, out, pendingText, inlineButtons, new ArrayList<>());
            // endregion
            if (!inlineButtons.isEmpty()) {
              out.add(RichBlock.buttonRow(inlineButtons.toArray(new TdApi.InlineButton[0]), null, true));
            }
            flushPendingText(out, pendingText);
          } else {
            pendingText.appendBlock(block, 0, false);
          }
          break;
        }
        case TdApi.PageBlockList.CONSTRUCTOR: {
          TdApi.PageBlockList list = (TdApi.PageBlockList) block;
          if (list.items != null && list.items.length > 0) {
            boolean hasAnyCheckbox = false;
            for (TdApi.PageBlockListItem item : list.items) {
              if (item != null && item.hasCheckbox) {
                hasAnyCheckbox = true;
                break;
              }
            }
            if (hasAnyCheckbox) {
              flushPendingText(out, pendingText);
              List<ChecklistItem> checklistItems = new ArrayList<>();
              for (TdApi.PageBlockListItem item : list.items) {
                if (item == null) {
                  continue;
                }
                Builder ib = new Builder();
                ib.appendListItemBlocks(item.blocks, 0, false);
                TdApi.FormattedText ft = ib.build();
                if (item.hasCheckbox) {
                  checklistItems.add(new ChecklistItem(item.isChecked, ft));
                } else if (!StringUtils.isEmpty(ft.text)) {
                  if (!checklistItems.isEmpty()) {
                    out.add(RichBlock.checklist(checklistItems));
                    checklistItems = new ArrayList<>();
                  }
                  out.add(RichBlock.text(ft));
                }
              }
              if (!checklistItems.isEmpty()) {
                out.add(RichBlock.checklist(checklistItems));
              }
              break;
            }
          }
          pendingText.appendBlock(block, 0, false);
          break;
        }
        case TdApi.PageBlockDetails.CONSTRUCTOR: {
          TdApi.PageBlockDetails details = (TdApi.PageBlockDetails) block;
          TdApi.FormattedText header = richTextToFormattedText(details.header, false);
          List<RichBlock> childBlocks = new ArrayList<>();
          Builder childPending = new Builder();
          collectVisualBlocks(details.blocks, childBlocks, childPending);
          flushPendingText(childBlocks, childPending);
          if (!StringUtils.isEmpty(header.text) || !childBlocks.isEmpty()) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.details(header, childBlocks, details.isOpen));
          }
          break;
        }
        case TdApi.PageBlockPullQuote.CONSTRUCTOR: {
          TdApi.PageBlockPullQuote pq = (TdApi.PageBlockPullQuote) block;
          TdApi.FormattedText quoteText = richTextToFormattedText(pq.text, false);
          TdApi.FormattedText creditText = richTextToFormattedText(pq.credit, false);
          if (!StringUtils.isEmpty(quoteText.text) || !StringUtils.isEmpty(creditText.text)) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.pullQuote(
              StringUtils.isEmpty(quoteText.text) ? null : quoteText,
              StringUtils.isEmpty(creditText.text) ? null : creditText
            ));
          }
          break;
        }
        case TdApi.PageBlockTable.CONSTRUCTOR: {
          TdApi.PageBlockTable t = (TdApi.PageBlockTable) block;
          if (t.cells != null && t.cells.length > 0) {
            List<List<TableCell>> rows = new ArrayList<>(t.cells.length);
            for (TdApi.PageBlockTableCell[] rawRow : t.cells) {
              if (rawRow == null || rawRow.length == 0) {
                continue;
              }
              List<TableCell> cells = new ArrayList<>(rawRow.length);
              for (TdApi.PageBlockTableCell rawCell : rawRow) {
                if (rawCell == null) {
                  cells.add(new TableCell(new TdApi.FormattedText("", new TdApi.TextEntity[0]), false, 1, 1, null));
                } else {
                  TdApi.FormattedText ft = richTextToFormattedText(rawCell.text, rawCell.isHeader);
                  cells.add(new TableCell(ft, rawCell.isHeader, rawCell.colspan, rawCell.rowspan, rawCell.align));
                }
              }
              rows.add(cells);
            }
            if (!rows.isEmpty()) {
              flushPendingText(out, pendingText);
              TdApi.FormattedText caption = !Builder.isRichTextEmpty(t.caption) ? richTextToFormattedText(t.caption, true) : null;
              out.add(RichBlock.table(new TableData(caption, t.isBordered, t.isStriped, t.isCompact, rows)));
            }
          }
          break;
        }
        case TdApi.PageBlockMap.CONSTRUCTOR: {
          TdApi.PageBlockMap map = (TdApi.PageBlockMap) block;
          if (map.location != null) {
            flushPendingText(out, pendingText);
            TdApi.FormattedText cap = buildCaptionFormattedText(map.caption, null);
            out.add(RichBlock.map(map.location, map.zoom, map.width, map.height, cap));
          } else {
            pendingText.appendBlock(block, 0, false);
          }
          break;
        }
        case TdApi.PageBlockMathematicalExpression.CONSTRUCTOR: {
          String expr = ((TdApi.PageBlockMathematicalExpression) block).expression;
          if (!StringUtils.isEmpty(expr)) {
            flushPendingText(out, pendingText);
            String pretty = prettifyMath(expr);
            out.add(RichBlock.math(new TdApi.FormattedText(pretty, new TdApi.TextEntity[0])));
          }
          break;
        }
        case TdApi.PageBlockFooter.CONSTRUCTOR: {
          TdApi.FormattedText footer = richTextToFormattedText(((TdApi.PageBlockFooter) block).footer, false);
          if (!StringUtils.isEmpty(footer.text)) {
            flushPendingText(out, pendingText);
            out.add(RichBlock.footer(footer));
          }
          break;
        }
        default: {
          pendingText.appendBlock(block, 0, false);
          break;
        }
      }
    }
  }

  @NonNull
  public static String prettifyMath (@NonNull String expr) {
    String s = expr.trim();
    if (s.startsWith("$$") && s.endsWith("$$") && s.length() > 4) {
      s = s.substring(2, s.length() - 2).trim();
    } else if (s.startsWith("$") && s.endsWith("$") && s.length() > 2) {
      s = s.substring(1, s.length() - 1).trim();
    }
    // region @MadeByLLM("gpt-6.3-astra", id = "math-command-names")
    java.util.regex.Matcher commands = java.util.regex.Pattern.compile("\\\\[a-zA-Z]+").matcher(s);
    StringBuffer converted = new StringBuffer();
    while (commands.find()) {
      String symbol = switch (commands.group()) {
        case "\\times" -> "×";
        case "\\cdot" -> "·";
        case "\\div" -> "÷";
        case "\\pm" -> "±";
        case "\\mp" -> "∓";
        case "\\neq" -> "≠";
        case "\\ne" -> "≠";
        case "\\leq" -> "≤";
        case "\\le" -> "≤";
        case "\\geq" -> "≥";
        case "\\ge" -> "≥";
        case "\\approx" -> "≈";
        case "\\equiv" -> "≡";
        case "\\infty" -> "∞";
        case "\\sqrt" -> "√";
        case "\\sum" -> "∑";
        case "\\prod" -> "∏";
        case "\\int" -> "∫";
        case "\\partial" -> "∂";
        case "\\nabla" -> "∇";
        case "\\rightarrow" -> "→";
        case "\\leftarrow" -> "←";
        case "\\Rightarrow" -> "⇒";
        case "\\Leftrightarrow" -> "⇔";
        case "\\alpha" -> "α";
        case "\\beta" -> "β";
        case "\\gamma" -> "γ";
        case "\\delta" -> "δ";
        case "\\Delta" -> "Δ";
        case "\\theta" -> "θ";
        case "\\lambda" -> "λ";
        case "\\mu" -> "μ";
        case "\\pi" -> "π";
        case "\\sigma" -> "σ";
        case "\\Sigma" -> "Σ";
        case "\\phi" -> "φ";
        case "\\omega" -> "ω";
        case "\\Omega" -> "Ω";
        default -> commands.group();
      };
      commands.appendReplacement(converted, java.util.regex.Matcher.quoteReplacement(symbol));
    }
    s = commands.appendTail(converted).toString()
      .replace("\\,", " ")
      .replace("\\;", " ")
      .replace("\\ ", " ");
    // endregion

    // Convert simple ^x / ^{xyz} superscripts and _x / _{xyz} subscripts
    StringBuilder out = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '^' && i + 1 < s.length()) {
        if (s.charAt(i + 1) == '{') {
          int close = s.indexOf('}', i + 2);
          if (close > i + 2) {
            out.append(toSuperscript(s.substring(i + 2, close)));
            i = close;
            continue;
          }
        } else {
          out.append(toSuperscript(String.valueOf(s.charAt(i + 1))));
          i++;
          continue;
        }
      } else if (c == '_' && i + 1 < s.length()) {
        if (s.charAt(i + 1) == '{') {
          int close = s.indexOf('}', i + 2);
          if (close > i + 2) {
            out.append(toSubscript(s.substring(i + 2, close)));
            i = close;
            continue;
          }
        } else {
          out.append(toSubscript(String.valueOf(s.charAt(i + 1))));
          i++;
          continue;
        }
      } else if (c == '{' || c == '}') {
        continue;
      }
      out.append(c);
    }
    return out.toString().replaceAll("\\s*=\\s*", " = ");
  }

  private static String toSuperscript (String in) {
    StringBuilder sb = new StringBuilder(in.length());
    for (int i = 0; i < in.length(); i++) {
      char c = in.charAt(i);
      switch (c) {
        case '0': sb.append('⁰'); break;
        case '1': sb.append('¹'); break;
        case '2': sb.append('²'); break;
        case '3': sb.append('³'); break;
        case '4': sb.append('⁴'); break;
        case '5': sb.append('⁵'); break;
        case '6': sb.append('⁶'); break;
        case '7': sb.append('⁷'); break;
        case '8': sb.append('⁸'); break;
        case '9': sb.append('⁹'); break;
        case '+': sb.append('⁺'); break;
        case '-': sb.append('⁻'); break;
        case '=': sb.append('⁼'); break;
        case '(': sb.append('⁽'); break;
        case ')': sb.append('⁾'); break;
        case 'n': sb.append('ⁿ'); break;
        case 'i': sb.append('ⁱ'); break;
        default: sb.append(c); break;
      }
    }
    return sb.toString();
  }

  private static String toSubscript (String in) {
    StringBuilder sb = new StringBuilder(in.length());
    for (int i = 0; i < in.length(); i++) {
      char c = in.charAt(i);
      switch (c) {
        case '0': sb.append('₀'); break;
        case '1': sb.append('₁'); break;
        case '2': sb.append('₂'); break;
        case '3': sb.append('₃'); break;
        case '4': sb.append('₄'); break;
        case '5': sb.append('₅'); break;
        case '6': sb.append('₆'); break;
        case '7': sb.append('₇'); break;
        case '8': sb.append('₈'); break;
        case '9': sb.append('₉'); break;
        case '+': sb.append('₊'); break;
        case '-': sb.append('₋'); break;
        case '=': sb.append('₌'); break;
        case '(': sb.append('₍'); break;
        case ')': sb.append('₎'); break;
        default: sb.append(c); break;
      }
    }
    return sb.toString();
  }

  @Nullable
  private static TdApi.FormattedText buildCaptionFormattedText (@Nullable TdApi.PageBlockCaption caption, @Nullable String url) {
    if (caption == null && StringUtils.isEmpty(url)) {
      return null;
    }
    Builder b = new Builder();
    if (caption != null) {
      if (!Builder.isRichTextEmpty(caption.text)) {
        b.appendRichText(caption.text, false);
      }
      if (!Builder.isRichTextEmpty(caption.credit)) {
        if (b.sb.length() > 0) {
          b.sb.append(" — ");
        }
        int cStart = b.sb.length();
        b.appendRichText(caption.credit, false);
        b.addEntity(cStart, b.sb.length(), new TdApi.TextEntityTypeItalic());
      }
    }
    if (!StringUtils.isEmpty(url)) {
      if (b.sb.length() > 0) {
        if (b.entities.isEmpty()) {
          b.addEntity(0, b.sb.length(), new TdApi.TextEntityTypeTextUrl(url));
        }
      } else {
        b.sb.append(url);
        b.addEntity(0, b.sb.length(), new TdApi.TextEntityTypeTextUrl(url));
      }
    }
    TdApi.FormattedText res = b.build();
    return StringUtils.isEmpty(res.text) ? null : res;
  }

  @NonNull
  public static TdApi.FormattedText toFormattedText (@Nullable TdApi.RichMessage richMessage) {
    if (richMessage == null || richMessage.blocks == null || richMessage.blocks.length == 0) {
      return new TdApi.FormattedText("", new TdApi.TextEntity[0]);
    }
    Builder b = new Builder();
    b.appendBlocks(richMessage.blocks, 0, false);
    return b.build();
  }

  @NonNull
  public static TdApi.FormattedText toPreviewText (@Nullable TdApi.RichMessage richMessage) {
    TdApi.FormattedText full = toFormattedText(richMessage);
    if (StringUtils.isEmpty(full.text)) {
      return full;
    }
    StringBuilder sb = new StringBuilder(full.text.length());
    int[] map = new int[full.text.length() + 1];
    boolean lastSpace = false;
    for (int i = 0; i < full.text.length(); i++) {
      map[i] = sb.length();
      char c = full.text.charAt(i);
      if (c == '\n' || c == '\r') {
        if (!lastSpace && sb.length() > 0) {
          sb.append(' ');
          lastSpace = true;
        }
      } else {
        sb.append(c);
        lastSpace = (c == ' ');
      }
    }
    map[full.text.length()] = sb.length();
    // region @MadeByLLM("gpt-6.3-astra", id = "preview-entity-trim")
    int leading = 0;
    while (leading < sb.length() && sb.charAt(leading) <= ' ') {
      leading++;
    }
    // endregion
    String text = sb.toString().trim();
    if (text.length() > 200) {
      // region @MadeByLLM("gpt-6.3-astra", id = "preview-surrogate")
      int end = Character.isSurrogatePair(text.charAt(199), text.charAt(200)) ? 199 : 200;
      text = text.substring(0, end);
      // endregion
    }
    List<TdApi.TextEntity> entities = new ArrayList<>();
    if (full.entities != null) {
      for (TdApi.TextEntity e : full.entities) {
        if (isBlockLevelEntity(e.type)) {
          continue;
        }
        int start = Math.max(0, Math.min(e.offset, full.text.length()));
        int end = Math.max(start, Math.min(e.offset + e.length, full.text.length()));
        // region @MadeByLLM("gpt-6.3-astra", id = "preview-entity-trim")
        int newStart = Math.max(0, map[start] - leading);
        int newEnd = Math.min(map[end] - leading, text.length());
        // endregion
        if (newEnd > newStart) {
          entities.add(new TdApi.TextEntity(newStart, newEnd - newStart, e.type));
        }
      }
    }
    return new TdApi.FormattedText(text, entities.toArray(new TdApi.TextEntity[0]));
  }

  // region @MadeByLLM("gpt-5", id = "rich-photo-spoilers")
  @Nullable
  public static TdApi.PageBlockPhoto extractFirstPhoto (@Nullable TdApi.RichMessage richMessage) {
    return richMessage != null ? extractFirstPhoto(richMessage.blocks) : null;
  }

  @Nullable
  private static TdApi.PageBlockPhoto extractFirstPhoto (@Nullable TdApi.PageBlock[] blocks) {
    if (blocks == null) {
      return null;
    }
    for (TdApi.PageBlock block : blocks) {
      while (block instanceof TdApi.PageBlockCover cover) {
        block = cover.cover;
      }
      if (block == null) {
        continue;
      }
      if (block instanceof TdApi.PageBlockPhoto photo && photo.photo != null) {
        return photo;
      }
      TdApi.PageBlock[] children = switch (block.getConstructor()) {
        case TdApi.PageBlockCollage.CONSTRUCTOR -> ((TdApi.PageBlockCollage) block).blocks;
        case TdApi.PageBlockSlideshow.CONSTRUCTOR -> ((TdApi.PageBlockSlideshow) block).blocks;
        case TdApi.PageBlockBlockQuote.CONSTRUCTOR -> ((TdApi.PageBlockBlockQuote) block).blocks;
        case TdApi.PageBlockExpandableBlockQuote.CONSTRUCTOR ->
          ((TdApi.PageBlockExpandableBlockQuote) block).blocks;
        case TdApi.PageBlockDetails.CONSTRUCTOR -> ((TdApi.PageBlockDetails) block).blocks;
        case TdApi.PageBlockEmbeddedPost.CONSTRUCTOR ->
          ((TdApi.PageBlockEmbeddedPost) block).blocks;
        default -> null;
      };
      if (children != null) {
        TdApi.PageBlockPhoto photo = extractFirstPhoto(children);
        if (photo != null) {
          return photo;
        }
      }
    }
    return null;
  }
  // endregion

  private static boolean isBlockLevelEntity (TdApi.TextEntityType type) {
    if (type == null) {
      return false;
    }
    int c = type.getConstructor();
    return c == TdApi.TextEntityTypeBlockQuote.CONSTRUCTOR
      || c == TdApi.TextEntityTypeExpandableBlockQuote.CONSTRUCTOR
      || c == TdApi.TextEntityTypePre.CONSTRUCTOR
      || c == TdApi.TextEntityTypePreCode.CONSTRUCTOR;
  }

  private static final class Builder {
    final StringBuilder sb = new StringBuilder();
    final List<TdApi.TextEntity> entities = new ArrayList<>();

    void reset () {
      sb.setLength(0);
      entities.clear();
    }

    private void ensureBlockBreak (boolean doubleBreak) {
      int len = sb.length();
      if (len == 0) {
        return;
      }
      int trailingNewlines = 0;
      for (int i = len - 1; i >= 0 && sb.charAt(i) == '\n'; i--) {
        trailingNewlines++;
      }
      int target = doubleBreak ? 2 : 1;
      while (trailingNewlines < target) {
        sb.append('\n');
        trailingNewlines++;
      }
    }

    private void appendIndent (int listDepth) {
      for (int i = 0; i < listDepth; i++) {
        sb.append("  ");
      }
    }

    void addEntity (int start, int end, @NonNull TdApi.TextEntityType type) {
      if (end > start && start >= 0 && end <= sb.length()) {
        entities.add(new TdApi.TextEntity(start, end - start, type));
      }
    }

    void appendBlocks (@Nullable TdApi.PageBlock[] blocks, int listDepth, boolean insideQuote) {
      if (blocks == null) {
        return;
      }
      for (TdApi.PageBlock block : blocks) {
        if (block != null) {
          appendBlock(block, listDepth, insideQuote);
        }
      }
    }

    void appendBlock (@NonNull TdApi.PageBlock block, int listDepth, boolean insideQuote) {
      switch (block.getConstructor()) {
        case TdApi.PageBlockTitle.CONSTRUCTOR: {
          appendHeading(((TdApi.PageBlockTitle) block).title, listDepth);
          break;
        }
        case TdApi.PageBlockSubtitle.CONSTRUCTOR: {
          appendHeading(((TdApi.PageBlockSubtitle) block).subtitle, listDepth);
          break;
        }
        case TdApi.PageBlockHeader.CONSTRUCTOR: {
          appendHeading(((TdApi.PageBlockHeader) block).header, listDepth);
          break;
        }
        case TdApi.PageBlockSubheader.CONSTRUCTOR: {
          appendHeading(((TdApi.PageBlockSubheader) block).subheader, listDepth);
          break;
        }
        case TdApi.PageBlockSectionHeading.CONSTRUCTOR: {
          appendHeading(((TdApi.PageBlockSectionHeading) block).text, listDepth);
          break;
        }
        case TdApi.PageBlockKicker.CONSTRUCTOR: {
          appendHeading(((TdApi.PageBlockKicker) block).kicker, listDepth);
          break;
        }
        case TdApi.PageBlockAuthorDate.CONSTRUCTOR: {
          TdApi.PageBlockAuthorDate ad = (TdApi.PageBlockAuthorDate) block;
          if (!isRichTextEmpty(ad.author)) {
            ensureBlockBreak(false);
            appendIndent(listDepth);
            int start = sb.length();
            appendRichText(ad.author, false);
            addEntity(start, sb.length(), new TdApi.TextEntityTypeItalic());
          }
          break;
        }
        case TdApi.PageBlockParagraph.CONSTRUCTOR: {
          TdApi.RichText text = ((TdApi.PageBlockParagraph) block).text;
          if (!isRichTextEmpty(text)) {
            ensureBlockBreak(listDepth == 0 && !insideQuote);
            appendIndent(listDepth);
            appendRichText(text, false);
          }
          break;
        }
        case TdApi.PageBlockFooter.CONSTRUCTOR: {
          TdApi.RichText footer = ((TdApi.PageBlockFooter) block).footer;
          if (!isRichTextEmpty(footer)) {
            ensureBlockBreak(true);
            appendIndent(listDepth);
            int start = sb.length();
            appendRichText(footer, false);
            addEntity(start, sb.length(), new TdApi.TextEntityTypeItalic());
          }
          break;
        }
        case TdApi.PageBlockPreformatted.CONSTRUCTOR: {
          TdApi.PageBlockPreformatted pre = (TdApi.PageBlockPreformatted) block;
          String raw = extractPlainText(pre.text);
          if (!StringUtils.isEmpty(raw)) {
            ensureBlockBreak(listDepth == 0 && !insideQuote);
            int start = sb.length();
            sb.append(raw);
            int end = sb.length();
            if (!insideQuote) {
              if (!StringUtils.isEmpty(pre.language)) {
                addEntity(start, end, new TdApi.TextEntityTypePreCode(pre.language));
              } else {
                addEntity(start, end, new TdApi.TextEntityTypePre());
              }
            } else {
              addEntity(start, end, new TdApi.TextEntityTypeCode());
            }
          }
          break;
        }
        case TdApi.PageBlockMathematicalExpression.CONSTRUCTOR: {
          String expr = ((TdApi.PageBlockMathematicalExpression) block).expression;
          if (!StringUtils.isEmpty(expr)) {
            ensureBlockBreak(listDepth == 0 && !insideQuote);
            appendIndent(listDepth);
            sb.append(prettifyMath(expr));
          }
          break;
        }
        case TdApi.PageBlockDivider.CONSTRUCTOR: {
          ensureBlockBreak(false);
          appendIndent(listDepth);
          sb.append(DIVIDER_LINE);
          break;
        }
        case TdApi.PageBlockList.CONSTRUCTOR: {
          TdApi.PageBlockList list = (TdApi.PageBlockList) block;
          if (list.items == null) {
            break;
          }
          if (listDepth == 0) {
            ensureBlockBreak(!insideQuote);
          }
          for (int i = 0; i < list.items.length; i++) {
            TdApi.PageBlockListItem item = list.items[i];
            if (item == null) {
              continue;
            }
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
              sb.append('\n');
            }
            appendIndent(listDepth);
            if (item.hasCheckbox) {
              sb.append(item.isChecked ? "[x] " : "[ ] ");
            } else if (!StringUtils.isEmpty(item.label)) {
              sb.append(item.label);
              if (!item.label.endsWith(" ")) {
                sb.append(' ');
              }
            } else {
              sb.append("• ");
            }
            appendListItemBlocks(item.blocks, listDepth + 1, insideQuote);
          }
          break;
        }
        case TdApi.PageBlockBlockQuote.CONSTRUCTOR: {
          TdApi.PageBlockBlockQuote q = (TdApi.PageBlockBlockQuote) block;
          appendQuoteBlocks(q.blocks, q.credit, false, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockExpandableBlockQuote.CONSTRUCTOR: {
          TdApi.PageBlockExpandableBlockQuote q = (TdApi.PageBlockExpandableBlockQuote) block;
          appendQuoteBlocks(q.blocks, q.credit, true, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockPullQuote.CONSTRUCTOR: {
          TdApi.PageBlockPullQuote q = (TdApi.PageBlockPullQuote) block;
          if (isRichTextEmpty(q.text) && isRichTextEmpty(q.credit)) {
            break;
          }
          ensureBlockBreak(listDepth == 0 && !insideQuote);
          int start = sb.length();
          if (!isRichTextEmpty(q.text)) {
            appendRichText(q.text, false);
          }
          if (!isRichTextEmpty(q.credit)) {
            if (sb.length() > start) {
              sb.append("\n— ");
            }
            int cStart = sb.length();
            appendRichText(q.credit, false);
            addEntity(cStart, sb.length(), new TdApi.TextEntityTypeItalic());
          }
          if (!insideQuote) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeBlockQuote());
          }
          break;
        }
        case TdApi.PageBlockThinking.CONSTRUCTOR: {
          TdApi.PageBlockThinking thinking = (TdApi.PageBlockThinking) block;
          if (!isRichTextEmpty(thinking.text)) {
            ensureBlockBreak(listDepth == 0 && !insideQuote);
            int start = sb.length();
            appendRichText(thinking.text, false);
            if (!insideQuote) {
              addEntity(start, sb.length(), new TdApi.TextEntityTypeExpandableBlockQuote());
            }
          }
          break;
        }
        case TdApi.PageBlockDetails.CONSTRUCTOR: {
          TdApi.PageBlockDetails details = (TdApi.PageBlockDetails) block;
          ensureBlockBreak(listDepth == 0 && !insideQuote);
          int start = sb.length();
          if (!isRichTextEmpty(details.header)) {
            int hStart = sb.length();
            appendRichText(details.header, false);
            addEntity(hStart, sb.length(), new TdApi.TextEntityTypeBold());
          }
          if (details.blocks != null && details.blocks.length > 0) {
            if (sb.length() > start) {
              sb.append('\n');
            }
            appendBlocks(details.blocks, 0, true);
          }
          if (!insideQuote && sb.length() > start) {
            addEntity(
              start,
              sb.length(),
              details.isOpen ? new TdApi.TextEntityTypeBlockQuote() : new TdApi.TextEntityTypeExpandableBlockQuote()
            );
          }
          break;
        }
        case TdApi.PageBlockTable.CONSTRUCTOR: {
          TdApi.PageBlockTable table = (TdApi.PageBlockTable) block;
          ensureBlockBreak(listDepth == 0 && !insideQuote);
          if (!isRichTextEmpty(table.caption)) {
            int cStart = sb.length();
            appendRichText(table.caption, false);
            addEntity(cStart, sb.length(), new TdApi.TextEntityTypeBold());
          }
          if (table.cells != null) {
            for (int r = 0; r < table.cells.length; r++) {
              TdApi.PageBlockTableCell[] row = table.cells[r];
              if (row == null || row.length == 0) {
                continue;
              }
              if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                sb.append('\n');
              }
              appendIndent(listDepth);
              for (int c = 0; c < row.length; c++) {
                if (c > 0) {
                  sb.append(" | ");
                }
                TdApi.PageBlockTableCell cell = row[c];
                if (cell != null && cell.text != null) {
                  int cellStart = sb.length();
                  appendRichText(cell.text, false);
                  if (cell.isHeader) {
                    addEntity(cellStart, sb.length(), new TdApi.TextEntityTypeBold());
                  }
                }
              }
            }
          }
          break;
        }
        case TdApi.PageBlockPhoto.CONSTRUCTOR: {
          TdApi.PageBlockPhoto photo = (TdApi.PageBlockPhoto) block;
          appendMediaCaption("", photo.caption, photo.url, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockVideo.CONSTRUCTOR: {
          TdApi.PageBlockVideo video = (TdApi.PageBlockVideo) block;
          appendMediaCaption("🎬", video.caption, null, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockAnimation.CONSTRUCTOR: {
          TdApi.PageBlockAnimation anim = (TdApi.PageBlockAnimation) block;
          appendMediaCaption("🎞", anim.caption, null, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockAudio.CONSTRUCTOR: {
          TdApi.PageBlockAudio audio = (TdApi.PageBlockAudio) block;
          String label = audio.audio != null && !StringUtils.isEmpty(audio.audio.title)
            ? "🎵 " + audio.audio.title
            : "🎵";
          appendMediaCaption(label, audio.caption, null, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockVoiceNote.CONSTRUCTOR: {
          TdApi.PageBlockVoiceNote voice = (TdApi.PageBlockVoiceNote) block;
          appendMediaCaption("🎤", voice.caption, null, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockDocument.CONSTRUCTOR: {
          TdApi.PageBlockDocument doc = (TdApi.PageBlockDocument) block;
          String label = doc.document != null && !StringUtils.isEmpty(doc.document.fileName)
            ? "📎 " + doc.document.fileName
            : "📎";
          appendMediaCaption(label, doc.caption, null, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockCover.CONSTRUCTOR: {
          TdApi.PageBlock cover = ((TdApi.PageBlockCover) block).cover;
          if (cover != null) {
            appendBlock(cover, listDepth, insideQuote);
          }
          break;
        }
        case TdApi.PageBlockCollage.CONSTRUCTOR: {
          TdApi.PageBlockCollage collage = (TdApi.PageBlockCollage) block;
          appendBlocks(collage.blocks, listDepth, insideQuote);
          appendCaptionOnly(collage.caption, listDepth);
          break;
        }
        case TdApi.PageBlockSlideshow.CONSTRUCTOR: {
          TdApi.PageBlockSlideshow slideshow = (TdApi.PageBlockSlideshow) block;
          appendBlocks(slideshow.blocks, listDepth, insideQuote);
          appendCaptionOnly(slideshow.caption, listDepth);
          break;
        }
        case TdApi.PageBlockEmbedded.CONSTRUCTOR: {
          TdApi.PageBlockEmbedded emb = (TdApi.PageBlockEmbedded) block;
          appendMediaCaption("🔗", emb.caption, emb.url, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockEmbeddedPost.CONSTRUCTOR: {
          TdApi.PageBlockEmbeddedPost post = (TdApi.PageBlockEmbeddedPost) block;
          ensureBlockBreak(listDepth == 0 && !insideQuote);
          int start = sb.length();
          if (!StringUtils.isEmpty(post.author)) {
            int aStart = sb.length();
            sb.append(post.author);
            addEntity(aStart, sb.length(), new TdApi.TextEntityTypeBold());
          }
          if (post.blocks != null && post.blocks.length > 0) {
            if (sb.length() > start) {
              sb.append('\n');
            }
            appendBlocks(post.blocks, 0, true);
          }
          if (!insideQuote && sb.length() > start) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeBlockQuote());
          }
          appendCaptionOnly(post.caption, listDepth);
          break;
        }
        case TdApi.PageBlockChatLink.CONSTRUCTOR: {
          TdApi.PageBlockChatLink link = (TdApi.PageBlockChatLink) block;
          if (!StringUtils.isEmpty(link.title) || !StringUtils.isEmpty(link.username)) {
            ensureBlockBreak(false);
            appendIndent(listDepth);
            int start = sb.length();
            String display = !StringUtils.isEmpty(link.title) ? link.title : ("@" + link.username);
            sb.append(display);
            if (!StringUtils.isEmpty(link.username)) {
              addEntity(start, sb.length(), new TdApi.TextEntityTypeTextUrl("https://t.me/" + link.username));
            }
          }
          break;
        }
        case TdApi.PageBlockRelatedArticles.CONSTRUCTOR: {
          TdApi.PageBlockRelatedArticles rel = (TdApi.PageBlockRelatedArticles) block;
          if (!isRichTextEmpty(rel.header)) {
            appendHeading(rel.header, listDepth);
          }
          if (rel.articles != null) {
            for (TdApi.PageBlockRelatedArticle article : rel.articles) {
              if (article == null) {
                continue;
              }
              String title = !StringUtils.isEmpty(article.title) ? article.title : article.url;
              if (StringUtils.isEmpty(title)) {
                continue;
              }
              ensureBlockBreak(false);
              appendIndent(listDepth);
              sb.append("• ");
              int start = sb.length();
              sb.append(title);
              if (!StringUtils.isEmpty(article.url)) {
                addEntity(start, sb.length(), new TdApi.TextEntityTypeTextUrl(article.url));
              }
            }
          }
          break;
        }
        case TdApi.PageBlockMap.CONSTRUCTOR: {
          TdApi.PageBlockMap map = (TdApi.PageBlockMap) block;
          String coords = map.location != null
            ? ("📍 " + map.location.latitude + ", " + map.location.longitude)
            : "📍";
          appendMediaCaption(coords, map.caption, null, listDepth, insideQuote);
          break;
        }
        case TdApi.PageBlockButtonRow.CONSTRUCTOR: {
          TdApi.PageBlockButtonRow row = (TdApi.PageBlockButtonRow) block;
          if (row.buttons != null) {
            for (TdApi.InlineButton btn : row.buttons) {
              if (btn == null || isRichTextEmpty(btn.text)) {
                continue;
              }
              ensureBlockBreak(false);
              appendIndent(listDepth);
              int start = sb.length();
              appendRichText(btn.text, false);
              if (btn.type != null && btn.type.getConstructor() == TdApi.InlineKeyboardButtonTypeUrl.CONSTRUCTOR) {
                String url = ((TdApi.InlineKeyboardButtonTypeUrl) btn.type).url;
                if (!StringUtils.isEmpty(url)) {
                  addEntity(start, sb.length(), new TdApi.TextEntityTypeTextUrl(url));
                }
              }
            }
          }
          break;
        }
        case TdApi.PageBlockAnchor.CONSTRUCTOR:
        case TdApi.PageBlockUnsupported.CONSTRUCTOR:
        default:
          break;
      }
    }

    private void appendHeading (@Nullable TdApi.RichText richText, int listDepth) {
      if (isRichTextEmpty(richText)) {
        return;
      }
      ensureBlockBreak(listDepth == 0);
      appendIndent(listDepth);
      int start = sb.length();
      appendRichText(richText, false);
      addEntity(start, sb.length(), new TdApi.TextEntityTypeBold());
    }

    void appendListItemBlocks (@Nullable TdApi.PageBlock[] blocks, int nextDepth, boolean insideQuote) {
      if (blocks == null || blocks.length == 0) {
        return;
      }
      for (int i = 0; i < blocks.length; i++) {
        TdApi.PageBlock sub = blocks[i];
        if (sub == null) {
          continue;
        }
        if (i == 0 && sub.getConstructor() == TdApi.PageBlockParagraph.CONSTRUCTOR) {
          appendRichText(((TdApi.PageBlockParagraph) sub).text, false);
        } else {
          appendBlock(sub, nextDepth, insideQuote);
        }
      }
    }

    private void appendQuoteBlocks (
      @Nullable TdApi.PageBlock[] blocks,
      @Nullable TdApi.RichText credit,
      boolean expandable,
      int listDepth,
      boolean insideQuote
    ) {
      ensureBlockBreak(listDepth == 0 && !insideQuote);
      int start = sb.length();
      appendBlocks(blocks, 0, true);
      if (!isRichTextEmpty(credit)) {
        if (sb.length() > start) {
          sb.append("\n— ");
        }
        int cStart = sb.length();
        appendRichText(credit, false);
        addEntity(cStart, sb.length(), new TdApi.TextEntityTypeItalic());
      }
      if (!insideQuote && sb.length() > start) {
        addEntity(
          start,
          sb.length(),
          expandable ? new TdApi.TextEntityTypeExpandableBlockQuote() : new TdApi.TextEntityTypeBlockQuote()
        );
      }
    }

    private void appendMediaCaption (
      @NonNull String prefix,
      @Nullable TdApi.PageBlockCaption caption,
      @Nullable String url,
      int listDepth,
      boolean insideQuote
    ) {
      boolean hasCaption = caption != null && (!isRichTextEmpty(caption.text) || !isRichTextEmpty(caption.credit));
      if (!hasCaption && StringUtils.isEmpty(url) && prefix.isEmpty()) {
        return;
      }
      ensureBlockBreak(listDepth == 0 && !insideQuote);
      appendIndent(listDepth);
      int linkStart = sb.length();
      if (!prefix.isEmpty()) {
        sb.append(prefix);
      }
      if (hasCaption) {
        if (!isRichTextEmpty(caption.text)) {
          if (sb.length() > linkStart) {
            sb.append(' ');
          }
          appendRichText(caption.text, false);
        }
        if (!isRichTextEmpty(caption.credit)) {
          if (sb.length() > linkStart) {
            sb.append(" — ");
          }
          int cStart = sb.length();
          appendRichText(caption.credit, false);
          addEntity(cStart, sb.length(), new TdApi.TextEntityTypeItalic());
        }
      } else if (!StringUtils.isEmpty(url)) {
        if (sb.length() > linkStart) {
          sb.append(' ');
        }
        sb.append(url);
      }
      if (!StringUtils.isEmpty(url)) {
        addEntity(linkStart, sb.length(), new TdApi.TextEntityTypeTextUrl(url));
      }
    }

    private void appendCaptionOnly (@Nullable TdApi.PageBlockCaption caption, int listDepth) {
      if (caption == null) {
        return;
      }
      if (!isRichTextEmpty(caption.text)) {
        ensureBlockBreak(false);
        appendIndent(listDepth);
        int start = sb.length();
        appendRichText(caption.text, false);
        addEntity(start, sb.length(), new TdApi.TextEntityTypeItalic());
      }
      if (!isRichTextEmpty(caption.credit)) {
        ensureBlockBreak(false);
        appendIndent(listDepth);
        int start = sb.length();
        appendRichText(caption.credit, false);
        addEntity(start, sb.length(), new TdApi.TextEntityTypeItalic());
      }
    }

    void appendRichText (@Nullable TdApi.RichText richText, boolean insideCode) {
      if (richText == null) {
        return;
      }
      switch (richText.getConstructor()) {
        case TdApi.RichTextPlain.CONSTRUCTOR: {
          String t = ((TdApi.RichTextPlain) richText).text;
          if (t != null) {
            sb.append(t);
          }
          break;
        }
        case TdApi.RichTexts.CONSTRUCTOR: {
          TdApi.RichText[] texts = ((TdApi.RichTexts) richText).texts;
          if (texts != null) {
            for (TdApi.RichText child : texts) {
              appendRichText(child, insideCode);
            }
          }
          break;
        }
        case TdApi.RichTextBold.CONSTRUCTOR: {
          appendWrapped(((TdApi.RichTextBold) richText).text, insideCode ? null : new TdApi.TextEntityTypeBold(), insideCode);
          break;
        }
        case TdApi.RichTextItalic.CONSTRUCTOR: {
          appendWrapped(((TdApi.RichTextItalic) richText).text, insideCode ? null : new TdApi.TextEntityTypeItalic(), insideCode);
          break;
        }
        case TdApi.RichTextUnderline.CONSTRUCTOR: {
          appendWrapped(((TdApi.RichTextUnderline) richText).text, insideCode ? null : new TdApi.TextEntityTypeUnderline(), insideCode);
          break;
        }
        case TdApi.RichTextStrikethrough.CONSTRUCTOR: {
          appendWrapped(((TdApi.RichTextStrikethrough) richText).text, insideCode ? null : new TdApi.TextEntityTypeStrikethrough(), insideCode);
          break;
        }
        case TdApi.RichTextSpoiler.CONSTRUCTOR: {
          appendWrapped(((TdApi.RichTextSpoiler) richText).text, insideCode ? null : new TdApi.TextEntityTypeSpoiler(), insideCode);
          break;
        }
        case TdApi.RichTextFixed.CONSTRUCTOR: {
          int start = sb.length();
          appendRichText(((TdApi.RichTextFixed) richText).text, true);
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeCode());
          }
          break;
        }
        case TdApi.RichTextMarked.CONSTRUCTOR: {
          appendWrapped(((TdApi.RichTextMarked) richText).text, insideCode ? null : new TdApi.TextEntityTypeBold(), insideCode);
          break;
        }
        case TdApi.RichTextSubscript.CONSTRUCTOR: {
          appendRichText(((TdApi.RichTextSubscript) richText).text, insideCode);
          break;
        }
        case TdApi.RichTextSuperscript.CONSTRUCTOR: {
          appendRichText(((TdApi.RichTextSuperscript) richText).text, insideCode);
          break;
        }
        case TdApi.RichTextUrl.CONSTRUCTOR: {
          TdApi.RichTextUrl url = (TdApi.RichTextUrl) richText;
          TdApi.TextEntityType type = (!insideCode && !StringUtils.isEmpty(url.url))
            ? new TdApi.TextEntityTypeTextUrl(url.url)
            : null;
          appendWrapped(url.text, type, insideCode);
          break;
        }
        case TdApi.RichTextMention.CONSTRUCTOR: {
          TdApi.RichTextMention m = (TdApi.RichTextMention) richText;
          int start = sb.length();
          appendRichText(m.text, insideCode);
          if (sb.length() == start && !StringUtils.isEmpty(m.username)) {
            sb.append('@').append(m.username);
          }
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeMention());
          }
          break;
        }
        case TdApi.RichTextMentionName.CONSTRUCTOR: {
          TdApi.RichTextMentionName mn = (TdApi.RichTextMentionName) richText;
          appendWrapped(mn.text, insideCode ? null : new TdApi.TextEntityTypeMentionName(mn.userId), insideCode);
          break;
        }
        case TdApi.RichTextHashtag.CONSTRUCTOR: {
          TdApi.RichTextHashtag h = (TdApi.RichTextHashtag) richText;
          int start = sb.length();
          appendRichText(h.text, insideCode);
          if (sb.length() == start && !StringUtils.isEmpty(h.hashtag)) {
            sb.append(h.hashtag);
          }
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeHashtag());
          }
          break;
        }
        case TdApi.RichTextCashtag.CONSTRUCTOR: {
          TdApi.RichTextCashtag c = (TdApi.RichTextCashtag) richText;
          int start = sb.length();
          appendRichText(c.text, insideCode);
          if (sb.length() == start && !StringUtils.isEmpty(c.cashtag)) {
            sb.append(c.cashtag);
          }
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeCashtag());
          }
          break;
        }
        case TdApi.RichTextBotCommand.CONSTRUCTOR: {
          TdApi.RichTextBotCommand cmd = (TdApi.RichTextBotCommand) richText;
          int start = sb.length();
          appendRichText(cmd.text, insideCode);
          if (sb.length() == start && !StringUtils.isEmpty(cmd.botCommand)) {
            sb.append(cmd.botCommand);
          }
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeBotCommand());
          }
          break;
        }
        case TdApi.RichTextEmailAddress.CONSTRUCTOR: {
          TdApi.RichTextEmailAddress email = (TdApi.RichTextEmailAddress) richText;
          int start = sb.length();
          appendRichText(email.text, insideCode);
          if (sb.length() == start && !StringUtils.isEmpty(email.emailAddress)) {
            sb.append(email.emailAddress);
          }
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeEmailAddress());
          }
          break;
        }
        case TdApi.RichTextPhoneNumber.CONSTRUCTOR: {
          TdApi.RichTextPhoneNumber phone = (TdApi.RichTextPhoneNumber) richText;
          int start = sb.length();
          appendRichText(phone.text, insideCode);
          if (sb.length() == start && !StringUtils.isEmpty(phone.phoneNumber)) {
            sb.append(phone.phoneNumber);
          }
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypePhoneNumber());
          }
          break;
        }
        case TdApi.RichTextBankCardNumber.CONSTRUCTOR: {
          TdApi.RichTextBankCardNumber card = (TdApi.RichTextBankCardNumber) richText;
          int start = sb.length();
          appendRichText(card.text, insideCode);
          if (sb.length() == start && !StringUtils.isEmpty(card.bankCardNumber)) {
            sb.append(card.bankCardNumber);
          }
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeBankCardNumber());
          }
          break;
        }
        case TdApi.RichTextTonAddress.CONSTRUCTOR: {
          TdApi.RichTextTonAddress ton = (TdApi.RichTextTonAddress) richText;
          int start = sb.length();
          appendRichText(ton.text, insideCode);
          if (sb.length() == start && !StringUtils.isEmpty(ton.address)) {
            sb.append(ton.address);
          }
          if (!insideCode) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeTonAddress());
          }
          break;
        }
        case TdApi.RichTextCustomEmoji.CONSTRUCTOR: {
          TdApi.RichTextCustomEmoji ce = (TdApi.RichTextCustomEmoji) richText;
          String fallback = !StringUtils.isEmpty(ce.alternativeText) ? ce.alternativeText : "⬜";
          int start = sb.length();
          sb.append(fallback);
          if (!insideCode && ce.customEmojiId != 0) {
            addEntity(start, sb.length(), new TdApi.TextEntityTypeCustomEmoji(ce.customEmojiId));
          }
          break;
        }
        case TdApi.RichTextDateTime.CONSTRUCTOR: {
          TdApi.RichTextDateTime dt = (TdApi.RichTextDateTime) richText;
          appendWrapped(dt.text, insideCode ? null : new TdApi.TextEntityTypeDateTime(dt.unixTime, dt.formattingType), insideCode);
          break;
        }
        case TdApi.RichTextMathematicalExpression.CONSTRUCTOR: {
          String expr = ((TdApi.RichTextMathematicalExpression) richText).expression;
          if (!StringUtils.isEmpty(expr)) {
            sb.append(prettifyMath(expr));
          }
          break;
        }
        case TdApi.RichTextDiff.CONSTRUCTOR: {
          TdApi.RichTextDiff diff = (TdApi.RichTextDiff) richText;
          if (!isRichTextEmpty(diff.oldText)) {
            appendWrapped(diff.oldText, insideCode ? null : new TdApi.TextEntityTypeStrikethrough(), insideCode);
            if (!isRichTextEmpty(diff.text)) {
              sb.append(' ');
            }
          }
          if (!isRichTextEmpty(diff.text)) {
            appendRichText(diff.text, insideCode);
          }
          break;
        }
        case TdApi.RichTextReference.CONSTRUCTOR: {
          appendRichText(((TdApi.RichTextReference) richText).text, insideCode);
          break;
        }
        case TdApi.RichTextReferenceLink.CONSTRUCTOR: {
          TdApi.RichTextReferenceLink ref = (TdApi.RichTextReferenceLink) richText;
          TdApi.TextEntityType type = (!insideCode && !StringUtils.isEmpty(ref.url))
            ? new TdApi.TextEntityTypeTextUrl(ref.url)
            : null;
          appendWrapped(ref.text, type, insideCode);
          break;
        }
        case TdApi.RichTextAnchorLink.CONSTRUCTOR: {
          TdApi.RichTextAnchorLink anchor = (TdApi.RichTextAnchorLink) richText;
          TdApi.TextEntityType type = (!insideCode && !StringUtils.isEmpty(anchor.url))
            ? new TdApi.TextEntityTypeTextUrl(anchor.url)
            : null;
          appendWrapped(anchor.text, type, insideCode);
          break;
        }
        case TdApi.RichTextButton.CONSTRUCTOR: {
          TdApi.InlineButton btn = ((TdApi.RichTextButton) richText).button;
          if (btn != null && !isRichTextEmpty(btn.text)) {
            int start = sb.length();
            appendRichText(btn.text, insideCode);
            if (!insideCode && btn.type != null && btn.type.getConstructor() == TdApi.InlineKeyboardButtonTypeUrl.CONSTRUCTOR) {
              String url = ((TdApi.InlineKeyboardButtonTypeUrl) btn.type).url;
              if (!StringUtils.isEmpty(url)) {
                addEntity(start, sb.length(), new TdApi.TextEntityTypeTextUrl(url));
              }
            }
          }
          break;
        }
        case TdApi.RichTextAnchor.CONSTRUCTOR:
        case TdApi.RichTextIcon.CONSTRUCTOR:
        default:
          break;
      }
    }

    private void appendWrapped (@Nullable TdApi.RichText inner, @Nullable TdApi.TextEntityType type, boolean insideCode) {
      int start = sb.length();
      appendRichText(inner, insideCode);
      if (type != null) {
        addEntity(start, sb.length(), type);
      }
    }

    static boolean isRichTextEmpty (@Nullable TdApi.RichText richText) {
      return StringUtils.isEmpty(extractPlainText(richText));
    }

    @NonNull
    static String extractPlainText (@Nullable TdApi.RichText richText) {
      if (richText == null) {
        return "";
      }
      StringBuilder out = new StringBuilder();
      collectPlainText(richText, out);
      return out.toString();
    }

    private static void collectPlainText (@Nullable TdApi.RichText richText, StringBuilder out) {
      if (richText == null) {
        return;
      }
      switch (richText.getConstructor()) {
        case TdApi.RichTextPlain.CONSTRUCTOR:
          if (((TdApi.RichTextPlain) richText).text != null) {
            out.append(((TdApi.RichTextPlain) richText).text);
          }
          break;
        case TdApi.RichTexts.CONSTRUCTOR:
          TdApi.RichText[] texts = ((TdApi.RichTexts) richText).texts;
          if (texts != null) {
            for (TdApi.RichText child : texts) {
              collectPlainText(child, out);
            }
          }
          break;
        case TdApi.RichTextBold.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextBold) richText).text, out);
          break;
        case TdApi.RichTextItalic.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextItalic) richText).text, out);
          break;
        case TdApi.RichTextUnderline.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextUnderline) richText).text, out);
          break;
        case TdApi.RichTextStrikethrough.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextStrikethrough) richText).text, out);
          break;
        case TdApi.RichTextSpoiler.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextSpoiler) richText).text, out);
          break;
        case TdApi.RichTextFixed.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextFixed) richText).text, out);
          break;
        case TdApi.RichTextMarked.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextMarked) richText).text, out);
          break;
        case TdApi.RichTextSubscript.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextSubscript) richText).text, out);
          break;
        case TdApi.RichTextSuperscript.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextSuperscript) richText).text, out);
          break;
        case TdApi.RichTextUrl.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextUrl) richText).text, out);
          break;
        case TdApi.RichTextMention.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextMention) richText).text, out);
          break;
        case TdApi.RichTextMentionName.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextMentionName) richText).text, out);
          break;
        case TdApi.RichTextHashtag.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextHashtag) richText).text, out);
          break;
        case TdApi.RichTextCashtag.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextCashtag) richText).text, out);
          break;
        case TdApi.RichTextBotCommand.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextBotCommand) richText).text, out);
          break;
        case TdApi.RichTextEmailAddress.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextEmailAddress) richText).text, out);
          break;
        case TdApi.RichTextPhoneNumber.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextPhoneNumber) richText).text, out);
          break;
        case TdApi.RichTextBankCardNumber.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextBankCardNumber) richText).text, out);
          break;
        case TdApi.RichTextTonAddress.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextTonAddress) richText).text, out);
          break;
        case TdApi.RichTextDateTime.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextDateTime) richText).text, out);
          break;
        case TdApi.RichTextCustomEmoji.CONSTRUCTOR:
          String alt = ((TdApi.RichTextCustomEmoji) richText).alternativeText;
          if (!StringUtils.isEmpty(alt)) {
            out.append(alt);
          }
          break;
        case TdApi.RichTextMathematicalExpression.CONSTRUCTOR:
          String expr = ((TdApi.RichTextMathematicalExpression) richText).expression;
          if (!StringUtils.isEmpty(expr)) {
            out.append(expr);
          }
          break;
        case TdApi.RichTextDiff.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextDiff) richText).oldText, out);
          collectPlainText(((TdApi.RichTextDiff) richText).text, out);
          break;
        case TdApi.RichTextReference.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextReference) richText).text, out);
          break;
        case TdApi.RichTextReferenceLink.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextReferenceLink) richText).text, out);
          break;
        case TdApi.RichTextAnchorLink.CONSTRUCTOR:
          collectPlainText(((TdApi.RichTextAnchorLink) richText).text, out);
          break;
        case TdApi.RichTextButton.CONSTRUCTOR: {
          TdApi.InlineButton btn = ((TdApi.RichTextButton) richText).button;
          if (btn != null) {
            collectPlainText(btn.text, out);
          }
          break;
        }
        default:
          break;
      }
    }

    @NonNull
    TdApi.FormattedText build () {
      int len = sb.length();
      while (len > 0 && (sb.charAt(len - 1) == '\n' || sb.charAt(len - 1) == ' ')) {
        len--;
      }
      String finalText = sb.substring(0, len);
      List<TdApi.TextEntity> valid = new ArrayList<>(entities.size());
      for (TdApi.TextEntity e : entities) {
        int start = Math.max(0, Math.min(e.offset, len));
        int end = Math.max(start, Math.min(e.offset + e.length, len));
        if (end > start) {
          valid.add(new TdApi.TextEntity(start, end - start, e.type));
        }
      }
      Collections.sort(valid, (a, b) -> {
        if (a.offset != b.offset) {
          return Integer.compare(a.offset, b.offset);
        }
        return Integer.compare(b.length, a.length);
      });
      return new TdApi.FormattedText(finalText, valid.toArray(new TdApi.TextEntity[0]));
    }
  }
}
