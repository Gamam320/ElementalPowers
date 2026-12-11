package com.example.elemental;

import org.bukkit.Particle;

/** Water: a deep and sky blue ring that drips, with bubbles drifting up from it. */
final class WaterHalo implements HaloStyle {
    @Override public String id() { return "water"; }
    @Override public String displayName() { return "Tidal Halo"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        c.dustRing(0.3, Abilities.WATER_DEEP, Abilities.WATER_MID);
        if (Math.random() < 0.35) w.spawnParticle(Particle.DRIPPING_WATER, c.at(Math.random() * Math.PI * 2, c.radius(), -0.05), 1, 0, 0, 0, 0);
        if (Math.random() < 0.2) w.spawnParticle(Particle.BUBBLE_POP, c.at(Math.random() * Math.PI * 2, c.radius() * 0.6, 0.1), 1, 0.03, 0.03, 0.03, 0);
        if (c.pulsing) w.spawnParticle(Particle.SPLASH, c.center, 6, 0.35, 0.05, 0.35, 0.05);
    }
}
