package com.example.elemental;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Timed "modes" that change how your normal sword/fist hits behave:
 *   Dark  - Life Steal: every hit heals you for the damage it deals.
 *   Light - Solar:      every swing sparkles, and a chain of hits/crits stacks bonus damage.
 */
final class Modes {

    static final long LIFE_STEAL_MS = 8_000L;
    static final long SOLAR_MS = 10_000L;
    /** A solar chain breaks if you go this long without hitting. */
    static final long SOLAR_CHAIN_MS = 2_500L;
    static final int SOLAR_MAX_STACKS = 13;
    /** Bonus damage per stack above the first (0.5 = quarter of a heart). */
    static final double SOLAR_DAMAGE_PER_STACK = 0.5;

    /** Ice Shards: how many shards you get, and how long you have to fire them. */
    static final int SHARD_COUNT = 3;
    static final long SHARDS_MS = 10_000L;
    /** Minimum gap between shots so one click can't fire two. */
    static final long SHARD_DEBOUNCE_MS = 150L;

    private final ElementalPowers plugin;
    private final Map<UUID, Integer> shardCharges = new HashMap<>();
    private final Map<UUID, Long> shardsUntil = new HashMap<>();
    private final Map<UUID, Long> lastShard = new HashMap<>();
    private final Map<UUID, Long> lifeStealUntil = new HashMap<>();
    private final Map<UUID, Long> solarUntil = new HashMap<>();
    private final Map<UUID, Integer> solarStacks = new HashMap<>();
    private final Map<UUID, Long> solarLastHit = new HashMap<>();

    Modes(ElementalPowers plugin) {
        this.plugin = plugin;
    }

    void startLifeSteal(Player p) {
        lifeStealUntil.put(p.getUniqueId(), System.currentTimeMillis() + LIFE_STEAL_MS);
        plugin.halos().pulse(p, LIFE_STEAL_MS);
    }

    void startSolar(Player p) {
        UUID id = p.getUniqueId();
        solarUntil.put(id, System.currentTimeMillis() + SOLAR_MS);
        solarStacks.put(id, 0);
        solarLastHit.remove(id);
        plugin.halos().pulse(p, SOLAR_MS);
    }

    /** Ice: loads 3 shards; each left-click fires one. */
    void startShards(Player p) {
        UUID id = p.getUniqueId();
        shardCharges.put(id, SHARD_COUNT);
        shardsUntil.put(id, System.currentTimeMillis() + SHARDS_MS);
        plugin.halos().pulse(p, SHARDS_MS);
    }

    /** Shards you can still fire (0 if none or they've expired). */
    int shardsLeft(Player p) {
        UUID id = p.getUniqueId();
        if (System.currentTimeMillis() > shardsUntil.getOrDefault(id, 0L)) {
            shardCharges.remove(id);
            return 0;
        }
        return shardCharges.getOrDefault(id, 0);
    }

    boolean lifeStealActive(Player p) {
        return System.currentTimeMillis() < lifeStealUntil.getOrDefault(p.getUniqueId(), 0L);
    }

    boolean solarActive(Player p) {
        return System.currentTimeMillis() < solarUntil.getOrDefault(p.getUniqueId(), 0L);
    }

    /** Short text for the cooldown display while a timed ability is running (null if it isn't). */
    String activeLabel(Player p, String abilityName) {
        return switch (abilityName) {
            case "Ice Shards" -> {
                int left = shardsLeft(p);
                yield left > 0 ? "x" + left : null;
            }
            case "Life Steal" -> lifeStealActive(p) ? "ON" : null;
            case "Solar" -> solarActive(p) ? "ON" : null;
            default -> null;
        };
    }

    /** Current chain length (0 if the chain has gone cold). */
    int solarStacksNow(Player p) {
        UUID id = p.getUniqueId();
        long since = System.currentTimeMillis() - solarLastHit.getOrDefault(id, 0L);
        return since <= SOLAR_CHAIN_MS ? solarStacks.getOrDefault(id, 0) : 0;
    }

    void forget(UUID id) {
        lifeStealUntil.remove(id);
        solarUntil.remove(id);
        solarStacks.remove(id);
        solarLastHit.remove(id);
        shardCharges.remove(id);
        shardsUntil.remove(id);
        lastShard.remove(id);
    }

    private static boolean isMelee(EntityDamageByEntityEvent ev) {
        EntityDamageEvent.DamageCause c = ev.getCause();
        return c == EntityDamageEvent.DamageCause.ENTITY_ATTACK || c == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
    }

    private boolean spared(Player attacker, LivingEntity target) {
        return target.equals(attacker) || (target instanceof Player other && plugin.isTrusted(attacker, other));
    }

    /** HIGH priority: adds Solar's stacking bonus damage before the damage is applied. */
    void solarHit(EntityDamageByEntityEvent ev) {
        if (!(ev.getDamager() instanceof Player p) || !isMelee(ev) || !(ev.getEntity() instanceof LivingEntity target)) return;
        if (!solarActive(p) || spared(p, target)) return;

        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        int stacks = (now - solarLastHit.getOrDefault(id, 0L) <= SOLAR_CHAIN_MS) ? solarStacks.getOrDefault(id, 0) + 1 : 1;
        if (ev.isCritical()) stacks++; // crits count double toward the chain
        stacks = Math.min(stacks, SOLAR_MAX_STACKS);
        solarStacks.put(id, stacks);
        solarLastHit.put(id, now);

        ev.setDamage(ev.getDamage() + (stacks - 1) * SOLAR_DAMAGE_PER_STACK);
        plugin.abilities().solarImpact(p, target, stacks);
    }

    /** MONITOR priority: Life Steal heals you for the damage that was actually dealt. */
    void lifeStealHit(EntityDamageByEntityEvent ev) {
        if (!(ev.getDamager() instanceof Player p) || !isMelee(ev) || !(ev.getEntity() instanceof LivingEntity target)) return;
        if (!lifeStealActive(p) || spared(p, target)) return;

        double heal = ev.getFinalDamage();
        if (heal <= 0) return;
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        double cap = max != null ? max.getValue() : 20.0;
        p.setHealth(Math.min(cap, p.getHealth() + heal));
        plugin.abilities().lifeStealImpact(p, target);
    }

    /** Every left-click: Solar leaves light behind, and Ice Shards fires one shard. */
    void swing(PlayerAnimationEvent ev) {
        if (ev.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player p = ev.getPlayer();
        if (plugin.abilities().isFrozen(p)) return;

        if (solarActive(p)) plugin.abilities().solarSwing(p, solarStacksNow(p));

        int left = shardsLeft(p);
        if (left > 0) {
            UUID id = p.getUniqueId();
            long now = System.currentTimeMillis();
            if (now - lastShard.getOrDefault(id, 0L) < SHARD_DEBOUNCE_MS) return;
            lastShard.put(id, now);
            if (left - 1 <= 0) shardCharges.remove(id);
            else shardCharges.put(id, left - 1);
            plugin.abilities().fireShard(p);
        }
    }
}
