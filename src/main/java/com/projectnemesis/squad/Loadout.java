package com.projectnemesis.squad;

import java.util.Locale;

/** Where the things come from that somebody brings along when he joins or comes back. */
public enum Loadout {
    /** What each of them has in his own editor, or the same as his prey. */
    OWN,
    /** The same as somebody was carrying when he chose this: armor, weapons, also a gun. */
    LIKE_ME,
    /** A starter kit somebody has put together, see {@link com.projectnemesis.kit.Kits}. */
    KIT,
    /** One of these kits, and another one after every death. */
    RANDOM,
    IRON,
    DIAMOND,
    NETHERITE;

    public String key() {
        return "loadout.projectnemesis." + this.name().toLowerCase(Locale.ROOT);
    }

    public static Loadout byName(String name) {
        for (Loadout loadout : values()) {
            if (loadout.name().equalsIgnoreCase(name)) {
                return loadout;
            }
        }
        return OWN;
    }
}
