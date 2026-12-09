package com.example.elemental;

import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * All ability implementations live here. Each ability is a Predicate<Player> that returns
 * true if it was actually used (so a missed grapple doesn't burn the cooldown).
 *
 * Damage is in half-hearts: 2.0 = 1 heart.
 *
 * Particle colour themes:
 *   FIRE  - yellow -> orange -> deep red, flames, lava embers, smoke
 *   WIND  - white / cyan / teal, clouds, end-rod sparkles, sweep slashes
 *   WATER - deep blue / sky blue / foam white, splashes, bubbles, ice-blue for Freeze
 *   EARTH - leaf green / lime / soil brown, block debris, leaves, hearts for healing
 */
public final class Abilities {

    public record Ability(String name, int cooldownSeconds, String description, Predicate<Player> action) {}

    // ------------------------------------------------------------ COLOUR PALETTE
    private static final Color FIRE_YELLOW = Color.fromRGB(255, 225, 70);
    private static final Color FIRE_ORANGE = Color.fromRGB(255, 120, 0);
    private static final Color FIRE_RED    = Color.fromRGB(200, 20, 0);

    private static final Color WIND_WHITE  = Color.fromRGB(240, 250, 255);
    private static final Color WIND_CYAN   = Color.fromRGB(150, 235, 255);
    private static final Color WIND_TEAL   = Color.fromRGB(110, 225, 200);

    private static final Color WATER_DEEP  = Color.fromRGB(20, 90, 255);
    private static final Color WATER_MID   = Color.fromRGB(40, 175, 255);
    private static final Color WATER_FOAM  = Color.fromRGB(195, 240, 255);
    private static final Color ICE         = Color.fromRGB(150, 220, 255);

    private static final Color EARTH_GREEN = Color.fromRGB(55, 200, 70);
    private static final Color EARTH_LIME  = Color.fromRGB(165, 235, 80);
    private static final Color EARTH_BROWN = Color.fromRGB(125, 80, 40);
    private static final Color EARTH_STONE = Color.fromRGB(145, 145, 135);

    private final ElementalPowers plugin;
    private final Map<Element, List<Ability>> table = new EnumMap<>(Element.class);

    Abilities(ElementalPowers plugin) {
        this.plugin = plugin;

        table.put(Element.FIRE, List.of(
                new Ability("Explosion", 12, "5x5 blast around you, sets enemies on fire (3.75 hearts)", this::explosion),
                new Ability("Flame Bolt", 5, "Fire a bolt of flame where you look (2.5 hearts + fire)", this::flameBolt)
        ));

        table.put(Element.WIND, List.of(
                new Ability("Dash", 6, "Dash ~8 blocks in the direction you look", this::dash),
                new Ability("Wind Palm", 10, "Huge knockback in a 3 block radius (3.5 hearts)", this::windPalm),
                new Ability("Cyclone", 14, "Lift and pull in everything within 4 blocks (2 hearts)", this::cyclone)
        ));

        table.put(Element.WATER, List.of(
                new Ability("Freeze", 15, "Freeze everyone in a 3 block radius for 4 seconds", this::freeze),
                new Ability("Water Jet", 5, "Piercing jet of water where you look (2.5 hearts)", this::waterJet),
                new Ability("Tidal Wave", 12, "Wave that slams everything in front of you (2.5 hearts)", this::tidalWave)
        ));

        table.put(Element.EARTH, List.of(
                new Ability("Photosynthesis", 20, "Resistance III + Regeneration III for 4 seconds", this::photosynthesis),
                new Ability("Grapple", 8, "Drag the entity you look at toward you", this::grapple),
                new Ability("Quake", 14, "Ground slam within 4 blocks (3 hearts, brief slow)", this::quake)
        ));
    }

    public List<Ability> list(Element e) {
        return table.get(e);
    }

    public Ability get(Element e, int slot) {
        List<Ability> l = table.get(e);
        return (slot >= 1 && slot <= l.size()) ? l.get(slot - 1) : null;
    }

    // ------------------------------------------------------------ AURA + BURST

    /**
     * The always-on element aura. Called every 2 ticks for every player with an element.
     * The only time it doesn't show is when the player is invisible (potion, vanish plugin) or in spectator.
     */
    public void aura(Player p, Element e) {
        if (p.isDead() || p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR
                || p.hasPotionEffect(PotionEffectType.INVISIBILITY)) return;

        World w = p.getWorld();
        int t = p.getTicksLived();
        Location base = p.getLocation();
        Location body = base.clone().add(0, 1, 0);

        // Three particles orbiting at 120-degree spacing, each bobbing up and down
        Location[] orbit = new Location[3];
        for (int k = 0; k < 3; k++) {
            double a = t * 0.2 + k * (Math.PI * 2 / 3);
            double y = 1.0 + 0.6 * Math.sin(t * 0.1 + k * 2.1);
            orbit[k] = base.clone().add(Math.cos(a) * 0.85, y, Math.sin(a) * 0.85);
        }
        // One more circling the feet the other way
        Location feet = base.clone().add(Math.cos(-t * 0.3) * 0.5, 0.1, Math.sin(-t * 0.3) * 0.5);

        switch (e) {
            case FIRE -> {
                fade(w, orbit[0], 1, 0.02, FIRE_YELLOW, FIRE_RED, 1.0f);
                w.spawnParticle(Particle.FLAME, orbit[1], 1, 0.03, 0.03, 0.03, 0.005);
                fade(w, orbit[2], 1, 0.02, FIRE_ORANGE, FIRE_RED, 1.0f);
                w.spawnParticle(Particle.FLAME, feet, 1, 0.05, 0.02, 0.05, 0.01);
                if (Math.random() < 0.12) w.spawnParticle(Particle.LAVA, body, 1, 0.4, 0.5, 0.4, 0);
            }
            case WIND -> {
                dust(w, orbit[0], 1, 0.02, WIND_WHITE, 1.0f);
                w.spawnParticle(Particle.CLOUD, orbit[1], 1, 0.02, 0.02, 0.02, 0.0);
                dust(w, orbit[2], 1, 0.02, WIND_CYAN, 1.0f);
                dust(w, feet, 1, 0.03, WIND_TEAL, 0.9f);
                if (Math.random() < 0.15) w.spawnParticle(Particle.END_ROD, body, 1, 0.4, 0.5, 0.4, 0.01);
            }
            case WATER -> {
                dust(w, orbit[0], 1, 0.02, WATER_DEEP, 1.0f);
                dust(w, orbit[1], 1, 0.02, WATER_MID, 1.0f);
                w.spawnParticle(Particle.BUBBLE_POP, orbit[2], 1, 0.04, 0.04, 0.04, 0);
                w.spawnParticle(Particle.SPLASH, feet, 1, 0.05, 0.0, 0.05, 0);
                if (Math.random() < 0.2) w.spawnParticle(Particle.DRIPPING_WATER, base.clone().add(0, 2.0, 0), 1, 0.3, 0.0, 0.3, 0);
            }
            case EARTH -> {
                dust(w, orbit[0], 1, 0.02, EARTH_GREEN, 1.0f);
                dust(w, orbit[1], 1, 0.02, EARTH_BROWN, 1.0f);
                dust(w, orbit[2], 1, 0.02, EARTH_LIME, 1.0f);
                dust(w, feet, 1, 0.03, EARTH_STONE, 0.9f);
                if (Math.random() < 0.12) w.spawnParticle(Particle.HAPPY_VILLAGER, body, 1, 0.4, 0.5, 0.4, 0);
            }
        }
    }

    /** Big celebratory effect in the element's colours (used when you receive or reroll an element). */
    public void burst(Player p, Element e) {
        World w = p.getWorld();
        Color[] cols = switch (e) {
            case FIRE -> new Color[]{FIRE_YELLOW, FIRE_RED};
            case WIND -> new Color[]{WIND_WHITE, WIND_CYAN};
            case WATER -> new Color[]{WATER_MID, WATER_DEEP};
            case EARTH -> new Color[]{EARTH_LIME, EARTH_GREEN};
        };
        Location c = p.getLocation().add(0, 1, 0);
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, c, 50, 0.5, 0.8, 0.5, 0.4);
        w.playSound(c, "item.totem.use", 0.8f, 1.2f);

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 30 || !p.isOnline()) {
                    cancel();
                    return;
                }
                double y = t * 0.07;
                for (int k = 0; k < 2; k++) {
                    double ang = t * 0.5 + k * Math.PI;
                    Location l = p.getLocation().add(Math.cos(ang) * 1.0, y, Math.sin(ang) * 1.0);
                    fade(w, l, 2, 0.05, cols[0], cols[1], 1.5f);
                }
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // ------------------------------------------------------------------ FIRE

    private boolean explosion(Player p) {
        World w = p.getWorld();
        Location c = p.getLocation().add(0, 1, 0);

        // Fireball burst
        w.spawnParticle(Particle.EXPLOSION_EMITTER, c, 1);
        fade(w, c, 120, 1.8, FIRE_YELLOW, FIRE_RED, 1.8f);
        w.spawnParticle(Particle.FLAME, c, 140, 2.0, 0.7, 2.0, 0.1);
        w.spawnParticle(Particle.LAVA, c, 30, 1.5, 0.5, 1.5, 0);
        w.spawnParticle(Particle.LARGE_SMOKE, c, 30, 2.0, 0.6, 2.0, 0.03);
        // Expanding ring of fire along the ground
        shockwave(p.getLocation().add(0, 0.3, 0), 3.0, 5, 28, l -> {
            fade(w, l, 2, 0.1, FIRE_YELLOW, FIRE_ORANGE, 1.6f);
            w.spawnParticle(Particle.FLAME, l, 2, 0.1, 0.25, 0.1, 0.02);
        });
        w.playSound(c, "entity.generic.explode", 1.0f, 1.0f);
        w.playSound(c, "item.firecharge.use", 1.0f, 0.8f);

        // 5x5 square area = 2.5 blocks each way. No blocks are harmed.
        for (LivingEntity le : box(p, 2.5)) {
            le.setFireTicks(100);
            le.damage(7.5, p);
        }
        return true;
    }

    private boolean flameBolt(Player p) {
        World w = p.getWorld();
        w.playSound(p.getLocation(), "entity.blaze.shoot", 1.0f, 1.0f);

        // Spiralling yellow->red helix wrapped around a flame core
        LivingEntity hit = beam(p, 25, 0.35, (center, spiral) -> {
            fade(w, spiral, 1, 0, FIRE_YELLOW, FIRE_RED, 1.3f);
            w.spawnParticle(Particle.FLAME, center, 1, 0.04, 0.04, 0.04, 0.005);
            if (Math.random() < 0.15) w.spawnParticle(Particle.LAVA, center, 1);
        });

        if (hit != null) {
            Location hc = center(hit);
            w.spawnParticle(Particle.FLAME, hc, 40, 0.3, 0.4, 0.3, 0.08);
            fade(w, hc, 30, 0.4, FIRE_YELLOW, FIRE_RED, 1.5f);
            w.spawnParticle(Particle.LAVA, hc, 6, 0.3, 0.3, 0.3, 0);
            hit.setFireTicks(100);
            hit.damage(5.0, p);
        }
        return true;
    }

    // ------------------------------------------------------------------ WIND

    private static final double DASH_SPEED = 1.6;  // blocks per tick
    private static final int DASH_TICKS = 5;       // 1.6 * 5 = ~8 blocks

    private boolean dash(Player p) {
        World w = p.getWorld();
        Vector dir = p.getEyeLocation().getDirection().normalize();
        w.playSound(p.getLocation(), "entity.wind_charge.wind_burst", 1.0f, 1.2f);
        w.spawnParticle(Particle.POOF, p.getLocation().add(0, 1, 0), 25, 0.4, 0.5, 0.4, 0.08);

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || ticks >= DASH_TICKS) {
                    if (p.isOnline()) {
                        p.setVelocity(new Vector(0, 0, 0)); // stop the coast
                        w.spawnParticle(Particle.CLOUD, p.getLocation().add(0, 1, 0), 20, 0.4, 0.5, 0.4, 0.1);
                    }
                    cancel();
                    return;
                }
                p.setVelocity(dir.clone().multiply(DASH_SPEED));
                p.setFallDistance(0);

                // Streaking wind trail
                Location l = p.getLocation().add(0, 1, 0);
                w.spawnParticle(Particle.CLOUD, l, 6, 0.3, 0.4, 0.3, 0.02);
                dust(w, l, 10, 0.35, WIND_WHITE, 1.2f);
                dust(w, l, 8, 0.35, WIND_CYAN, 1.1f);
                w.spawnParticle(Particle.END_ROD, l, 2, 0.25, 0.3, 0.25, 0.02);
                if (ticks % 2 == 0) w.spawnParticle(Particle.SWEEP_ATTACK, l.clone().subtract(dir.clone().multiply(0.6)), 1);
                ticks++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
        return true;
    }

    private boolean windPalm(Player p) {
        World w = p.getWorld();
        Location c = p.getLocation().add(0, 1, 0);
        w.spawnParticle(Particle.POOF, c, 40, 1.2, 0.5, 1.2, 0.08);
        w.spawnParticle(Particle.END_ROD, c, 40, 1.5, 0.6, 1.5, 0.12);
        w.playSound(c, "entity.wind_charge.wind_burst", 1.0f, 0.8f);

        // Two stacked shock rings: low = white/cyan, high = teal with sweep slashes
        shockwave(p.getLocation().add(0, 0.4, 0), 3.2, 4, 24, l -> {
            dust(w, l, 2, 0.1, WIND_WHITE, 1.4f);
            dust(w, l, 1, 0.1, WIND_CYAN, 1.4f);
            w.spawnParticle(Particle.CLOUD, l, 1, 0.1, 0.1, 0.1, 0.02);
        });
        shockwave(p.getLocation().add(0, 1.3, 0), 3.2, 4, 24, l -> {
            dust(w, l, 2, 0.1, WIND_TEAL, 1.3f);
            if (Math.random() < 0.2) w.spawnParticle(Particle.SWEEP_ATTACK, l, 1);
        });

        for (LivingEntity le : sphere(p, 3.0)) {
            Vector push = le.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            if (push.lengthSquared() < 0.0001) {
                push = p.getEyeLocation().getDirection().setY(0);
            }
            push.normalize().multiply(2.2).setY(0.6);
            le.damage(7.0, p);
            le.setVelocity(push);
        }
        return true;
    }

    private boolean cyclone(Player p) {
        World w = p.getWorld();
        Location base = p.getLocation().clone();
        w.playSound(base, "entity.wind_charge.wind_burst", 1.0f, 0.6f);

        // A widening funnel of wind that spins upward for 1 second
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 20) {
                    cancel();
                    return;
                }
                for (int j = 0; j < 3; j++) {
                    double h = (t * 0.3 + j * 1.4) % 4.2;     // height 0..4.2
                    double rad = 0.6 + h * 0.7;                 // funnel gets wider going up
                    for (int k = 0; k < 3; k++) {
                        double a = h * 2.2 + t * 0.6 + k * (Math.PI * 2 / 3);
                        Location l = base.clone().add(Math.cos(a) * rad, h, Math.sin(a) * rad);
                        fade(w, l, 2, 0.05, WIND_WHITE, WIND_CYAN, 1.3f);
                        w.spawnParticle(Particle.CLOUD, l, 1, 0.05, 0.05, 0.05, 0.0);
                    }
                }
                if (t % 4 == 0) w.spawnParticle(Particle.END_ROD, base.clone().add(0, 1.5, 0), 8, 0.6, 1.0, 0.6, 0.05);
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);

        for (LivingEntity le : sphere(p, 4.0)) {
            Vector pull = p.getLocation().toVector().subtract(le.getLocation().toVector()).setY(0);
            if (pull.lengthSquared() > 0.01) pull.normalize().multiply(0.4);
            pull.setY(0.9);
            le.damage(4.0, p);
            le.setVelocity(pull);
        }
        return true;
    }

    // ----------------------------------------------------------------- WATER

    private boolean freeze(Player p) {
        World w = p.getWorld();
        Location c = p.getLocation().add(0, 1, 0);
        BlockData iceData = Material.BLUE_ICE.createBlockData();

        w.spawnParticle(Particle.SNOWFLAKE, c, 120, 2.0, 0.8, 2.0, 0.05);
        shockwave(p.getLocation().add(0, 0.3, 0), 3.0, 5, 24, l -> {
            fade(w, l, 2, 0.08, Color.WHITE, ICE, 1.4f);
            w.spawnParticle(Particle.SNOWFLAKE, l, 2, 0.1, 0.2, 0.1, 0.01);
        });
        w.playSound(c, "block.glass.break", 1.0f, 1.5f);

        List<LivingEntity> targets = sphere(p, 3.0);
        for (LivingEntity le : targets) {
            // Slowness 8 + negative jump = can't move or jump for 4 seconds
            le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 7, false, false, true));
            le.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 80, 128, false, false, false));
            // Ice crystals burst up around each victim
            w.spawnParticle(Particle.BLOCK, le.getLocation().add(0, 0.5, 0), 25, 0.4, 0.5, 0.4, 0, iceData);
        }

        // Keep the frozen overlay + frost alive for 4 seconds (stays under 140 ticks = no freeze damage), then shatter
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 80) {
                    for (LivingEntity le : targets) {
                        if (le.isValid()) {
                            Location hc = center(le);
                            w.spawnParticle(Particle.BLOCK, hc, 40, 0.4, 0.6, 0.4, 0, iceData);
                            w.spawnParticle(Particle.SNOWFLAKE, hc, 20, 0.4, 0.6, 0.4, 0.05);
                            w.playSound(hc, "block.glass.break", 0.8f, 1.2f);
                        }
                    }
                    cancel();
                    return;
                }
                for (LivingEntity le : targets) {
                    if (le.isValid()) {
                        le.setFreezeTicks(120);
                        Location hc = center(le);
                        w.spawnParticle(Particle.SNOWFLAKE, hc, 4, 0.35, 0.6, 0.35, 0);
                        dust(w, hc, 4, 0.4, ICE, 1.2f);
                        if (t % 10 == 0) w.spawnParticle(Particle.BLOCK, hc, 3, 0.3, 0.5, 0.3, 0, iceData);
                    }
                }
                t += 5;
            }
        }.runTaskTimer(plugin, 0L, 5L);
        return true;
    }

    private boolean waterJet(Player p) {
        World w = p.getWorld();
        w.playSound(p.getLocation(), "entity.generic.splash", 1.0f, 1.2f);
        Vector dir = p.getEyeLocation().getDirection();

        // Double-blue helix around a splashing core
        LivingEntity hit = beam(p, 20, 0.3, (center, spiral) -> {
            dust(w, spiral, 1, 0, Math.random() < 0.5 ? WATER_DEEP : WATER_MID, 1.3f);
            w.spawnParticle(Particle.SPLASH, center, 2, 0.08, 0.08, 0.08, 0.05);
            if (Math.random() < 0.2) w.spawnParticle(Particle.BUBBLE_POP, center, 1, 0.1, 0.1, 0.1, 0);
        });

        if (hit != null) {
            Location hc = center(hit);
            w.spawnParticle(Particle.SPLASH, hc, 50, 0.4, 0.5, 0.4, 0.1);
            dust(w, hc, 30, 0.5, WATER_FOAM, 1.3f);
            w.spawnParticle(Particle.BUBBLE_POP, hc, 15, 0.4, 0.5, 0.4, 0);
            hit.setFireTicks(0);
            hit.damage(5.0, p);
            hit.setVelocity(dir.clone().multiply(0.8).setY(0.25));
        }
        return true;
    }

    private boolean tidalWave(Player p) {
        World w = p.getWorld();
        double yaw = Math.toRadians(p.getLocation().getYaw());
        Vector fwd = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector side = new Vector(fwd.getZ(), 0, -fwd.getX());
        Location origin = p.getLocation().clone();
        w.playSound(origin, "entity.generic.splash", 1.0f, 0.6f);

        // A curtain of water, deep blue at the base, foamy white at the crest, rolling outward
        new BukkitRunnable() {
            int d = 1;

            @Override
            public void run() {
                if (d > 7) {
                    cancel();
                    return;
                }
                for (double s = -2.5; s <= 2.5; s += 0.5) {
                    double hgt = 0.5 + 0.9 * (1 - Math.abs(s) / 3.0); // taller in the middle
                    Location ground = origin.clone().add(fwd.clone().multiply(d)).add(side.clone().multiply(s));
                    int row = 0;
                    for (double y = 0.2; y <= hgt; y += 0.4) {
                        dust(w, ground.clone().add(0, y, 0), 1, 0.08, (row++ % 2 == 0) ? WATER_DEEP : WATER_MID, 1.4f);
                    }
                    Location crest = ground.clone().add(0, hgt + 0.1, 0);
                    dust(w, crest, 1, 0.08, WATER_FOAM, 1.3f);
                    w.spawnParticle(Particle.SPLASH, crest, 3, 0.15, 0.1, 0.15, 0.1);
                    if (Math.random() < 0.25) w.spawnParticle(Particle.BUBBLE_POP, crest, 1, 0.2, 0.2, 0.2, 0);
                    if (Math.random() < 0.15) w.spawnParticle(Particle.DRIPPING_WATER, crest, 1, 0.1, 0, 0.1, 0);
                }
                d++;
            }
        }.runTaskTimer(plugin, 0L, 1L);

        for (Entity e : p.getNearbyEntities(7, 3, 7)) {
            if (!(e instanceof LivingEntity le) || !valid(p, le)) continue;
            Vector to = le.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            double len = to.length();
            if (len < 0.01 || len > 7) continue;
            if (to.normalize().dot(fwd) < 0.6) continue; // ~53 degree cone
            le.damage(5.0, p);
            le.setVelocity(fwd.clone().multiply(1.6).setY(0.4));
            w.spawnParticle(Particle.SPLASH, center(le), 30, 0.4, 0.5, 0.4, 0.1);
        }
        return true;
    }

    // ----------------------------------------------------------------- EARTH

    private boolean photosynthesis(Player p) {
        World w = p.getWorld();
        BlockData leaves = Material.OAK_LEAVES.createBlockData();

        // 80 ticks = 4s. Amplifier 2 = level III. Drop to 1 for Resistance II if it's too strong.
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 80, 2));
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 80, 2));
        w.playSound(p.getLocation(), "entity.experience_orb.pickup", 1.0f, 0.8f);

        // Opening pulse of green light
        shockwave(p.getLocation().add(0, 0.2, 0), 2.0, 4, 20, l -> {
            fade(w, l, 2, 0.08, EARTH_LIME, EARTH_GREEN, 1.3f);
            w.spawnParticle(Particle.HAPPY_VILLAGER, l, 1, 0.1, 0.1, 0.1, 0);
        });

        // Two ribbons of leaves spiral up around you for the whole 4 seconds
        new BukkitRunnable() {
            int i = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || i >= 40) {
                    cancel();
                    return;
                }
                double y = (i % 20) * 0.11;
                for (int k = 0; k < 2; k++) {
                    double a = i * 0.5 + k * Math.PI;
                    Location l = p.getLocation().add(Math.cos(a) * 0.9, y, Math.sin(a) * 0.9);
                    fade(w, l, 1, 0, EARTH_LIME, EARTH_GREEN, 1.3f);
                    if (i % 2 == 0) w.spawnParticle(Particle.BLOCK, l, 2, 0.05, 0.05, 0.05, 0, leaves);
                }
                if (i % 5 == 0) w.spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 3, 0.5, 0.7, 0.5, 0);
                if (i % 10 == 0) w.spawnParticle(Particle.HEART, p.getLocation().add(0, 2.1, 0), 1, 0.3, 0.1, 0.3, 0);
                i++;
            }
        }.runTaskTimer(plugin, 0L, 2L);
        return true;
    }

    private boolean grapple(Player p) {
        World w = p.getWorld();
        BlockData leaves = Material.OAK_LEAVES.createBlockData();

        // Twisting vine: green and soil-brown strands with the odd falling leaf
        LivingEntity target = beam(p, 20, 0.2, (center, spiral) -> {
            dust(w, spiral, 1, 0, Math.random() < 0.5 ? EARTH_GREEN : EARTH_BROWN, 1.2f);
            if (Math.random() < 0.25) w.spawnParticle(Particle.HAPPY_VILLAGER, center, 1, 0.05, 0.05, 0.05, 0);
            if (Math.random() < 0.2) w.spawnParticle(Particle.BLOCK, center, 2, 0.1, 0.1, 0.1, 0, leaves);
        });
        if (target == null) return false; // missed: don't use up the cooldown

        Location hc = center(target);
        w.spawnParticle(Particle.BLOCK, hc, 30, 0.4, 0.6, 0.4, 0, leaves);
        w.spawnParticle(Particle.HAPPY_VILLAGER, hc, 15, 0.4, 0.6, 0.4, 0);

        Vector pull = p.getLocation().toVector().subtract(target.getLocation().toVector());
        double dist = pull.length();
        pull.multiply(1.0 / Math.max(dist, 0.001));
        pull.multiply(Math.min(2.2, 0.6 + dist * 0.12)).setY(0.35);
        target.setVelocity(pull);
        w.playSound(p.getLocation(), "entity.fishing_bobber.retrieve", 1.0f, 0.8f);

        // The vine stays attached for a few ticks while they're dragged in
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 8 || !p.isOnline() || !target.isValid()) {
                    cancel();
                    return;
                }
                Location a = p.getLocation().add(0, 1.2, 0);
                Location b = center(target);
                Vector v = b.toVector().subtract(a.toVector());
                double len = v.length();
                if (len > 0.1) {
                    Vector step = v.clone().multiply(0.6 / len);
                    Location cur = a.clone();
                    int n = 0;
                    for (double d = 0; d < len; d += 0.6) {
                        dust(w, cur, 1, 0.03, (n++ % 2 == 0) ? EARTH_GREEN : EARTH_BROWN, 1.2f);
                        cur.add(step);
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return true;
    }

    private boolean quake(Player p) {
        World w = p.getWorld();
        Location ground = p.getLocation();
        Block under = ground.clone().subtract(0, 1, 0).getBlock();
        BlockData data = under.getType().isSolid() ? under.getBlockData() : Material.DIRT.createBlockData();
        BlockData grass = Material.GRASS_BLOCK.createBlockData();

        w.spawnParticle(Particle.BLOCK, ground, 120, 1.5, 0.2, 1.5, 0, data);
        w.playSound(ground, "block.stone.break", 1.5f, 0.6f);
        w.playSound(ground, "entity.generic.explode", 0.6f, 0.5f);

        // Debris thrown up in an expanding ring: ground block, grass, soil dust, stone dust, a touch of green
        shockwave(ground.clone().add(0, 0.2, 0), 4.0, 6, 32, l -> {
            w.spawnParticle(Particle.BLOCK, l, 4, 0.15, 0.4, 0.15, 0, data);
            w.spawnParticle(Particle.BLOCK, l, 2, 0.15, 0.3, 0.15, 0, grass);
            dust(w, l, 2, 0.15, EARTH_BROWN, 1.5f);
            if (Math.random() < 0.4) dust(w, l, 1, 0.1, EARTH_STONE, 1.3f);
            if (Math.random() < 0.3) dust(w, l, 1, 0.1, EARTH_GREEN, 1.2f);
        });

        for (LivingEntity le : sphere(p, 4.0)) {
            le.damage(6.0, p);
            Vector v = le.getVelocity();
            le.setVelocity(new Vector(v.getX(), 0.7, v.getZ()));
            le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
        }
        return true;
    }

    // --------------------------------------------------------------- HELPERS

    private boolean valid(Player caster, LivingEntity le) {
        if (le.equals(caster) || le.isDead() || le instanceof ArmorStand) return false;
        return !(le instanceof Player other && other.getGameMode() == GameMode.SPECTATOR);
    }

    /** Square area: `half` blocks in each horizontal direction (2.5 -> 5x5). */
    private List<LivingEntity> box(Player p, double half) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : p.getNearbyEntities(half, half, half)) {
            if (e instanceof LivingEntity le && valid(p, le)) out.add(le);
        }
        return out;
    }

    /** Round area: entities whose centre is within `r` blocks of yours. */
    private List<LivingEntity> sphere(Player p, double r) {
        Vector center = p.getBoundingBox().getCenter();
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity le : box(p, r)) {
            if (le.getBoundingBox().getCenter().distanceSquared(center) <= r * r) out.add(le);
        }
        return out;
    }

    private Location center(LivingEntity le) {
        return le.getBoundingBox().getCenter().toLocation(le.getWorld());
    }

    /** One coloured dust particle (or a few). */
    private void dust(World w, Location l, int count, double spread, Color c, float size) {
        w.spawnParticle(Particle.DUST, l, count, spread, spread, spread, 0, new Particle.DustOptions(c, size));
    }

    /** Dust that fades from one colour to another over its lifetime. */
    private void fade(World w, Location l, int count, double spread, Color from, Color to, float size) {
        w.spawnParticle(Particle.DUST_COLOR_TRANSITION, l, count, spread, spread, spread, 0,
                new Particle.DustTransition(from, to, size));
    }

    /** A ring that grows from the centre out to maxRadius over `steps` ticks; draw() is called for each point on it. */
    private void shockwave(Location center, double maxRadius, int steps, int points, Consumer<Location> draw) {
        new BukkitRunnable() {
            int step = 1;

            @Override
            public void run() {
                if (step > steps) {
                    cancel();
                    return;
                }
                double r = maxRadius * step / steps;
                for (int i = 0; i < points; i++) {
                    double a = 2 * Math.PI * i / points;
                    draw.accept(center.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r));
                }
                step++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /**
     * Hitscan beam from your eyes. For each step along the beam, painter gets (point on the centre line,
     * point on a spiral of radius spiralRadius around it). Returns the first living entity hit (or null).
     */
    private LivingEntity beam(Player p, double range, double spiralRadius, BiConsumer<Location, Location> painter) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        RayTraceResult r = p.getWorld().rayTrace(eye, dir, range, FluidCollisionMode.NEVER, true, 0.4,
                e -> e instanceof LivingEntity le && valid(p, le));

        double dist = range;
        LivingEntity hit = null;
        if (r != null) {
            dist = r.getHitPosition().distance(eye.toVector());
            if (r.getHitEntity() instanceof LivingEntity le) hit = le;
        }

        Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 0.0001) right = new Vector(1, 0, 0);
        right.normalize();
        Vector up = right.clone().crossProduct(dir).normalize();

        int i = 0;
        for (double d = 1.2; d <= dist; d += 0.4, i++) {
            Location c = eye.clone().add(dir.clone().multiply(d));
            double a = i * 0.9;
            Location s = c.clone()
                    .add(right.clone().multiply(Math.cos(a) * spiralRadius))
                    .add(up.clone().multiply(Math.sin(a) * spiralRadius));
            painter.accept(c, s);
        }
        return hit;
    }
}
