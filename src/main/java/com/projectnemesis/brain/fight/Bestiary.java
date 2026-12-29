package com.projectnemesis.brain.fight;

import java.util.Random;

/** Invents opponents and equipment to practice with: all kinds of mobs, also ones that no mod contains yet. */
public final class Bestiary {
    private Bestiary() {
    }

    private static float between(Random random, double low, double high) {
        return (float) (low + random.nextDouble() * (high - low));
    }

    public static Traits random(Random random) {
        Traits t = new Traits();
        switch (random.nextInt(14)) {
            case 0, 1, 2 -> melee(t, random, 16, 30, 0.09, 0.17, 2, 7);           // zombies, husks, drowned
            case 3, 4 -> {                                                      // skeletons, pillagers
                melee(t, random, 16, 30, 0.10, 0.16, 0, 0);
                t.meleeDamage = Traits.UNKNOWN;
                shots(t, random, 2.5, 6, 1.4, 3.2, 20, 60, 0.05);
                t.keepDistance = between(random, 5, 14);
            }
            case 5 -> {                                                         // creepers
                melee(t, random, 15, 30, 0.11, 0.18, 0, 0);
                t.meleeDamage = Traits.UNKNOWN;
                t.blastPower = between(random, 2, 5);
                t.blastFuse = between(random, 15, 35);
            }
            case 6 -> {                                                         // spiders, slimes
                melee(t, random, 10, 30, 0.12, 0.22, 2, 6);
                t.leap = between(random, 0.3, 0.6);
                t.width = between(random, 0.7, 2.1);
                t.height = between(random, 0.5, 2.0);
                t.meleeInterval = between(random, 10, 25);
            }
            case 7, 8 -> {                                                      // vindicators, brutes, piglins
                melee(t, random, 20, 60, 0.15, 0.26, 6, 16);
                t.armor = between(random, 0, 10);
            }
            case 9 -> {                                                         // vexes, phantoms, bees
                melee(t, random, 10, 25, 0.15, 0.35, 2, 9);
                t.flight = between(random, 1.5, 6);
                t.width = between(random, 0.4, 1.0);
                t.height = between(random, 0.5, 1.0);
            }
            case 10 -> {                                                        // blazes, ghasts, wizards
                melee(t, random, 15, 40, 0.06, 0.16, 0, 0);
                t.meleeDamage = Traits.UNKNOWN;
                shots(t, random, 3, 10, 0.5, 1.6, 12, 70, 0.0);
                t.keepDistance = between(random, 5, 16);
                t.flight = random.nextBoolean() ? between(random, 1, 4) : 0.0F;
            }
            case 11 -> {                                                        // golems, ravagers
                melee(t, random, 60, 160, 0.12, 0.22, 8, 22);
                t.width = between(random, 1.2, 2.4);
                t.height = between(random, 2.0, 3.2);
                t.meleeKnockback = between(random, 0.5, 3);
                t.knockbackResistance = between(random, 0.4, 1.0);
                t.meleeWindup = between(random, 0, 12);
            }
            default -> boss(t, random);
        }
        return t;
    }

    private static void melee(Traits t, Random random, double lowHealth, double highHealth, double slow, double fast, double weak, double strong) {
        t.maxHealth = between(random, lowHealth, highHealth);
        t.armor = random.nextInt(3) == 0 ? between(random, 0, 12) : 2.0F;
        t.speed = between(random, slow, fast);
        t.meleeDamage = between(random, weak, strong);
        t.meleeReach = between(random, 0.6, 1.4);
        t.meleeInterval = between(random, 16, 26);
        t.meleeWindup = random.nextInt(4) == 0 ? between(random, 2, 12) : 0.0F;
        t.width = between(random, 0.5, 0.9);
        t.height = between(random, 0.9, 2.4);
        t.knockbackResistance = random.nextInt(5) == 0 ? between(random, 0, 0.8) : 0.0F;
    }

    private static void shots(Traits t, Random random, double weak, double strong, double slow, double fast, double quick, double lazy, double drop) {
        t.shotDamage = between(random, weak, strong);
        t.shotSpeed = between(random, slow, fast);
        t.shotInterval = between(random, quick, lazy);
        t.shotRange = between(random, 12, 26);
        t.shotDrop = (float) drop;
    }

    private static void boss(Traits t, Random random) {
        t.boss = true;
        t.maxHealth = between(random, 80, 500);
        t.armor = between(random, 0, 20);
        t.width = between(random, 0.9, 4.5);
        t.height = Math.max(1.8F, t.width * between(random, 0.8, 2.2));
        t.speed = between(random, 0.1, 0.28);
        t.meleeDamage = between(random, 6, 30);
        t.meleeReach = between(random, 1.0, 3.5);
        t.meleeInterval = between(random, 18, 50);
        t.meleeWindup = between(random, 0, 18);
        t.meleeKnockback = between(random, 0, 3);
        t.knockbackResistance = between(random, 0.5, 1.0);
        if (random.nextInt(2) == 0) {
            shots(t, random, 4, 12, 0.5, 2.0, 20, 80, random.nextBoolean() ? 0.05 : 0.0);
            t.keepDistance = random.nextInt(3) == 0 ? between(random, 5, 12) : 0.0F;
        }
        if (random.nextInt(2) == 0) {
            t.areaDamage = between(random, 5, 16);
            t.areaRadius = random.nextInt(4) == 0 ? between(random, 8, 16) : between(random, 2.5, 6);
            t.areaInterval = between(random, 50, 160);
            t.areaWindup = between(random, 8, 40);
        }
        if (random.nextInt(4) == 0) {
            t.flight = between(random, 2, 7);
        } else if (random.nextInt(4) == 0) {
            t.leap = between(random, 0.4, 1.0);
        }
    }

