package com.example.elemental;

import org.bukkit.Bukkit;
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
import java.util.HashMap;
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

    /** Default delay before the same ability can be used again. Changeable in config.yml under "cooldowns:". */
    public static final int DEFAULT_COOLDOWN_SECONDS = 5;

    /**
     * cooldownSeconds = the delay before you can use the SAME ability again (min 5s).
     * cost = energy bubbles the ability uses (see the energy section of config.yml).
     */
    public record Ability(String name, int cooldownSeconds, String description, Predicate<Player> action, double cost) {
        Ability(String name, int cooldownSeconds, String description, Predicate<Player> action) {
            this(name, cooldownSeconds, description, action, 0);
        }
    }

    // ------------------------------------------------------------ COLOUR PALETTE
    static final Color FIRE_YELLOW = Color.fromRGB(255, 225, 70);
    static final Color FIRE_ORANGE = Color.fromRGB(255, 120, 0);
    static final Color FIRE_RED    = Color.fromRGB(200, 20, 0);

    static final Color WIND_WHITE  = Color.fromRGB(240, 250, 255);
    static final Color WIND_CYAN   = Color.fromRGB(150, 235, 255);
    static final Color WIND_TEAL   = Color.fromRGB(110, 225, 200);

    static final Color WATER_DEEP  = Color.fromRGB(20, 90, 255);
    static final Color WATER_MID   = Color.fromRGB(40, 175, 255);
    static final Color WATER_FOAM  = Color.fromRGB(195, 240, 255);
    static final Color ICE         = Color.fromRGB(150, 220, 255);

    static final Color EARTH_GREEN = Color.fromRGB(55, 200, 70);
    static final Color EARTH_LIME  = Color.fromRGB(165, 235, 80);
    static final Color EARTH_BROWN = Color.fromRGB(125, 80, 40);
    static final Color EARTH_STONE = Color.fromRGB(145, 145, 135);

    static final Color DARK_VIOLET = Color.fromRGB(140, 40, 200);
    static final Color DARK_PURPLE = Color.fromRGB(80, 0, 130);
    static final Color DARK_BLACK  = Color.fromRGB(25, 0, 40);
    static final Color BLOOD_RED   = Color.fromRGB(170, 10, 50);

    static final Color LIGHT_GOLD  = Color.fromRGB(255, 225, 100);
    static final Color LIGHT_WHITE = Color.fromRGB(255, 250, 225);
    static final Color LIGHT_AMBER = Color.fromRGB(255, 190, 60);

    static final Color ACID_LIME   = Color.fromRGB(166, 255, 0);
    static final Color ACID_GREEN  = Color.fromRGB(60, 190, 0);
    static final Color ACID_YELLOW = Color.fromRGB(200, 220, 40);

    static final Color ICE_WHITE   = Color.fromRGB(235, 250, 255);
    static final Color ICE_BLUE    = Color.fromRGB(140, 215, 255);
    static final Color ICE_DEEP    = Color.fromRGB(80, 160, 230);

    static final Color LIGHTNING_WHITE  = Color.fromRGB(255, 255, 255);
    static final Color LIGHTNING_YELLOW = Color.fromRGB(255, 240, 60);
    static final Color LIGHTNING_BLUE   = Color.fromRGB(90, 180, 255);

    static final Color GOLD_BRIGHT = Color.fromRGB(255, 200, 40);
    static final Color GOLD_PALE   = Color.fromRGB(255, 235, 120);
    static final Color GOLD_DEEP   = Color.fromRGB(200, 140, 10);

    private final ElementalPowers plugin;
    private final Map<Element, List<Ability>> table = new EnumMap<>(Element.class);
    private final NamespacedKey freezeSpeedKey;
    private final NamespacedKey freezeJumpKey;
    private final NamespacedKey gildedKey;
    private final Map<UUID, Long> gildedUntil = new HashMap<>();
    /** Players currently frozen by Freeze (the plugin's event handlers lock them down). */
    private final Set<UUID> frozenPlayers = new HashSet<>();

    Abilities(ElementalPowers plugin) {
        this.plugin = plugin;
        this.freezeSpeedKey = new NamespacedKey(plugin, "freeze_speed");
        this.freezeJumpKey = new NamespacedKey(plugin, "freeze_jump");
        this.gildedKey = new NamespacedKey(plugin, "gilded_barrier");

        table.put(Element.FIRE, List.of(
                new Ability("Explosion", cd("Explosion"), "5x5 blast around you, sets enemies on fire (3.75 hearts)", this::explosion),
                new Ability("Flame Bolt", cd("Flame Bolt"), "Fire a bolt of flame where you look (2.5 hearts + fire)", this::flameBolt)
        ));

        table.put(Element.WIND, List.of(
                new Ability("Dash", cd("Dash"), "Dash up to ~33 blocks where you look. Hold S (or sneak) to stop", this::dash),
                new Ability("Wind Palm", cd("Wind Palm"), "Huge knockback in a 3 block radius (4.5 hearts)", this::windPalm),
                new Ability("Cyclone", cd("Cyclone"), "Lift and pull in everything within 4 blocks (3 hearts)", this::cyclone)
        ));

        table.put(Element.WATER, List.of(
                new Ability("Water Jet", cd("Water Jet"), "Piercing jet of water, 24 block range (3 hearts)", this::waterJet),
                new Ability("Tidal Wave", cd("Tidal Wave"), "Wave that slams everything up to 8 blocks ahead (3 hearts)", this::tidalWave)
        ));

        table.put(Element.EARTH, List.of(
                new Ability("Photosynthesis", cd("Photosynthesis"), "Resistance III + Regeneration III for 4 seconds", this::photosynthesis),
                new Ability("Grapple", cd("Grapple"), "Pull the entity you look at straight to you (no momentum)", this::grapple),
                new Ability("Quake", cd("Quake"), "Ground slam within 4 blocks (3 hearts, brief slow). Disables shields and hits through them", this::quake)
        ));

        table.put(Element.DARK, List.of(
                new Ability("Void", cd("Void"), "Blind + darken everything within 5 blocks for 6s (Light players get weakened instead)", this::voidAbility),
                new Ability("Life Steal", cd("Life Steal"), "For 8s every hit heals you for the damage it deals", this::lifeSteal)
        ));

        table.put(Element.LIGHT, List.of(
                new Ability("Flare", cd("Flare"), "Blind + darken everything within 5 blocks for 6s (Dark players burn instead)", this::flare),
                new Ability("Solar", cd("Solar"), "For 10s your swings shine. Fully charged sprint hits and crits stack bonus damage with no limit; 2.5s without one breaks the chain", this::solar)
        ));

        table.put(Element.ACID, List.of(
                new Ability("Acid Burst", cd("Acid Burst"), "Poison III for 5s to everything within 5 blocks", this::acidBurst),
                new Ability("Poison Cloud", cd("Poison Cloud"), "Acid beam that leaves a Poison III cloud for 7s where it lands", this::poisonCloud)
        ));

        table.put(Element.ICE, List.of(
                new Ability("Freeze", cd("Freeze"), "Freeze everyone in a 3 block radius for 4 seconds", this::freeze),
                new Ability("Ice Shards", cd("Ice Shards"), "Loads 3 shards: every left-click in the next 10s fires one (1.5 hearts + Slowness)", this::iceShards)
        ));

        table.put(Element.LIGHTNING, List.of(
                new Ability("Lightning Strike", cd("Lightning Strike"), "Call lightning down where you look (4 hearts in a 3 block area)", this::lightningStrike),
                new Ability("Chain Lightning", cd("Chain Lightning"), "Zap what you look at; it jumps to up to 3 more nearby targets (2.5 hearts each)", this::chainLightning),
                new Ability("Static Burst", cd("Static Burst"), "Shock everything within 4 blocks (2.5 hearts + Slowness)", this::staticBurst)
        ));

        table.put(Element.GOLD, List.of(
                new Ability("Midas Touch", cd("Midas Touch"), "Beam that gilds its target: 5 hearts + heavy Slowness and Weakness II", this::midasTouch),
                new Ability("Gilded Barrier", cd("Gilded Barrier"), "10 absorption hearts + Resistance III for 8s", this::gildedBarrier),
                new Ability("Golden Nova", cd("Golden Nova"), "Golden shockwave within 6 blocks (6 hearts + big knockback)", this::goldenNova)
        ));

        // Energy cost per ability: the energy bar (10 bubbles) split by how many abilities the element has, rounded up,
        // unless config.yml sets energy.costs.<ability> explicitly.
        double bar = Math.max(1, plugin.getConfig().getInt("energy.max-bubbles", 10));
        for (Element e : Element.values()) {
            List<Ability> base = table.get(e);
            List<Ability> priced = new ArrayList<>();
            for (Ability a : base) {
                double fallback = Math.ceil(bar / base.size());
                if (e == Element.GOLD) fallback = Math.max(1, Math.ceil(fallback * 0.75)); // mythic perk: cheaper
                double cost = plugin.getConfig().getDouble("energy.costs." + a.name().toLowerCase().replace(' ', '_'), fallback);
                priced.add(new Ability(a.name(), a.cooldownSeconds(), a.description(), a.action(), cost));
            }
            table.put(e, List.copyOf(priced));
        }
    }

    /**
     * Cooldown for an ability, from config.yml ("cooldowns.<name with underscores>"), never below
     * "min-cooldown-seconds" (default 15).
     */
    private int cd(String abilityName) {
        int minimum = Math.max(1, plugin.getConfig().getInt("min-cooldown-seconds", DEFAULT_COOLDOWN_SECONDS));
        String key = "cooldowns." + abilityName.toLowerCase().replace(' ', '_');
        return Math.max(minimum, plugin.getConfig().getInt(key, DEFAULT_COOLDOWN_SECONDS));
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

    // ------------------------------------------------------------ BURST + ROLL

    private static Color[] colours(Element e) {
        return switch (e) {
            case FIRE -> new Color[]{FIRE_YELLOW, FIRE_RED};
            case WIND -> new Color[]{WIND_WHITE, WIND_CYAN};
            case WATER -> new Color[]{WATER_MID, WATER_DEEP};
            case EARTH -> new Color[]{EARTH_LIME, EARTH_GREEN};
            case DARK -> new Color[]{DARK_VIOLET, DARK_BLACK};
            case LIGHT -> new Color[]{LIGHT_GOLD, LIGHT_WHITE};
            case ACID -> new Color[]{ACID_LIME, ACID_GREEN};
            case ICE -> new Color[]{ICE_WHITE, ICE_BLUE};
            case LIGHTNING -> new Color[]{LIGHTNING_YELLOW, LIGHTNING_BLUE};
            case GOLD -> new Color[]{GOLD_BRIGHT, GOLD_DEEP};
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
            case DARK -> {
                w.spawnParticle(Particle.PORTAL, c, 25, 0.5, 0.7, 0.5, 0.4);
                w.spawnParticle(Particle.SQUID_INK, c, 8, 0.5, 0.7, 0.5, 0.02);
            }
            case LIGHT -> {
                w.spawnParticle(Particle.END_ROD, c, 18, 0.5, 0.7, 0.5, 0.05);
                w.spawnParticle(Particle.FIREWORK, c, 5, 0.5, 0.7, 0.5, 0.03);
            }
            case ACID -> {
                w.spawnParticle(Particle.ITEM_SLIME, c, 15, 0.5, 0.7, 0.5, 0);
                w.spawnParticle(Particle.SNEEZE, c, 3, 0.5, 0.7, 0.5, 0.01);
            }
            case ICE -> {
                w.spawnParticle(Particle.SNOWFLAKE, c, 25, 0.5, 0.7, 0.5, 0.03);
                w.spawnParticle(Particle.BLOCK, c, 8, 0.5, 0.7, 0.5, 0, Material.BLUE_ICE.createBlockData());
            }
            case LIGHTNING -> w.spawnParticle(Particle.ELECTRIC_SPARK, c, 30, 0.6, 0.8, 0.6, 0.3);
            case GOLD -> {
                w.spawnParticle(Particle.BLOCK, c, 14, 0.5, 0.7, 0.5, 0, Material.GOLD_BLOCK.createBlockData());
                w.spawnParticle(Particle.END_ROD, c, 8, 0.5, 0.7, 0.5, 0.05);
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
    private static final int DASH_MAX_TICKS = 28;     // 28 x 1.2 = ~33 blocks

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
                // hold S (move backward) to brake: the dash ends and you stop dead
                if (ticks > 1 && p.getCurrentInput().isBackward()) {
                    p.setVelocity(new Vector(0, Math.min(p.getVelocity().getY(), 0.0), 0));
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
            hit(p, le, 9.0);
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
            hit(p, le, 6.0);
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

        LivingEntity target = beam(p, 24, 0.3, (center, spiral) -> {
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
            hit(p, target, 6.0);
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
                if (d > 8) {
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

        for (Entity e : p.getNearbyEntities(8, 3, 8)) {
            if (!(e instanceof LivingEntity le) || !valid(p, le)) continue;
            Vector to = le.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            double len = to.length();
            if (len < 0.01 || len > 8) continue;
            if (to.normalize().dot(fwd) < 0.6) continue; // ~53 degree cone
            hit(p, le, 6.0);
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
            hit(p, le, 6.0, true); // true = shatters shields first, then damages straight through
            Vector v = le.getVelocity();
            le.setVelocity(new Vector(v.getX(), 0.7, v.getZ()));
            le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1));
        }
        return true;
    }

    // ------------------------------------------------------------------ DARK

    private boolean voidAbility(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        w.playSound(c, "entity.enderman.teleport", 1.0f, 0.5f);
        w.playSound(c, "entity.warden.heartbeat", 1.5f, 0.7f);

        w.spawnParticle(Particle.PORTAL, c, 150, 2.5, 1.0, 2.5, 0.8);
        w.spawnParticle(Particle.LARGE_SMOKE, c, 40, 2.0, 0.8, 2.0, 0.02);
        shockwave(p.getLocation().add(0, 0.3, 0), 5.0, 6, 40, l -> {
            fade(w, l, 2, 0.1, DARK_VIOLET, DARK_BLACK, 1.6f);
            w.spawnParticle(Particle.SQUID_INK, l, 1, 0.1, 0.2, 0.1, 0.01);
        });

        for (LivingEntity le : sphere(p, 5.0)) {
            le.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 120, 0));
            le.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 120, 0));
            // Light players are immune to blindness/darkness (Clarity), so the void snuffs their light another way
            if (le instanceof Player other && plugin.getElement(other) == Element.LIGHT) {
                le.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 120, 1));
                le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 120, 0));
                w.spawnParticle(Particle.SQUID_INK, center(le), 20, 0.3, 0.5, 0.3, 0.02);
            }
        }
        return true;
    }

    private boolean lifeSteal(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        plugin.modes().startLifeSteal(p);
        w.playSound(c, "entity.wither.ambient", 0.8f, 1.4f);
        shockwave(p.getLocation().add(0, 0.3, 0), 2.5, 4, 20, l -> fade(w, l, 2, 0.08, BLOOD_RED, DARK_BLACK, 1.4f));
        w.spawnParticle(Particle.SQUID_INK, c, 20, 0.5, 0.8, 0.5, 0.03);
        return true;
    }

    /** Called each time a Life Steal hit lands: a ribbon of blood-red energy flows from the victim to you. */
    void lifeStealImpact(Player p, LivingEntity target) {
        Fx w = new Fx(p);
        Location from = center(target);
        Location to = p.getLocation().add(0, 1.2, 0);
        Vector v = to.toVector().subtract(from.toVector());
        double len = v.length();
        if (len > 0.1) {
            Vector step = v.clone().multiply(0.5 / len);
            Location cur = from.clone();
            for (double d = 0; d < len; d += 0.5) {
                fade(w, cur, 1, 0.05, BLOOD_RED, DARK_VIOLET, 1.1f);
                cur.add(step);
            }
        }
        w.spawnParticle(Particle.HEART, p.getLocation().add(0, 2.0, 0), 1, 0.3, 0.1, 0.3, 0);
    }

    // ----------------------------------------------------------------- LIGHT

    private boolean flare(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        w.playSound(c, "entity.firework_rocket.blast", 1.2f, 0.8f);
        w.playSound(c, "block.beacon.activate", 1.0f, 1.6f);

        w.spawnParticle(Particle.END_ROD, c, 120, 2.5, 1.0, 2.5, 0.15);
        w.spawnParticle(Particle.FIREWORK, c, 40, 2.0, 0.8, 2.0, 0.08);
        shockwave(p.getLocation().add(0, 0.3, 0), 5.0, 6, 40, l -> {
            fade(w, l, 2, 0.1, LIGHT_WHITE, LIGHT_GOLD, 1.6f);
            w.spawnParticle(Particle.END_ROD, l, 1, 0.1, 0.3, 0.1, 0.01);
        });

        for (LivingEntity le : sphere(p, 5.0)) {
            le.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 120, 0));
            le.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 120, 0));
            // Dark players are immune to blindness/darkness (Clarity), so the light burns them instead
            if (le instanceof Player other && plugin.getElement(other) == Element.DARK) {
                le.setFireTicks(100);
                le.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 100, 0));
                w.spawnParticle(Particle.FLAME, center(le), 20, 0.3, 0.5, 0.3, 0.03);
            }
        }
        return true;
    }

    private boolean solar(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        plugin.modes().startSolar(p);
        w.playSound(c, "block.beacon.power_select", 1.0f, 1.5f);
        shockwave(p.getLocation().add(0, 0.3, 0), 2.5, 4, 20, l -> fade(w, l, 2, 0.08, LIGHT_WHITE, LIGHT_GOLD, 1.4f));
        w.spawnParticle(Particle.END_ROD, c, 30, 0.6, 0.9, 0.6, 0.1);
        return true;
    }

    /** An arc of light across every swing while Solar is on; it grows as your chain does. */
    void solarSwing(Player p, int stacks) {
        Fx w = new Fx(p);
        Vector dir = p.getEyeLocation().getDirection();
        Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 0.0001) right = new Vector(1, 0, 0);
        right.normalize();
        Location base = p.getEyeLocation().add(dir.clone().multiply(1.4)).add(0, -0.3, 0);

        int points = 5 + Math.min(stacks, 10);
        for (int i = 0; i < points; i++) {
            double t = (i / (double) (points - 1)) * 2 - 1; // -1 .. 1 across the swing
            Location l = base.clone().add(right.clone().multiply(t * 0.9)).add(0, 0.25 - Math.abs(t) * 0.25, 0);
            fade(w, l, 1, 0.03, LIGHT_WHITE, LIGHT_GOLD, 1.0f);
            if (i % 2 == 0) w.spawnParticle(Particle.END_ROD, l, 1, 0.02, 0.02, 0.02, 0.0);
        }
    }

    /** Light bursts out of whatever a Solar hit lands on; bigger with a longer chain. */
    void solarImpact(Player p, LivingEntity target, int stacks) {
        Fx w = new Fx(p);
        Location hc = center(target);
        w.spawnParticle(Particle.END_ROD, hc, 6 + stacks * 2, 0.3, 0.5, 0.3, 0.1);
        w.spawnParticle(Particle.FIREWORK, hc, 2 + stacks, 0.3, 0.5, 0.3, 0.05);
        fade(w, hc, 8 + stacks * 2, 0.4, LIGHT_WHITE, LIGHT_AMBER, 1.3f);
        w.playSound(hc, "block.amethyst_block.chime", 0.6f, Math.min(2.0f, 0.8f + stacks * 0.1f));
    }

    // ------------------------------------------------------------------ ACID

    private boolean acidBurst(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        w.playSound(c, "entity.slime.squish", 1.2f, 0.6f);
        w.playSound(c, "block.brewing_stand.brew", 1.0f, 0.8f);

        w.spawnParticle(Particle.ITEM_SLIME, c, 80, 2.5, 0.8, 2.5, 0);
        w.spawnParticle(Particle.SNEEZE, c, 15, 2.0, 0.6, 2.0, 0.02);
        shockwave(p.getLocation().add(0, 0.3, 0), 5.0, 6, 40, l -> {
            fade(w, l, 2, 0.1, ACID_LIME, ACID_GREEN, 1.5f);
            if (Math.random() < 0.3) w.spawnParticle(Particle.ITEM_SLIME, l, 1, 0.1, 0.2, 0.1, 0);
        });

        for (LivingEntity le : sphere(p, 5.0)) {
            le.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 100, 2)); // Poison III for 5s
        }
        return true;
    }

    private boolean poisonCloud(Player p) {
        Fx w = new Fx(p);
        w.playSound(p.getLocation(), "entity.slime.squish", 1.0f, 1.2f);

        BeamResult r = trace(p, 25, 0.3, (center, spiral) -> {
            dust(w, spiral, 1, 0, Math.random() < 0.5 ? ACID_LIME : ACID_GREEN, 1.3f);
            w.spawnParticle(Particle.ITEM_SLIME, center, 1, 0.05, 0.05, 0.05, 0);
        });
        Location at = r.entity() != null ? r.entity().getLocation() : r.end().clone().add(0, 0.2, 0);
        spawnPoisonCloud(p, at);
        return true;
    }

    /** A lingering cloud: Poison III for as long as you stand in it, for 7 seconds. Skips you and anyone you trust. */
    private void spawnPoisonCloud(Player p, Location center) {
        Fx w = new Fx(p);
        World world = center.getWorld();
        w.playSound(center, "block.brewing_stand.brew", 1.0f, 0.6f);

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (t >= 140) { // 7 seconds
                    cancel();
                    return;
                }
                for (int i = 0; i < 6; i++) {
                    double a = Math.random() * Math.PI * 2;
                    double rr = Math.sqrt(Math.random()) * 3.0;
                    Location l = center.clone().add(Math.cos(a) * rr, Math.random() * 1.6, Math.sin(a) * rr);
                    dust(w, l, 1, 0.05, Math.random() < 0.5 ? ACID_LIME : ACID_GREEN, 1.6f);
                }
                w.spawnParticle(Particle.ITEM_SLIME, center.clone().add(0, 1, 0), 2, 1.5, 0.8, 1.5, 0);
                if (t % 6 == 0) w.spawnParticle(Particle.SNEEZE, center.clone().add(0, 0.8, 0), 3, 1.5, 0.5, 1.5, 0.01);

                if (t % 10 == 0) {
                    for (Entity e : world.getNearbyEntities(center, 3.0, 2.0, 3.0)) {
                        if (e instanceof LivingEntity le && valid(p, le)) {
                            le.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 60, 2)); // Poison III
                        }
                    }
                }
                t += 2;
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    // ------------------------------------------------------------------- ICE

    /**
     * Loads 3 ice shards. For the next 10 seconds every left-click fires one (see Modes.swing).
     * Each hit: 1.5 hearts + Slowness.
     */
    private boolean iceShards(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        plugin.modes().startShards(p);
        w.playSound(c, "block.amethyst_cluster.break", 1.0f, 1.4f);
        shockwave(p.getLocation().add(0, 0.3, 0), 2.0, 4, 20, l -> fade(w, l, 2, 0.08, ICE_WHITE, ICE_BLUE, 1.3f));
        w.spawnParticle(Particle.SNOWFLAKE, c, 25, 0.6, 0.9, 0.6, 0.03);
        return true;
    }

    /** Fires one shard in the direction you're looking (called by Modes on each left-click while loaded). */
    void fireShard(Player p) {
        launchShard(p, p.getEyeLocation().getDirection());
    }

    private void launchShard(Player p, Vector direction) {
        if (!p.isOnline() || p.isDead()) return;
        Fx w = new Fx(p);
        World world = p.getWorld();
        Vector dir = direction.clone().normalize();
        Location pos = p.getEyeLocation().add(dir.clone().multiply(0.8)).add(0, -0.15, 0);
        w.playSound(pos, "entity.snowball.throw", 0.8f, 1.5f);

        new BukkitRunnable() {
            double travelled = 0;

            @Override
            public void run() {
                for (int step = 0; step < 2; step++) { // 2 x 0.75 = 1.5 blocks per tick
                    RayTraceResult r = world.rayTrace(pos, dir, 0.75, FluidCollisionMode.NEVER, true, 0.25,
                            e -> e instanceof LivingEntity le && valid(p, le));
                    if (r != null) {
                        Location at = r.getHitPosition().toLocation(world);
                        if (r.getHitEntity() instanceof LivingEntity target) {
                            shardHit(p, target, at, w);
                        } else {
                            w.spawnParticle(Particle.SNOWFLAKE, at, 10, 0.1, 0.1, 0.1, 0.05);
                            w.playSound(at, "block.glass.break", 0.6f, 1.8f);
                        }
                        cancel();
                        return;
                    }
                    pos.add(dir.clone().multiply(0.75));
                    travelled += 0.75;
                    dust(w, pos, 1, 0.0, ICE_WHITE, 1.2f);
                    w.spawnParticle(Particle.SNOWFLAKE, pos, 1, 0.03, 0.03, 0.03, 0.0);
                    if (Math.random() < 0.4) dust(w, pos, 1, 0.05, ICE_BLUE, 1.0f);
                }
                if (travelled >= 28) cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void shardHit(Player p, LivingEntity target, Location at, Fx w) {
        w.spawnParticle(Particle.SNOWFLAKE, at, 20, 0.25, 0.3, 0.25, 0.05);
        w.spawnParticle(Particle.BLOCK, at, 12, 0.2, 0.3, 0.2, 0, Material.BLUE_ICE.createBlockData());
        w.playSound(at, "block.glass.break", 0.9f, 1.4f);
        hit(p, target, 3.0); // 1.5 hearts
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
    }

    // -------------------------------------------------------------- LIGHTNING

    private boolean lightningStrike(Player p) {
        Fx w = new Fx(p);
        BeamResult r = trace(p, 35, 0.0, (c, s) -> {
            if (Math.random() < 0.3) w.spawnParticle(Particle.ELECTRIC_SPARK, c, 1, 0.08, 0.08, 0.08, 0.0);
        });
        Location at = r.entity() != null ? r.entity().getLocation() : r.end().clone();
        World world = at.getWorld();

        world.strikeLightningEffect(at); // the flash and thunder only: no fire, no vanilla damage
        w.spawnParticle(Particle.ELECTRIC_SPARK, at.clone().add(0, 1, 0), 60, 1.2, 1.0, 1.2, 0.3);
        fade(w, at.clone().add(0, 0.5, 0), 40, 1.2, LIGHTNING_WHITE, LIGHTNING_YELLOW, 1.4f);

        for (Entity e : world.getNearbyEntities(at, 3.0, 3.0, 3.0)) {
            if (e instanceof LivingEntity le && valid(p, le)) {
                hit(p, le, 8.0);
                le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20, 2));
            }
        }
        return true;
    }

    private boolean chainLightning(Player p) {
        Fx w = new Fx(p);
        BeamResult r = trace(p, 25, 0.0, (c, s) -> {
            if (Math.random() < 0.25) w.spawnParticle(Particle.ELECTRIC_SPARK, c, 1, 0.08, 0.08, 0.08, 0.0);
        });
        LivingEntity first = r.entity();
        if (first == null) return false; // nothing to zap

        List<LivingEntity> chain = new ArrayList<>();
        chain.add(first);
        LivingEntity current = first;
        for (int i = 0; i < 3; i++) {
            LivingEntity next = nearestTarget(p, current, 6.0, chain);
            if (next == null) break;
            chain.add(next);
            current = next;
        }

        Location source = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(0.6));
        for (int i = 0; i < chain.size(); i++) {
            LivingEntity target = chain.get(i);
            Location from = (i == 0) ? source.clone() : center(chain.get(i - 1));
            new BukkitRunnable() {
                @Override
                public void run() {
                    if (!target.isValid()) return;
                    Location to = center(target);
                    drawArc(w, from, to);
                    w.spawnParticle(Particle.ELECTRIC_SPARK, to, 20, 0.3, 0.5, 0.3, 0.2);
                    w.playSound(to, "entity.lightning_bolt.impact", 0.7f, 1.8f);
                    hit(p, target, 5.0);
                }
            }.runTaskLater(plugin, i * 3L);
        }
        return true;
    }

    private LivingEntity nearestTarget(Player p, LivingEntity from, double radius, List<LivingEntity> exclude) {
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Entity e : from.getWorld().getNearbyEntities(from.getLocation(), radius, radius, radius)) {
            if (e instanceof LivingEntity le && valid(p, le) && !exclude.contains(le)) {
                double d = le.getLocation().distanceSquared(from.getLocation());
                if (d < bestDistance) {
                    bestDistance = d;
                    best = le;
                }
            }
        }
        return best;
    }

    /** A jagged bolt of sparks between two points. */
    private void drawArc(Fx w, Location a, Location b) {
        Vector v = b.toVector().subtract(a.toVector());
        double len = v.length();
        if (len < 0.1) return;
        Vector step = v.clone().multiply(0.4 / len);
        Location cur = a.clone();
        for (double d = 0; d < len; d += 0.4) {
            Location j = cur.clone().add((Math.random() - 0.5) * 0.35, (Math.random() - 0.5) * 0.35, (Math.random() - 0.5) * 0.35);
            w.spawnParticle(Particle.ELECTRIC_SPARK, j, 1, 0, 0, 0, 0);
            dust(w, j, 1, 0, Math.random() < 0.5 ? LIGHTNING_WHITE : LIGHTNING_YELLOW, 1.0f);
            cur.add(step);
        }
    }

    private boolean staticBurst(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        w.playSound(c, "entity.lightning_bolt.thunder", 0.8f, 1.8f);
        w.spawnParticle(Particle.ELECTRIC_SPARK, c, 120, 2.0, 1.0, 2.0, 0.4);
        shockwave(p.getLocation().add(0, 0.3, 0), 4.0, 5, 32, l -> {
            fade(w, l, 2, 0.1, LIGHTNING_WHITE, LIGHTNING_YELLOW, 1.4f);
            w.spawnParticle(Particle.ELECTRIC_SPARK, l, 2, 0.1, 0.3, 0.1, 0.2);
        });
        for (LivingEntity le : sphere(p, 4.0)) {
            hit(p, le, 5.0);
            le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 1));
        }
        return true;
    }

    // ------------------------------------------------------------------ GOLD

    private boolean midasTouch(Player p) {
        Fx w = new Fx(p);
        BlockData goldBlock = Material.GOLD_BLOCK.createBlockData();
        LivingEntity target = beam(p, 25, 0.25, (center, spiral) -> {
            dust(w, spiral, 1, 0, Math.random() < 0.5 ? GOLD_BRIGHT : GOLD_PALE, 1.3f);
            if (Math.random() < 0.2) w.spawnParticle(Particle.END_ROD, center, 1, 0.05, 0.05, 0.05, 0.0);
        });
        if (target == null) return false; // missed

        Location hc = center(target);
        w.spawnParticle(Particle.BLOCK, hc, 40, 0.4, 0.7, 0.4, 0, goldBlock);
        fade(w, hc, 30, 0.5, GOLD_PALE, GOLD_DEEP, 1.5f);
        w.playSound(hc, "entity.experience_orb.pickup", 1.0f, 0.6f);
        hit(p, target, 10.0);
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 4));
        target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 80, 2));
        return true;
    }

    private boolean gildedBarrier(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        Absorption.add(p, gildedKey, 20.0); // 10 absorption hearts (raises the cap first, then fills it)
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 160, 2));
        UUID id = p.getUniqueId();
        gildedUntil.put(id, System.currentTimeMillis() + 8000L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Long until = gildedUntil.get(id);
            if (until != null && System.currentTimeMillis() >= until - 50L) {
                gildedUntil.remove(id);
                if (p.isOnline()) Absorption.remove(p, gildedKey);
            }
        }, 162L);
        w.playSound(c, "block.beacon.activate", 1.0f, 1.8f);
        shockwave(p.getLocation().add(0, 0.3, 0), 2.5, 4, 20, l -> fade(w, l, 2, 0.08, GOLD_PALE, GOLD_DEEP, 1.4f));
        w.spawnParticle(Particle.BLOCK, c, 30, 0.6, 0.9, 0.6, 0, Material.GOLD_BLOCK.createBlockData());
        return true;
    }

    private boolean goldenNova(Player p) {
        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        w.playSound(c, "block.bell.use", 1.5f, 0.7f);
        w.playSound(c, "entity.generic.explode", 0.6f, 1.6f);
        w.spawnParticle(Particle.BLOCK, c, 100, 2.5, 1.0, 2.5, 0, Material.GOLD_BLOCK.createBlockData());
        w.spawnParticle(Particle.END_ROD, c, 60, 2.5, 1.0, 2.5, 0.2);
        shockwave(p.getLocation().add(0, 0.3, 0), 6.0, 6, 44, l -> {
            fade(w, l, 2, 0.1, GOLD_PALE, GOLD_DEEP, 1.6f);
            if (Math.random() < 0.3) w.spawnParticle(Particle.END_ROD, l, 1, 0.1, 0.3, 0.1, 0.02);
        });
        for (LivingEntity le : sphere(p, 6.0)) {
            Vector push = le.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            if (push.lengthSquared() < 0.0001) push = p.getEyeLocation().getDirection().setY(0);
            push.normalize().multiply(1.8).setY(0.5);
            hit(p, le, 12.0);
            le.setVelocity(push);
        }
        return true;
    }

    // --------------------------------------------------------------- HELPERS

    /**
     * Ability damage. Armor, enchantments (Protection etc.) and the Resistance effect are all ignored, so the same
     * ability always does the same damage whatever the victim wears or is enchanted with: the damage type
     * (sonic boom) skips armor, and the plugin's damage listener zeroes the enchantment and Resistance
     * reductions for this one hit. Creative-mode players are still immune. The victim's hit-immunity timer is
     * cleared first so a recent hit can't swallow the damage.
     */
    private void hit(Player caster, LivingEntity target, double amount) {
        hit(caster, target, amount, false);
    }

    /** breakShield = true also disables a raised shield and lets the damage through it (Quake). */
    private void hit(Player caster, LivingEntity target, double amount, boolean breakShield) {
        // Nothing the plugin does (abilities, mythic weapon effects) can do more than damage-cap-hearts (default 6 hearts)
        double cap = plugin.getConfig().getDouble("damage-cap-hearts", 6.0) * 2.0;
        if (cap > 0) amount = Math.min(amount, cap);
        if (breakShield) disableShield(target);
        DamageSource source = DamageSource.builder(DamageType.SONIC_BOOM)
                .withCausingEntity(caster)
                .withDirectEntity(caster)
                .build();
        target.setNoDamageTicks(0);
        plugin.markTrueDamage(target.getUniqueId(), breakShield);
        try {
            target.damage(amount, source);
        } finally {
            plugin.clearTrueDamage();
        }
    }

    /** Lowers a player's raised shield and puts it on cooldown for 5 seconds. */
    private void disableShield(LivingEntity target) {
        if (target instanceof Player victim && (victim.isBlocking() || victim.getInventory().contains(Material.SHIELD))) {
            if (victim.isBlocking()) victim.clearActiveItem();
            victim.setCooldown(Material.SHIELD, 100);
        }
    }

    /**
     * Who an ability may affect. Trusted players are never valid, so every ability (damage, knockback,
     * fire, freeze, pulls, beams) passes straight through them.
     */
    /** Can an ability or mythic weapon affect this entity? (not you, not trusted players, not spectators...) */
    boolean canAffect(Player caster, LivingEntity le) {
        return valid(caster, le);
    }

    /** Damage for mythic weapons: the same armor/enchantment-ignoring damage as abilities. */
    void weaponHit(Player caster, LivingEntity target, double amount, boolean breakShield) {
        hit(caster, target, amount, breakShield);
    }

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

    /** What a beam hit: the living entity (or null) and the point where the beam ended. */
    private record BeamResult(LivingEntity entity, Location end) {}

    /**
     * Hitscan beam from your eyes. For each step along the beam, painter gets (point on the centre line,
     * point on a spiral of radius spiralRadius around it). Returns the first living entity hit (or null).
     */
    private LivingEntity beam(Player p, double range, double spiralRadius, BiConsumer<Location, Location> painter) {
        return trace(p, range, spiralRadius, painter).entity();
    }

    /** Same as beam(), but also tells you where the beam ended (on an entity, a block, or at full range). */
    private BeamResult trace(Player p, double range, double spiralRadius, BiConsumer<Location, Location> painter) {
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
        Location end = eye.clone().add(dir.clone().multiply(Math.max(0.5, dist - 0.3)));
        return new BeamResult(hit, end);
    }
}
