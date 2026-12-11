package com.example.elemental;

import org.bukkit.Particle;

/** Ice: a frosty white and pale blue ring with falling snowflakes. */
final class IceHalo implements HaloStyle {
    @Override public String id() { return "ice"; }
    @Override public String displayName() { return "Frost Halo"; }

    @Override
    public void render(HaloContext c) {
        Fx w = c.fx;
        c.dustRing(0.22, Abilities.ICE_WHITE, Abilities.ICE_BLUE, Abilities.ICE_DEEP);
        if (Math.random() < 0.35) w.spawnParticle(Particle.SNOWFLAKE, c.at(Math.random() * Math.PI * 2, c.radius(), -0.05), 1, 0.03, 0.0, 0.03, 0.0);
        if (c.pulsing) w.spawnParticle(Particle.SNOWFLAKE, c.center, 8, 0.35, 0.1, 0.35, 0.02);
    }
}
