package com.example.elemental;

import org.bukkit.Particle;

/** Ice: a frosty white and pale blue ring with falling snowflakes. */
final class IceHalo implements HaloStyle {
    @Override public String id() { return "ice"; }
    @Override public String displayName() { return "Frost Halo"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        double phase = c.spin(0.22);
        float size = c.pulsing ? 1.1f : 0.85f;

        int n = c.pulsing ? 6 : 4;
        for (int i = 0; i < n; i++) {
            double a = phase + i * (Math.PI * 2 / n);
            w.dust(c.at(a, c.radius()), 1, 0.01,
                    switch (i % 3) {
                        case 0 -> Abilities.ICE_WHITE;
                        case 1 -> Abilities.ICE_BLUE;
                        default -> Abilities.ICE_DEEP;
                    }, size);
        }
        if (Math.random() < 0.35) w.spawnParticle(Particle.SNOWFLAKE, c.at(Math.random() * Math.PI * 2, c.radius(), -0.05), 1, 0.03, 0.0, 0.03, 0.0);
        if (c.pulsing) w.spawnParticle(Particle.SNOWFLAKE, c.center, 8, 0.35, 0.1, 0.35, 0.02);
    }
}
