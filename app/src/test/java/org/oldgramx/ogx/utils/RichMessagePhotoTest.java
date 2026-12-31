/*
 * This file is part of OldGramX, licensed under GPLv3.
 */
package org.oldgramx.ogx.utils;

import org.drinkless.tdlib.TdApi;
import org.junit.Test;

import me.vkryl.annotation.MadeByLLM;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

@MadeByLLM(value = "gpt-5", id = "rich-photo-spoiler-tests")
public final class RichMessagePhotoTest {
  private static TdApi.RichMessage message (TdApi.PageBlock... blocks) {
    return new TdApi.RichMessage(blocks, false, true);
  }

  private static TdApi.PageBlockPhoto photo (boolean spoiler) {
    return new TdApi.PageBlockPhoto(new TdApi.Photo(), null, "", spoiler);
  }

  @Test
  public void keepsFirstPhotoBlockIncludingItsSpoilerFlag () {
    TdApi.PageBlockPhoto first = photo(true);
    TdApi.PageBlock[] children = {new TdApi.PageBlockCover(first), photo(false)};
    TdApi.PageBlockCollage collage = new TdApi.PageBlockCollage(children, null);
    assertSame(first, RichMessageConverter.extractFirstPhoto(message(collage, photo(false))));
  }

  @Test
  public void keepsEarlierVisiblePhoto () {
    TdApi.PageBlockPhoto first = photo(false);
    assertSame(first, RichMessageConverter.extractFirstPhoto(message(first, photo(true))));
  }

  @Test
  public void ignoresMissingPhotos () {
    assertNull(RichMessageConverter.extractFirstPhoto(null));
    assertNull(RichMessageConverter.extractFirstPhoto(message()));
    TdApi.PageBlockPhoto first = photo(true);
    TdApi.RichMessage richMessage = message(null, new TdApi.PageBlockPhoto(), first);
    assertSame(first, RichMessageConverter.extractFirstPhoto(richMessage));
  }
}
