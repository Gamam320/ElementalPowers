package com.example.elemental;

/** Earth: a ring of leaf green, lime and soil brown. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class EarthHalo implements HaloStyle {
    @Override public String id() { return "earth"; }
    @Override public String displayName() { return "Verdant Wreath"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.25, Abilities.EARTH_GREEN, Abilities.EARTH_LIME, Abilities.EARTH_BROWN);
    }
}
