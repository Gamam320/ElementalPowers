package com.example.elemental;

import org.bukkit.Particle;

/** Wind: a white and cyan ring with wisps of cloud and sparkles. */
final class WindHalo implements HaloStyle {
    @Override public String id() { return "wind"; }
    @Override public String displayName() { return "Gale Ring"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        c.dustRing(0.4, Abilities.WIND_WHITE, Abilities.WIND_CYAN);
        w.spawnParticle(Particle.CLOUD, c.at(c.spin(0.6), c.radius()), 1, 0.02, 0.02, 0.02, 0.0);
        if (Math.random() < 0.15) w.spawnParticle(Particle.END_ROD, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0, 0, 0, 0);
        if (c.pulsing) w.spawnParticle(Particle.CLOUD, c.center, 4, 0.35, 0.05, 0.35, 0.04);
    }
}
