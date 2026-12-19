package com.liskovsoft.smartyoutubetv2.tv.ui.playback.rav;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.common.rav.RavBestAudio;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.rav.RavStyle;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.liskovsoft.smartyoutubetv2.tv.ui.browse.rav.RavStyle.*;

/**
 * RavTube player settings: a panel that slides in from the right, over the full-size video.<br/>
 * Main page: fix the picture size, the subtitle and audio menu, picture quality and sound quality (pages of their own).<br/>
 * ▲▼ moves, OK or ▶ chooses, ◀ or Back goes back (or closes).
 */
public class RavSettingsOverlay extends FrameLayout {
    private static final int PANEL_WIDTH = 340;
    private static final int ROW_FILL = 0x8C121217;
    private static final int ROW_FILL_FOCUSED = 0xF2FFFFFF;
    private static final int ROW_EDGE = 0x26FFFFFF;
    private static final int INK = 0xFFFFFFFF;
    private static final int INK_SOFT = 0xB3FFFFFF;
    private static final int INK_FOCUSED = 0xFF101020;
    private static final int INK_FOCUSED_SOFT = 0x99101020;

    private static final int PAGE_MAIN = 0;
    private static final int PAGE_QUALITY = 1;
    private static final int PAGE_AUDIO = 2;

    private static final int ITEM_FIX_PICTURE = 0;
    private static final int ITEM_SUBTITLES = 1;
    private static final int ITEM_QUALITY = 2;
    private static final int ITEM_AUDIO = 3;

    /** What the panel needs from the player. Implemented by PlaybackFragment. */
    public interface Host {
        /** The firmware sometimes shows the video unscaled, small in the middle: nudge the video surface. */
        void fixPictureSize();
        /** The subtitle and audio language menu (as a long press on CC). */
        void openSubtitleSettings();
        /** @return the resolutions of the current video, highest first (e.g. 2160, 1440, 1080, ...) */
        List<Integer> getQualityHeights();
        /** @return the chosen maximum resolution, 0 for automatic (the best) */
        int getChosenQuality();
        /** @param height maximum resolution, 0 for automatic (the best) */
        void chooseQuality(int height);
        /** @return the resolution playing now, 0 when unknown */
        int getPlayingHeight();
        /** @return the kinds of audio stream of the current video, best first */
        List<RavBestAudio.Option> getAudioOptions();
        /** @return the key of the chosen kind of audio stream, null for automatic (the best) */
        String getChosenAudio();
        /** @param key an {@link RavBestAudio.Option#key}, null for automatic (the best) */
        void chooseAudio(String key);
        /** @return the audio stream playing now, null when unknown */
        RavBestAudio.Option getPlayingAudio();
        void onShownChanged(boolean shown);
    }

    private static final class Row {
        final String label;
        final String value;
        final boolean checked;
        final boolean more;

        Row(String label, String value, boolean checked, boolean more) {
            this.label = label;
            this.value = value;
            this.checked = checked;
            this.more = more;
        }
    }

    private final Host mHost;
    private final Set<Integer> mConsumedKeys = new HashSet<>();
    private final LinearLayout mPanel;
    private final TextView mTitle;
    private final LinearLayout mList;
    private final List<Row> mRows = new ArrayList<>();
    private final List<Integer> mQualityHeights = new ArrayList<>(); // PAGE_QUALITY rows: 0 = auto, then heights
    private final List<String> mAudioKeys = new ArrayList<>(); // PAGE_AUDIO rows: null = auto, then kinds
    private int mPage = PAGE_MAIN;
    private int mFocus;
    private int mMainFocus;

