package com.projectnemesis.registry;

import com.projectnemesis.ProjectNemesis;
import com.projectnemesis.entity.NemesisEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntities {
    private static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ProjectNemesis.MOD_ID);

    public static final RegistryObject<EntityType<NemesisEntity>> NEMESIS = ENTITY_TYPES.register("nemesis",
            () -> EntityType.Builder.<NemesisEntity>of(NemesisEntity::new, MobCategory.MONSTER)
                    .sized(0.6F, 1.95F)
                    // In chunks. Far enough to see him coming.
                    .clientTrackingRange(10)
                    .build(ProjectNemesis.id("nemesis").toString()));

    private ModEntities() {
    }

    public static void register(IEventBus modBus) {
        ENTITY_TYPES.register(modBus);
    }
}
