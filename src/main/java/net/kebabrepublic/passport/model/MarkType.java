package net.kebabrepublic.passport.model;

import java.util.Locale;
import java.util.Optional;

/** Kinds of passport marks. */
public enum MarkType {
    /** City of residence. Exactly one active per passport. Target = city id. */
    RESIDENCE(true),
    /** Government post, free text. */
    POSITION(false),
    /** Access permit to one closed territory. Target = territory id. */
    PERMIT(true),
    /** Free-text license. */
    LICENSE(false),
    /** Ban from one territory. Target = territory id. */
    BAN(true);

    private final boolean targetsTerritory;

    MarkType(boolean targetsTerritory) {
        this.targetsTerritory = targetsTerritory;
    }

    public boolean targetsTerritory() {
        return targetsTerritory;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<MarkType> byKey(String key) {
        for (MarkType t : values()) {
            if (t.key().equalsIgnoreCase(key)) {
                return Optional.of(t);
            }
        }
        return Optional.empty();
    }
}
