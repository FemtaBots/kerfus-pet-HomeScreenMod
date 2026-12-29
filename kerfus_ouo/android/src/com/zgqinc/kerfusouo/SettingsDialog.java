package com.zgqinc.kerfusouo;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Lightweight dark rounded settings dialog mirroring 0u0 Config options and the web UI.
 */
public class SettingsDialog extends Dialog {
    public interface Callbacks {
        void onPrefsChanged();
        void onSelectExpr(String expr);
        void onTriggerDizzy();
    }

    private final int dp;

    public SettingsDialog(Context ctx, final KerfusFaceView view, final Callbacks cb) {
        super(ctx);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        this.dp = Math.max(1, Math.round(ctx.getResources().getDisplayMetrics().density));

        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(0xEE14161C);
        cardBg.setCornerRadius(20 * dp);
        cardBg.setStroke(dp, 0x26FFFFFF);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg);
        card.setPadding(18 * dp, 16 * dp, 18 * dp, 16 * dp);

        // Header
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(ctx);
        title.setText("Kerfuś OuO 设置");
        title.setTextColor(0xFFF3F5F8);
        title.setTextSize(17);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(title, tLp);
        Button closeBtn = pillButton(ctx, "关闭", false);
        closeBtn.setOnClickListener(v -> dismiss());
        head.addView(closeBtn);
        card.addView(head);

        // Quick expression chips
        card.addView(sectionLabel(ctx, "快捷表情"));
        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(ctx);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        String[][] exprs = new String[][]{
                {"idle", "待机"}, {"happy_1", "开心 ><"}, {"happy_2", "歪头 Wink"},
                {"happy_3", "星星眼"}, {"angry_1", "生气"}, {"angry_2", "暴怒"},
                {"sleep", "睡觉"}, {"dizzy", "眩晕"},
        };
        for (final String[] pair : exprs) {
            Button b = pillButton(ctx, pair[1], pair[0].equals(view.getExpr()));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = 6 * dp;
            b.setOnClickListener(v -> {
                cb.onSelectExpr(pair[0]);
                dismiss();
            });
            chips.addView(b, lp);
        }
        hsv.addView(chips);
        card.addView(hsv);

        // Toggles (0u0 options)
        card.addView(sectionLabel(ctx, "交互开关（0u0 逻辑）"));
        addToggle(ctx, card, "锁定当前表情", view.lockEmotions, checked -> {
            view.lockEmotions = checked;
            cb.onPrefsChanged();
        });
        addToggle(ctx, card, "固定心情（停止自动变化）", view.staticMood, checked -> {
            view.staticMood = checked;
            cb.onPrefsChanged();
        });
        addToggle(ctx, card, "禁用嘴部拉伸", view.disableMouthStretch, checked -> {
            view.disableMouthStretch = checked;
            cb.onPrefsChanged();
        });
        addToggle(ctx, card, "禁用倾斜眨眼（重力）", view.disableTiltWink, checked -> {
            view.disableTiltWink = checked;
            cb.onPrefsChanged();
        });
        addToggle(ctx, card, "允许挂机睡觉（关闭常亮）", view.allowSleep, checked -> {
            view.allowSleep = checked;
            view.applyKeepScreenOn();
            cb.onPrefsChanged();
        });
        addToggle(ctx, card, "隐藏右上角按钮（双击空白打开）", view.hideCornerBtn, checked -> {
            view.hideCornerBtn = checked;
            cb.onPrefsChanged();
        });
        addToggle(ctx, card, "显示操作提示（Toast）", view.showToast, checked -> {
            view.showToast = checked;
            cb.onPrefsChanged();
        });

        // Mood SeekBar
        final TextView moodLabel = sectionLabel(ctx, "心情值：" + view.mood + " / 20");
        card.addView(moodLabel);
        SeekBar seek = new SeekBar(ctx);
        seek.setMax(20);
        seek.setProgress(view.mood);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) {
                    view.setMood(progress);
                    moodLabel.setText("心情值：" + progress + " / 20");
                    cb.onPrefsChanged();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        card.addView(seek);

        // Theme swatches
        card.addView(sectionLabel(ctx, "配色预设"));
        LinearLayout swRow = new LinearLayout(ctx);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final KerfusFaceView.ThemePreset preset : KerfusFaceView.THEMES) {
            View sw = new View(ctx);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(preset.fg);
            gd.setStroke(3 * dp, preset.id.equals(view.themeId) ? 0xFF1E93E5 : 0x55FFFFFF);
            sw.setBackground(gd);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(34 * dp, 34 * dp);
            lp.rightMargin = 10 * dp;
            sw.setOnClickListener(v -> {
                view.themeId = preset.id;
                cb.onPrefsChanged();
                dismiss();
            });
            swRow.addView(sw, lp);
        }
        card.addView(swRow);

        // Actions + credits
        LinearLayout foot = new LinearLayout(ctx);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = 12 * dp;
        TextView credit = new TextView(ctx);
        credit.setText("github.com/ZGQ-inc/kerfus-pet · MIT / CC BY-NC-SA 4.0");
        credit.setTextColor(0xFF7ECBFF);
        credit.setTextSize(11);
        credit.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ZGQ-inc/kerfus-pet"));
            ctx.startActivity(intent);
        });
        foot.addView(credit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button shake = pillButton(ctx, "摇晃眩晕", true);
        shake.setOnClickListener(v -> {
            cb.onTriggerDizzy();
            dismiss();
        });
        foot.addView(shake);
        card.addView(foot, fLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(card);
        setContentView(scroll);

        if (w != null) {
            int maxW = Math.min((int) (460 * dp), (int) (ctx.getResources().getDisplayMetrics().widthPixels * 0.88f));
            w.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private TextView sectionLabel(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(0xFFB2B9C7);
        tv.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 10 * dp;
        lp.bottomMargin = 4 * dp;
        tv.setLayoutParams(lp);
        return tv;
    }

    private void addToggle(Context ctx, LinearLayout parent, String label, boolean init, final BoolConsumer onToggle) {
        CheckBox cb = new CheckBox(ctx);
        cb.setText(label);
        cb.setTextColor(0xFFF3F5F8);
        cb.setTextSize(14);
        cb.setChecked(init);
        cb.setOnCheckedChangeListener((btn, checked) -> onToggle.accept(checked));
        parent.addView(cb);
    }

    private Button pillButton(Context ctx, String text, boolean accent) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(13);
        b.setMinimumHeight(34 * dp);
        b.setMinHeight(34 * dp);
        b.setPadding(14 * dp, 6 * dp, 14 * dp, 6 * dp);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(999 * dp);
        bg.setColor(accent ? 0xFF1E93E5 : 0x22FFFFFF);
        bg.setStroke(dp, accent ? 0xFF1E93E5 : 0x33FFFFFF);
        b.setBackground(bg);
        return b;
    }

    private interface BoolConsumer {
        void accept(boolean value);
    }
}
