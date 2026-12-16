package com.example.elemental;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.function.Consumer;

/** Everything a halo needs to draw one frame, plus helpers that keep every halo the same shape and size. */
public final class HaloContext {

    /** Every dust particle in a halo ring is exactly this size, so all halos look uniform. */
    public static final float SIZE = 0.8f;
    /** Particles per ring per frame (doubled while pulsing, but never bigger or wider). */
    public static final int POINTS = 8;
    /** The ring radius never changes, so the halo always keeps its shape. */
    public static final double RADIUS = 0.42;

    public final Player player;
    final Fx fx;
    /** The middle of the halo, a little above the player's head. */
    public final Location center;
    /** Counts up every tick; use it for animation. */
    public final int tick;
    /** True for about a second after the player uses an ability: add extra sparkle (not a bigger ring). */
    public final boolean pulsing;
    /**
     * True once the player's halo has been awakened (see ElementalPowers#setAwakened). Awakened halos automatically get a
     * second ring above the first; a halo can also check this to add its own flourish.
     */
    public final boolean awakened;

    HaloContext(Player player, Fx fx, Location center, int tick, boolean pulsing, boolean awakened) {
        this.player = player;
        this.fx = fx;
        this.center = center;
        this.tick = tick;
        this.pulsing = pulsing;
        this.awakened = awakened;
    }

    /** Halo radius in blocks (always the same). */
    public double radius() {
        return RADIUS;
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

    /**
     * THE halo ring: evenly spaced, same-size dust particles cycling through the given colours.
     * Use this in every halo so the shape and particle size stay identical.
     */
    public void dustRing(double spinSpeed, Color... colours) {
        int n = pulsing ? POINTS * 2 : POINTS;
        double phase = spin(spinSpeed);
        for (int i = 0; i < n; i++) {
            double a = phase + i * (Math.PI * 2 / n);
            fx.dust(at(a, RADIUS), 1, 0, colours[i % colours.length], SIZE);
            if (awakened) fx.dust(at(-a, RADIUS, 0.2), 1, 0, colours[(i + 1) % colours.length], SIZE); // awakened: a second ring
        }
    }

    /** Same ring, but each particle fades from one colour to another. */
    public void fadeRing(double spinSpeed, Color from, Color to) {
        int n = pulsing ? POINTS * 2 : POINTS;
        double phase = spin(spinSpeed);
        for (int i = 0; i < n; i++) {
            double a = phase + i * (Math.PI * 2 / n);
            fx.fade(at(a, RADIUS), 1, 0, from, to, SIZE);
            if (awakened) fx.fade(at(-a, RADIUS, 0.2), 1, 0, from, to, SIZE);
        }
    }
}
