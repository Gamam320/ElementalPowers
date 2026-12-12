package com.example.elemental;

import org.bukkit.Particle;

/** Fire: a ring of yellow-to-red embers with flames burning along it. */
final class FireHalo implements HaloStyle {
    @Override public String id() { return "fire"; }
    @Override public String displayName() { return "Flame Crown"; }

    @Override
    public void render(HaloContext c) {
        c.fadeRing(0.3, Abilities.FIRE_YELLOW, Abilities.FIRE_RED);
        // flames burning on the ring
        for (int i = 0; i < (c.pulsing ? 4 : 2); i++) {
            c.fx.spawnParticle(Particle.FLAME, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0.02, 0.03, 0.02, 0.004);
        }
    }
}
