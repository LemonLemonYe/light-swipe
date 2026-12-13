package cn.local.lightswipe;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Collections;
import java.util.regex.Pattern;

/** Pure Java decision logic. Coordinates are fractions of the current display, never fixed pixels. */
public final class AdRuleEngine {
    public enum Kind { NO_AD, UNCERTAIN, WAIT, CONFIRM, SWIPE, LATCHED }
    public enum CountdownArea {
        ORIGINAL, SMART;

        boolean includes(Line line, boolean landscape, boolean countdownLabel) {
            float y=line.cy();
            if (this==ORIGINAL) return line.edge() || (y<=.65f && countdownLabel);
            return y>=.75f || (y<=.25f && (!landscape || (line.left+line.right)/2>=.5f));
        }
    }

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
        private final boolean blocksExit, prohibited, timed;
        public final int seconds;
        Observation(boolean ad, boolean prompt, boolean waiting, boolean hasText, int seconds) {
            this(ad,prompt,waiting,hasText,seconds,false);
        }
        Observation(boolean ad, boolean prompt, boolean waiting, boolean hasText, int seconds, boolean fullHint) {
            this(ad,prompt,waiting,hasText,seconds,fullHint,false,false,waiting);
        }
        private Observation(boolean ad, boolean prompt, boolean waiting, boolean hasText, int seconds, boolean fullHint, boolean remnants, boolean prohibited, boolean timed) {
            this.timed=timed || seconds>0;
            this.prohibited=prohibited;
            this.blocksExit = ad || prompt || waiting || remnants;
            this.fullHint = fullHint;
            this.ad = ad; this.prompt = prompt; this.waiting = waiting;
            this.hasText = hasText; this.seconds = seconds;
        }
    }

    // Local diagnostics contain categories only, never recognized text or custom terms.
    enum Hold {
        EXIT("上滑后未确认翻页"), PROHIBITED("检测到禁止上滑提示"), MISSING_BADGE("未确认广告标识"),
        MISSING_HINT("未确认上滑提示"), DISABLED("此类广告已关闭"), WAIT("仍有等待提示"),
        REJECTED("系统未执行上滑"), INTERRUPTED("上滑被打断"), COVERED("悬浮框挡住手势路径");
        final String label;
        Hold(String label) { this.label=label; }
    }

    public static final class Decision {
        public final Kind kind;
        public final String message;
        final Hold hold;
        Decision(Kind kind, String message, Hold hold) {
            this.kind=kind; this.message=message; this.hold=hold;
        }
    }

    private static final Pattern TIME_AFTER = Pattern.compile("[0-9一二三四五六七八九十]+(?:s|秒|分|分钟)?后");
    private static final Pattern RESTRICTED_ACTION = Pattern.compile("上滑|滑动|跳过|继续|解锁|返回剧集");
    private static final Pattern PROMOTION = Pattern.compile("金币|优惠券|折扣券|领券|限时特惠|立即领取|立即使用|商家推荐|精彩应用");
    private static final Pattern NEGATIVE = Pattern.compile("请勿|不要|不可|不能|无法|不支持|禁止|不允许|切勿");
    private static final Pattern NEGATIVE_END = Pattern.compile("(?:"+NEGATIVE.pattern()+")[，,。:!]*$");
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

    private final AdCountdown countdown = new AdCountdown();
    private long candidateSince = -1, lastObservation = -1, clearSince = -1, swipeAt;
    private long pageScrollAt = -1;
    private int candidates, clearFrames;
    private boolean latched, sawCountdown, trailingFrame;
    private static final long TRANSITION_MS=2000, PAGE_SIGNAL_MS=6000;

    public static String normalize(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Z}]+", "");
    }

    static boolean negativeFragment(Line line) {
        return NEGATIVE_END.matcher(line.text).find();
    }

    // OCR, a cropped retry and accessibility labels can arrive in different
    // orders. Pair by screen position, never concatenate two positive fragments.
    private static boolean prohibitedNearby(Line hint, List<Line> lines) {
        for (Line other:lines) {
            if (other==hint || !negativeFragment(other)) continue;
            float dx=Math.max(hint.left-other.right, other.left-hint.right);
            float dy=Math.max(hint.top-other.bottom, other.top-hint.bottom);
            if (dx<=.06f && dy<=.065f && Math.abs(hint.cy()-other.cy())<=.15f) return true;
        }
        return false;
    }

    public static Observation inspect(List<Line> lines) {
        return inspect(lines, java.util.Collections.singleton("上滑"));
    }

    public static Observation inspect(List<Line> lines, java.util.Set<String> terms) {
        return inspect(lines,terms,Collections.emptySet(),false);
    }

    public static Observation inspect(List<Line> lines, Set<String> terms, Set<String> phrases, boolean landscape) {
        return inspect(lines,terms,phrases,landscape,CountdownArea.ORIGINAL);
    }

    public static Observation inspect(List<Line> lines, Set<String> terms, Set<String> phrases, boolean landscape,
                                      CountdownArea area) {
        boolean smart=area==CountdownArea.SMART;
        boolean ad = false, prompt = false, waiting = false, hasText = false, full = false, remnants = false, prohibited = false;
        boolean timed = false;
        int seconds = 0;
        for (Line line : lines) {
            String t = line.text;
            // Evidence against leaving only. A damaged badge, a partial hint or
            // an install button must never grant permission to swipe.
            remnants |= (line.left>=.65f && line.cy()<=.25f && t.startsWith("广告"))
                    || (line.edge() && t.contains("上滑"))
                    || (line.cy()>=.65f && (t.equals("进入小游戏") || t.equals("点击即玩") || t.equals("立即下载")));
            AdCountdown.Reading reading = AdCountdown.read(t);
            String timing = reading.text;
            boolean marketing = reading.ignored || PROMOTION.matcher(t).find();
            boolean matchesHint = terms.stream().anyMatch(word -> !word.isEmpty() && t.contains(word));
            boolean exactHint=fullHint(line,phrases,landscape);
            boolean badgeOnly=AD.matcher(t).matches() || (line.left>=.65f && line.cy()<=.25f && t.matches("广告[l1][\\p{P}\\p{S}]*"));
            if (line.edge() && (badgeOnly
                    || (t.length() <= 32 && line.separatedBadge && matchesHint))) ad = true;
            // Wait/negative text vetoes all positive hints, including split OCR lines.
            boolean related=matchesHint || exactHint || t.contains("上滑") || phrases.stream().anyMatch(t::contains);
            boolean action=smart && RESTRICTED_ACTION.matcher(timing).find();
            boolean forbidden=(related || action) && (NEGATIVE.matcher(t).find()
                    || ((smart || line.edge()) && prohibitedNearby(line,lines)));
            if ((smart || line.edge()) && forbidden) prohibited=true;
            boolean countdownLabel = timing.contains("倒计时") || timing.contains("倒计吋");
            boolean timerText = countdownLabel || timing.contains("稍后") || TIME_AFTER.matcher(timing).find()
                    || timing.contains("等待") || timing.contains("稍等") || timing.contains("秒后")
                    || timing.contains("s后") || timing.contains("剩余") || timing.contains("结束后")
                    || timing.contains("看完后");
            // Only generic clocks are scoped. An explicit restriction anywhere can veto,
            // never authorize, a gesture. Work from the text after removing expiry clocks.
            boolean blocked = forbidden || t.contains("暂不可") || t.contains("暂不能");
            boolean explicitWait = smart && ((action && (timerText || reading.seconds>0))
                    || (countdownLabel && timing.contains("结束后"))
                    || (timing.contains("观看") && TIME_AFTER.matcher(timing).find()));
            boolean waitPhrase = timerText || blocked || explicitWait;
            boolean waitRegion = area.includes(line,landscape,countdownLabel) || explicitWait || (smart && blocked);
            // Ignored timers alone cannot prove that the previous ad has been left.
            hasText |= !marketing && (!smart || waitRegion || (!timerText && reading.seconds==0))
                    && t.length() >= 3 && t.codePoints().filter(Character::isLetter).count() >= 2;
            if (waitRegion && waitPhrase) {
                waiting = true;
                timed |= timerText;
            }
            // A rejected timer such as “181秒后可上滑” is not itself permission to swipe.
            if (!reading.ignored && !waitPhrase) {
                if (exactHint) full = true;
                if (line.edge() && !badgeOnly && matchesHint && t.length() <= 40) prompt = true;
            }
            if (waitRegion && reading.seconds > 0 && (matchesHint || t.contains("上滑")
                    || waitPhrase || AdCountdown.standalone(timing))) {
                waiting = true;
                seconds = Math.max(seconds, reading.seconds);
            }
        }
        return new Observation(ad, prompt || full, waiting, hasText, seconds, full, remnants, prohibited, timed);
    }

    public Decision accept(Observation o, long now) {
        return accept(o,now,true,true);
    }

    public Decision accept(Observation o,long now,boolean allowTimer,boolean allowDirect) {
        if (lastObservation >= 0 && now - lastObservation > 2200) invalidate();
        lastObservation = now;
        if (latched || sawCountdown) {
            // A recent target page scroll can stand in for subtitles. A scroll by
            // itself never releases the latch. The service rejects unreadable captures.
            boolean scrolled = pageScrollAt >= 0 && now >= pageScrollAt && now - pageScrollAt <= PAGE_SIGNAL_MS;
            // Only the first frame may still belong to the previous page. It
            // never counts toward exit. Any later ad evidence cancels the signal.
            if (o.blocksExit && !(trailingFrame && scrolled && now-pageScrollAt<=TRANSITION_MS
                    && !o.waiting && (o.ad || o.prompt))) pageScrollAt = -1;
            trailingFrame=false;
            if (!o.blocksExit && (o.hasText || scrolled)) {
                if (clearSince < 0) clearSince = now;
                clearFrames++;
                if (clearFrames >= 3 && now - clearSince >= 1800 && !countdown.active(now)) {
                    reset();
                    return decision(Kind.NO_AD, "已离开广告 · 看剧中");
                }
            } else { clearFrames = 0; clearSince = -1; }
            if (latched) return now - swipeAt > 7000
                    ? new Decision(Kind.LATCHED,"已滑一次 · 未确认离开，请手动处理",Hold.EXIT)
                    : decision(Kind.LATCHED,"已滑一次 · 确认页面变化");
        }
        // Vetoes are conservative even if the ad badge is temporarily obscured. A missing badge
        // must not erase a countdown deadline that becomes relevant on the next readable frame.
        countdown.observe(now, o.seconds);
        if (o.waiting) sawCountdown |= o.timed;
        if (o.waiting || countdown.active(now)) {
            clearCandidate();
            if (o.prohibited) return new Decision(Kind.WAIT,Hold.PROHIBITED.label,Hold.PROHIBITED);
            if (countdown.active(now)) return decision(Kind.WAIT,"等待倒计时 · " + countdown.remaining(now) + " 秒");
            return new Decision(Kind.WAIT,"仍有等待提示 · 暂不操作",o.ad||o.prompt ? Hold.WAIT : null);
        }
        if (!o.ad && !o.fullHint) {
            clearCandidate();
            return o.prompt ? new Decision(Kind.UNCERTAIN,"未确认广告 · 暂不操作",Hold.MISSING_BADGE)
                    : decision(Kind.NO_AD,"看剧中 · 等待广告");
        }
        if (!o.prompt) {
            clearCandidate();
            return new Decision(Kind.UNCERTAIN,"广告中 · 等待上滑提示",Hold.MISSING_HINT);
        }
        if (!(sawCountdown ? allowTimer : allowDirect)) {
            clearCandidate();
            return new Decision(Kind.UNCERTAIN,"此类广告已关闭 · 请手动上滑",Hold.DISABLED);
        }
        if (candidateSince < 0) candidateSince = now;
        candidates++;
        if (candidates >= 2 && now - candidateSince >= 650) return decision(Kind.SWIPE, "已确认 · 准备上滑");
        return decision(Kind.CONFIRM, "确认可上滑提示");
    }

    /** Reserve the ad before dispatch; a failed/cancelled gesture also stays latched to avoid blind retries. */
    public void markSwipe(long now) {
        invalidate();
        latched = true; swipeAt = now;
    }
    void targetScrolled(long now, boolean pageTurn) {
        // A pager may end its animation with several tiny deltas. Those
        // invalidate an old capture, but must not erase or extend a page turn.
        long previous = pageScrollAt;
        boolean firstPending = trailingFrame;
        invalidate();
        if (!latched && !sawCountdown) return;
        if (previous >= 0 && now-previous <= TRANSITION_MS) {
            pageScrollAt=previous;
            trailingFrame=firstPending;
        } else if (pageTurn) {
            pageScrollAt=now;
            // An immediate scroll may just be our own gesture bouncing back.
            trailingFrame=latched && now-swipeAt>=1700;
        }
    }
    /** Rotation, pause and transient overlays invalidate candidates but preserve the ad latch/deadline. */
    public void invalidate() { countdown.interrupt(); clearCandidate(); lastObservation = -1; clearSince = -1; clearFrames = 0; pageScrollAt = -1; trailingFrame=false; }
    public void reset() {
        invalidate(); latched = false; sawCountdown = false; countdown.reset();
    }
    int remainingSeconds(long now) { return countdown.remaining(now); }
    private void clearCandidate() { candidateSince = -1; candidates = 0; }
    private static Decision decision(Kind kind, String message) { return new Decision(kind, message, null); }
}
