package com.example.elemental;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.function.Consumer;

/** Everything a halo needs to draw one frame, plus a few helpers. */
public final class HaloContext {

    public final Player player;
    final Fx fx;
    /** The middle of the halo, a little above the player's head. */
    public final Location center;
    /** Counts up every tick; use it for animation. */
    public final int tick;
    /** True for about a second after the player uses an ability: make the halo flare. */
    public final boolean pulsing;

    HaloContext(Player player, Fx fx, Location center, int tick, boolean pulsing) {
        this.player = player;
        this.fx = fx;
        this.center = center;
        this.tick = tick;
        this.pulsing = pulsing;
    }

    /** Halo radius in blocks (wider while pulsing). */
    public double radius() {
        return pulsing ? 0.52 : 0.4;
    }

    /** A steadily increasing angle in radians (twice as fast while pulsing). */
    public double spin(double speed) {
        return tick * speed * (pulsing ? 2.0 : 1.0);
    }

    /** A point on the halo at the given angle and radius. */
    public Location at(double angle, double radius) {
        return center.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }

    /** Same, but raised or lowered by dy. */
    public Location at(double angle, double radius, double dy) {
        return center.clone().add(Math.cos(angle) * radius, dy, Math.sin(angle) * radius);
    }

    /** Calls draw() for `points` evenly spaced spots around the halo, rotated by `phase`. */
    public void ring(int points, double phase, Consumer<Location> draw) {
        for (int i = 0; i < points; i++) {
            draw.accept(at(phase + i * (Math.PI * 2 / points), radius()));
        }
    }
}
