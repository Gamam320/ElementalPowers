package com.example.elemental;

/** Wind: a white and cyan ring. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class WindHalo implements HaloStyle {
    @Override public String id() { return "wind"; }
    @Override public String displayName() { return "Gale Ring"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.4, Abilities.WIND_WHITE, Abilities.WIND_CYAN);
    }
}
