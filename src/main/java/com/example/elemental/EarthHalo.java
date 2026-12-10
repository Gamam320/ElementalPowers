package com.example.elemental;

import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.data.BlockData;

/** Earth: a ring of leaf green, lime and soil brown with leaves drifting down from it. */
final class EarthHalo implements HaloStyle {
    private final BlockData leaves = Material.OAK_LEAVES.createBlockData();

    @Override public String id() { return "earth"; }
    @Override public String displayName() { return "Verdant Wreath"; }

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
                        case 0 -> Abilities.EARTH_GREEN;
                        case 1 -> Abilities.EARTH_LIME;
                        default -> Abilities.EARTH_BROWN;
                    }, size);
        }
        if (Math.random() < 0.25) w.spawnParticle(Particle.BLOCK, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0.03, 0.0, 0.03, 0, leaves);
        if (Math.random() < 0.12) w.spawnParticle(Particle.HAPPY_VILLAGER, c.at(Math.random() * Math.PI * 2, c.radius(), 0.1), 1, 0.05, 0.05, 0.05, 0);
        if (c.pulsing) w.spawnParticle(Particle.HAPPY_VILLAGER, c.center, 5, 0.35, 0.1, 0.35, 0);
    }
}
