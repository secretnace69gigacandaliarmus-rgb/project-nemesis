package com.projectnemesis.training;

import com.projectnemesis.brain.Instinct;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Turns the result of the training into the file that ships with the mod. */
public final class Export {
    public static void main(String[] args) throws Exception {
        Pretrain.Brain brain = new Pretrain.Brain().read(new File(args[0]));
        File target = new File(args[1]);
        target.getParentFile().mkdirs();
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
            new Instinct(brain.cortex, brain.player, brain.mob, brain.human).write(out);
        }
        Instinct check = Instinct.read(new FileInputStream(target));
        System.out.println(target + ": " + check.size() + " values, " + target.length() / 1024 + " KB");
    }
}
