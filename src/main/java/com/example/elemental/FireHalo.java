package com.example.elemental;

/** Fire: a ring of yellow-to-red embers. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class FireHalo implements HaloStyle {
    @Override public String id() { return "fire"; }
    @Override public String displayName() { return "Flame Crown"; }

    @Override
    public void render(HaloContext c) {
        c.fadeRing(0.3, Abilities.FIRE_YELLOW, Abilities.FIRE_RED);
    }
}
