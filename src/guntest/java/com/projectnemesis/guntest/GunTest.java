package com.projectnemesis.guntest;

import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

/** Runs on a real server next to the finished jar. With the gun mod it tests guns, without it how to survive. */
@Mod("projectnemesis_guntest")
public final class GunTest {
    public GunTest() {
        if (ModList.get().isLoaded("tacz")) {
            new GunStage();
        } else {
            new SurvivalStage();
        }
    }
}
