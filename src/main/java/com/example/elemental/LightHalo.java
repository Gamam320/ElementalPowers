package com.example.elemental;

import org.bukkit.Particle;

/** Light: a golden-white ring that twinkles. */
final class LightHalo implements HaloStyle {
    @Override public String id() { return "light"; }
    @Override public String displayName() { return "Radiant Halo"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        double phase = c.spin(0.25);
        float size = c.pulsing ? 1.1f : 0.85f;

        int n = c.pulsing ? 6 : 4;
        for (int i = 0; i < n; i++) {
            double a = phase + i * (Math.PI * 2 / n);
            w.dust(c.at(a, c.radius()), 1, 0.01,
                    switch (i % 3) {
                        case 0 -> Abilities.LIGHT_GOLD;
                        case 1 -> Abilities.LIGHT_WHITE;
                        default -> Abilities.LIGHT_AMBER;
                    }, size);
        }
        if (Math.random() < 0.3) w.spawnParticle(Particle.END_ROD, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0.02, 0.02, 0.02, 0.0);
        if (Math.random() < 0.08) w.spawnParticle(Particle.FIREWORK, c.at(Math.random() * Math.PI * 2, c.radius(), 0.1), 1, 0.02, 0.02, 0.02, 0.01);
        if (c.pulsing) w.spawnParticle(Particle.END_ROD, c.center, 6, 0.35, 0.1, 0.35, 0.04);
    }
}
