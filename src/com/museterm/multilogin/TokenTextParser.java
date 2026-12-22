package com.museterm.multilogin;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure parser for muse.ai Penggunaan/Usage block text (ID + EN).
 * Reused and adapted from muse-orbit-apk's TokenTextParser.
 * Zero Android dependencies so it runs directly on JVM tests.
 */
public final class TokenTextParser {

    public static final class Result {
        public String plan = "";
        public String pct = "";
        public String reset = "";
        public String addPct = "";
        public String addLeft = "";
    }

    private TokenTextParser() {
    }

    public static Result parse(String text, String meterText) {
        if (text == null) {
            text = "";
        }
        Result out = new Result();

        String main = text;
        Matcher addLabel = Pattern.compile(
                "(?i)(additional tokens?|extra tokens?|token tambahan|tambahan token)")
                .matcher(text);
        if (addLabel.find()) {
            int start = addLabel.start();
            int end = Math.min(text.length(), start + 700);
            String after = text.substring(addLabel.end(), end);
            Matcher nextBlock = Pattern.compile(
                    "(?i)\\n\\s*(penggunaan|usage|paket\\s+(?:gratis|power|maximum|plus|pro|premium|ultimate)|upgrade)\\b")
                    .matcher(after);
            if (nextBlock.find()) {
                end = addLabel.end() + nextBlock.start();
            }
            String seg = text.substring(start, end);
            out.addPct = first(seg, "(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:used|terpakai|digunakan)");
            if (out.addPct.isEmpty()) {
                out.addPct = first(seg, "(?i)(?:used|terpakai|digunakan)[^\\d%]{0,20}(\\d+(?:[.,]\\d+)?)\\s*%");
            }
            if (out.addPct.isEmpty()) {
                out.addPct = first(seg, "(\\d+(?:[.,]\\d+)?)\\s*%");
            }
            out.addLeft = first(seg,
                    "(?i)([\\d][\\d.,]*\\s*(?:rb|jt|[KMB])?)\\s*(?:tokens?|token)\\s*(?:left|remaining|tersisa|sisa)");
            if (out.addLeft.isEmpty()) {
                out.addLeft = first(seg,
                        "(?i)(?:sisa|tersisa|remaining|left)\\s*:?\\s*([\\d][\\d.,]*\\s*(?:rb|jt|[KMB])?)\\s*(?:tokens?|token)?");
            }
            main = text.substring(0, start) + "\n" + text.substring(end);
        }

        String[] pctPatterns = {
                "(?i)paket\\s+(?:gratis|power|maximum|plus|pro|premium|ultimate)\\b[^%]{0,60}?(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:digunakan|terpakai)",
                "(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:of\\s+)?(?:the\\s+|your\\s+)?(?:(?:free\\s+)?(?:weekly|monthly|daily)\\s+)?(?:limit|allowance)",
                "(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:dari\\s+)?(?:batas|kuota)\\s+(?:mingguan|bulanan|harian)",
                "(?i)(?:limit|allowance|usage|batas|kuota|penggunaan)[^\\n%]{0,60}?(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:used|terpakai|digunakan)?",
                "(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:used|terpakai|digunakan)\\b",
        };
        for (String pattern : pctPatterns) {
            out.pct = first(main, pattern);
            if (!out.pct.isEmpty()) {
                break;
            }
        }
        if (out.pct.isEmpty()) {
            String left = first(main,
                    "(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:left|remaining|tersisa|sisa)\\b[^\\n]{0,40}?(?:limit|allowance|batas|kuota)");
            if (left.isEmpty()) {
                left = first(main,
                        "(?i)(?:limit|allowance|batas|kuota)[^\\n%]{0,40}?(\\d+(?:[.,]\\d+)?)\\s*%\\s*(?:left|remaining|tersisa|sisa)\\b");
            }
            if (!left.isEmpty()) {
                double used = 100 - parseNum(left);
                if (used >= 0 && used <= 100) {
                    out.pct = trimNum(used);
                }
            }
        }
        if (out.pct.isEmpty() && meterText != null) {
            out.pct = pctFromMeters(meterText);
        }

        String[] resetPatterns = {
                "(?i)(?:weekly|monthly|daily)?\\s*limit\\s+resets?\\s+(?:on\\s+)?([^\\n;]{3,60})",
                "(?i)resets?\\s+(?:on\\s+)?((?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\s+\\d{1,2}[^\\n.;]{0,40})",
                "(?i)(?:batas\\s+(?:mingguan|bulanan|harian)(?:\\s+gratis)?\\s+)?(?:diatur ulang|reset|berakhir)\\s*(?:pada\\s+|tanggal\\s+|:\\s*)?([^\\n;]{3,60})",
        };
        for (String pattern : resetPatterns) {
            String candidate = first(main, pattern);
            if (!candidate.isEmpty() && candidate.matches(".*\\d.*")) {
                out.reset = candidate.replaceAll("\\s+", " ")
                        .replaceAll("(?i)\\s+(and|dan)\\s+.*$", "")
                        .trim();
                if (out.reset.length() > 60) {
                    out.reset = out.reset.substring(0, 60).trim();
                }
                break;
            }
        }

        String plan = first(text, "(?i)paket\\s+(gratis|power|maximum|plus|pro|premium|ultimate)\\b");
        if (!plan.isEmpty()) {
            plan = plan.toLowerCase(Locale.US);
            out.plan = "gratis".equals(plan) ? "gratis"
                    : Character.toUpperCase(plan.charAt(0)) + plan.substring(1);
        } else {
            plan = first(text, "(?i)(free|power|maximum|plus|pro|premium|ultimate)\\s+plan\\b");
            if (!plan.isEmpty()) {
                plan = plan.toLowerCase(Locale.US);
                out.plan = "free".equals(plan) ? "gratis"
                        : Character.toUpperCase(plan.charAt(0)) + plan.substring(1);
            }
        }

        if (out.pct.isEmpty() && out.addLeft.isEmpty()) {
            return null;
        }
        return out;
    }

    public static double parsePctNumber(String pct) {
        if (pct == null || pct.trim().isEmpty()) {
            return -1;
        }
        double v = parseNum(pct);
        return Double.isNaN(v) ? -1 : v;
    }

    private static String pctFromMeters(String meterText) {
        for (String line : meterText.split("\n")) {
            String[] parts = line.split("\\|", 4);
            if (parts.length < 4) {
                continue;
            }
            String context = parts[3].toLowerCase(Locale.US);
            if (context.matches(".*(additional|tambahan).*")) {
                continue;
            }
            if (!context.matches(".*(limit|usage|allowance|batas|kuota|penggunaan|token).*")) {
                continue;
            }
            double now = parseNum(parts[0]);
            double min = parseNum(parts[1]);
            double max = parseNum(parts[2]);
            if (Double.isNaN(now)) {
                continue;
            }
            if (Double.isNaN(min)) {
                min = 0;
            }
            if (Double.isNaN(max) || max <= min) {
                max = 100;
            }
            double pct = (now - min) / (max - min) * 100;
            if (pct >= 0 && pct <= 100) {
                return trimNum(pct);
            }
        }
        return "";
    }

    private static double parseNum(String value) {
        try {
            return Double.parseDouble(value.trim().replace(",", "."));
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    private static String trimNum(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.format(Locale.US, "%.1f", value);
    }

    private static String first(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1).trim() : "";
    }
}
