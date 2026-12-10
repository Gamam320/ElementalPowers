package com.example.elemental;

import org.bukkit.Particle;

/** Acid: a toxic lime ring dripping slime, with the odd green puff. */
final class AcidHalo implements HaloStyle {
    @Override public String id() { return "acid"; }
    @Override public String displayName() { return "Toxic Crown"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        double phase = c.spin(0.3);
        float size = c.pulsing ? 1.1f : 0.85f;

        int n = c.pulsing ? 6 : 4;
        for (int i = 0; i < n; i++) {
            double a = phase + i * (Math.PI * 2 / n);
            w.dust(c.at(a, c.radius()), 1, 0.01,
                    switch (i % 3) {
                        case 0 -> Abilities.ACID_LIME;
                        case 1 -> Abilities.ACID_GREEN;
                        default -> Abilities.ACID_YELLOW;
                    }, size);
        }
        if (Math.random() < 0.3) w.spawnParticle(Particle.ITEM_SLIME, c.at(Math.random() * Math.PI * 2, c.radius(), -0.05), 1, 0.02, 0.0, 0.02, 0);
        if (Math.random() < 0.05) w.spawnParticle(Particle.SNEEZE, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0.02, 0.02, 0.02, 0.0);
        if (c.pulsing) w.spawnParticle(Particle.ITEM_SLIME, c.center, 6, 0.35, 0.1, 0.35, 0);
    }
}
