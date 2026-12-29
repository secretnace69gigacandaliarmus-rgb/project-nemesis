package com.projectnemesis.compat;

import com.projectnemesis.brain.fight.Traits;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Lets other mods tell him more about their mobs. Nothing depends on it: he learns about every mob by fighting it.
 *
 * <p>Example, called while the other mod starts:
 * <pre>{@code MobHints.register(new ResourceLocation("mymod", "ogre"), (ogre, traits) -> traits.areaRadius = 5);}</pre>
 */
public final class MobHints {
    private static final Map<ResourceLocation, BiConsumer<LivingEntity, Traits>> HINTS = new ConcurrentHashMap<>();

    private MobHints() {
    }

    /** @param hint gets the first impression he has of this mob and may correct it */
    public static void register(ResourceLocation mob, BiConsumer<LivingEntity, Traits> hint) {
        HINTS.put(mob, hint);
    }

    public static void apply(ResourceLocation mob, LivingEntity entity, Traits traits) {
        BiConsumer<LivingEntity, Traits> hint = HINTS.get(mob);
        if (hint != null) {
            hint.accept(entity, traits);
        }
    }
}
