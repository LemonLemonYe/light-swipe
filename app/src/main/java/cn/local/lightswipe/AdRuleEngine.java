package cn.local.lightswipe;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure Java decision logic. Coordinates are fractions of the current display, never fixed pixels. */
public final class AdRuleEngine {
    public enum Kind { NO_AD, UNCERTAIN, WAIT, CONFIRM, SWIPE, LATCHED }

    public static final class Line {
        public final String text;
        final boolean separatedBadge;
        public final float left, top, right, bottom;
        public Line(String text, float left, float top, float right, float bottom) {
            this.text = normalize(text);
            this.separatedBadge = SEPARATE_BADGE.matcher(text == null ? "" : text).find();
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
        }
        float cy() { return (top + bottom) / 2; }
        boolean edge() { return cy() <= .32f || cy() >= .78f; }
    }

    public static final class Observation {
        public final boolean ad, prompt, waiting, hasText, fullHint;
        public final int seconds;
        Observation(boolean ad, boolean prompt, boolean waiting, boolean hasText, int seconds) {
            this(ad,prompt,waiting,hasText,seconds,false);
        }
        Observation(boolean ad, boolean prompt, boolean waiting, boolean hasText, int seconds, boolean fullHint) {
            this.fullHint = fullHint;
            this.ad = ad; this.prompt = prompt; this.waiting = waiting;
            this.hasText = hasText; this.seconds = seconds;
        }
    }

    public static final class Decision {
        public final Kind kind;
        public final String message;
        Decision(Kind kind, String message) { this.kind = kind; this.message = message; }
    }

    private static final Pattern SECONDS = Pattern.compile("(?<![0-9])([0-9]{1,3})\\s*(?:s|秒)");
    private static final Pattern BARE_SECONDS = Pattern.compile("[0-9]{1,3}(?:s|秒)");
    private static final Pattern TIME_AFTER = Pattern.compile("[0-9一二三四五六七八九十]+(?:s|秒)?后");
    private static final Pattern SEPARATE_BADGE = Pattern.compile("(?<![\\p{L}\\p{N}])广告(?![\\p{L}\\p{N}])");
    private static final Pattern AD = Pattern.compile("^[^\\p{L}\\p{N}]*广告(?:[^\\p{L}\\p{N}]|v)*$");
    // OCR sometimes renders the double-chevron icon as 公 or 会.
    private static final Pattern ARROW = Pattern.compile("^[\\p{P}\\p{S}]*[公会]?");
    static boolean fullHint(Line line, Set<String> phrases, boolean landscape) {
        float x=(line.left+line.right)/2, y=line.cy();
        boolean inRegion=landscape ? x>=.5f && y<=.25f : x>=.125f && x<=.875f && y>=.86f;
        if (!inRegion || phrases.isEmpty()) return false;
        String text=line.text;
        String withoutArrow=ARROW.matcher(text).replaceFirst("");
        return (!text.equals("上滑") && phrases.contains(text)) ||
                (!withoutArrow.equals("上滑") && phrases.contains(withoutArrow));
    }

    private long countdownUntil, candidateSince = -1, lastObservation = -1, clearSince = -1, swipeAt;
    private int candidates, clearFrames;
    private boolean latched, sawCountdown;

