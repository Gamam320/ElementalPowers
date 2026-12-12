package com.example.elemental;

/** Light: a golden-white ring. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class LightHalo implements HaloStyle {
    @Override public String id() { return "light"; }
    @Override public String displayName() { return "Radiant Halo"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.25, Abilities.LIGHT_GOLD, Abilities.LIGHT_WHITE, Abilities.LIGHT_AMBER);
    }
}
