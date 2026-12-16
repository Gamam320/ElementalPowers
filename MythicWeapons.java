package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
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
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The six mythic weapons. They can't be crafted: an operator hands them out with /mythic give <weapon> [player].
 * There is only ONE of each on the whole server (see "uniqueness" below).
 *
 * Using them: SHIFT + right-click (all of them). Each costs energy and has a long cooldown
 * (mythic.cooldown-seconds, default 180s); the Black Star Dagger costs energy only. A weapon is BOOSTED (see
 * mythic.boost in config.yml) when its owner has a matching element.
 *
 *   Zephyr             mace             Wind / Lightning   lightning bolts on every hit (no energy, short internal delay)
 *   Solis              diamond spear    Fire               fiery lunge, 7 hearts, ignores shields (7)
 *   Worldroot          diamond axe      Acid / Earth       sword-speed swings, poison hits, +5 hearts (7)
 *   Tidal Blade        diamond sword    Water / Ice        hits cause drowning. Strength II in water/rain (7)
 *   Black Star Dagger  iron sword       Dark               invisible in inventory, wither hits, throw + teleport (4)
 *   Radiance           netherite sword  Light              pillar of sunlight on a marked target (6). +2.5 hearts when sunny
 *
 * UNIQUENESS: every weapon that is handed out gets a serial number that is also saved in plugins/ElementalPowers/mythics.yml.
 * Any copy whose serial doesn't match is deleted the moment it shows up in a player's inventory (copies, old versions, items
 * from creative). A weapon being carried by two people at once also loses the second copy.
 *
 * LOOK: each weapon has its own item model (elementalpowers:<weapon id>) so ONLY the mythic items use the custom textures.
 */
final class MythicWeapons {

    enum Weapon {
        ZEPHYR("zephyr", "Zephyr", "Zephyr", Material.MACE, NamedTextColor.AQUA, 0.0, Element.WIND, Element.LIGHTNING),
        SOLIS("solis", "Solis", "Solis", Material.DIAMOND_SPEAR, NamedTextColor.RED, 7.0, Element.FIRE),
        WORLDROOT("worldroot", "Worldroot", "Worldroot", Material.DIAMOND_AXE, NamedTextColor.GREEN, 7.0, Element.ACID, Element.EARTH),
        TIDAL_BLADE("tidal_blade", "Tidal Blade", "Tidal", Material.DIAMOND_SWORD, NamedTextColor.BLUE, 7.0, Element.WATER, Element.ICE),
        BLACK_STAR_DAGGER("black_star_dagger", "Black Star Dagger", "Dagger", Material.IRON_SWORD, NamedTextColor.DARK_PURPLE, 4.0, Element.DARK),
        RADIANCE("radiance", "Radiance", "Radiance", Material.NETHERITE_SWORD, NamedTextColor.GOLD, 6.0, Element.LIGHT);

        final String id;
        final String displayName;
        final String shortName;
        final Material base;
        final TextColor color;
        final double defaultCost;
        final List<Element> boostedBy;

