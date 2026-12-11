package com.example.elemental;

/** Lightning: a white, yellow and electric blue ring. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class LightningHalo implements HaloStyle {
    @Override public String id() { return "lightning"; }
    @Override public String displayName() { return "Storm Ring"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.5, Abilities.LIGHTNING_WHITE, Abilities.LIGHTNING_YELLOW, Abilities.LIGHTNING_BLUE);
    }
}
