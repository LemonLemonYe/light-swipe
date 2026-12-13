package cn.local.lightswipe;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Classifies timer fragments and tracks a single ad's deadline on the monotonic clock. */
final class AdCountdown {
    static final int MAX_SECONDS = 180;
    private static final long GUARD_MS = 250;
    private static final String NUMBER = "[0-9]{1,9}";
    private static final String DURATION = "(?<![0-9])" + NUMBER
            + "(?::[0-5][0-9](?::[0-5][0-9])?|分钟?(?:[0-5]?[0-9]秒)?|秒|s|(?=后))";
    private static final String PREFIX = "(?:倒计[时吋]|剩余(?:时间)?|等待)(?:还剩|剩余)?";
    private static final String ITEM = "(?:礼包|活动|优惠券|折扣券|奖励|福利|优惠)";
    private static final String END = "(?:消失|结束|失效|过期|到期|截止)";
    // Keep the rest of the line intact: an expiry can share a line with a skip timer.
    private static final Pattern EXPIRY = Pattern.compile(
            "(?:" + PREFIX + "[:：]?)?" + DURATION + "后(?:失效|过期|" + ITEM + "(?:将)?" + END + ")"
            + "|" + ITEM + "(?:" + END + ")?(?:" + PREFIX + "[:：]?)?" + DURATION + "(?:后)?" + END
            + "|" + ITEM + "(?:" + END + ")?" + PREFIX + "[:：]?" + DURATION + "(?!后)");
    private static final Pattern TOKEN = Pattern.compile(
            "(" + PREFIX + "[:：]?)?(" + DURATION + ")(后)?");
    private static final Pattern GENERATION = Pattern.compile("(?<![0-9:])[0-9]0后(?=的|回忆|青春|童年|一代)");

    static final class Reading {
        final String text;
        final int seconds;
        final boolean ignored;
        Reading(String text, int seconds, boolean ignored) {
            this.text = text;
            this.seconds = seconds;
            this.ignored = ignored;
        }
    }

    static boolean standalone(String text) {
        return TOKEN.matcher(text.trim()).matches();
    }

    static Reading read(String original) {
        // Most subtitle lines have no time value. Avoid running all patterns on them.
        int i = 0;
        while (i < original.length() && (original.charAt(i) < '0' || original.charAt(i) > '9')) i++;
        if (i == original.length()) return new Reading(original, 0, false);
        String text = original;
        if (text.contains("0后")) text = GENERATION.matcher(text).replaceAll(" ");
        text = EXPIRY.matcher(text).replaceAll(" ");
        Matcher m = TOKEN.matcher(text);
        StringBuffer filtered = null;
        int seconds = 0;
        while (m.find()) {
            String value = m.group(2);
            // An unlabelled clock may be the recording time. Never infer a wait from it.
            if (value.contains(":") && m.group(1) == null && m.group(3) == null) continue;
            long n = durationSeconds(value);
            if (n > MAX_SECONDS) {
                if (filtered == null) filtered = new StringBuffer();
                m.appendReplacement(filtered, " ");
            } else {
                seconds = Math.max(seconds, (int)n);
            }
        }
        if (filtered != null) {
            m.appendTail(filtered);
            text = filtered.toString();
        }
        return new Reading(text, seconds, !text.equals(original));
    }

    private static long durationSeconds(String value) {
        if (value.contains(":")) {
            long total = 0;
            for (String part : value.split(":")) total = total * 60 + Long.parseLong(part);
            return total;
        }
        String digits = value.replace("秒","").replace("s","").replace("分钟","分");
        int minutes = digits.indexOf('分');
        if (minutes < 0) return Long.parseLong(digits);
        return Long.parseLong(digits.substring(0, minutes)) * 60
                + (minutes + 1 == digits.length() ? 0 : Long.parseLong(digits.substring(minutes + 1)));
    }

    private long until, shorterAt = -1;
    private int shorterSeconds, lastSeconds;

    void observe(long now, int seconds) {
        if (seconds <= 0 || seconds > MAX_SECONDS) {
            if (!active(now)) lastSeconds = 0;
            interrupt();
            return;
        }
        long proposed = now + seconds * 1000L + GUARD_MS;
        // One low reading is not enough. Two decreasing readings must predict
        // approximately the same end time, allowing for whole-second rounding.
        if (proposed < until - 1000) {
            long dt = now - shorterAt;
            if (shorterAt >= 0 && dt >= 500 && dt <= 2200 && seconds < shorterSeconds
                    && Math.abs((shorterSeconds - seconds) * 1000L - dt) <= 1000) {
                until = Math.max(proposed, shorterAt + shorterSeconds * 1000L + GUARD_MS);
                interrupt();
            } else {
                shorterAt = now;
                shorterSeconds = seconds;
            }
        } else {
            interrupt();
            // A repeated frame still vetoes the gesture, but must not restart the clock.
            if (seconds != lastSeconds) until = Math.max(until, proposed);
        }
        lastSeconds = seconds;
    }

    boolean active(long now) { return now < until; }

    int remaining(long now) {
        if (!active(now)) return 0;
        return Math.max(1, (int)((until - now - GUARD_MS + 999) / 1000));
    }

    void interrupt() { shorterAt = -1; }
    void reset() { interrupt(); until = 0; lastSeconds = 0; }
}
