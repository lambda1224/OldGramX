/*
 * This file is part of OldGramX, licensed under GPLv3.
 */
package org.oldgramx.ogx.utils;

import org.drinkless.tdlib.TdApi;
import org.junit.Test;
import org.oldgramx.ogx.utils.RichMessageConverter.RichBlock;

import java.util.List;

import me.vkryl.annotation.MadeByLLM;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@MadeByLLM(value = "gpt-5", id = "rich-inline-buttons")
public final class RichMessageButtonTest {
  private static TdApi.RichTextButton button (String label) {
    return new TdApi.RichTextButton(new TdApi.InlineButton(
      new TdApi.RichTextPlain(label),
      new TdApi.ButtonStylePrimary(),
      new TdApi.InlineKeyboardButtonTypeCopyText("payload")
    ));
  }

  private static List<RichBlock> paragraph (TdApi.RichText... parts) {
    TdApi.PageBlock[] blocks = {new TdApi.PageBlockParagraph(new TdApi.RichTexts(parts))};
    return RichMessageConverter.toVisualBlocks(new TdApi.RichMessage(blocks, false, true));
  }

  @Test
  public void groupsAdjacentButtonsAcrossFormatting () {
    TdApi.RichTextButton first = button("First");
    TdApi.RichTextButton second = button("Second");
    List<RichBlock> blocks = paragraph(
      new TdApi.RichTextBold(new TdApi.RichTextItalic(first)),
      new TdApi.RichTextUnderline(new TdApi.RichTextStrikethrough(second))
    );
    assertEquals(1, blocks.size());
    RichBlock row = blocks.get(0);
    assertEquals(RichBlock.TYPE_BUTTON_ROW, row.type);
    assertTrue(row.compactButtons);
    assertEquals(2, row.buttons.length);
    assertSame(first.button, row.buttons[0]);
    assertSame(second.button, row.buttons[1]);
  }

  @Test
  public void keepsFormattingOnBothSidesOfButton () {
    TdApi.RichTextButton copy = button("Copy");
    TdApi.RichText[] parts = {
      new TdApi.RichTextPlain("\ud83d\udcdd"), copy, new TdApi.RichTextPlain("after")
    };
    List<RichBlock> blocks = paragraph(
      new TdApi.RichTextPlain("start"),
      new TdApi.RichTextBold(new TdApi.RichTexts(parts)),
      new TdApi.RichTextPlain("end")
    );
    assertEquals(3, blocks.size());
    assertSame(copy.button, blocks.get(1).buttons[0]);
    assertBold(blocks.get(0).text, "start\ud83d\udcdd", 5, 2);
    assertBold(blocks.get(2).text, "afterend", 0, 5);
  }

  private static void assertBold (TdApi.FormattedText text, String value, int offset, int length) {
    assertEquals(value, text.text);
    assertEquals(1, text.entities.length);
    assertTrue(text.entities[0].type instanceof TdApi.TextEntityTypeBold);
    assertEquals(offset, text.entities[0].offset);
    assertEquals(length, text.entities[0].length);
  }

  @Test
  public void keepsSpoilerLabelsHiddenNextToVisibleButtons () {
    TdApi.RichTextButton visible = button("Visible");
    List<RichBlock> blocks = paragraph(
      visible,
      new TdApi.RichTextSpoiler(new TdApi.RichTextBold(button("Hidden")))
    );
    assertEquals(2, blocks.size());
    assertSame(visible.button, blocks.get(0).buttons[0]);
    TdApi.FormattedText hidden = blocks.get(1).text;
    assertEquals("Hidden", hidden.text);
    for (TdApi.TextEntity entity : hidden.entities) {
      if (entity.type instanceof TdApi.TextEntityTypeSpoiler) {
        assertEquals(0, entity.offset);
        assertEquals(hidden.text.length(), entity.length);
        return;
      }
    }
    throw new AssertionError("Missing spoiler");
  }
}
