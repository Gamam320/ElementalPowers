package com.example.elemental;

/** Dark: a violet and near-black ring. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class DarkHalo implements HaloStyle {
    @Override public String id() { return "dark"; }
    @Override public String displayName() { return "Void Ring"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.28, Abilities.DARK_VIOLET, Abilities.DARK_BLACK);
    }
}
