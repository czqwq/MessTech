package com.colossalchest2;

import net.minecraft.world.World;

final class ChestSounds {

    static float lidSpeed(int size) {
        return size <= 3 ? .1F : .1F * (float) Math.sqrt(3D / size);
    }

    static void play(World world, int x, int y, int z, int size, boolean opening) {
        float volume = .5F + .6F * (float) Math.log(size);
        float pitch = Math.max(.5F, 1.25F * (float) Math.pow(size, -.4)) * (.95F + world.rand.nextFloat() * .1F);
        double half = size * .5;
        world.playSoundEffect(
            x + half,
            y + half,
            z + half,
            opening ? "random.chestopen" : "random.chestclosed",
            volume,
            pitch);
    }
}
