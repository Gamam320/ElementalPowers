package com.example.elemental;

/**
 * A halo is a particle effect that floats above a player's head.
 *
 * TO ADD A NEW HALO:
 *   1. Copy FireHalo.java, rename it, change id() / displayName() and the particles in render().
 *   2. Register it in the Halos constructor:  register(new MyHalo());
 *      (or registerDefault(Element.X, new MyHalo()) to make it an element's default halo)
 *   3. Pick it in game with /halo <id>.
 *
 * render() is called every 2 ticks while the owner is visible, so keep it light:
 * a handful of particles per call is plenty. Use the HaloContext helpers (ring, at, spin, radius).
 */
public interface HaloStyle {

    /** Short unique name used in /halo, e.g. "fire". Lowercase, no spaces. */
    String id();

    /** Nice name shown to players, e.g. "Flame Crown". */
    String displayName();

    /** Draw one frame of the halo. */
    void render(HaloContext ctx);
}
