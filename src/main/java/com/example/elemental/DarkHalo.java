package com.example.elemental;

import org.bukkit.Particle;

/** Dark: a violet-black ring with portal swirls and drifting ink. */
final class DarkHalo implements HaloStyle {
    @Override public String id() { return "dark"; }
    @Override public String displayName() { return "Void Ring"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        double phase = c.spin(0.28);
        float size = c.pulsing ? 1.2f : 0.9f;

        int n = c.pulsing ? 6 : 4;
        for (int i = 0; i < n; i++) {
            double a = phase + i * (Math.PI * 2 / n);
            w.dust(c.at(a, c.radius()), 1, 0.01, (i % 2 == 0) ? Abilities.DARK_VIOLET : Abilities.DARK_BLACK, size);
        }
        w.spawnParticle(Particle.PORTAL, c.at(-phase * 1.4, c.radius()), 2, 0.05, 0.05, 0.05, 0.1);
        if (Math.random() < 0.1) w.spawnParticle(Particle.SQUID_INK, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0.02, 0.02, 0.02, 0.01);
        if (c.pulsing) w.spawnParticle(Particle.SQUID_INK, c.center, 5, 0.35, 0.1, 0.35, 0.03);
    }
}
