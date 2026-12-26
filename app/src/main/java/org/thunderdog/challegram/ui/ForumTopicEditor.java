package org.thunderdog.challegram.ui;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.drinkless.tdlib.TdApi;
import org.thunderdog.challegram.R;
import org.thunderdog.challegram.core.Lang;
import org.thunderdog.challegram.navigation.ViewController;
import org.thunderdog.challegram.support.RippleSupport;
import org.thunderdog.challegram.theme.Theme;
import org.thunderdog.challegram.widget.ForumIconView;
import org.thunderdog.challegram.widget.MaterialEditTextGroup;

import static org.thunderdog.challegram.tool.Screen.dp;

final class ForumTopicEditor {
  interface Save {
    void apply (String name, long emojiId);
  }

  static void show (ViewController<?> owner, TdApi.ForumTopicInfo original, Save save) {
    TdApi.ForumTopicInfo draft = new TdApi.ForumTopicInfo();
    draft.name = original != null ? original.name : "";
    draft.isGeneral = original != null && original.isGeneral;
    TdApi.ForumTopicIcon icon = original != null ? original.icon : null;
    draft.icon = new TdApi.ForumTopicIcon(icon != null ? icon.color : 0x6FB9F0, icon != null ? icon.customEmojiId : 0);
    showDraft(owner, original == null, draft, save);
  }

  private static void showDraft (ViewController<?> owner, boolean create, TdApi.ForumTopicInfo draft, Save save) {
    if (owner.isDestroyed()) return;
    LinearLayout body = new LinearLayout(owner.context());
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(20), dp(12), dp(20), 0);
    MaterialEditTextGroup input = new MaterialEditTextGroup(owner.context(), owner.tdlib());
    input.setHint(R.string.OgxForumName);
    input.getEditText().setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    input.setText(draft.name);
    input.getEditText().setSelection(input.getText().length());
    body.addView(input, -1, -2);
    LinearLayout row = new LinearLayout(owner.context());
    row.setGravity(Gravity.CENTER_VERTICAL);
    ForumIconView preview = new ForumIconView(owner.context(), owner.tdlib(), 48);
    if (!draft.isGeneral) {
      body.addView(row, -1, dp(60));
      row.addView(preview, dp(48), dp(48));
      preview.bind(draft);
      TextView label = new TextView(owner.context());
      label.setText(R.string.OgxTopicIcon);
      label.setTextSize(16);
      label.setTextColor(Theme.textLinkColor());
      label.setPadding(dp(12), 0, 0, 0);
      row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
      RippleSupport.setTransparentSelector(row);
    }
    AlertDialog.Builder builder = new AlertDialog.Builder(owner.context(), Theme.dialogTheme())
      .setTitle(Lang.getString(create ? R.string.OgxForumCreate : R.string.OgxForumRename))
      .setView(body).setNegativeButton(Lang.getString(R.string.Cancel), null)
      .setPositiveButton(Lang.getString(create ? R.string.OgxForumCreate : R.string.Save), null);
    if (!draft.isGeneral && draft.icon.customEmojiId != 0) {
      builder.setNeutralButton(Lang.getString(R.string.ValueReset), null);
    }
    AlertDialog dialog = owner.showAlert(builder);
    if (dialog == null) {
      preview.performDestroy();
      return;
    }
    dialog.setOnDismissListener(ignored -> preview.performDestroy());
    if (dialog.getButton(AlertDialog.BUTTON_NEUTRAL) != null) {
      dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
        draft.name = input.getText().toString();
        draft.icon.customEmojiId = 0;
        preview.bind(draft);
        v.setVisibility(android.view.View.GONE);
      });
    }
    row.setOnClickListener(v -> {
      draft.name = input.getText().toString();
      dialog.dismiss();
      EmojiStatusSelectorEmojiPage.Wrapper.pickTopicIcon(owner, draft.icon.customEmojiId, id -> {
        draft.icon.customEmojiId = id;
        showDraft(owner, create, draft, save);
      });
    });
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      String name = input.getText().toString().trim();
      if (name.isEmpty() || name.codePointCount(0, name.length()) > 128) {
        input.getEditText().setError(Lang.getString(R.string.OgxForumNameLimit));
        return;
      }
      dialog.dismiss();
      save.apply(name, draft.icon.customEmojiId);
    });
  }
}
