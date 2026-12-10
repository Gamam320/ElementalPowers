package com.example.elemental;

import org.bukkit.Particle;

/** Fire: a ring of yellow-to-red embers with flames licking up from it. */
final class FireHalo implements HaloStyle {
    @Override public String id() { return "fire"; }
    @Override public String displayName() { return "Flame Crown"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        double phase = c.spin(0.3);
        float size = c.pulsing ? 1.1f : 0.8f;

        c.ring(c.pulsing ? 6 : 4, phase, l -> w.fade(l, 1, 0.01, Abilities.FIRE_YELLOW, Abilities.FIRE_RED, size));
        w.spawnParticle(Particle.FLAME, c.at(phase * 1.7, c.radius()), c.pulsing ? 3 : 1, 0.03, 0.04, 0.03, 0.01);
        if (Math.random() < 0.12) w.spawnParticle(Particle.LAVA, c.at(Math.random() * Math.PI * 2, c.radius()), 1);
        if (c.pulsing) w.spawnParticle(Particle.FLAME, c.center, 4, 0.35, 0.1, 0.35, 0.03);
    }
}
