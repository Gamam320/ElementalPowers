package com.example.elemental;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Sends particles to everyone near a location, with control over whether the OWNER sees them.
 *
 * - Ability effects: the owner does not see them (so they never block the view) unless
 *   `show-own-ability-particles` is turned on in config.yml.
 * - Halos and the element roll: always shown to the owner too.
 */
final class Fx {

    /** Set from config.yml at startup. */
    static boolean showOwnAbilityParticles = false;

    private static final double RANGE = 32.0;

    private final Player owner;
    private final World world;
    private final boolean showToOwner;
    private boolean ownerOnly;

    /** Ability effects (owner visibility follows the config option). */
    Fx(Player owner) {
        this(owner, showOwnAbilityParticles);
    }

    Fx(Player owner, boolean showToOwner) {
        this.owner = owner;
        this.world = owner.getWorld();
        this.showToOwner = showToOwner;
    }

    /** Particles only the owner can see (nobody else gets them). */
    static Fx ownerOnly(Player owner) {
        Fx fx = new Fx(owner, true);
        fx.ownerOnly = true;
        return fx;
    }

    private boolean sees(Player viewer) {
        if (ownerOnly) return viewer.equals(owner);
        return showToOwner || !viewer.equals(owner);
    }

    void spawnParticle(Particle type, Location loc, int count) {
        spawnParticle(type, loc, count, 0, 0, 0, 0);
    }

    void spawnParticle(Particle type, Location loc, int count, double dx, double dy, double dz) {
        spawnParticle(type, loc, count, dx, dy, dz, 0);
    }

    void spawnParticle(Particle type, Location loc, int count, double dx, double dy, double dz, double extra) {
        for (Player viewer : world.getNearbyPlayers(loc, RANGE)) {
            if (sees(viewer)) viewer.spawnParticle(type, loc, count, dx, dy, dz, extra);
        }
    }

    <T> void spawnParticle(Particle type, Location loc, int count, double dx, double dy, double dz, double extra, T data) {
        for (Player viewer : world.getNearbyPlayers(loc, RANGE)) {
            if (sees(viewer)) viewer.spawnParticle(type, loc, count, dx, dy, dz, extra, data);
        }
    }

    /** One coloured dust particle (or a few). */
    void dust(Location l, int count, double spread, Color c, float size) {
        spawnParticle(Particle.DUST, l, count, spread, spread, spread, 0, new Particle.DustOptions(c, size));
    }

    /** Dust that fades from one colour to another over its lifetime. */
    void fade(Location l, int count, double spread, Color from, Color to, float size) {
        spawnParticle(Particle.DUST_COLOR_TRANSITION, l, count, spread, spread, spread, 0,
                new Particle.DustTransition(from, to, size));
    }

    void playSound(Location loc, String sound, float volume, float pitch) {
        world.playSound(loc, sound, volume, pitch);
    }
}
