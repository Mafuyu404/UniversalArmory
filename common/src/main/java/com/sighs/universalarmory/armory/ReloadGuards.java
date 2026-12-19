package com.sighs.universalarmory.armory;

import java.util.regex.Pattern;

public final class ReloadGuards {
    private ReloadGuards() {}

    // Only infer a positive grant when preReload consumes a timer and clears the same flag on failure.
    private static final Pattern GRANT = Pattern.compile(
            "(?m)^function\\s+preReload\\s*\\(\\s*(\\w+),[^)]*\\)\\s*\\{\\s*"
            + "(?:if\\s*\\(\\s*!\\1\\s*\\)\\s*return;?\\s*)?"
            + "(?:const|let|var)\\s+(\\w+)\\s*=\\s*\\1\\.getInt\\(([\"']\\w+[\"'])\\);?\\s*"
            + "if\\s*\\(\\s*\\2\\s*>\\s*0\\s*\\)\\s*\\{\\s*"
            + "\\1\\.remove\\(\\3\\);?\\s*\\1\\.putBoolean\\(([\"']\\w+[\"']),\\s*true\\);?\\s*"
            + "}\\s*else\\s*\\{\\s*\\1\\.remove\\(\\4\\);?\\s*}\\s*}");
    private static final Pattern GUARD = Pattern.compile(
            "(?m)^function\\s+postReload\\s*\\(\\s*(\\w+),[^)]*\\)\\s*\\{\\s*"
            + "(?:if\\s*\\(![^{};\\r\\n]+\\)\\s*return;?\\s*)*"
            + "if\\s*\\(\\s*(\\1\\.has)\\(([\"']\\w+[\"'])\\)\\s*\\)\\s*return;?\\h*$");

    public static String normalize(String source) {
        if (source == null || !source.contains("postReload") || !source.contains(".has(")) return source;
        var grant = GRANT.matcher(source);
        var guard = GUARD.matcher(source);
        if (!grant.find() || !guard.find() || !grant.group(4).equals(guard.group(3))) return source;
        return source.substring(0, guard.start(2)) + "!" + guard.group(1) + ".getBoolean" + source.substring(guard.end(2));
    }
}
