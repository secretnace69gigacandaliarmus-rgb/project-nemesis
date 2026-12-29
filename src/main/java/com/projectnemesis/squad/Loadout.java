package com.projectnemesis.squad;

import java.util.Locale;

/** What the members of a team bring along when they join or come back. */
public enum Loadout {
    /** What each of them has in his own editor, or the same as his prey. */
    OWN,
    /** The same as somebody was carrying when he chose this: armor, weapons, also a gun. */
    LIKE_ME,
    IRON,
    DIAMOND,
    NETHERITE,
    /** A gun of the installed gun mod with plenty of ammo and iron armor. Everybody gets a different one, and a new one after every death. */
    GUNS;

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
