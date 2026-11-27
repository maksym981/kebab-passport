package net.kebabrepublic.passport.territory;

import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.StringFlag;
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;

import java.util.logging.Logger;

/** Custom WorldGuard flags. Must be registered in onLoad, before WorldGuard loads regions. */
public final class WgFlags {

    public static StateFlag PASSPORT_OFFICE;
    public static StringFlag TERRITORY;
    public static StateFlag PERMIT_REQUIRED;

    private WgFlags() {
    }

    public static void register(Logger log) {
        FlagRegistry registry = WorldGuard.getInstance().getFlagRegistry();
        PASSPORT_OFFICE = registerState(registry, "passport-office", log);
        PERMIT_REQUIRED = registerState(registry, "permit-required", log);
        try {
            StringFlag f = new StringFlag("passport-territory");
            registry.register(f);
            TERRITORY = f;
        } catch (FlagConflictException | IllegalStateException e) {
            Flag<?> existing = registry.get("passport-territory");
            if (existing instanceof StringFlag sf) {
                TERRITORY = sf;
            } else {
                log.severe("Flag 'passport-territory' is already registered with another type by a different plugin");
            }
        }
    }

    private static StateFlag registerState(FlagRegistry registry, String name, Logger log) {
        try {
            StateFlag f = new StateFlag(name, false);
            registry.register(f);
            return f;
        } catch (FlagConflictException | IllegalStateException e) {
            Flag<?> existing = registry.get(name);
            if (existing instanceof StateFlag sf) {
                return sf;
            }
            log.severe("Flag '" + name + "' is already registered with another type by a different plugin");
            return null;
        }
    }

    public static boolean ready() {
        return PASSPORT_OFFICE != null && TERRITORY != null && PERMIT_REQUIRED != null;
    }
}