        Weapon(String id, String displayName, String shortName, Material base, TextColor color, double defaultCost, Element... boostedBy) {
            this.id = id;
            this.displayName = displayName;
            this.shortName = shortName;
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
    private final NamespacedKey serialKey;
    private final NamespacedKey worldrootSpeedKey;
    private final NamespacedKey radianceSunKey;
    private final NamespacedKey worldrootAbsorbKey;
    private final File registryFile;

    // uniqueness registry (saved in mythics.yml)
    private final Map<Weapon, String> serials = new EnumMap<>(Weapon.class);
    private final Map<Weapon, UUID> holders = new EnumMap<>(Weapon.class);
    private final Map<Weapon, String> holderNames = new EnumMap<>(Weapon.class);

    private final Map<UUID, Long> lastUse = new HashMap<>();
    private final Map<UUID, Long> worldrootUntil = new HashMap<>();
    private final Map<UUID, Double> worldrootExtra = new HashMap<>();
    private final Map<UUID, Long> tidalUntil = new HashMap<>();
    private final Map<UUID, Long> zephyrLast = new HashMap<>();
    /** per Tidal Blade owner: how much drowning damage each target has taken this activation */
    private final Map<UUID, Map<UUID, Double>> drownDealt = new HashMap<>();
    private final Map<UUID, BukkitTask> drownTasks = new HashMap<>();

    MythicWeapons(ElementalPowers plugin) {
        this.plugin = plugin;
        this.abilities = plugin.abilities();
        this.weaponKey = new NamespacedKey(plugin, "mythic_weapon");
        this.serialKey = new NamespacedKey(plugin, "mythic_serial");
        this.worldrootSpeedKey = new NamespacedKey(plugin, "worldroot_speed");
        this.radianceSunKey = new NamespacedKey(plugin, "radiance_sun");
        this.worldrootAbsorbKey = new NamespacedKey(plugin, "worldroot_absorb");
        this.registryFile = new File(plugin.getDataFolder(), "mythics.yml");
        load();
    }

    // ------------------------------------------------------------- REGISTRY

    private void load() {
        if (!registryFile.exists()) return;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(registryFile);
        for (Weapon w : Weapon.values()) {
            String serial = yml.getString("weapons." + w.id + ".serial");
            if (serial == null) continue;
            serials.put(w, serial);
            String holder = yml.getString("weapons." + w.id + ".holder");
            if (holder != null) {
                try {
                    holders.put(w, UUID.fromString(holder));
                } catch (IllegalArgumentException ignored) {
                    // broken entry: ignore the holder
                }
            }
            String name = yml.getString("weapons." + w.id + ".holder-name");
            if (name != null) holderNames.put(w, name);
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Weapon w : Weapon.values()) {
            String serial = serials.get(w);
            if (serial == null) continue;
            yml.set("weapons." + w.id + ".serial", serial);
            if (holders.get(w) != null) yml.set("weapons." + w.id + ".holder", holders.get(w).toString());
            if (holderNames.get(w) != null) yml.set("weapons." + w.id + ".holder-name", holderNames.get(w));
        }
        try {
            plugin.getDataFolder().mkdirs();
            yml.save(registryFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save mythics.yml: " + ex.getMessage());
        }
    }

    /** "not issued yet" or "last seen with <name>" for /mythic list. */
    String statusOf(Weapon w) {
        if (!serials.containsKey(w)) return "not issued yet";
        String name = holderNames.get(w);
        return name != null ? "last seen with " + name : "issued";
    }

    /**
     * Makes the one official copy. Returns null if one already exists and replace is false.
     * With replace = true the old copy is voided (it vanishes the next time it's in someone's inventory).
     */
    ItemStack issue(Weapon w, boolean replace, Player recipient) {
        if (serials.containsKey(w) && !replace) return null;
        String serial = UUID.randomUUID().toString();
        serials.put(w, serial);
        holders.put(w, recipient.getUniqueId());
        holderNames.put(w, recipient.getName());
        save();
        return create(w, serial);
    }

    // ------------------------------------------------------------------ ITEMS

    /** The weapon this item is, or null if it isn't one (or it's a stale / duplicate copy). */
    Weapon weaponOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        Weapon w = Weapon.byId(pdc.get(weaponKey, PersistentDataType.STRING));
        if (w == null) return null;
        String official = serials.get(w);
        if (official == null) return w; // nothing issued yet: accepted, and adopted on the next inventory check
        return official.equals(pdc.get(serialKey, PersistentDataType.STRING)) ? w : null;
    }

    double cost(Weapon w) {
        return plugin.getConfig().getDouble("mythic.costs." + w.id, w.defaultCost);
    }

    /** Seconds before the weapon's ability can be used again (Black Star Dagger: none, energy only). */
    int cooldownSeconds(Weapon w) {
        if (w == Weapon.BLACK_STAR_DAGGER || w == Weapon.ZEPHYR) return 0;
        return Math.max(0, plugin.getConfig().getInt("mythic.cooldown-seconds", 180));
    }

    /** Netherite-equivalent stats: {total damage, attacks per second}. */
    private double[] stats(Weapon w) {
        double dmg = switch (w) {
            case SOLIS -> 5.0;                 // netherite spear jab
            case WORLDROOT -> 10.0;            // netherite axe
            case TIDAL_BLADE -> 8.0;           // netherite sword
            case BLACK_STAR_DAGGER, RADIANCE -> 4.3; // light and fast: about the same damage per second as a netherite sword
            default -> 0.0;
        };
        double speed = switch (w) {
            case SOLIS -> 0.87;
            case WORLDROOT -> 1.0;
            case TIDAL_BLADE -> 1.6;
            case BLACK_STAR_DAGGER, RADIANCE -> 3.0;
            default -> 0.0;
        };
        return new double[]{
                plugin.getConfig().getDouble("mythic.stats." + w.id + ".damage", dmg),
                plugin.getConfig().getDouble("mythic.stats." + w.id + ".speed", speed)};
    }

    private static Component plain(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    ItemStack create(Weapon w, String serial) {
        ItemStack item = new ItemStack(w.base, 1);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(w.displayName, w.color, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));

        List<Component> lore = new ArrayList<>();
        lore.add(plain("MYTHIC  (only one exists)", NamedTextColor.GOLD));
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
        meta.getPersistentDataContainer().set(serialKey, PersistentDataType.STRING, serial);

        // only the mythic items use the custom textures: they point at their own item model in the resource pack
        if (plugin.getConfig().getBoolean("mythic.custom-models", true)) {
            NamespacedKey model = NamespacedKey.fromString("elementalpowers:" + w.id);
            if (model != null) meta.setItemModel(model);
        }

        // Damage and attack speed: netherite-equivalent (the mace keeps its normal stats)
        if (w != Weapon.ZEPHYR) {
            double[] s = stats(w);
            meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(
                    new NamespacedKey(plugin, w.id + "_damage"), s[0] - 1.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
            meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(
                    new NamespacedKey(plugin, w.id + "_speed"), s[1] - 4.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        }
        // Zephyr: Density AND Breach together (normally exclusive) plus Wind Burst I for the wind theme
        if (w == Weapon.ZEPHYR) {
            meta.addEnchant(Enchantment.DENSITY, 3, true);
            meta.addEnchant(Enchantment.BREACH, 2, true);
            meta.addEnchant(Enchantment.WIND_BURST, 1, true);
        }
        // Solis: has the spear's own Lunge too. Mythic weapons ignore the Lunge cooldown.
        if (w == Weapon.SOLIS) {
            int lunge = plugin.getConfig().getInt("mythic.solis-lunge-level", 3);
            if (lunge > 0) meta.addEnchant(Enchantment.LUNGE, lunge, true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private static List<String> loreFor(Weapon w) {
        return switch (w) {
            case ZEPHYR -> List.of("Every hit calls down several lightning bolts", "on whoever you strike.", "Has Density III, Breach II and Wind Burst I.");
            case SOLIS -> List.of("Shift + right-click: get sent flying forward in a", "fiery lunge. 7 hearts, ignores shields.", "Uses 7 energy. Ignores the lunge cooldown.");
            case WORLDROOT -> List.of("Shift + right-click: swing as fast as a sword,", "poison every hit and gain 5 extra hearts.", "Uses 7 energy.");
            case TIDAL_BLADE -> List.of("Shift + right-click: hits cause drowning for a while.", "Strength II in your inventory while in water", "or rain. Every hit chills for a moment.", "Uses 7 energy.");
            case BLACK_STAR_DAGGER -> List.of("Invisible while it's in your inventory.", "Every hit inflicts wither. Fast, light swings.", "Shift + right-click: throw it and teleport", "to where it lands. Uses 4 energy, no cooldown.");
            case RADIANCE -> List.of("Shift + right-click: channel a pillar of", "sunlight down where you aim. Fast, light swings.", "+2.5 hearts while it's sunny.", "Uses 6 energy.");
        };
    }

    // ------------------------------------------------------------------ BOOST

    private double boost(Player p, Weapon w) {
        Element e = plugin.getElement(p); // can be null (no element yet): List.of(...).contains(null) would throw
        return e != null && w.boostedBy.contains(e) ? Math.max(1.0, plugin.getConfig().getDouble("mythic.boost", 1.5)) : 1.0;
    }

    // -------------------------------------------------------------------- USE

    /**
     * Right-click handling: SHIFT + right-click for every weapon. The main-hand weapon beats anything in the off hand.
     * Anything that stops a use tells the player why, so nothing ever "just doesn't work".
     */
    void onUse(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_AIR && ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = ev.getPlayer();
        Weapon w = weaponOf(p.getInventory().getItemInMainHand());
        if (w == null || w == Weapon.ZEPHYR) return;
        if (!p.isSneaking()) return; // every weapon: shift + right-click

        if (ev.getHand() == EquipmentSlot.OFF_HAND) {
            // The weapon's ability has priority: nothing in the off hand (shield, food, blocks, totem...) may act on this click.
            ev.setCancelled(true);
            return;
        }
        if (ev.getHand() != EquipmentSlot.HAND) return;
        if (plugin.isRolling(p) || abilities.isFrozen(p)) return;

        ev.setCancelled(true); // no stripping logs, no vanilla spear charge, etc.
        long now = System.currentTimeMillis();
        if (now - lastUse.getOrDefault(p.getUniqueId(), 0L) < 250L) return;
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

    /** Common check: cooldown and energy. */
    private boolean ready(Player p, Weapon w) {
        return plugin.weaponReady(p, "mythic:" + w.id, w.shortName, cost(w));
    }

    private void used(Player p, Weapon w) {
        plugin.weaponUsed(p, "mythic:" + w.id, cost(w), cooldownSeconds(w));
    }

    // ------------------------------------------------------------------ SOLIS

    private void solis(Player p) {
        if (!ready(p, Weapon.SOLIS)) return;
        used(p, Weapon.SOLIS);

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
        if (!ready(p, Weapon.WORLDROOT)) return;
        used(p, Weapon.WORLDROOT);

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
        Absorption.add(p, worldrootAbsorbKey, extra);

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
        Absorption.remove(p, worldrootAbsorbKey);
        worldrootUntil.remove(id);
    }

    private boolean worldrootActive(Player p) {
        return System.currentTimeMillis() < worldrootUntil.getOrDefault(p.getUniqueId(), 0L);
    }

    // ------------------------------------------------------------ TIDAL BLADE

    private void tidalBlade(Player p) {
        if (!ready(p, Weapon.TIDAL_BLADE)) return;
        used(p, Weapon.TIDAL_BLADE);

        boolean boosted = boost(p, Weapon.TIDAL_BLADE) > 1.0;
        tidalUntil.put(p.getUniqueId(), System.currentTimeMillis() + (boosted ? 14_000L : 10_000L));
        drownDealt.put(p.getUniqueId(), new HashMap<>()); // every target gets a fresh drowning budget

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

    /**
     * Drowning: damage once a second that armor can't help against. A target only drowns ONCE at a time (more hits don't
     * stack it), and over one activation it can take at most mythic.drowning-max-hearts (default 6 hearts) in total,
     * spread over ten seconds (seven if boosted).
     */
    private void startDrowning(Player attacker, LivingEntity target, boolean boosted) {
        UUID tid = target.getUniqueId();
        if (drownTasks.containsKey(tid)) return;
        Map<UUID, Double> budget = drownDealt.computeIfAbsent(attacker.getUniqueId(), k -> new HashMap<>());
        double maxTotal = plugin.getConfig().getDouble("mythic.drowning-max-hearts", 6.0) * 2.0; // half-hearts
        if (budget.getOrDefault(tid, 0.0) >= maxTotal - 1e-6) return; // already took its full share this activation

        int seconds = boosted ? 7 : 10;
        double perSecond = maxTotal / seconds;
        Fx w = new Fx(attacker);
        BukkitTask task = new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                double dealt = budget.getOrDefault(tid, 0.0);
                if (!target.isValid() || t >= seconds || dealt >= maxTotal - 1e-6) {
                    drownTasks.remove(tid);
                    cancel();
                    return;
                }
                Location head = target.getEyeLocation();
                w.spawnParticle(Particle.BUBBLE_POP, head, 12, 0.3, 0.3, 0.3, 0);
                w.spawnParticle(Particle.SPLASH, head, 10, 0.3, 0.3, 0.3, 0.05);
                target.setRemainingAir(0);

                double damage = Math.min(perSecond, maxTotal - dealt);
                DamageSource source = DamageSource.builder(DamageType.DROWN)
                        .withCausingEntity(attacker).withDirectEntity(attacker).build();
                target.setNoDamageTicks(0);
                plugin.markTrueDamage(target.getUniqueId(), false);
                try {
                    target.damage(damage, source);
                } finally {
                    plugin.clearTrueDamage();
                }
                budget.put(tid, dealt + damage);
                t++;
            }
        }.runTaskTimer(plugin, 10L, 20L);
        drownTasks.put(tid, task);
    }

    // ------------------------------------------------------------------ DAGGER

    private void daggerThrow(Player p) {
        if (!ready(p, Weapon.BLACK_STAR_DAGGER)) return;

        double mult = boost(p, Weapon.BLACK_STAR_DAGGER);
        boolean boosted = mult > 1.0;
        double range = plugin.getConfig().getDouble("mythic.dagger-range", 45.0) + (boosted ? 10.0 : 0.0);
        World world = p.getWorld();
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();

        RayTraceResult r = world.rayTrace(eye, dir, range, FluidCollisionMode.NEVER, true, 0.5,
                e -> e instanceof LivingEntity le && abilities.canAffect(p, le));

        LivingEntity target = null;
        double dist;
        Location landing;
        if (r != null) {
            if (r.getHitEntity() instanceof LivingEntity le) target = le;
            dist = r.getHitPosition().distance(eye.toVector());
            landing = target != null
                    ? target.getLocation().subtract(dir.clone().setY(0).normalize().multiply(1.1))
                    : r.getHitPosition().toLocation(world).subtract(dir.clone().multiply(0.6));
        } else {
            // nothing in the way: the dagger flies its full range and lands on the ground below
            Location far = eye.clone().add(dir.clone().multiply(range));
            RayTraceResult down = world.rayTraceBlocks(far, new Vector(0, -1, 0), 16.0, FluidCollisionMode.NEVER, true);
            if (down == null) {
                plugin.say(p, Component.text("The dagger has nowhere to land there.", NamedTextColor.GRAY));
                return; // nothing spent
            }
            dist = range;
            landing = down.getHitPosition().toLocation(world).add(0, 0.05, 0);
        }
        landing.setYaw(p.getLocation().getYaw());
        landing.setPitch(p.getLocation().getPitch());
        used(p, Weapon.BLACK_STAR_DAGGER);

        final LivingEntity hitTarget = target;
        final double flight = dist;
        Fx w = new Fx(p);
        w.playSound(eye, "entity.player.attack.sweep", 1.0f, 0.6f);
        int flightTicks = Math.max(1, (int) Math.ceil(flight / 3.0));

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead()) {
                    cancel();
                    return;
                }
                // the dagger flies 3 blocks per tick, leaving a trail
                for (double d = t * 3.0; d < Math.min(flight, (t + 1) * 3.0); d += 0.5) {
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

                if (hitTarget != null && hitTarget.isValid()) {
                    abilities.weaponHit(p, hitTarget, 6.0 * mult, false);
                    hitTarget.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, boosted ? 140 : 100, boosted ? 1 : 0)); // 5s (7s)
                    w.spawnParticle(Particle.SQUID_INK, hitTarget.getEyeLocation(), 20, 0.3, 0.4, 0.3, 0.03);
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
        if (!ready(p, Weapon.RADIANCE)) return;

        World world = p.getWorld();
        Location eye = p.getEyeLocation();
        RayTraceResult r = world.rayTrace(eye, eye.getDirection(), 30.0, FluidCollisionMode.NEVER, true, 0.5,
                e -> e instanceof LivingEntity le && abilities.canAffect(p, le));
        if (r == null) {
            plugin.say(p, Component.text("Aim at a target or the ground within 30 blocks.", NamedTextColor.GRAY));
            return; // nothing marked: no energy spent
        }
        used(p, Weapon.RADIANCE);

        final LivingEntity marked = (r.getHitEntity() instanceof LivingEntity le) ? le : null;
        final Location fixed = r.getHitPosition().toLocation(world);
        double mult = boost(p, Weapon.RADIANCE);
        double damage = 12.0 * mult; // 6 hearts (9 boosted)
        double radius = mult > 1.0 ? 3.5 : 2.5;
        Fx w = new Fx(p);
        w.playSound(fixed, "block.beacon.activate", 1.2f, 1.6f);
        if (marked != null) marked.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 40, 0, false, false, false)); // the mark

        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead()) {
                    cancel();
                    return;
                }
                Location base = (marked != null && marked.isValid()) ? marked.getLocation() : fixed;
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
        hitBurst(p, w, target);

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

    /** Zephyr: several lightning bolts on whoever you hit (with a short internal delay so it can't be spammed). */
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

    // ---------------------------------------------------------------- PARTICLES
    // Every weapon has its own look: an ambient glow at the hand while it's held, a trail when you swing it,
    // and a burst when it hits something.

    private static Color[] colours(Weapon w) {
        return switch (w) {
            case ZEPHYR -> new Color[]{Abilities.LIGHTNING_YELLOW, Abilities.WIND_CYAN};
            case SOLIS -> new Color[]{Abilities.FIRE_YELLOW, Abilities.FIRE_RED};
            case WORLDROOT -> new Color[]{Abilities.EARTH_GREEN, Abilities.EARTH_LIME};
            case TIDAL_BLADE -> new Color[]{Abilities.WATER_MID, Abilities.ICE_WHITE};
            case BLACK_STAR_DAGGER -> new Color[]{Abilities.DARK_VIOLET, Abilities.DARK_BLACK};
            case RADIANCE -> new Color[]{Abilities.LIGHT_GOLD, Abilities.LIGHT_WHITE};
        };
    }

    /** The weapon's signature particle (sparks, flames, leaves, droplets, ink, light). */
    private static void signature(Fx fx, Weapon w, Location l, int count, double spread) {
        switch (w) {
            case ZEPHYR -> fx.spawnParticle(Particle.ELECTRIC_SPARK, l, count, spread, spread, spread, 0.05);
            case SOLIS -> fx.spawnParticle(Particle.FLAME, l, count, spread, spread, spread, 0.01);
            case WORLDROOT -> fx.spawnParticle(Particle.HAPPY_VILLAGER, l, count, spread, spread, spread, 0);
            case TIDAL_BLADE -> fx.spawnParticle(Math.random() < 0.5 ? Particle.SNOWFLAKE : Particle.SPLASH, l, count, spread, spread, spread, 0.02);
            case BLACK_STAR_DAGGER -> fx.spawnParticle(Particle.SQUID_INK, l, count, spread, spread, spread, 0.01);
            case RADIANCE -> fx.spawnParticle(Particle.END_ROD, l, count, spread, spread, spread, 0.01);
        }
    }

    /** About where the weapon is in the player's hand. */
    private Location handSpot(Player p) {
        Vector dir = p.getEyeLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 1.0E-4) dir = new Vector(0, 0, 1);
        dir.normalize();
        Vector right = new Vector(-dir.getZ(), 0, dir.getX());
        return p.getLocation().add(0, 1.0, 0).add(dir.multiply(0.55)).add(right.multiply(0.35));
    }

    private Fx fxFor(Player p) {
        return new Fx(p, plugin.getConfig().getBoolean("mythic.particles-visible-to-owner", true));
    }

    /** Ambient particles around the weapon in the main hand. Called every 3 ticks. */
    void tickParticles(Player p) {
        if (p.isDead() || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        Weapon w = weaponOf(p.getInventory().getItemInMainHand());
        if (w == null) return;

        // The dagger makes you invisible, so its ambient glow is only shown to you (it would give you away otherwise)
        Fx fx = w == Weapon.BLACK_STAR_DAGGER ? Fx.ownerOnly(p) : fxFor(p);
        Location h = handSpot(p);
        Color[] c = colours(w);
        boolean active = (w == Weapon.WORLDROOT && worldrootActive(p)) || (w == Weapon.TIDAL_BLADE && tidalActive(p));
        int n = active ? 3 : 1;

        fx.dust(h, n, 0.12, c[0], 0.9f);
        fx.dust(h, n, 0.12, c[1], 0.9f);
        if (Math.random() < (active ? 0.9 : 0.5)) signature(fx, w, h, active ? 2 : 1, 0.12);
        if (w == Weapon.SOLIS && Math.random() < 0.1) fx.spawnParticle(Particle.LAVA, h, 1);
        if (w == Weapon.TIDAL_BLADE && Math.random() < 0.25) fx.spawnParticle(Particle.DRIPPING_WATER, h, 1, 0.05, 0, 0.05, 0);
        if (w == Weapon.BLACK_STAR_DAGGER && Math.random() < 0.3) fx.spawnParticle(Particle.PORTAL, h, 2, 0.1, 0.1, 0.1, 0.3);
    }

    /** A trail across every swing of a held weapon. */
    void onSwing(Player p) {
        Weapon w = weaponOf(p.getInventory().getItemInMainHand());
        if (w == null) return;
        Fx fx = fxFor(p);
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 1.0E-4) right = new Vector(1, 0, 0);
        right.normalize();
        Color[] c = colours(w);

        for (int i = 0; i < 9; i++) {
            double t = (i / 8.0) * 2 - 1; // -1 .. 1 across the swing
            Location l = eye.clone().add(dir.clone().multiply(1.4)).add(right.clone().multiply(t * 1.0)).add(0, 0.3 - Math.abs(t) * 0.35, 0);
            fx.dust(l, 1, 0.03, c[i % 2], 1.0f);
            if (i % 2 == 0) signature(fx, w, l, 1, 0.03);
        }
    }

    /** A burst on whatever a mythic weapon hits. */
    private void hitBurst(Player p, Weapon w, LivingEntity target) {
        Fx fx = new Fx(p);
        Location l = target.getBoundingBox().getCenter().toLocation(target.getWorld());
        Color[] c = colours(w);
        fx.dust(l, 8, 0.35, c[0], 1.1f);
        fx.dust(l, 8, 0.35, c[1], 1.1f);
        signature(fx, w, l, 8, 0.3);
    }

    // -------------------------------------------------------------------- TICK

    /**
     * Once a second per player: checks every mythic item in the inventory against the registry (deleting copies), and
     * applies the effects of weapons that just sit in the inventory.
     */
    void tick(Player p) {
        boolean dagger = false;
        boolean tidal = false;
        boolean radiance = false;

        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack it = inv.getItem(i);
            if (it == null || !it.hasItemMeta()) continue;
            PersistentDataContainer pdc = it.getItemMeta().getPersistentDataContainer();
            Weapon w = Weapon.byId(pdc.get(weaponKey, PersistentDataType.STRING));
            if (w == null) continue;

            String serial = pdc.get(serialKey, PersistentDataType.STRING);
            String official = serials.get(w);
            if (official == null) {
                // first one we've seen (a weapon from before the uniqueness system): it becomes the official copy
                if (serial == null) {
                    serial = UUID.randomUUID().toString();
                    ItemMeta meta = it.getItemMeta();
                    meta.getPersistentDataContainer().set(serialKey, PersistentDataType.STRING, serial);
                    it.setItemMeta(meta);
                }
                serials.put(w, serial);
                holders.put(w, p.getUniqueId());
                holderNames.put(w, p.getName());
                save();
            } else if (!official.equals(serial)) {
                inv.setItem(i, null); // an old, copied or illegal copy: gone
                plugin.say(p, Component.text("A duplicate " + w.displayName + " was removed. Only one exists.", NamedTextColor.RED));
                continue;
            } else {
                UUID holder = holders.get(w);
                if (holder != null && !holder.equals(p.getUniqueId())) {
                    Player other = Bukkit.getPlayer(holder);
                    if (other != null && holdsOfficialCopy(other, w, official)) {
                        inv.setItem(i, null); // somebody else is carrying it right now: this one is a duplicate
                        plugin.say(p, Component.text("A duplicate " + w.displayName + " was removed. Only one exists.", NamedTextColor.RED));
                        continue;
                    }
                }
                if (holder == null || !holder.equals(p.getUniqueId())) {
                    holders.put(w, p.getUniqueId());
                    holderNames.put(w, p.getName());
                    save();
                }
            }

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

    private boolean holdsOfficialCopy(Player p, Weapon w, String official) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack it = inv.getItem(i);
            if (it == null || !it.hasItemMeta()) continue;
            PersistentDataContainer pdc = it.getItemMeta().getPersistentDataContainer();
            if (Weapon.byId(pdc.get(weaponKey, PersistentDataType.STRING)) == w
                    && official.equals(pdc.get(serialKey, PersistentDataType.STRING))) return true;
        }
        return false;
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
        drownDealt.remove(id);
        tidalUntil.remove(id);
        zephyrLast.remove(id);
    }
}
