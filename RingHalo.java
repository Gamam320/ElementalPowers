package com.example.elemental;

import org.bukkit.Color;

/** A plain halo: just the standard same-size ring cycling through the colours you give it. */
final class RingHalo implements HaloStyle {
    private final String id;
    private final String displayName;
    private final double spinSpeed;
    private final Color[] colours;

    RingHalo(String id, String displayName, double spinSpeed, Color... colours) {
        this.id = id;
        this.displayName = displayName;
        this.spinSpeed = spinSpeed;
        this.colours = colours;
    }

    @Override public String id() { return id; }
    @Override public String displayName() { return displayName; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(spinSpeed, colours);
    }
}
