package com.projectnemesis.squad;

import java.util.Locale;

/** What a Nemesis or a whole team can be told to do. */
public enum Duty {
    /** Hunts players: a certain one, or whoever is closest. This is what they do if nobody tells them anything else. */
    HUNT,
    /** Fights against every other team, or against everybody if he has no team. */
    BATTLE,
    /** All together against one target. */
    ATTACK,
    /** Bodyguard: stays with somebody and fights whoever attacks that one. */
    GUARD,
    /** Keeps everybody else away from a treasure. */
    PROTECT,
    /** Gets a treasure and brings it home. */
    STEAL,
    /** Both at once: some of them stay with their own treasure, the others get the one of the other team. */
    TREASURES,
    /** Stays alive, whatever comes. */
    SURVIVE,
    /** Takes it easy and only defends himself. */
    REST;

    public String key() {
        return "duty.projectnemesis." + this.name().toLowerCase(Locale.ROOT);
    }

    public static Duty byName(String name) {
        for (Duty duty : values()) {
            if (duty.name().equalsIgnoreCase(name)) {
                return duty;
            }
        }
        return HUNT;
    }

    /** Whether it is about treasures. Then a {@link Captain} hands out the work. */
    public boolean aboutTreasure() {
        return this == PROTECT || this == STEAL || this == TREASURES;
    }

    /** Whether one can choose whom or what it is about. */
    public boolean hasTarget() {
        return this == HUNT || this == ATTACK || this == GUARD || this == PROTECT || this == STEAL;
    }
}
