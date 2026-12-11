package com.example.elemental;

import org.bukkit.Particle;

/** Light: a golden-white ring that twinkles. */
final class LightHalo implements HaloStyle {
    @Override public String id() { return "light"; }
    @Override public String displayName() { return "Radiant Halo"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        c.dustRing(0.25, Abilities.LIGHT_GOLD, Abilities.LIGHT_WHITE, Abilities.LIGHT_AMBER);
        if (Math.random() < 0.3) w.spawnParticle(Particle.END_ROD, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0.02, 0.02, 0.02, 0.0);
        if (Math.random() < 0.08) w.spawnParticle(Particle.FIREWORK, c.at(Math.random() * Math.PI * 2, c.radius(), 0.1), 1, 0.02, 0.02, 0.02, 0.01);
        if (c.pulsing) w.spawnParticle(Particle.END_ROD, c.center, 6, 0.35, 0.1, 0.35, 0.04);
    }
}
