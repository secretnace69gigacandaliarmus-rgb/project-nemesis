package com.projectnemesis.registry;

import com.projectnemesis.ProjectNemesis;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Nemesis has sound events of his own, so subtitles name him and resource packs can replace his voice.
 * The files behind them are vanilla sounds, see {@code assets/projectnemesis/sounds.json}.
 */
public final class ModSounds {
    private static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, ProjectNemesis.MOD_ID);

    public static final RegistryObject<SoundEvent> NEMESIS_AMBIENT = register("entity.nemesis.ambient");
    public static final RegistryObject<SoundEvent> NEMESIS_ALERT = register("entity.nemesis.alert");
    public static final RegistryObject<SoundEvent> NEMESIS_HURT = register("entity.nemesis.hurt");
    public static final RegistryObject<SoundEvent> NEMESIS_DEATH = register("entity.nemesis.death");

    private ModSounds() {
    }

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUND_EVENTS.register(name, () -> SoundEvent.createVariableRangeEvent(ProjectNemesis.id(name)));
    }

    public static void register(IEventBus modBus) {
        SOUND_EVENTS.register(modBus);
    }
}
