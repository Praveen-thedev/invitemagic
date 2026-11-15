package com.invitemagic.rendering;

public final class XmlTextEscaper {

    private XmlTextEscaper() {
    }

    public static String escape(String value) {

        if (value == null) {
            return "";
        }

        StringBuilder result = new StringBuilder();

        value.codePoints().forEach(cp -> {

            boolean valid =
                    cp == 0x9 ||
                            cp == 0xA ||
                            cp == 0xD ||
                            (cp >= 0x20 && cp <= 0xD7FF) ||
                            (cp >= 0xE000 && cp <= 0xFFFD) ||
                            (cp >= 0x10000 && cp <= 0x10FFFF);

            if (!valid) {
                return;
            }

            switch (cp) {
                case '&' -> result.append("&amp;");
                case '<' -> result.append("&lt;");
                case '>' -> result.append("&gt;");
                case '"' -> result.append("&quot;");
                case '\'' -> result.append("&apos;");
                default -> result.appendCodePoint(cp);
            }
        });

        return result.toString();
    }
}
