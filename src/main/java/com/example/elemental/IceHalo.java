package com.example.elemental;

/** Ice: a frosty white and pale blue ring. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class IceHalo implements HaloStyle {
    @Override public String id() { return "ice"; }
    @Override public String displayName() { return "Frost Halo"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.22, Abilities.ICE_WHITE, Abilities.ICE_BLUE, Abilities.ICE_DEEP);
    }
}
