package net.davidharris.repair.domain;

/**
 * Not in the C# source: a Java stand-in for two .NET behaviors the domain code relies on.
 * string.Trim() trims every char for which char.IsWhiteSpace is true, which includes
 * non-breaking spaces that Java's strip()/isWhitespace() keep; char.IsControl is the
 * Unicode category Cc. Kept in one place so the translation of Ticket and User stays literal.
 */
final class CSharpText {
    private CSharpText() {}

    static boolean isWhiteSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\u0085';
    }

    static boolean isNullOrWhiteSpace(String s) {
        if (s == null) return true;
        for (int i = 0; i < s.length(); i++) if (!isWhiteSpace(s.charAt(i))) return false;
        return true;
    }

    static String trim(String s) {
        int a = 0, b = s.length();
        while (a < b && isWhiteSpace(s.charAt(a))) a++;
        while (b > a && isWhiteSpace(s.charAt(b - 1))) b--;
        return s.substring(a, b);
    }

    static boolean hasDisallowedControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.getType(c) == Character.CONTROL && c != '\n' && c != '\r' && c != '\t') return true;
        }
        return false;
    }
}