    /** Hides or blurs some of what he knows, as if he had not seen enough of this kind yet. */
    public static Traits guess(Traits real, Random random) {
        Traits t = real.copy();
        float error = random.nextFloat() * 0.35F;
        t.speed *= 1.0F + (random.nextFloat() - 0.5F) * error;
        if (t.meleeDamage > 0.0F) {
            t.meleeDamage = random.nextInt(4) == 0 ? Traits.UNKNOWN : t.meleeDamage * (1.0F + (random.nextFloat() - 0.5F) * error);
            t.meleeReach = random.nextInt(4) == 0 ? Traits.UNKNOWN : t.meleeReach * (1.0F + (random.nextFloat() - 0.5F) * error);
            t.meleeInterval = random.nextInt(4) == 0 ? Traits.UNKNOWN : t.meleeInterval * (1.0F + (random.nextFloat() - 0.5F) * error);
            if (random.nextInt(3) == 0) {
                t.meleeWindup = 0.0F;
            }
        }
        if (t.shotDamage > 0.0F && random.nextInt(4) == 0) {
            t.shotDamage = Traits.UNKNOWN;
            t.shotSpeed = t.shotInterval = t.shotRange = 0.0F;
        }
        if (t.areaDamage > 0.0F && random.nextInt(2) == 0) {
            t.areaDamage = Traits.UNKNOWN;
            t.areaRadius = t.areaInterval = t.areaWindup = 0.0F;
        }
        return t;
    }

    // ------------------------------------------------------------------ Equipment

    private static final float[] SWORDS = {1, 4, 4, 5, 6, 7, 8};
    private static final float[] AXES = {0, 7, 7, 9, 9, 9, 10};
    private static final float[] AXE_SPEEDS = {1, 0.8F, 1.0F, 0.8F, 0.9F, 1.0F, 1.0F};

    /** Random gear. {@code level} 0 is naked, 1 is enchanted netherite. */
    public static void equip(Kit kit, double level, Random random) {
        kit.set(new Kit());
        double worn = clamp(level + random.nextGaussian() * 0.15);
        kit.armor = (float) Math.min(20.0, Math.round(worn * 26.0));
        kit.toughness = worn > 0.7 ? between(random, 4, 12) : 0.0F;
        kit.protection = worn > 0.35 && random.nextBoolean() ? between(random, 0, 16 * worn) : 0.0F;
        int sword = (int) Math.round(clamp(level + random.nextGaussian() * 0.15) * 6.0);
        if (random.nextInt(8) == 0) {
            sword = 0;
        }
        kit.swordDamage = SWORDS[sword];
        kit.swordSpeed = sword == 0 ? 4.0F : 1.6F;
        if (sword > 0 && random.nextDouble() < level * 0.8) {
            kit.swordDamage += 0.5F + 0.5F * (1 + random.nextInt(5));
        }
        kit.knockback = random.nextInt(6) == 0 ? 1 + random.nextInt(2) : 0.0F;
        kit.burns = random.nextInt(8) == 0;
        if (random.nextInt(2) == 0) {
            int axe = Math.max(1, (int) Math.round(clamp(level + random.nextGaussian() * 0.15) * 6.0));
            kit.axeDamage = AXES[axe];
            kit.axeSpeed = AXE_SPEEDS[axe];
        }
        kit.shield = random.nextInt(2) == 0;
        if (random.nextInt(5) < 2) {
            kit.keepsCharge = random.nextInt(3) == 0;
            kit.shotSpeed = kit.keepsCharge ? 3.15F : 3.0F;
            kit.drawTicks = kit.keepsCharge ? 25 : 20;
            kit.shotDamage = kit.keepsCharge ? 9.0F : 8.0F + (random.nextDouble() < level ? 1.5F * (1 + random.nextInt(5)) : 0.0F);
            kit.arrows = 4 + random.nextInt(60);
        }
        if (random.nextInt(5) < 3) {
            kit.heals = 1 + random.nextInt(6);
            switch (random.nextInt(4)) {
                case 0 -> {                         // healing potion
                    kit.healHealth = random.nextBoolean() ? 8.0F : 4.0F;
                    kit.healDuration = 1;
                    kit.healTicks = random.nextBoolean() ? 32 : 4;
                }
                case 1 -> {                         // ordinary food
                    kit.healHealth = between(random, 2, 6);
                    kit.healDuration = 80;
                    kit.healNeedsHunger = true;
                }
                default -> {                        // golden apple
                    kit.healHealth = 4.0F;
                    kit.healDuration = 100;
                    kit.healAbsorption = 4.0F;
                }
            }
        }
        if (random.nextInt(8) == 0) {
            kit.speed = between(random, 0.7, 1.4);
        }
    }

    private static double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
