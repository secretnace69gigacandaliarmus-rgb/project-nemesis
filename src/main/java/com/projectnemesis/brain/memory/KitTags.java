package com.projectnemesis.brain.memory;

import com.projectnemesis.brain.fight.Gun;
import net.minecraft.nbt.CompoundTag;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Saves the plain number classes of the brain. Every field becomes one entry, so new fields need no extra code. A gun inside
 * of a kit is saved the same way.
 */
final class KitTags {
    private KitTags() {
    }

    static CompoundTag save(Object numbers) {
        CompoundTag tag = new CompoundTag();
        for (Field field : numbers.getClass().getFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            try {
                Class<?> type = field.getType();
                if (type == float.class) {
                    tag.putFloat(field.getName(), field.getFloat(numbers));
                } else if (type == int.class) {
                    tag.putInt(field.getName(), field.getInt(numbers));
                } else if (type == boolean.class) {
                    tag.putBoolean(field.getName(), field.getBoolean(numbers));
                } else if (type == Gun.class && ((Gun) field.get(numbers)).exists()) {
                    tag.put(field.getName(), save(field.get(numbers)));
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        return tag;
    }

    /** Missing entries keep their default, damaged numbers as well. */
    static void load(CompoundTag tag, Object numbers) {
        for (Field field : numbers.getClass().getFields()) {
            if (Modifier.isStatic(field.getModifiers()) || !tag.contains(field.getName())) {
                continue;
            }
            try {
                Class<?> type = field.getType();
                if (type == float.class) {
                    float value = tag.getFloat(field.getName());
                    if (Float.isFinite(value) && Math.abs(value) < 1.0E5F) {
                        field.setFloat(numbers, value);
                    }
                } else if (type == int.class) {
                    field.setInt(numbers, tag.getInt(field.getName()));
                } else if (type == boolean.class) {
                    field.setBoolean(numbers, tag.getBoolean(field.getName()));
                } else if (type == Gun.class) {
                    load(tag.getCompound(field.getName()), field.get(numbers));
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
