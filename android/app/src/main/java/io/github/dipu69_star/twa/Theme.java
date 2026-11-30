package io.github.dipu69_star.twa;

import android.content.Context;
import android.content.res.Configuration;

/**
 * Small theme holder chosen at startup from the "theme" preference
 * ("system" / "dark" / "light"). System resolves via the uiMode night mask.
 * Accent stays #35C48D in both palettes; gold darkens in light mode.
 */
public class Theme {
    public final int bg, surface, surface2, text, muted, body, hint;
    public final int accent, gold, red, onAccent, onGold;
    public final boolean light;

    private Theme(boolean light, int bg, int surface, int surface2, int text, int muted,
                  int body, int hint, int accent, int gold, int red, int onAccent, int onGold) {
        this.light = light;
        this.bg = bg; this.surface = surface; this.surface2 = surface2;
        this.text = text; this.muted = muted; this.body = body; this.hint = hint;
        this.accent = accent; this.gold = gold; this.red = red;
        this.onAccent = onAccent; this.onGold = onGold;
    }

    public static Theme resolve(Context ctx, String pref) {
        boolean light;
        if ("light".equals(pref)) {
            light = true;
        } else if ("dark".equals(pref)) {
            light = false;
        } else {
            int mask = ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
            light = mask != Configuration.UI_MODE_NIGHT_YES;
        }
        return light ? lightTheme() : darkTheme();
    }

    private static Theme darkTheme() {
        return new Theme(false,
            0xFF0C1210, // bg
            0xFF16211B, // surface
            0xFF1E2D24, // surface2
            0xFFF2F5F0, // text
            0xFF9DB4A6, // muted
            0xFFD8E6DC, // body (secondary text on surfaces)
            0xFF6E8577, // hint
            0xFF35C48D, // accent
            0xFFE9C46A, // gold
            0xFFE0655F, // red
            0xFF06231A, // onAccent
            0xFF231A06  // onGold
        );
    }

    private static Theme lightTheme() {
        return new Theme(true,
            0xFFF6F8F6, // bg
            0xFFFFFFFF, // surface
            0xFFE8EFEA, // surface2
            0xFF14231B, // text
            0xFF5F7267, // muted
            0xFF33473B, // body
            0xFF7A8F83, // hint
            0xFF35C48D, // accent (unchanged)
            0xFFB8860B, // gold (darker for light surfaces)
            0xFFD64541, // red
            0xFF06231A, // onAccent
            0xFFFFFFFF  // onGold (white on the darker gold)
        );
    }
}
