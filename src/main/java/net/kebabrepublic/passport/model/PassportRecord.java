package net.kebabrepublic.passport.model;

import java.time.Instant;
import java.util.List;

/** A passport together with all of its marks (active and historical). */
public record PassportRecord(Passport passport, List<Mark> marks) {

    public PassportRecord {
        marks = List.copyOf(marks);
    }

    public List<Mark> activeMarks(Instant now) {
        return marks.stream().filter(m -> m.isActive(now)).toList();
    }

    public boolean hasActive(MarkType type, String target, Instant now) {
        for (Mark m : marks) {
            if (m.type() == type && m.isActive(now) && (target == null || target.equalsIgnoreCase(m.target()))) {
                return true;
            }
        }
        return false;
    }

    public Mark activeMark(MarkType type, String target, Instant now) {
        for (Mark m : marks) {
            if (m.type() == type && m.isActive(now) && (target == null || target.equalsIgnoreCase(m.target()))) {
                return m;
            }
        }
        return null;
    }
}
