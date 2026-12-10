package com.example.elemental;

import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * All ability implementations live here. Each ability is a Predicate<Player> that returns
 * true if it was actually used (so a missed grapple doesn't burn the cooldown).
 *
 * Damage is in half-hearts: 2.0 = 1 heart. Ability damage ignores armor, enchantments and Resistance (see hit()).
 *
 * Particles: everything an ability or aura spawns is sent to nearby players EXCEPT its owner,
 * so you never see your own particles but everyone else does (see Fx).
 */
public final class Abilities {

    /** Every ability uses this cooldown. */
    public static final int COOLDOWN_SECONDS = 15;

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
    private final NamespacedKey freezeSpeedKey;
    private final NamespacedKey freezeJumpKey;
    /** Players currently frozen by Freeze (the plugin's event handlers lock them down). */
    private final Set<UUID> frozenPlayers = new HashSet<>();

    Abilities(ElementalPowers plugin) {
        this.plugin = plugin;
        this.freezeSpeedKey = new NamespacedKey(plugin, "freeze_speed");
        this.freezeJumpKey = new NamespacedKey(plugin, "freeze_jump");

        int cd = COOLDOWN_SECONDS;

        table.put(Element.FIRE, List.of(
                new Ability("Explosion", cd, "5x5 blast around you, sets enemies on fire (3.75 hearts)", this::explosion),
                new Ability("Flame Bolt", cd, "Fire a bolt of flame where you look (2.5 hearts + fire)", this::flameBolt)
        ));

        table.put(Element.WIND, List.of(
                new Ability("Dash", cd, "Dash where you look and keep going until you hit something or sneak", this::dash),
                new Ability("Wind Palm", cd, "Huge knockback in a 3 block radius (3.5 hearts)", this::windPalm),
                new Ability("Cyclone", cd, "Lift and pull in everything within 4 blocks (2 hearts)", this::cyclone)
        ));

        table.put(Element.WATER, List.of(
                new Ability("Freeze", cd, "Freeze everyone in a 3 block radius for 4 seconds", this::freeze),
                new Ability("Water Jet", cd, "Piercing jet of water where you look (2.5 hearts)", this::waterJet),
                new Ability("Tidal Wave", cd, "Wave that slams everything in front of you (2.5 hearts)", this::tidalWave)
        ));

        table.put(Element.EARTH, List.of(
                new Ability("Photosynthesis", cd, "Resistance III + Regeneration III for 4 seconds", this::photosynthesis),
                new Ability("Grapple", cd, "Pull the entity you look at straight to you (no momentum)", this::grapple),
                new Ability("Quake", cd, "Ground slam within 4 blocks (3 hearts, brief slow)", this::quake)
        ));
    }

    public boolean isFrozen(Player p) {
        return !frozenPlayers.isEmpty() && frozenPlayers.contains(p.getUniqueId());
    }

    public boolean anyFrozen() {
        return !frozenPlayers.isEmpty();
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
     * Hidden while the player is invisible (potion, vanish plugin), dead or in spectator.
     * The owner never sees their own aura; everyone else does.
     */
    public void aura(Player p, Element e) {
        if (p.isDead() || p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR
                || p.hasPotionEffect(PotionEffectType.INVISIBILITY)) return;

        Fx w = new Fx(p);
        int t = p.getTicksLived();
        Location base = p.getLocation();
        Location body = base.clone().add(0, 1, 0);

        Location[] orbit = new Location[3];
        for (int k = 0; k < 3; k++) {
            double a = t * 0.2 + k * (Math.PI * 2 / 3);
            double y = 1.0 + 0.6 * Math.sin(t * 0.1 + k * 2.1);
            orbit[k] = base.clone().add(Math.cos(a) * 0.85, y, Math.sin(a) * 0.85);
        }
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

    private static Color[] colours(Element e) {
        return switch (e) {
            case FIRE -> new Color[]{FIRE_YELLOW, FIRE_RED};
            case WIND -> new Color[]{WIND_WHITE, WIND_CYAN};
            case WATER -> new Color[]{WATER_MID, WATER_DEEP};
            case EARTH -> new Color[]{EARTH_LIME, EARTH_GREEN};
        };
    }

    /** Celebratory effect in the element's colours when an element lands. You see it too. */
    public void burst(Player p, Element e) {
        Fx w = new Fx(p, true);
        Color[] cols = colours(e);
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

    /** One frame of the element roll: a puff of the element currently showing. The roller sees it too. */
    public void rollEffect(Player p, Element e) {
        Fx w = new Fx(p, true);
        Color[] cols = colours(e);
        Location c = p.getLocation().add(0, 1, 0);

        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            Location l = p.getLocation().add(Math.cos(a) * 1.3, 0.2 + (i % 4) * 0.5, Math.sin(a) * 1.3);
            fade(w, l, 1, 0.05, cols[0], cols[1], 1.4f);
        }
        switch (e) {
            case FIRE -> {
                w.spawnParticle(Particle.FLAME, c, 25, 0.5, 0.7, 0.5, 0.05);
                w.spawnParticle(Particle.LAVA, c, 3, 0.4, 0.5, 0.4, 0);
            }
            case WIND -> {
                w.spawnParticle(Particle.CLOUD, c, 15, 0.5, 0.7, 0.5, 0.05);
                w.spawnParticle(Particle.END_ROD, c, 10, 0.5, 0.7, 0.5, 0.05);
            }
            case WATER -> {
                w.spawnParticle(Particle.SPLASH, c, 25, 0.5, 0.7, 0.5, 0.1);
                w.spawnParticle(Particle.BUBBLE_POP, c, 10, 0.5, 0.7, 0.5, 0);
            }
            case EARTH -> {
                w.spawnParticle(Particle.HAPPY_VILLAGER, c, 12, 0.5, 0.7, 0.5, 0);
                w.spawnParticle(Particle.BLOCK, c, 12, 0.5, 0.7, 0.5, 0, Material.OAK_LEAVES.createBlockData());
            }
        }
    }

    // ------------------------------------------------------------------ FIRE

    private boolean explosion(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);

        w.spawnParticle(Particle.EXPLOSION_EMITTER, c, 1);
        fade(w, c, 120, 1.8, FIRE_YELLOW, FIRE_RED, 1.8f);
        w.spawnParticle(Particle.FLAME, c, 140, 2.0, 0.7, 2.0, 0.1);
        w.spawnParticle(Particle.LAVA, c, 30, 1.5, 0.5, 1.5, 0);
        w.spawnParticle(Particle.LARGE_SMOKE, c, 30, 2.0, 0.6, 2.0, 0.03);
        shockwave(p.getLocation().add(0, 0.3, 0), 3.0, 5, 28, l -> {
            fade(w, l, 2, 0.1, FIRE_YELLOW, FIRE_ORANGE, 1.6f);
            w.spawnParticle(Particle.FLAME, l, 2, 0.1, 0.25, 0.1, 0.02);
        });
        w.playSound(c, "entity.generic.explode", 1.0f, 1.0f);
        w.playSound(c, "item.firecharge.use", 1.0f, 0.8f);

        // 5x5 square area = 2.5 blocks each way. No blocks are harmed.
        for (LivingEntity le : box(p, 2.5)) {
            le.setFireTicks(100);
            hit(p, le, 7.5);
        }
        return true;
    }

    private boolean flameBolt(Player p) {
        Fx w = new Fx(p);
        w.playSound(p.getLocation(), "entity.blaze.shoot", 1.0f, 1.0f);

        LivingEntity target = beam(p, 25, 0.35, (center, spiral) -> {
            fade(w, spiral, 1, 0, FIRE_YELLOW, FIRE_RED, 1.3f);
            w.spawnParticle(Particle.FLAME, center, 1, 0.04, 0.04, 0.04, 0.005);
            if (Math.random() < 0.15) w.spawnParticle(Particle.LAVA, center, 1);
        });

        if (target != null) {
            Location hc = center(target);
            w.spawnParticle(Particle.FLAME, hc, 40, 0.3, 0.4, 0.3, 0.08);
            fade(w, hc, 30, 0.4, FIRE_YELLOW, FIRE_RED, 1.5f);
            w.spawnParticle(Particle.LAVA, hc, 6, 0.3, 0.3, 0.3, 0);
            target.setFireTicks(100);
            hit(p, target, 5.0);
        }
        return true;
    }

    // ------------------------------------------------------------------ WIND

    private static final double DASH_SPEED = 1.2;     // blocks per tick (24 blocks/second)
    private static final int DASH_MAX_TICKS = 40;     // safety cap: 2 seconds (~48 blocks)

    /**
     * Dash keeps going in the direction you were looking until you hit something, sneak,
     * or the safety cap runs out. It never zeroes your velocity, so you keep your momentum.
     */
    private boolean dash(Player p) {
        Fx w = new Fx(p);
        Vector dir = p.getEyeLocation().getDirection().normalize();
        w.playSound(p.getLocation(), "entity.wind_charge.wind_burst", 1.0f, 1.2f);
        w.spawnParticle(Particle.POOF, p.getLocation().add(0, 1, 0), 25, 0.4, 0.5, 0.4, 0.08);

        new BukkitRunnable() {
            int ticks = 0;
            Location last = p.getLocation();

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || ticks >= DASH_MAX_TICKS) {
                    cancel();
                    return;
                }
                // let go of the dash by sneaking (after a short grace period)
                if (ticks > 3 && p.isSneaking()) {
                    cancel();
                    return;
                }
                // stop pushing if we ran into something (barely moved last tick)
                Location now = p.getLocation();
                if (ticks > 2 && now.getWorld().equals(last.getWorld()) && now.distance(last) < DASH_SPEED * 0.35) {
                    cancel();
                    return;
                }
                last = now;

                p.setVelocity(dir.clone().multiply(DASH_SPEED));
                p.setFallDistance(0);

                Location l = now.clone().add(0, 1, 0);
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
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        w.spawnParticle(Particle.POOF, c, 40, 1.2, 0.5, 1.2, 0.08);
        w.spawnParticle(Particle.END_ROD, c, 40, 1.5, 0.6, 1.5, 0.12);
        w.playSound(c, "entity.wind_charge.wind_burst", 1.0f, 0.8f);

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
            hit(p, le, 7.0);
            le.setVelocity(push);
        }
        return true;
    }

    private boolean cyclone(Player p) {
        Fx w = new Fx(p);
        Location base = p.getLocation().clone();
        w.playSound(base, "entity.wind_charge.wind_burst", 1.0f, 0.6f);

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 20) {
                    cancel();
                    return;
                }
                for (int j = 0; j < 3; j++) {
                    double h = (t * 0.3 + j * 1.4) % 4.2;
                    double rad = 0.6 + h * 0.7;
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
            hit(p, le, 4.0);
            le.setVelocity(pull);
        }
        return true;
    }

    // ----------------------------------------------------------------- WATER

    private boolean freeze(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        BlockData iceData = Material.BLUE_ICE.createBlockData();

        w.spawnParticle(Particle.SNOWFLAKE, c, 120, 2.0, 0.8, 2.0, 0.05);
        shockwave(p.getLocation().add(0, 0.3, 0), 3.0, 5, 24, l -> {
            fade(w, l, 2, 0.08, Color.WHITE, ICE, 1.4f);
            w.spawnParticle(Particle.SNOWFLAKE, l, 2, 0.1, 0.2, 0.1, 0.01);
        });
        w.playSound(c, "block.glass.break", 1.0f, 1.5f);

        List<LivingEntity> targets = sphere(p, 3.0);
        List<Mob> mobsPutToSleep = new ArrayList<>();
        for (LivingEntity le : targets) {
            // Movement speed AND jump strength set to zero for 4s. (Done with attribute modifiers, not potion
            // effects: a huge Jump Boost level used to launch frozen players to the height limit.)
            lockMovement(le, Attribute.MOVEMENT_SPEED, freezeSpeedKey);
            lockMovement(le, Attribute.JUMP_STRENGTH, freezeJumpKey);
            le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 7, false, false, false));
            if (le instanceof Mob mob && mob.isAware()) {
                mob.setAware(false);
                mobsPutToSleep.add(mob);
            }
            if (le instanceof Player victim) {
                // Locked down by the plugin's event handlers: no camera turning, no velocity (lunge, riptide,
                // wind charges, fireworks), no elytra, no pearls/chorus, no placing blocks (webs), no item use.
                frozenPlayers.add(victim.getUniqueId());
                victim.setGliding(false);
                victim.setSprinting(false);
                victim.leaveVehicle();
            }
            w.spawnParticle(Particle.BLOCK, le.getLocation().add(0, 0.5, 0), 25, 0.4, 0.5, 0.4, 0, iceData);
        }

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 80) {
                    for (LivingEntity le : targets) {
                        unlockMovement(le, Attribute.MOVEMENT_SPEED, freezeSpeedKey);
                        unlockMovement(le, Attribute.JUMP_STRENGTH, freezeJumpKey);
                        if (le instanceof Player victim) frozenPlayers.remove(victim.getUniqueId());
                        if (le.isValid()) {
                            Location hc = center(le);
                            w.spawnParticle(Particle.BLOCK, hc, 40, 0.4, 0.6, 0.4, 0, iceData);
                            w.spawnParticle(Particle.SNOWFLAKE, hc, 20, 0.4, 0.6, 0.4, 0.05);
                            w.playSound(hc, "block.glass.break", 0.8f, 1.2f);
                        }
                    }
                    for (Mob mob : mobsPutToSleep) {
                        if (mob.isValid()) mob.setAware(true);
                    }
                    cancel();
                    return;
                }
                for (LivingEntity le : targets) {
                    if (le.isValid()) {
                        le.setFreezeTicks(120); // stays under 140 so no freeze damage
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

    private void lockMovement(LivingEntity le, Attribute attribute, NamespacedKey key) {
        AttributeInstance inst = le.getAttribute(attribute);
        if (inst == null) return;
        inst.removeModifier(key); // in case they're already frozen
        // -100% = value of zero. Transient: never saved, so it can't get stuck on a player after a restart.
        inst.addTransientModifier(new AttributeModifier(key, -1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
    }

    private void unlockMovement(LivingEntity le, Attribute attribute, NamespacedKey key) {
        AttributeInstance inst = le.getAttribute(attribute);
        if (inst != null) inst.removeModifier(key);
    }

    private boolean waterJet(Player p) {
        Fx w = new Fx(p);
        w.playSound(p.getLocation(), "entity.generic.splash", 1.0f, 1.2f);
        Vector dir = p.getEyeLocation().getDirection();

        LivingEntity target = beam(p, 20, 0.3, (center, spiral) -> {
            dust(w, spiral, 1, 0, Math.random() < 0.5 ? WATER_DEEP : WATER_MID, 1.3f);
            w.spawnParticle(Particle.SPLASH, center, 2, 0.08, 0.08, 0.08, 0.05);
            if (Math.random() < 0.2) w.spawnParticle(Particle.BUBBLE_POP, center, 1, 0.1, 0.1, 0.1, 0);
        });

        if (target != null) {
            Location hc = center(target);
            w.spawnParticle(Particle.SPLASH, hc, 50, 0.4, 0.5, 0.4, 0.1);
            dust(w, hc, 30, 0.5, WATER_FOAM, 1.3f);
            w.spawnParticle(Particle.BUBBLE_POP, hc, 15, 0.4, 0.5, 0.4, 0);
            target.setFireTicks(0);
            hit(p, target, 5.0);
            target.setVelocity(dir.clone().multiply(0.8).setY(0.25));
        }
        return true;
    }

    private boolean tidalWave(Player p) {
        Fx w = new Fx(p);
        double yaw = Math.toRadians(p.getLocation().getYaw());
        Vector fwd = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector side = new Vector(fwd.getZ(), 0, -fwd.getX());
        Location origin = p.getLocation().clone();
        w.playSound(origin, "entity.generic.splash", 1.0f, 0.6f);

        new BukkitRunnable() {
            int d = 1;

            @Override
            public void run() {
                if (d > 7) {
                    cancel();
                    return;
                }
                for (double s = -2.5; s <= 2.5; s += 0.5) {
                    double hgt = 0.5 + 0.9 * (1 - Math.abs(s) / 3.0);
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
            hit(p, le, 5.0);
            le.setVelocity(fwd.clone().multiply(1.6).setY(0.4));
            w.spawnParticle(Particle.SPLASH, center(le), 30, 0.4, 0.5, 0.4, 0.1);
        }
        return true;
    }

    // ----------------------------------------------------------------- EARTH

    private boolean photosynthesis(Player p) {
        Fx w = new Fx(p);
        BlockData leaves = Material.OAK_LEAVES.createBlockData();

        // 80 ticks = 4s. Amplifier 2 = level III. Drop to 1 for Resistance II if it's too strong.
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 80, 2));
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 80, 2));
        w.playSound(p.getLocation(), "entity.experience_orb.pickup", 1.0f, 0.8f);

        shockwave(p.getLocation().add(0, 0.2, 0), 2.0, 4, 20, l -> {
            fade(w, l, 2, 0.08, EARTH_LIME, EARTH_GREEN, 1.3f);
            w.spawnParticle(Particle.HAPPY_VILLAGER, l, 1, 0.1, 0.1, 0.1, 0);
        });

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

    /**
     * Pulls the target at a steady speed toward you and then stops it DEAD when it arrives:
     * velocity is set every tick (never added), and zeroed at the end, so no momentum is left over.
     */
    private boolean grapple(Player p) {
        Fx w = new Fx(p);
        BlockData leaves = Material.OAK_LEAVES.createBlockData();

        LivingEntity target = beam(p, 20, 0.2, (center, spiral) -> {
            dust(w, spiral, 1, 0, Math.random() < 0.5 ? EARTH_GREEN : EARTH_BROWN, 1.2f);
            if (Math.random() < 0.25) w.spawnParticle(Particle.HAPPY_VILLAGER, center, 1, 0.05, 0.05, 0.05, 0);
            if (Math.random() < 0.2) w.spawnParticle(Particle.BLOCK, center, 2, 0.1, 0.1, 0.1, 0, leaves);
        });
        if (target == null) return false; // missed: don't use up the cooldown

        Location hc = center(target);
        w.spawnParticle(Particle.BLOCK, hc, 30, 0.4, 0.6, 0.4, 0, leaves);
        w.spawnParticle(Particle.HAPPY_VILLAGER, hc, 15, 0.4, 0.6, 0.4, 0);
        w.playSound(p.getLocation(), "entity.fishing_bobber.retrieve", 1.0f, 0.8f);

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || !target.isValid() || t >= 20) {
                    stopDead(target);
                    cancel();
                    return;
                }
                Vector to = p.getLocation().toVector().subtract(target.getLocation().toVector()).setY(0);
                double dist = to.length();
                if (dist <= 1.8) { // arrived
                    stopDead(target);
                    cancel();
                    return;
                }
                to.multiply(1.0 / dist);
                double speed = Math.max(0.15, Math.min(1.3, dist - 1.8)); // never overshoots
                double vy = Math.min(target.getVelocity().getY(), 0.0);  // no lift, gravity still works
                target.setVelocity(new Vector(to.getX() * speed, vy, to.getZ() * speed));

                // vine tether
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
        }.runTaskTimer(plugin, 0L, 1L);
        return true;
    }

    /** Remove all sideways movement so nothing carries on after the pull. */
    private void stopDead(LivingEntity le) {
        if (le == null || !le.isValid()) return;
        le.setVelocity(new Vector(0, Math.min(le.getVelocity().getY(), 0.0), 0));
    }

    private boolean quake(Player p) {
        Fx w = new Fx(p);
        Location ground = p.getLocation();
        Block under = ground.clone().subtract(0, 1, 0).getBlock();
        BlockData data = under.getType().isSolid() ? under.getBlockData() : Material.DIRT.createBlockData();
        BlockData grass = Material.GRASS_BLOCK.createBlockData();

        w.spawnParticle(Particle.BLOCK, ground, 120, 1.5, 0.2, 1.5, 0, data);
        w.playSound(ground, "block.stone.break", 1.5f, 0.6f);
        w.playSound(ground, "entity.generic.explode", 0.6f, 0.5f);

        shockwave(ground.clone().add(0, 0.2, 0), 4.0, 6, 32, l -> {
            w.spawnParticle(Particle.BLOCK, l, 4, 0.15, 0.4, 0.15, 0, data);
            w.spawnParticle(Particle.BLOCK, l, 2, 0.15, 0.3, 0.15, 0, grass);
            dust(w, l, 2, 0.15, EARTH_BROWN, 1.5f);
            if (Math.random() < 0.4) dust(w, l, 1, 0.1, EARTH_STONE, 1.3f);
            if (Math.random() < 0.3) dust(w, l, 1, 0.1, EARTH_GREEN, 1.2f);
        });

        for (LivingEntity le : sphere(p, 4.0)) {
            hit(p, le, 6.0);
            Vector v = le.getVelocity();
            le.setVelocity(new Vector(v.getX(), 0.7, v.getZ()));
            le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
        }
        return true;
    }

    // --------------------------------------------------------------- HELPERS

    /**
     * Ability damage. Uses the sonic-boom damage type (the Warden's attack), which bypasses armor,
     * enchantments (Protection etc.) and the Resistance effect, so the same ability always does the same
     * damage whatever the victim is wearing or enchanted with. Creative-mode players are still immune.
     * The victim's hit-immunity timer is cleared first so a recent hit can't swallow the damage.
     */
    private void hit(Player caster, LivingEntity target, double amount) {
        DamageSource source = DamageSource.builder(DamageType.SONIC_BOOM)
                .withCausingEntity(caster)
                .withDirectEntity(caster)
                .build();
        target.setNoDamageTicks(0);
        target.damage(amount, source);
    }

    /**
     * Who an ability may affect. Trusted players are never valid, so every ability (damage, knockback,
     * fire, freeze, pulls, beams) passes straight through them.
     */
    private boolean valid(Player caster, LivingEntity le) {
        if (le.equals(caster) || le.isDead() || le instanceof ArmorStand) return false;
        if (le instanceof Player other) {
            if (other.getGameMode() == GameMode.SPECTATOR) return false;
            if (plugin.isTrusted(caster, other)) return false;
        }
        return true;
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
    private void dust(Fx w, Location l, int count, double spread, Color c, float size) {
        w.spawnParticle(Particle.DUST, l, count, spread, spread, spread, 0, new Particle.DustOptions(c, size));
    }

    /** Dust that fades from one colour to another over its lifetime. */
    private void fade(Fx w, Location l, int count, double spread, Color from, Color to, float size) {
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

    // ------------------------------------------------------------ PARTICLE SENDER

    /**
     * Sends particles to everyone near the location EXCEPT the owner, so you don't see your own effects
     * in first person but other players still do. Also forwards sounds.
     */
    private static final class Fx {
        private static final double RANGE = 32.0;
        private final Player owner;
        private final World world;
        private final boolean showToOwner;

        Fx(Player owner) {
            this(owner, false);
        }

        /** showToOwner = true is only used for the element roll, which you're meant to see. */
        Fx(Player owner, boolean showToOwner) {
            this.owner = owner;
            this.world = owner.getWorld();
            this.showToOwner = showToOwner;
        }

        void spawnParticle(Particle type, Location loc, int count) {
            spawnParticle(type, loc, count, 0, 0, 0, 0);
        }

        void spawnParticle(Particle type, Location loc, int count, double dx, double dy, double dz) {
            spawnParticle(type, loc, count, dx, dy, dz, 0);
        }

        void spawnParticle(Particle type, Location loc, int count, double dx, double dy, double dz, double extra) {
            for (Player viewer : world.getNearbyPlayers(loc, RANGE)) {
                if (showToOwner || !viewer.equals(owner)) viewer.spawnParticle(type, loc, count, dx, dy, dz, extra);
            }
        }

        <T> void spawnParticle(Particle type, Location loc, int count, double dx, double dy, double dz, double extra, T data) {
            for (Player viewer : world.getNearbyPlayers(loc, RANGE)) {
                if (showToOwner || !viewer.equals(owner)) viewer.spawnParticle(type, loc, count, dx, dy, dz, extra, data);
            }
        }

        void playSound(Location loc, String sound, float volume, float pitch) {
            world.playSound(loc, sound, volume, pitch);
        }
    }
}
