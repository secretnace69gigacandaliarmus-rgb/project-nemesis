package com.projectnemesis.squad;

import com.projectnemesis.rival.Rival;

import javax.annotation.Nullable;
import java.util.UUID;

/** Who is meant: everybody, one team or a single Nemesis. */
public record Group(Kind kind, int squad, @Nullable UUID rival) {
    public enum Kind { ALL, SQUAD, ONE }

    public static final Group ALL = new Group(Kind.ALL, 0, null);

    public static Group of(Squad squad) {
        return new Group(Kind.SQUAD, squad.id(), null);
    }

    public static Group of(Rival rival) {
        return new Group(Kind.ONE, 0, rival.id());
    }

    public static Group squad(int id) {
        return new Group(Kind.SQUAD, id, null);
    }

    public static Group one(UUID rival) {
        return new Group(Kind.ONE, 0, rival);
    }

    public boolean contains(Rival other) {
        return switch (this.kind) {
            case ALL -> true;
            case SQUAD -> other.squad() == this.squad;
            case ONE -> other.id().equals(this.rival);
        };
    }

    /** Short text for items and messages between client and server. */
    public String write() {
        return switch (this.kind) {
            case ALL -> "all";
            case SQUAD -> "team:" + this.squad;
            case ONE -> "one:" + this.rival;
        };
    }

    /** Everything that makes no sense means everybody. */
    public static Group read(String text) {
        try {
            if (text.startsWith("team:")) {
                return squad(Integer.parseInt(text.substring(5)));
            }
            if (text.startsWith("one:")) {
                return one(UUID.fromString(text.substring(4)));
            }
        } catch (IllegalArgumentException e) {
            return ALL;
        }
        return ALL;
    }
}