    public static String normalize(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Z}]+", "");
    }

    public static Observation inspect(List<Line> lines) {
        return inspect(lines, java.util.Collections.singleton("上滑"));
    }

    public static Observation inspect(List<Line> lines, java.util.Set<String> terms) {
        return inspect(lines,terms,Collections.emptySet(),false);
    }

    public static Observation inspect(List<Line> lines, Set<String> terms, Set<String> phrases, boolean landscape) {
        boolean ad = false, prompt = false, waiting = false, hasText = false, full = false;
        int seconds = 0;
        for (Line line : lines) {
            String t = line.text;
            boolean matchesHint = terms.stream().anyMatch(word -> !word.isEmpty() && t.contains(word));
            boolean exactHint=fullHint(line,phrases,landscape);
            // A recording clock, battery percentage or empty OCR is not evidence of returning to drama.
            hasText |= t.length() >= 3 && t.codePoints().filter(Character::isLetter).count() >= 2;
            boolean badgeOnly=AD.matcher(t).matches() || (line.left>=.65f && line.cy()<=.25f && t.matches("广告[l1][\\p{P}\\p{S}]*"));
            if (line.edge() && (badgeOnly
                    || (t.length() <= 32 && line.separatedBadge && matchesHint))) ad = true;
            // Wait/negative text vetoes all positive hints, including split OCR lines.
            boolean waitPhrase = t.contains("倒计时") || t.contains("倒计吋")
                    || t.contains("请等待") || t.contains("稍后") || t.contains("暂不可")
                    || t.contains("暂不能") || t.contains("不可上滑") || t.contains("不能上滑")
                    || t.contains("无法上滑") || t.contains("请勿上滑") || t.contains("不要上滑")
                    || t.contains("禁止上滑") || TIME_AFTER.matcher(t).find() || t.contains("等待")
                    || t.contains("稍等") || t.contains("秒后") || t.contains("s后")
                    || t.contains("剩余") || t.contains("结束后") || t.contains("看完后")
                    || ((matchesHint || phrases.stream().anyMatch(t::contains) || t.contains("上滑")) && (t.contains("请勿") || t.contains("不要") || t.contains("不可") || t.contains("不能")
                    || t.contains("无法") || t.contains("不支持") || t.contains("禁止")));
            // Central app toast is a veto too, but captions can never be a positive trigger.
            boolean waitRegion = line.edge() || (line.cy() <= .65f && t.contains("倒计时"));
            if (waitRegion && waitPhrase) waiting = true;
            if (exactHint && !waitPhrase) full = true;
            if (line.edge() && !badgeOnly && matchesHint && t.length() <= 40 && !waitPhrase) prompt = true;
            if (line.edge() && (matchesHint || t.contains("上滑") || waitPhrase || BARE_SECONDS.matcher(t).matches())) {
                Matcher matcher = SECONDS.matcher(t);
                while (matcher.find()) {
                    int n = Integer.parseInt(matcher.group(1));
                    // An implausible OCR reading must fail closed, never become permission to swipe.
                    if (n > 0) { waiting = true; seconds = Math.max(seconds, n); }
                }
            }
        }
        return new Observation(ad, prompt || full, waiting, hasText, seconds, full);
    }

    public Decision accept(Observation o, long now) {
        return accept(o,now,true,true);
    }

    public Decision accept(Observation o,long now,boolean allowTimer,boolean allowDirect) {
        if (lastObservation >= 0 && now - lastObservation > 2200) clearCandidate();
        lastObservation = now;
        if (latched || sawCountdown) {
            // Require sustained, readable non-ad frames. An OCR failure or blank screen is not an exit.
            if (!o.ad && !o.prompt && !o.waiting && o.hasText) {
                if (clearSince < 0) clearSince = now;
                clearFrames++;
                if (clearFrames >= 3 && now - clearSince >= 1800 && now >= countdownUntil) {
                    latched = false; sawCountdown = false; countdownUntil = 0; clearFrames = 0; clearSince = -1;
                    return decision(Kind.NO_AD, "已离开广告 · 看剧中");
                }
            } else { clearFrames = 0; clearSince = -1; }
            if (latched) return decision(Kind.LATCHED, now - swipeAt > 7000
                    ? "已滑一次 · 未确认离开，请手动处理" : "已滑一次 · 确认页面变化");
        }
        // Vetoes are conservative even if the ad badge is temporarily obscured. A missing badge
        // must not erase a countdown deadline that becomes relevant on the next readable frame.
        if (o.waiting) {
            sawCountdown = true;
            clearCandidate();
            if (o.seconds > 0) countdownUntil = Math.max(countdownUntil, now + o.seconds * 1000L + 250);
            return decision(Kind.WAIT, o.seconds > 0 ? "等待倒计时 · " + o.seconds + " 秒" : "仍有等待提示 · 暂不操作");
        }
        if (!o.ad && !o.fullHint) {
            clearCandidate();
            return decision(o.prompt ? Kind.UNCERTAIN : Kind.NO_AD,
                    o.prompt ? "未确认广告 · 暂不操作" : "看剧中 · 等待广告");
        }
        if (now < countdownUntil) {
            clearCandidate();
            return decision(Kind.WAIT, "确认倒计时结束");
        }
        if (!o.prompt) {
            clearCandidate();
            return decision(Kind.UNCERTAIN, "广告中 · 等待上滑提示");
        }
        if (!(sawCountdown ? allowTimer : allowDirect)) {
            clearCandidate();
            return decision(Kind.UNCERTAIN,"此类广告已关闭 · 请手动上滑");
        }
        if (candidateSince < 0) candidateSince = now;
        candidates++;
        if (candidates >= 2 && now - candidateSince >= 650) return decision(Kind.SWIPE, "已确认 · 准备上滑");
        return decision(Kind.CONFIRM, "确认可上滑提示");
    }

    /** Reserve the ad before dispatch; a failed/cancelled gesture also stays latched to avoid blind retries. */
    public void markSwipe(long now) {
        latched = true; swipeAt = now; clearFrames = 0; clearSince = -1; clearCandidate();
    }
    /** Rotation, pause and transient overlays invalidate candidates but preserve the ad latch/deadline. */
    public void invalidate() { clearCandidate(); lastObservation = -1; clearSince = -1; clearFrames = 0; }
    public void reset() {
        invalidate(); latched = false; sawCountdown = false; countdownUntil = 0;
    }
    private void clearCandidate() { candidateSince = -1; candidates = 0; }
    private static Decision decision(Kind kind, String message) { return new Decision(kind, message); }
}