    public RavSettingsOverlay(Context context, Host host) {
        super(context);
        mHost = host;
        setVisibility(GONE);

        // a soft darkening on the right, so the panel stays readable over bright video
        View shade = new View(context);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00000000, 0x00000000, 0x59000000}));
        addView(shade, new LayoutParams(-1, -1));

        mPanel = new LinearLayout(context);
        mPanel.setOrientation(LinearLayout.VERTICAL);
        mPanel.setPadding(dp(14), dp(38), dp(14), dp(20));
        LayoutParams panelLp = new LayoutParams(dp(PANEL_WIDTH), -1, Gravity.END);
        panelLp.rightMargin = dp(20);
        addView(mPanel, panelLp);

        mTitle = new TextView(context);
        font(mTitle);
        mTitle.setTextSize(15);
        mTitle.setTextColor(INK);
        mTitle.setShadowLayer(dp(3), 0, dp(1), 0xB3000000);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-2, -2);
        titleLp.leftMargin = dp(4);
        titleLp.bottomMargin = dp(6);
        mPanel.addView(mTitle, titleLp);

        TextView hint = new TextView(context);
        font(hint);
        hint.setTextSize(8.5f);
        hint.setTextColor(0xE6FFFFFF);
        hint.setShadowLayer(dp(2), 0, 0, 0xB3000000);
        hint.setText(context.getString(R.string.rav_settings_hint));
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-2, -2);
        hintLp.leftMargin = dp(4);
        hintLp.bottomMargin = dp(14);
        mPanel.addView(hint, hintLp);

        mList = new LinearLayout(context);
        mList.setOrientation(LinearLayout.VERTICAL);
        mPanel.addView(mList, new LinearLayout.LayoutParams(-1, -2));
    }

    private int dp(float v) {
        return RavStyle.dp(getContext(), v);
    }

    public boolean isShown2() {
        return getVisibility() == VISIBLE;
    }

    public void open() {
        mPage = PAGE_MAIN;
        mFocus = 0;
        mMainFocus = 0;
        build();
        if (!isShown2()) {
            setVisibility(VISIBLE);
            setAlpha(0f);
            mPanel.setTranslationX(dp(PANEL_WIDTH + 20));
            animate().alpha(1f).setDuration(220).start();
            mPanel.animate().translationX(0).setDuration(380).setInterpolator(new DecelerateInterpolator(1.6f)).start();
            mHost.onShownChanged(true);
        }
    }

    public void close() {
        if (!isShown2()) {
            return;
        }
        mPanel.animate().translationX(dp(PANEL_WIDTH + 20)).setDuration(260).setInterpolator(new DecelerateInterpolator(1.2f)).start();
        animate().alpha(0f).setDuration(260).withEndAction(() -> {
            setVisibility(GONE);
            mList.removeAllViews();
            mHost.onShownChanged(false);
        }).start();
    }

    // ------------------------------------------------------------------ pages

    private void build() {
        Context ctx = getContext();
        mRows.clear();
        if (mPage == PAGE_MAIN) {
            mTitle.setText(ctx.getString(R.string.rav_settings));
            mRows.add(new Row(ctx.getString(R.string.rav_fix_picture), ctx.getString(R.string.rav_fix_picture_desc), false, false));
            mRows.add(new Row(ctx.getString(R.string.rav_subtitles_audio), null, false, true));
            mRows.add(new Row(ctx.getString(R.string.rav_quality), qualityValue(), false, true));
            mRows.add(new Row(ctx.getString(R.string.rav_audio_quality), audioValue(), false, true));
        } else if (mPage == PAGE_AUDIO) {
            mTitle.setText(ctx.getString(R.string.rav_audio_quality));
            String chosen = mHost.getChosenAudio();
            mAudioKeys.clear();
            mAudioKeys.add(null);
            RavBestAudio.Option playing = mHost.getPlayingAudio();
            mRows.add(new Row(ctx.getString(R.string.rav_quality_auto),
                    chosen == null && playing != null ? audioLabel(playing) : null, chosen == null, false));
            boolean chosenOffered = false;
            for (RavBestAudio.Option option : mHost.getAudioOptions()) {
                mAudioKeys.add(option.key);
                chosenOffered |= option.key.equals(chosen);
                mRows.add(new Row(audioLabel(option), null, option.key.equals(chosen), false));
            }
            if (chosen != null && !chosenOffered) {
                // chosen earlier, not offered by this video (the automatic choice plays): keep it visible
                mAudioKeys.add(chosen);
                mRows.add(new Row(audioKeyLabel(chosen), null, true, false));
            }
        } else {
            mTitle.setText(ctx.getString(R.string.rav_quality));
            int chosen = mHost.getChosenQuality();
            mQualityHeights.clear();
            mQualityHeights.add(0);
            mQualityHeights.addAll(mHost.getQualityHeights());
            if (chosen > 0 && !mQualityHeights.contains(chosen)) {
                mQualityHeights.add(chosen); // chosen earlier, not offered by this video: keep it visible
            }
            for (int height : mQualityHeights) {
                if (height == 0) {
                    int playing = mHost.getPlayingHeight();
                    mRows.add(new Row(ctx.getString(R.string.rav_quality_auto),
                            chosen == 0 && playing > 0 ? playing + "p" : null, chosen == 0, false));
                } else {
                    mRows.add(new Row(height + "p", null, chosen == height, false));
                }
            }
        }
        mFocus = Math.max(0, Math.min(mFocus, mRows.size() - 1));
        render();
    }

    private String qualityValue() {
        int chosen = mHost.getChosenQuality();
        if (chosen > 0) {
            return chosen + "p";
        }
        int playing = mHost.getPlayingHeight();
        String auto = getContext().getString(R.string.rav_quality_auto);
        return playing > 0 ? auto + "  ·  " + playing + "p" : auto;
    }

    private String audioValue() {
        String auto = getContext().getString(R.string.rav_quality_auto);
        String chosen = mHost.getChosenAudio();
        RavBestAudio.Option playing = mHost.getPlayingAudio();
        if (chosen == null) {
            return playing != null ? auto + "  ·  " + audioLabel(playing) : auto;
        }
        return playing != null ? audioLabel(playing) : audioKeyLabel(chosen);
    }

    /** e.g. "Opus  ·  160 kbps", "Dolby Digital 5.1  ·  384 kbps", "AAC  ·  128 kbps  ·  stable volume" */
    private String audioLabel(RavBestAudio.Option option) {
        StringBuilder label = new StringBuilder(codecName(option.codec));
        if (option.surround) {
            label.append(" 5.1");
        }
        if (option.bitrate > 0) {
            label.append("  ·  ").append(Math.round(option.bitrate / 1000f)).append(" kbps");
        }
        if (option.drc) {
            label.append("  ·  ").append(getContext().getString(R.string.rav_audio_drc));
        }
        return label.toString();
    }

    /** A label from a key alone (codec|5.1|drc), for a choice the current video doesn't offer. */
    private String audioKeyLabel(String key) {
        String[] parts = key.split("\\|");
        StringBuilder label = new StringBuilder(codecName(parts[0]));
        for (int i = 1; i < parts.length; i++) {
            label.append("drc".equals(parts[i]) ? "  ·  " + getContext().getString(R.string.rav_audio_drc) : " " + parts[i]);
        }
        return label.toString();
    }

    private static String codecName(String codec) {
        switch (codec) {
            case RavBestAudio.CODEC_OPUS:
                return "Opus";
            case RavBestAudio.CODEC_AAC:
                return "AAC";
            case RavBestAudio.CODEC_AC3:
                return "Dolby Digital";
            case RavBestAudio.CODEC_EAC3:
                return "Dolby Digital Plus";
            default:
                return codec.toUpperCase();
        }
    }

    private void render() {
        mList.removeAllViews();
        for (int i = 0; i < mRows.size(); i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            mList.addView(rowView(mRows.get(i), i == mFocus), lp);
        }
    }

    private View rowView(Row row, boolean focused) {
        Context ctx = getContext();
        LinearLayout view = new LinearLayout(ctx);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(dp(14), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(focused ? ROW_FILL_FOCUSED : ROW_FILL);
        bg.setCornerRadius(dp(12));
        bg.setStroke(Math.max(1, dp(0.75f)), ROW_EDGE);
        view.setBackground(bg);
        if (Build.VERSION.SDK_INT >= 21) {
            view.setElevation(dp(2));
        }

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        view.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView label = new TextView(ctx);
        sansMedium(label);
        label.setTextSize(12);
        label.setTextColor(focused ? INK_FOCUSED : INK);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setText(row.label);
        texts.addView(label);

        if (!TextUtils.isEmpty(row.value)) {
            TextView value = new TextView(ctx);
            font(value);
            value.setTextSize(9);
            value.setTextColor(focused ? INK_FOCUSED_SOFT : INK_SOFT);
            value.setSingleLine(true);
            value.setEllipsize(TextUtils.TruncateAt.END);
            value.setText(row.value);
            LinearLayout.LayoutParams valueLp = new LinearLayout.LayoutParams(-2, -2);
            valueLp.topMargin = dp(2);
            texts.addView(value, valueLp);
        }

        if (row.checked) {
            View dot = new View(ctx);
            dot.setBackground(oval(AMBER));
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
            dotLp.leftMargin = dp(10);
            view.addView(dot, dotLp);
        } else if (row.more) {
            TextView chevron = new TextView(ctx);
            sansMedium(chevron);
            chevron.setTextSize(14);
            chevron.setTextColor(focused ? INK_FOCUSED_SOFT : INK_SOFT);
            chevron.setText("›");
            LinearLayout.LayoutParams chevronLp = new LinearLayout.LayoutParams(-2, -2);
            chevronLp.leftMargin = dp(10);
            view.addView(chevron, chevronLp);
        }
        return view;
    }

    // ------------------------------------------------------------------ keys

    public boolean dispatchKey(KeyEvent event) {
        if (!isShown2()) {
            return false;
        }
        int code = event.getKeyCode();
        boolean ours = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_LEFT
                || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_BACK || isOk(code);
        if (!ours) {
            return false; // play / pause etc. keep working
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            mConsumedKeys.remove(code);
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return true;
        }
        boolean first = event.getRepeatCount() == 0;
        if (first) {
            mConsumedKeys.add(code);
        } else if (!mConsumedKeys.contains(code)) {
            return true; // a key held down from before the panel opened
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (mFocus > 0) {
                    mFocus--;
                    render();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (mFocus < mRows.size() - 1) {
                    mFocus++;
                    render();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_BACK:
                if (first) {
                    back();
                }
                return true;
        }
        if (first) {
            choose(); // OK or ▶
        }
        return true;
    }

    private static boolean isOk(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private void back() {
        if (mPage != PAGE_MAIN) {
            mPage = PAGE_MAIN;
            mFocus = mMainFocus;
            build();
        } else {
            close();
        }
    }

    private void choose() {
        if (mPage == PAGE_MAIN) {
            switch (mFocus) {
                case ITEM_FIX_PICTURE:
                    close();
                    mHost.fixPictureSize();
                    break;
                case ITEM_SUBTITLES:
                    close();
                    mHost.openSubtitleSettings();
                    break;
                case ITEM_QUALITY:
                    mMainFocus = mFocus;
                    mPage = PAGE_QUALITY;
                    mFocus = Math.max(0, qualityIndexOf(mHost.getChosenQuality()));
                    build();
                    break;
                case ITEM_AUDIO:
                    mMainFocus = mFocus;
                    mPage = PAGE_AUDIO;
                    build(); // fills mAudioKeys
                    mFocus = Math.max(0, mAudioKeys.indexOf(mHost.getChosenAudio()));
                    render();
                    break;
            }
        } else if (mPage == PAGE_AUDIO) {
            if (mFocus < mAudioKeys.size()) {
                mHost.chooseAudio(mAudioKeys.get(mFocus));
                close();
            }
        } else if (mFocus < mQualityHeights.size()) {
            mHost.chooseQuality(mQualityHeights.get(mFocus));
            close();
        }
    }

    private int qualityIndexOf(int height) {
        if (height == 0) {
            return 0;
        }
        List<Integer> heights = mHost.getQualityHeights();
        int index = heights.indexOf(height);
        return index >= 0 ? index + 1 : 0;
    }
}
