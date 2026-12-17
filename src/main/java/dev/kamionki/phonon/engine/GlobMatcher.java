package dev.kamionki.phonon.engine;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Fast, zero-allocation (for exact & prefix globs) wildcard matcher for sound IDs.
 * Supports '*' (0+ chars) and '?' (1 char) with literal-count specificity ordering.
 */
public final class GlobMatcher implements Comparable<GlobMatcher> {
    private enum Mode {
        EXACT,
        MATCH_ALL,
        PREFIX,
        REGEX
    }

    private final String pattern;
    private final Mode mode;
    private final String prefix;
    private final Pattern regex;
    private final int specificity;

    private GlobMatcher(String pattern, Mode mode, String prefix, Pattern regex, int specificity) {
        this.pattern = pattern;
        this.mode = mode;
        this.prefix = prefix;
        this.regex = regex;
        this.specificity = specificity;
    }

    public static GlobMatcher compile(String rawPattern) {
        Objects.requireNonNull(rawPattern, "rawPattern");
        String normalized = normalizePattern(rawPattern);

        int literals = 0;
        int stars = 0;
        int questions = 0;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c == '*') {
                stars++;
            } else if (c == '?') {
                questions++;
            } else {
                literals++;
            }
        }

        if (stars == 0 && questions == 0) {
            return new GlobMatcher(normalized, Mode.EXACT, normalized, null, literals);
        }
        if (literals == 0 && questions == 0) {
            return new GlobMatcher(normalized, Mode.MATCH_ALL, "", null, 0);
        }
        if (questions == 0 && stars == 1 && normalized.endsWith("*")) {
            String pfx = normalized.substring(0, normalized.length() - 1);
            return new GlobMatcher(normalized, Mode.PREFIX, pfx, null, literals);
        }

        StringBuilder sb = new StringBuilder(normalized.length() * 2 + 4);
        sb.append('^');
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c == '*') {
                sb.append(".*");
            } else if (c == '?') {
                sb.append('.');
            } else {
                if ("\\.[]{}()+-^$|".indexOf(c) >= 0) {
                    sb.append('\\');
                }
                sb.append(c);
            }
        }
        sb.append('$');
        return new GlobMatcher(normalized, Mode.REGEX, null, Pattern.compile(sb.toString()), literals);
    }

    public static String normalizeSoundId(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.indexOf(':') < 0) {
            return "minecraft:" + trimmed;
        }
        return trimmed;
    }

    public static String normalizePattern(String raw) {
        if (raw == null) {
            return "*";
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty() || trimmed.equals("*")) {
            return "*";
        }
        // Only prepend minecraft: if no namespace separator and doesn't start with a wildcard covering namespace
        if (trimmed.indexOf(':') < 0 && trimmed.charAt(0) != '*') {
            return "minecraft:" + trimmed;
        }
        return trimmed;
    }

    public static boolean containsWildcard(String raw) {
        return raw != null && (raw.indexOf('*') >= 0 || raw.indexOf('?') >= 0);
    }

    public boolean matches(String normalizedSoundId) {
        if (normalizedSoundId == null || normalizedSoundId.isEmpty()) {
            return false;
        }
        return switch (mode) {
            case EXACT -> pattern.equals(normalizedSoundId);
            case MATCH_ALL -> true;
            case PREFIX -> normalizedSoundId.startsWith(prefix);
            case REGEX -> regex.matcher(normalizedSoundId).matches();
        };
    }

    public String pattern() {
        return pattern;
    }

    public int specificity() {
        return specificity;
    }

    @Override
    public int compareTo(GlobMatcher other) {
        int bySpec = Integer.compare(other.specificity, this.specificity);
        if (bySpec != 0) {
            return bySpec;
        }
        return this.pattern.compareTo(other.pattern);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof GlobMatcher that)) return false;
        return pattern.equals(that.pattern);
    }

    @Override
    public int hashCode() {
        return pattern.hashCode();
    }

    @Override
    public String toString() {
        return pattern;
    }
}
