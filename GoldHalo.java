package com.example.elemental;

/** Gold (mythic): a bright gold ring. Nothing but evenly spaced, same-size particles, so every halo keeps the same shape. */
final class GoldHalo implements HaloStyle {
    @Override public String id() { return "gold"; }
    @Override public String displayName() { return "Mythic Crown"; }

    @Override
    public void render(HaloContext c) {
        c.dustRing(0.2, Abilities.GOLD_BRIGHT, Abilities.GOLD_PALE, Abilities.GOLD_DEEP);
    }
}
