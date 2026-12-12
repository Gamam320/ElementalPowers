package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The six mythic weapons. They can't be crafted: an operator hands them out with /mythic give <weapon> [player].
 *
 * Each one is a normal item of a certain type (so the resource pack that retextures that item type shows the right
 * model) carrying a tag that this class looks for. Using them spends energy (bubbles) like an ability.
 * A weapon is BOOSTED (stronger numbers, see mythic.boost in config.yml) when its owner has a matching element.
 *
 *   Zephyr             mace             Wind / Lightning   lightning bolts on every hit (no energy)
 *   Solis              diamond spear    Fire               right-click: fiery lunge, 7 hearts, ignores shields (7)
 *   Worldroot          diamond axe      Acid / Earth       right-click: sword-speed swings, poison hits, +5 hearts (7)
 *   Tidal Blade        diamond sword    Water / Ice        right-click: hits cause drowning. Strength II in water/rain
 *   Black Star Dagger  iron sword       Dark               invisibility in inventory, wither hits, shift+right-click: throw + teleport (4)
 *   Radiance           netherite sword  Light              right-click: pillar of sunlight on a marked target (6). +2.5 hearts when sunny
 */
final class MythicWeapons {

    enum Weapon {
        ZEPHYR("zephyr", "Zephyr", Material.MACE, NamedTextColor.AQUA, 0.0, Element.WIND, Element.LIGHTNING),
        SOLIS("solis", "Solis", Material.DIAMOND_SPEAR, NamedTextColor.RED, 7.0, Element.FIRE),
        WORLDROOT("worldroot", "Worldroot", Material.DIAMOND_AXE, NamedTextColor.GREEN, 7.0, Element.ACID, Element.EARTH),
        TIDAL_BLADE("tidal_blade", "Tidal Blade", Material.DIAMOND_SWORD, NamedTextColor.BLUE, 7.0, Element.WATER, Element.ICE),
        BLACK_STAR_DAGGER("black_star_dagger", "Black Star Dagger", Material.IRON_SWORD, NamedTextColor.DARK_PURPLE, 4.0, Element.DARK),
        RADIANCE("radiance", "Radiance", Material.NETHERITE_SWORD, NamedTextColor.GOLD, 6.0, Element.LIGHT);

        final String id;
        final String displayName;
        final Material base;
        final TextColor color;
        final double defaultCost;
        final List<Element> boostedBy;

        Weapon(String id, String displayName, Material base, TextColor color, double defaultCost, Element... boostedBy) {
            this.id = id;
            this.displayName = displayName;
            this.base = base;
            this.color = color;
            this.defaultCost = defaultCost;
            this.boostedBy = List.of(boostedBy);
        }

        static Weapon byId(String s) {
            if (s == null) return null;
            for (Weapon w : values()) {
                if (w.id.equalsIgnoreCase(s) || w.displayName.equalsIgnoreCase(s)) return w;
            }
            return null;
        }
    }

    private final ElementalPowers plugin;
    private final Abilities abilities;
    private final NamespacedKey weaponKey;
    private final NamespacedKey worldrootSpeedKey;
    private final NamespacedKey radianceSunKey;

    private final Map<UUID, Long> lastUse = new HashMap<>();
    private final Map<UUID, Long> worldrootUntil = new HashMap<>();
    private final Map<UUID, Double> worldrootExtra = new HashMap<>();
    private final Map<UUID, Long> tidalUntil = new HashMap<>();
    private final Map<UUID, Long> zephyrLast = new HashMap<>();

    MythicWeapons(ElementalPowers plugin) {
        this.plugin = plugin;
        this.abilities = plugin.abilities();
        this.weaponKey = new NamespacedKey(plugin, "mythic_weapon");
        this.worldrootSpeedKey = new NamespacedKey(plugin, "worldroot_speed");
        this.radianceSunKey = new NamespacedKey(plugin, "radiance_sun");
    }

    // ------------------------------------------------------------------ ITEMS

