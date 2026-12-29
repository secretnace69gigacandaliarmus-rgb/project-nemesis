package com.projectnemesis.training;

import com.projectnemesis.brain.dream.Policy;
import com.projectnemesis.brain.fight.Senses;
import com.projectnemesis.brain.net.Cortex;
import com.projectnemesis.brain.net.Layer;
import com.projectnemesis.brain.net.Region;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Random;

/** The network while it is trained: the shared cortex and the four regions of the instinct. */
final class Brain {
    final Cortex cortex = new Cortex(Senses.SIZE);
    final Region player = new Region(Cortex.WIDTH, Policy.SIZE);
    final Region gun = new Region(Cortex.WIDTH, Policy.SIZE);
    final Region mob = new Region(Cortex.WIDTH, Policy.SIZE);
    final Region human = new Region(Cortex.WIDTH, Policy.SIZE);

    Brain random(Random r) {
        this.cortex.initialize(r);
        for (Region region : this.regions()) {
            region.initialize(r);
        }
        return this;
    }

    List<Region> regions() {
        return List.of(this.player, this.gun, this.mob, this.human);
    }

    List<Layer> layers() {
        return List.of(this.cortex.first, this.cortex.second, this.player.hidden, this.player.output, this.gun.hidden, this.gun.output,
                this.mob.hidden, this.mob.output, this.human.hidden, this.human.output);
    }

    Brain copy() {
        Brain b = new Brain();
        List<Layer> from = this.layers();
        List<Layer> to = b.layers();
        for (int i = 0; i < from.size(); i++) {
            to.get(i).set(from.get(i));
        }
        return b;
    }

    void write(File file) throws IOException {
        File temp = new File(file.getPath() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))) {
            for (Layer layer : this.layers()) {
                layer.write(out);
            }
        }
        if (!temp.renameTo(file)) {
            throw new IOException("cannot rename " + temp);
        }
    }

    Brain read(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            for (Layer layer : this.layers()) {
                layer.read(in);
            }
        }
        return this;
    }
}
