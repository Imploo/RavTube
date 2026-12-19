package com.liskovsoft.smartyoutubetv2.common.rav;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RavTube: always plays the best audio stream, like {@link RavBestTrack} does for video.
 *
 * The candidates are the tracks the player already kept, in the audio language that is set (unsupported codecs
 * are filtered out before this). Order of preference:
 *   1. without DRC ("stable volume" compresses the dynamics)
 *   2. stereo over surround: on a stereo set a 5.1 stream is only a downmix
 *   3. quality: bitrate, where Opus counts 1.5 times (Opus 160 kbps sounds like AAC ~240 kbps),
 *      so AAC 256 > Opus 160 > AAC 128
 *   4. 48 kHz over 44.1 kHz (Android outputs 48 kHz: no resampling)
 *
 * The player settings can also choose a kind of stream by hand ({@link #setChosen}), e.g. "AAC" or "Opus";
 * the best bitrate of that kind plays. It lasts until it's set back to automatic or the app restarts.
 * When the video has no stream of that kind, the automatic choice plays.
 *
 * When the audio renderer fails ({@link #onAudioError}), that kind is skipped until the app restarts,
 * so the player doesn't pick the same broken stream again and again.
 */
public class RavBestAudio {
    private static final String TAG = RavBestAudio.class.getSimpleName();
    public static final String CODEC_OPUS = "opus";
    public static final String CODEC_AAC = "aac";
    public static final String CODEC_AC3 = "ac3";
    public static final String CODEC_EAC3 = "eac3";

    private static String sChosenKind; // null: automatic
    private static Format sPicked;
    private static final List<Option> sOptions = new ArrayList<>();
    private static final Set<String> sBrokenKinds = new HashSet<>();

    public interface Filter {
        boolean accept(MediaTrack track);
    }

    /** A kind of audio stream of the last video, with its best bitrate. */
    public static final class Option {
        /** Identifies the kind, see {@link #setChosen} */
        public final String key;
        /** One of the CODEC_ constants, or the raw codec string */
        public final String codec;
        public final boolean surround;
        public final boolean drc;
        /** In bits per second, -1 when unknown */
        public final int bitrate;

        Option(Format format) {
            codec = codec(format);
            surround = isSurround(format);
            drc = TrackSelectorUtil.isDrc(format);
            bitrate = format.bitrate;
            key = codec + (surround ? "|5.1" : "") + (drc ? "|drc" : "");
        }
    }

    /** @return the best audio track, or null to fall back to the normal selection */
    public static MediaTrack pick(MediaTrack[][] groups, Filter filter) {
        if (groups == null) {
            return null;
        }
        MediaTrack best = null;   // automatic
        MediaTrack chosen = null; // best of the chosen kind
        Map<String, MediaTrack> kinds = new LinkedHashMap<>();

        for (MediaTrack[] group : groups) {
            if (group == null) {
                continue;
            }
            for (MediaTrack track : group) {
                if (track == null || track.format == null || !filter.accept(track)) {
                    continue;
                }
                String kind = kind(track.format);
                MediaTrack bestOfKind = kinds.get(kind);
                if (bestOfKind == null || better(track, bestOfKind)) {
                    kinds.put(kind, track);
                }
                if (sBrokenKinds.contains(kind)) {
                    continue;
                }
                if (best == null || better(track, best)) {
                    best = track;
                }
                if (kind.equals(sChosenKind) && (chosen == null || better(track, chosen))) {
                    chosen = track;
                }
            }
        }

        List<MediaTrack> ordered = new ArrayList<>(kinds.values());
        // best first, like the resolutions on the picture quality page
        Collections.sort(ordered, (a, b) -> better(a, b) ? -1 : better(b, a) ? 1 : 0);
        sOptions.clear();
        for (MediaTrack track : ordered) {
            if (!sBrokenKinds.contains(kind(track.format))) {
                sOptions.add(new Option(track.format));
            }
        }

        MediaTrack result = chosen != null ? chosen : best;
        if (result != null) {
            sPicked = result.format;
            Log.d(TAG, "Best audio track: " + result.format + (chosen != null ? " (chosen: " + sChosenKind + ")" : ""));
        }
        return result;
    }

    /** @return the kinds of audio stream of the last video, best first */
    public static List<Option> getOptions() {
        return new ArrayList<>(sOptions);
    }

    /** @return the key of the chosen kind, null for automatic (the best) */
    public static String getChosen() {
        return sChosenKind;
    }

    /** @param key an {@link Option#key}, null for automatic (the best) */
    public static void setChosen(String key) {
        sChosenKind = key;
    }

    /** @return the stream for the given format (e.g. the one playing now), null when unknown */
    public static Option describe(Format format) {
        return format != null && format.sampleMimeType != null ? new Option(format) : null;
    }

    /** The audio renderer failed: skip the kind that was picked last until the app restarts. */
    public static void onAudioError() {
        if (sPicked == null) {
            return;
        }
        String kind = kind(sPicked);
        sBrokenKinds.add(kind);
        if (kind.equals(sChosenKind)) {
            sChosenKind = null;
        }
        Log.e(TAG, "Audio error with " + sPicked + ": skipping " + kind + " from now on");
        sPicked = null;
    }

    private static String kind(Format format) {
        return new Option(format).key;
    }

    private static boolean better(MediaTrack a, MediaTrack b) {
        Format fa = a.format;
        Format fb = b.format;
        boolean drcA = TrackSelectorUtil.isDrc(fa);
        boolean drcB = TrackSelectorUtil.isDrc(fb);
        if (drcA != drcB) {
            return !drcA;
        }
        boolean surroundA = isSurround(fa);
        boolean surroundB = isSurround(fb);
        if (surroundA != surroundB) {
            return !surroundA;
        }
        float qualityA = quality(fa);
        float qualityB = quality(fb);
        if (qualityA != qualityB) {
            return qualityA > qualityB;
        }
        return fa.sampleRate == 48_000 && fb.sampleRate != 48_000;
    }

    private static float quality(Format format) {
        if (format.bitrate <= 0) {
            return 0;
        }
        return CODEC_OPUS.equals(codec(format)) ? format.bitrate * 1.5f : format.bitrate;
    }

    private static boolean isSurround(Format format) {
        return format.channelCount > 2 || TrackSelectorUtil.is51Audio(format);
    }

    private static String codec(Format format) {
        String codecs = format.codecs != null ? format.codecs.toLowerCase() : "";
        String mime = format.sampleMimeType != null ? format.sampleMimeType.toLowerCase() : "";
        if (codecs.contains("opus") || mime.contains("opus")) {
            return CODEC_OPUS;
        }
        if (codecs.startsWith("mp4a") || mime.contains("mp4a") || mime.contains("aac")) {
            return CODEC_AAC;
        }
        if (codecs.contains("ec-3") || mime.contains("eac3")) {
            return CODEC_EAC3;
        }
        if (codecs.contains("ac-3") || mime.contains("ac3")) {
            return CODEC_AC3;
        }
        return !codecs.isEmpty() ? codecs : mime;
    }
}