    Weapon weaponOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(weaponKey, PersistentDataType.STRING);
        return Weapon.byId(id);
    }

    double cost(Weapon w) {
        return plugin.getConfig().getDouble("mythic.costs." + w.id, w.defaultCost);
    }

    private static Component plain(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    ItemStack create(Weapon w, int amount) {
        ItemStack item = new ItemStack(w.base, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(w.displayName, w.color, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));

        List<Component> lore = new ArrayList<>();
        lore.add(plain("MYTHIC", NamedTextColor.GOLD));
        lore.add(Component.text(" "));
        for (String line : loreFor(w)) lore.add(plain(line, NamedTextColor.GRAY));
        lore.add(Component.text(" "));
        StringBuilder boost = new StringBuilder();
        for (Element e : w.boostedBy) {
            if (boost.length() > 0) boost.append(" / ");
            boost.append(e.displayName());
        }
        lore.add(plain("Boosted if wielded by: " + boost, NamedTextColor.DARK_GRAY));
        meta.lore(lore);

        meta.setUnbreakable(true);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(weaponKey, PersistentDataType.STRING, w.id);

        // Dagger-class weapons: lower damage, much faster swings than a normal sword (same numbers for both)
        if (w == Weapon.BLACK_STAR_DAGGER || w == Weapon.RADIANCE) {
            double damage = plugin.getConfig().getDouble("mythic.dagger-damage", 4.0);
            double speed = plugin.getConfig().getDouble("mythic.dagger-attack-speed", 3.0);
            meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(
                    new NamespacedKey(plugin, w.id + "_damage"), damage - 1.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
            meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(
                    new NamespacedKey(plugin, w.id + "_speed"), speed - 4.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        }
        // Zephyr: Density AND Breach together (normally exclusive) plus Wind Burst for the wind theme
        if (w == Weapon.ZEPHYR) {
            meta.addEnchant(Enchantment.DENSITY, 5, true);
            meta.addEnchant(Enchantment.BREACH, 4, true);
            meta.addEnchant(Enchantment.WIND_BURST, 3, true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private static List<String> loreFor(Weapon w) {
        return switch (w) {
            case ZEPHYR -> List.of("Every hit calls down several lightning bolts", "on whoever you strike.", "Has Density, Breach and Wind Burst.");
            case SOLIS -> List.of("Right-click: get sent flying forward in a", "fiery lunge. 7 hearts, ignores shields.", "Uses 7 energy.");
            case WORLDROOT -> List.of("Right-click: swing as fast as a sword,", "poison every hit and gain 5 extra hearts.", "Uses 7 energy.");
            case TIDAL_BLADE -> List.of("Right-click: hits cause drowning for a while.", "Strength II in your inventory while in water", "or rain. Every hit chills for a moment.", "Uses 7 energy.");
            case BLACK_STAR_DAGGER -> List.of("Invisible while it's in your inventory.", "Every hit inflicts wither. Fast, light swings.", "Shift + right-click: throw it and teleport", "to where it lands. Uses 4 energy.");
            case RADIANCE -> List.of("Right-click a target: channel a pillar of", "sunlight down on it. Fast, light swings.", "+2.5 hearts while it's sunny.", "Uses 6 energy.");
        };
    }

    // ------------------------------------------------------------------ BOOST

    private double boost(Player p, Weapon w) {
        return w.boostedBy.contains(plugin.getElement(p)) ? Math.max(1.0, plugin.getConfig().getDouble("mythic.boost", 1.5)) : 1.0;
    }

    // -------------------------------------------------------------------- USE

    /** Right-click handling for all weapons. */
    void onUse(PlayerInteractEvent ev) {
        if (ev.getHand() != EquipmentSlot.HAND) return;
        if (ev.getAction() != Action.RIGHT_CLICK_AIR && ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = ev.getPlayer();
        Weapon w = weaponOf(ev.getItem());
        if (w == null || w == Weapon.ZEPHYR) return;
        if (plugin.isRolling(p) || abilities.isFrozen(p)) return;
        if (w == Weapon.BLACK_STAR_DAGGER && !p.isSneaking()) return; // only shift + right-click throws it

        ev.setCancelled(true); // no stripping logs, no vanilla spear charge, etc.
        long now = System.currentTimeMillis();
        if (now - lastUse.getOrDefault(p.getUniqueId(), 0L) < 400L) return;
        lastUse.put(p.getUniqueId(), now);

        switch (w) {
            case SOLIS -> solis(p);
            case WORLDROOT -> worldroot(p);
            case TIDAL_BLADE -> tidalBlade(p);
            case BLACK_STAR_DAGGER -> daggerThrow(p);
            case RADIANCE -> radiance(p);
            default -> { }
        }
    }

    // ------------------------------------------------------------------ SOLIS

    private void solis(Player p) {
        String key = "mythic:solis";
        double cost = cost(Weapon.SOLIS);
        if (!plugin.weaponReady(p, key, cost)) return;
        plugin.weaponUsed(p, key, cost);

        double mult = boost(p, Weapon.SOLIS);
        boolean boosted = mult > 1.0;
        Vector dir = p.getEyeLocation().getDirection().normalize();
        int ticks = boosted ? 10 : 8;
        double damage = 14.0 * mult; // 7 hearts
        Fx w = new Fx(p);
        w.playSound(p.getLocation(), "entity.blaze.shoot", 1.2f, 0.7f);
        w.playSound(p.getLocation(), "item.firecharge.use", 1.0f, 0.8f);
        List<LivingEntity> already = new ArrayList<>();

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || t >= ticks) {
                    if (p.isOnline()) p.setVelocity(p.getVelocity().multiply(0.3));
                    cancel();
                    return;
                }
                p.setVelocity(dir.clone().multiply(1.6));
                p.setFallDistance(0);

                Location c = p.getLocation().add(0, 1, 0);
                w.fade(c, 8, 0.4, Abilities.FIRE_YELLOW, Abilities.FIRE_RED, 1.4f);
                w.spawnParticle(Particle.FLAME, c, 6, 0.3, 0.4, 0.3, 0.02);

                for (Entity e : p.getNearbyEntities(1.8, 1.8, 1.8)) {
                    if (e instanceof LivingEntity le && abilities.canAffect(p, le) && !already.contains(le)) {
                        already.add(le);
                        abilities.weaponHit(p, le, damage, true); // ignores shields
                        le.setFireTicks(boosted ? 120 : 60);
                        Location hc = le.getBoundingBox().getCenter().toLocation(le.getWorld());
                        w.spawnParticle(Particle.FLAME, hc, 30, 0.4, 0.6, 0.4, 0.08);
                        w.spawnParticle(Particle.LAVA, hc, 6, 0.3, 0.4, 0.3, 0);
                        w.playSound(hc, "entity.generic.explode", 0.7f, 1.4f);
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // -------------------------------------------------------------- WORLDROOT

    private void worldroot(Player p) {
        String key = "mythic:worldroot";
        double cost = cost(Weapon.WORLDROOT);
        if (!plugin.weaponReady(p, key, cost)) return;
        plugin.weaponUsed(p, key, cost);

        UUID id = p.getUniqueId();
        double mult = boost(p, Weapon.WORLDROOT);
        boolean boosted = mult > 1.0;
        long ms = boosted ? 14_000L : 10_000L;
        endWorldroot(p); // restart cleanly if it was already running

        worldrootUntil.put(id, System.currentTimeMillis() + ms);
        AttributeInstance speed = p.getAttribute(Attribute.ATTACK_SPEED);
        if (speed != null) {
            // an axe swings at 1.0; +0.6 matches a sword (1.6)
            speed.addTransientModifier(new AttributeModifier(worldrootSpeedKey, boosted ? 0.9 : 0.6,
                    AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
        }
        double extra = boosted ? 14.0 : 10.0; // 5 hearts (7 boosted)
        worldrootExtra.put(id, extra);
        p.setAbsorptionAmount(p.getAbsorptionAmount() + extra);

        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        w.playSound(c, "block.grass.break", 1.2f, 0.6f);
        w.playSound(c, "entity.experience_orb.pickup", 1.0f, 0.7f);
        w.spawnParticle(Particle.HAPPY_VILLAGER, c, 40, 0.6, 0.9, 0.6, 0);
        w.spawnParticle(Particle.BLOCK, c, 40, 0.6, 0.9, 0.6, 0, Material.OAK_LEAVES.createBlockData());

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Long until = worldrootUntil.get(id);
            if (until != null && System.currentTimeMillis() >= until - 50L) endWorldroot(p);
        }, ms / 50L + 2L);
    }

    private void endWorldroot(Player p) {
        UUID id = p.getUniqueId();
        AttributeInstance speed = p.getAttribute(Attribute.ATTACK_SPEED);
        if (speed != null) speed.removeModifier(worldrootSpeedKey);
        Double extra = worldrootExtra.remove(id);
        if (extra != null) p.setAbsorptionAmount(Math.max(0.0, p.getAbsorptionAmount() - extra));
        worldrootUntil.remove(id);
    }

    private boolean worldrootActive(Player p) {
        return System.currentTimeMillis() < worldrootUntil.getOrDefault(p.getUniqueId(), 0L);
    }

    // ------------------------------------------------------------ TIDAL BLADE

    private void tidalBlade(Player p) {
        String key = "mythic:tidal_blade";
        double cost = cost(Weapon.TIDAL_BLADE);
        if (!plugin.weaponReady(p, key, cost)) return;
        plugin.weaponUsed(p, key, cost);

        boolean boosted = boost(p, Weapon.TIDAL_BLADE) > 1.0;
        tidalUntil.put(p.getUniqueId(), System.currentTimeMillis() + (boosted ? 14_000L : 10_000L));

        Fx w = new Fx(p);
        Location c = p.getLocation().add(0, 1, 0);
        w.playSound(c, "entity.generic.splash", 1.2f, 0.7f);
        w.playSound(c, "block.bubble_column.upwards_ambient", 1.0f, 1.0f);
        w.spawnParticle(Particle.SPLASH, c, 60, 0.7, 0.9, 0.7, 0.1);
        w.spawnParticle(Particle.BUBBLE_POP, c, 30, 0.7, 0.9, 0.7, 0);
    }

    private boolean tidalActive(Player p) {
        return System.currentTimeMillis() < tidalUntil.getOrDefault(p.getUniqueId(), 0L);
    }

    /** Drowning: bubbles-gone damage once a second that nothing can armor against. */
    private void startDrowning(Player attacker, LivingEntity target, boolean boosted) {
        int seconds = boosted ? 7 : 5;
        double damage = boosted ? 3.0 : 2.0;
        Fx w = new Fx(attacker);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!target.isValid() || t >= seconds) {
                    cancel();
                    return;
                }
                Location head = target.getEyeLocation();
                w.spawnParticle(Particle.BUBBLE_POP, head, 12, 0.3, 0.3, 0.3, 0);
                w.spawnParticle(Particle.SPLASH, head, 10, 0.3, 0.3, 0.3, 0.05);
                target.setRemainingAir(0);
                DamageSource source = DamageSource.builder(DamageType.DROWN)
                        .withCausingEntity(attacker).withDirectEntity(attacker).build();
                target.setNoDamageTicks(0);
                plugin.markTrueDamage(target.getUniqueId(), false);
                try {
                    target.damage(damage, source);
                } finally {
                    plugin.clearTrueDamage();
                }
                t++;
            }
        }.runTaskTimer(plugin, 10L, 20L);
    }

    // ------------------------------------------------------------------ DAGGER

    private void daggerThrow(Player p) {
        String key = "mythic:black_star_dagger";
        double cost = cost(Weapon.BLACK_STAR_DAGGER);
        if (!plugin.weaponReady(p, key, cost)) return;

        double mult = boost(p, Weapon.BLACK_STAR_DAGGER);
        boolean boosted = mult > 1.0;
        double range = boosted ? 40.0 : 30.0;
        World world = p.getWorld();
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();

        RayTraceResult r = world.rayTrace(eye, dir, range, FluidCollisionMode.NEVER, true, 0.5,
                e -> e instanceof LivingEntity le && abilities.canAffect(p, le));
        if (r == null) {
            plugin.say(p, Component.text("The dagger needs something to land on.", NamedTextColor.GRAY));
            return; // nothing hit: no energy spent
        }
        plugin.weaponUsed(p, key, cost);

        LivingEntity target = (r.getHitEntity() instanceof LivingEntity le) ? le : null;
        double dist = r.getHitPosition().distance(eye.toVector());
        Location landing = target != null
                ? target.getLocation().subtract(dir.clone().setY(0).normalize().multiply(1.1))
                : r.getHitPosition().toLocation(world).subtract(dir.clone().multiply(0.6));
        landing.setYaw(p.getLocation().getYaw());
        landing.setPitch(p.getLocation().getPitch());

        Fx w = new Fx(p);
        w.playSound(eye, "entity.player.attack.sweep", 1.0f, 0.6f);
        int flightTicks = Math.max(1, (int) Math.ceil(dist / 3.0));

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead()) {
                    cancel();
                    return;
                }
                // the dagger flies 3 blocks per tick, leaving a trail
                for (double d = t * 3.0; d < Math.min(dist, (t + 1) * 3.0); d += 0.5) {
                    Location l = eye.clone().add(dir.clone().multiply(d));
                    w.fade(l, 1, 0.03, Abilities.DARK_VIOLET, Abilities.DARK_BLACK, 1.2f);
                    w.spawnParticle(Particle.SQUID_INK, l, 1, 0.02, 0.02, 0.02, 0.0);
                }
                t++;
                if (t < flightTicks) return;
                cancel();

                Location dest = safeSpot(landing, dir);
                if (dest == null) {
                    plugin.say(p, Component.text("No room to land there.", NamedTextColor.GRAY));
                    return;
                }
                Location from = p.getLocation().add(0, 1, 0);
                w.spawnParticle(Particle.PORTAL, from, 40, 0.4, 0.8, 0.4, 0.6);
                p.teleport(dest);
                p.setFallDistance(0);
                p.setVelocity(new Vector(0, 0, 0));
                Location to = dest.clone().add(0, 1, 0);
                w.spawnParticle(Particle.PORTAL, to, 40, 0.4, 0.8, 0.4, 0.6);
                w.spawnParticle(Particle.SQUID_INK, to, 15, 0.4, 0.8, 0.4, 0.03);
                w.playSound(to, "entity.enderman.teleport", 1.0f, 1.2f);

                if (target != null && target.isValid()) {
                    abilities.weaponHit(p, target, 6.0 * mult, false);
                    target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, boosted ? 140 : 100, boosted ? 1 : 0)); // 5s (7s)
                    w.spawnParticle(Particle.SQUID_INK, target.getEyeLocation(), 20, 0.3, 0.4, 0.3, 0.03);
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** Steps back from a wanted spot until there's room for a player (feet and head free), or null. */
    private Location safeSpot(Location want, Vector dir) {
        Location l = want.clone();
        for (int i = 0; i < 8; i++) {
            if (l.getBlock().isPassable() && l.clone().add(0, 1, 0).getBlock().isPassable()) return l;
            l.subtract(dir.clone().multiply(0.5));
        }
        return null;
    }

    // ---------------------------------------------------------------- RADIANCE

    private void radiance(Player p) {
        String key = "mythic:radiance";
        double cost = cost(Weapon.RADIANCE);
        if (!plugin.weaponReady(p, key, cost)) return;

        World world = p.getWorld();
        Location eye = p.getEyeLocation();
        RayTraceResult r = world.rayTrace(eye, eye.getDirection(), 30.0, FluidCollisionMode.NEVER, true, 0.5,
                e -> e instanceof LivingEntity le && abilities.canAffect(p, le));
        if (r == null || !(r.getHitEntity() instanceof LivingEntity target)) {
            plugin.say(p, Component.text("Aim at a target to mark it.", NamedTextColor.GRAY));
            return; // nothing marked: no energy spent
        }
        plugin.weaponUsed(p, key, cost);

        double mult = boost(p, Weapon.RADIANCE);
        double damage = 12.0 * mult; // 6 hearts (9 boosted)
        double radius = mult > 1.0 ? 3.5 : 2.5;
        Fx w = new Fx(p);
        w.playSound(target.getLocation(), "block.beacon.activate", 1.2f, 1.6f);
        target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 40, 0, false, false, false)); // the mark

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || !target.isValid()) {
                    cancel();
                    return;
                }
                Location base = target.getLocation();
                if (t < 30) {
                    // channeling: a ring of light closes in on the mark
                    double ring = radius * (1.0 - t / 30.0) + 0.4;
                    for (int i = 0; i < 12; i++) {
                        double a = i * Math.PI / 6 + t * 0.2;
                        w.fade(base.clone().add(Math.cos(a) * ring, 0.15, Math.sin(a) * ring), 1, 0, Abilities.LIGHT_WHITE, Abilities.LIGHT_GOLD, 1.2f);
                    }
                    if (t % 5 == 0) w.spawnParticle(Particle.END_ROD, base.clone().add(0, 2.5, 0), 4, 0.3, 0.6, 0.3, 0.02);
                } else if (t == 30) {
                    // the strike
                    w.playSound(base, "entity.lightning_bolt.thunder", 0.8f, 1.8f);
                    w.playSound(base, "block.beacon.power_select", 1.2f, 1.4f);
                    for (Entity e : world.getNearbyEntities(base, radius, radius + 2, radius)) {
                        if (e instanceof LivingEntity le && abilities.canAffect(p, le)) {
                            abilities.weaponHit(p, le, damage, false);
                            le.setFireTicks(60);
                            le.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0));
                        }
                    }
                }
                if (t >= 30) {
                    // the pillar of sunlight, held for a few ticks
                    for (double y = 0; y < 24; y += 0.5) {
                        Location l = base.clone().add(0, y, 0);
                        w.fade(l, 2, radius * 0.35, Abilities.LIGHT_WHITE, Abilities.LIGHT_GOLD, 1.5f);
                        if (y % 2 == 0) w.spawnParticle(Particle.END_ROD, l, 1, radius * 0.3, 0.1, radius * 0.3, 0.0);
                    }
                }
                t++;
                if (t > 36) cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // -------------------------------------------------------------------- HITS

    /** Melee hits: Zephyr bolts, Worldroot poison, Tidal frost/drowning, Dagger wither. */
    void onHit(EntityDamageByEntityEvent ev) {
        if (!(ev.getDamager() instanceof Player p) || !(ev.getEntity() instanceof LivingEntity target)) return;
        EntityDamageEvent.DamageCause cause = ev.getCause();
        if (cause != EntityDamageEvent.DamageCause.ENTITY_ATTACK && cause != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) return;

        Weapon w = weaponOf(p.getInventory().getItemInMainHand());
        if (w == null || !abilities.canAffect(p, target)) return;
        double mult = boost(p, w);
        boolean boosted = mult > 1.0;

        switch (w) {
            case ZEPHYR -> zephyrBolts(p, target, boosted);
            case WORLDROOT -> {
                if (worldrootActive(p)) {
                    target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, boosted ? 140 : 100, boosted ? 2 : 1)); // II (III boosted)
                    new Fx(p).spawnParticle(Particle.ITEM_SLIME, target.getEyeLocation(), 10, 0.3, 0.4, 0.3, 0);
                }
            }
            case TIDAL_BLADE -> {
                // small ice passive: every hit chills the target
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, boosted ? 60 : 40, 0));
                target.setFreezeTicks(Math.max(target.getFreezeTicks(), 100));
                new Fx(p).spawnParticle(Particle.SNOWFLAKE, target.getEyeLocation(), 12, 0.3, 0.4, 0.3, 0.02);
                if (tidalActive(p)) startDrowning(p, target, boosted);
            }
            case BLACK_STAR_DAGGER -> {
                target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, boosted ? 80 : 60, boosted ? 1 : 0));
                new Fx(p).spawnParticle(Particle.SQUID_INK, target.getEyeLocation(), 8, 0.3, 0.4, 0.3, 0.02);
            }
            default -> { }
        }
    }

    /** Zephyr: several lightning bolts on whoever you hit (with a short internal cooldown so it can't be spammed). */
    private void zephyrBolts(Player p, LivingEntity target, boolean boosted) {
        long now = System.currentTimeMillis();
        long gap = plugin.getConfig().getLong("mythic.zephyr-delay-ms", 1500L);
        if (now - zephyrLast.getOrDefault(p.getUniqueId(), 0L) < gap) return;
        zephyrLast.put(p.getUniqueId(), now);

        int bolts = boosted ? 5 : 3;
        double damage = boosted ? 6.0 : 4.0; // per bolt
        Fx w = new Fx(p);
        for (int i = 0; i < bolts; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!target.isValid()) return;
                Location l = target.getLocation().add((Math.random() - 0.5) * 1.6, 0, (Math.random() - 0.5) * 1.6);
                l.getWorld().strikeLightningEffect(l); // flash + thunder only
                w.spawnParticle(Particle.ELECTRIC_SPARK, l.clone().add(0, 1, 0), 25, 0.4, 0.8, 0.4, 0.3);
                abilities.weaponHit(p, target, damage, false);
            }, i * 4L);
        }
    }

    // -------------------------------------------------------------------- TICK

    /** Once a second per player: the effects of weapons that just sit in the inventory. */
    void tick(Player p) {
        boolean dagger = false;
        boolean tidal = false;
        boolean radiance = false;
        for (ItemStack it : p.getInventory().getContents()) {
            Weapon w = weaponOf(it);
            if (w == null) continue;
            if (w == Weapon.BLACK_STAR_DAGGER) dagger = true;
            else if (w == Weapon.TIDAL_BLADE) tidal = true;
            else if (w == Weapon.RADIANCE) radiance = true;
        }

        if (dagger) { // invisible while it's in your inventory
            p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 60, 0, false, false, false));
        }
        if (tidal && (p.isInWater() || rainingOn(p))) { // Strength II (III if Water/Ice)
            int level = boost(p, Weapon.TIDAL_BLADE) > 1.0 ? 2 : 1;
            p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 60, level, false, false, true));
        }
        updateRadiance(p, radiance && sunnyAt(p));
    }

    private boolean rainingOn(Player p) {
        World w = p.getWorld();
        return w.hasStorm() && p.getLocation().getBlock().getLightFromSky() >= 12;
    }

    private boolean sunnyAt(Player p) {
        World w = p.getWorld();
        return w.getEnvironment() == World.Environment.NORMAL && w.isDayTime() && !w.hasStorm()
                && p.getLocation().getBlock().getLightFromSky() >= 14;
    }

    /** +2.5 hearts of max health while it's sunny and you carry Radiance (+3.75 if you're Light). */
    private void updateRadiance(Player p, boolean on) {
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp == null) return;
        boolean has = hp.getModifier(radianceSunKey) != null;
        if (on && !has) {
            double bonus = boost(p, Weapon.RADIANCE) > 1.0 ? 7.5 : 5.0;
            hp.addTransientModifier(new AttributeModifier(radianceSunKey, bonus, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
            p.setHealth(Math.min(hp.getValue(), p.getHealth() + bonus));
        } else if (!on && has) {
            hp.removeModifier(radianceSunKey);
        }
    }

    /** Clean up when a player leaves. */
    void forget(Player p) {
        UUID id = p.getUniqueId();
        endWorldroot(p);
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp != null) hp.removeModifier(radianceSunKey);
        lastUse.remove(id);
        tidalUntil.remove(id);
        zephyrLast.remove(id);
    }
}
