package com.example.elemental;

import org.bukkit.Particle;

/** Water: a deep and sky blue ring that sheds the occasional water droplet (the only falling particle). */
final class WaterHalo implements HaloStyle {
    @Override public String id() { return "water"; }
    @Override public String displayName() { return "Tidal Halo"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.3, Abilities.WATER_DEEP, Abilities.WATER_MID);
        if (Math.random() < 0.35) {
            c.fx.spawnParticle(Particle.DRIPPING_WATER, c.at(Math.random() * Math.PI * 2, c.radius(), -0.05), 1, 0, 0, 0, 0);
        }
    }
}
