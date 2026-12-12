package com.example.elemental;

/** Acid: a toxic lime and green ring. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class AcidHalo implements HaloStyle {
    @Override public String id() { return "acid"; }
    @Override public String displayName() { return "Toxic Crown"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.3, Abilities.ACID_LIME, Abilities.ACID_GREEN, Abilities.ACID_YELLOW);
    }
}
