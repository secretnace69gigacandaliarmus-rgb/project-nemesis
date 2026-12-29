package com.projectnemesis.brain.fight;

import java.util.Random;

/** How a human fights, as a few numbers. Used to imagine many different players. */
public final class Style {
    /** Ticks until he reacts. */
    public int delay = 4;
    public float turnSpeed = 30.0F;
    public float jitter = 3.0F;
    /** Waits until the weapon has recharged this far. */
    public float patience = 0.9F;
    /** Distance he keeps while his weapon recharges, eyes to hitbox. */
    public float waitDistance = 2.8F;
    /** Chance to jump before a hit, for critical hits. */
    public float jump = 0.3F;
    public float strafe = 0.5F;
    /** Ticks between two changes of side. */
    public int strafeTicks = 16;
    public float sprint = 0.8F;
    /** Chance to raise the shield when he expects a hit. */
    public float block = 0.4F;
    public int blockTicks = 12;
    /** Holds the shield all the time while he comes closer. */
    public boolean turtle;
    /** Takes the axe against a shield. */
    public float axeAgainstShield = 0.5F;
    /** Always fights with the axe. */
    public boolean axeFan;
    /** Share of health at which he runs. */
    public float fleeHealth = 0.2F;
    public float healHealth = 0.5F;
    /** Shoots from this distance on. */
    public float shootDistance = 9.0F;
    public float shootWill = 0.6F;
    /** Chance per decision to stop and do nothing for a moment. */
    public float distraction = 0.002F;
    /** Runs in, hits once and runs out again. */
    public float hitAndRun;
    /** Does not fight at all, for example because he has not noticed anything. */
    public boolean unaware;

    // With a gun
    /** Distance he likes to shoot from. */
    public float gunDistance = 15.0F;
    /** Closer than this he shoots from the hip. */
    public float hipDistance = 7.0F;
    /** Chance to look for cover when he has to reload or is badly wounded. */
    public float coverWill = 0.4F;
    /** Reloads in a quiet moment as soon as less than this share of the magazine is left. */
    public float reloadEarly = 0.4F;
    /** Moves from side to side while he shoots instead of standing still. */
    public float gunStrafe = 0.6F;
    /** Runs at the opponent when that one reloads or is nearly dead. */
    public float push = 0.4F;

    public static Style random(Random random) {
        Style s = new Style();
        double skill = random.nextDouble();
        s.delay = 3 + (int) Math.round((1.0 - skill) * 5.0 * random.nextDouble());
        s.turnSpeed = (float) (14.0 + skill * 30.0 + random.nextDouble() * 10.0);
        s.jitter = (float) (1.0 + (1.0 - skill) * 7.0 * random.nextDouble());
        s.patience = random.nextDouble() < skill ? 0.85F + random.nextFloat() * 0.15F : random.nextFloat() * 0.9F;
        s.waitDistance = 1.5F + random.nextFloat() * 3.0F;
        s.jump = random.nextFloat() * random.nextFloat() * 1.2F;
        s.strafe = random.nextFloat();
        s.strafeTicks = 6 + random.nextInt(36);
        s.sprint = random.nextInt(4) == 0 ? random.nextFloat() * 0.5F : 0.6F + random.nextFloat() * 0.4F;
        s.block = random.nextFloat() * random.nextFloat();
        s.blockTicks = 6 + random.nextInt(30);
        s.turtle = random.nextInt(8) == 0;
        s.axeAgainstShield = random.nextFloat();
        s.axeFan = random.nextInt(5) == 0;
        s.fleeHealth = random.nextInt(3) == 0 ? random.nextFloat() * 0.5F : 0.0F;
        s.healHealth = 0.2F + random.nextFloat() * 0.6F;
        s.shootDistance = 4.0F + random.nextFloat() * 12.0F;
        s.shootWill = random.nextFloat();
        s.distraction = random.nextInt(4) == 0 ? random.nextFloat() * 0.02F : 0.0F;
        s.hitAndRun = random.nextInt(4) == 0 ? random.nextFloat() : 0.0F;
        s.unaware = random.nextInt(16) == 0;
        s.gunDistance = 4.0F + random.nextFloat() * random.nextFloat() * 36.0F;
        s.hipDistance = 2.0F + random.nextFloat() * 10.0F;
        s.coverWill = random.nextFloat();
        s.reloadEarly = random.nextFloat() * 0.8F;
        s.gunStrafe = random.nextFloat();
        s.push = random.nextFloat();
        return s;
    }
}
