package com.sighs.universalarmory.util;

public final class PlainText {
    private PlainText() {
    }

    public static String strip(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (character == '\u00a7') {
                i++;
                continue;
            }
            result.append(character);
        }
        return result.toString();
    }
}
