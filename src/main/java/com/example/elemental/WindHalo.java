package com.example.elemental;

import org.bukkit.Particle;

/** Wind: two counter-rotating rings, white outside and cyan inside, with wisps of cloud. */
final class WindHalo implements HaloStyle {
    @Override public String id() { return "wind"; }
    @Override public String displayName() { return "Gale Ring"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        double phase = c.spin(0.4);
        float size = c.pulsing ? 1.0f : 0.8f;

        c.ring(c.pulsing ? 6 : 4, phase, l -> w.dust(l, 1, 0.01, Abilities.WIND_WHITE, size));
        for (int i = 0; i < 3; i++) {
            w.dust(c.at(-phase * 1.3 + i * (Math.PI * 2 / 3), c.radius() * 0.65), 1, 0.01, Abilities.WIND_CYAN, size * 0.9f);
        }
        w.spawnParticle(Particle.CLOUD, c.at(phase * 1.3, c.radius()), 1, 0.02, 0.02, 0.02, 0.0);
        if (Math.random() < 0.15) w.spawnParticle(Particle.END_ROD, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0, 0, 0, 0);
        if (c.pulsing) w.spawnParticle(Particle.CLOUD, c.center, 4, 0.35, 0.05, 0.35, 0.04);
    }
}
