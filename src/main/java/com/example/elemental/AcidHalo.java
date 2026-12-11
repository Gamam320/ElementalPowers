package com.example.elemental;

import org.bukkit.Particle;

/** Acid: a toxic lime ring dripping slime, with the odd green puff. */
final class AcidHalo implements HaloStyle {
    @Override public String id() { return "acid"; }
    @Override public String displayName() { return "Toxic Crown"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        c.dustRing(0.3, Abilities.ACID_LIME, Abilities.ACID_GREEN, Abilities.ACID_YELLOW);
        if (Math.random() < 0.3) w.spawnParticle(Particle.ITEM_SLIME, c.at(Math.random() * Math.PI * 2, c.radius(), -0.05), 1, 0.02, 0.0, 0.02, 0);
        if (Math.random() < 0.05) w.spawnParticle(Particle.SNEEZE, c.at(Math.random() * Math.PI * 2, c.radius()), 1, 0.02, 0.02, 0.02, 0.0);
        if (c.pulsing) w.spawnParticle(Particle.ITEM_SLIME, c.center, 6, 0.35, 0.1, 0.35, 0);
    }
}
