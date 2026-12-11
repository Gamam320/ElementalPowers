package com.example.elemental;

import org.bukkit.Particle;

/** Dark: a violet-black ring with portal swirls and drifting ink. */
final class DarkHalo implements HaloStyle {
    @Override public String id() { return "dark"; }
    @Override public String displayName() { return "Void Ring"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        c.dustRing(0.28, Abilities.DARK_VIOLET, Abilities.DARK_BLACK);
        w.spawnParticle(Particle.PORTAL, c.at(-c.spin(0.5), c.radius()), 2, 0.05, 0.05, 0.05, 0.1);
        if (Math.random() < 0.1) w.spawnParticle(Particle.SQUID_INK, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0.02, 0.02, 0.02, 0.01);
        if (c.pulsing) w.spawnParticle(Particle.SQUID_INK, c.center, 5, 0.35, 0.1, 0.35, 0.03);
    }
}
