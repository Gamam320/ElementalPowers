package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Cooldown for the spear's Lunge (default 20 seconds, config: lunge-cooldown-seconds).
 *
 * EVENT MODE (Paper 26.3 and newer): the server fires EntityLungeEvent every time someone lunges. We cancel it while the
 * player's cooldown is running and start the cooldown when a lunge goes through. Mythic weapons (Solis) are exempt.
 *
 * FALLBACK MODE (older servers with no lunge event): when a spear with Lunge is swung, the enchantment is taken off for
 * the cooldown and handed back afterwards. Spears stripped by that method are always restored, in either mode.
 */
final class Lunge {

    private final ElementalPowers plugin;
    private final NamespacedKey readyKey;
    private final NamespacedKey levelKey;
    private final Map<UUID, Long> readyAt = new HashMap<>();
    private boolean eventMode;

    Lunge(ElementalPowers plugin) {
        this.plugin = plugin;
        this.readyKey = new NamespacedKey(plugin, "lunge_ready_at");
        this.levelKey = new NamespacedKey(plugin, "lunge_level");
    }

    void setEventMode(boolean on) {
        this.eventMode = on;
    }

    static boolean isSpear(ItemStack item) {
        return item != null && item.getType().name().endsWith("_SPEAR");
    }

    private long cooldownMs() {
        return Math.max(1, plugin.getConfig().getInt("lunge-cooldown-seconds", 20)) * 1000L;
    }

    private boolean exempt(ItemStack held) {
        return plugin.mythic().weaponOf(held) != null; // Solis ignores the lunge cooldown
    }

    // ------------------------------------------------------------------ event mode

    void onLungeEvent(Player p, Cancellable ev) {
        if (exempt(p.getInventory().getItemInMainHand())) return;
        long now = System.currentTimeMillis();
        long ready = readyAt.getOrDefault(p.getUniqueId(), 0L);
        if (now < ready) {
            ev.setCancelled(true);
            plugin.say(p, Component.text("Lunge ready in " + (int) Math.ceil((ready - now) / 1000.0) + "s", NamedTextColor.GRAY));
            return;
        }
        readyAt.put(p.getUniqueId(), now + cooldownMs());
    }

    // ---------------------------------------------------------------- fallback mode

    /** Called on every arm swing (fallback mode only). */
    void onSwing(Player p) {
        if (eventMode) return;
        ItemStack held = p.getInventory().getItemInMainHand();
        if (!isSpear(held) || exempt(held) || held.getEnchantmentLevel(Enchantment.LUNGE) <= 0) return;
        Material type = held.getType();
        Bukkit.getScheduler().runTaskLater(plugin, () -> startCooldown(p, type), 2L);
    }

    private void startCooldown(Player p, Material type) {
        if (!p.isOnline()) return;
        ItemStack held = p.getInventory().getItemInMainHand();
        if (held.getType() != type) return;
        int level = held.getEnchantmentLevel(Enchantment.LUNGE);
        if (level <= 0) return;

        long seconds = cooldownMs() / 1000L;
        ItemMeta meta = held.getItemMeta();
        meta.getPersistentDataContainer().set(readyKey, PersistentDataType.LONG, System.currentTimeMillis() + seconds * 1000L);
        meta.getPersistentDataContainer().set(levelKey, PersistentDataType.INTEGER, level);
        held.setItemMeta(meta);
        held.removeEnchantment(Enchantment.LUNGE);
        plugin.say(p, Component.text("Lunge cooling down (" + seconds + "s)", NamedTextColor.GRAY));
    }

    /** About once a second: gives Lunge back to any of the player's spears whose cooldown is over. */
    void restoreDue(Player p) {
        long now = System.currentTimeMillis();
        PlayerInventory inv = p.getInventory();
        boolean restored = false;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (!isSpear(item) || !item.hasItemMeta()) continue;
            PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
            Long ready = pdc.get(readyKey, PersistentDataType.LONG);
            // in event mode nothing should stay stripped, so give everything back at once
            if (ready == null || (!eventMode && now < ready)) continue;

            Integer level = pdc.get(levelKey, PersistentDataType.INTEGER);
            ItemMeta meta = item.getItemMeta();
            meta.getPersistentDataContainer().remove(readyKey);
            meta.getPersistentDataContainer().remove(levelKey);
            item.setItemMeta(meta);
            if (level != null && level > 0) item.addUnsafeEnchantment(Enchantment.LUNGE, level);
            restored = true;
        }
        if (restored && !eventMode) plugin.say(p, Component.text("Lunge ready", NamedTextColor.GREEN));
    }

    /** For the cooldown display: null = not holding a lunge spear, 0 = ready, otherwise seconds left. */
    Integer secondsLeft(Player p) {
        ItemStack held = p.getInventory().getItemInMainHand();
        if (!isSpear(held) || exempt(held)) return null;
        if (eventMode) {
            if (held.getEnchantmentLevel(Enchantment.LUNGE) <= 0) return null;
            long left = readyAt.getOrDefault(p.getUniqueId(), 0L) - System.currentTimeMillis();
            return left > 0 ? (int) Math.ceil(left / 1000.0) : 0;
        }
        if (held.getEnchantmentLevel(Enchantment.LUNGE) > 0) return 0;
        if (!held.hasItemMeta()) return null;
        Long ready = held.getItemMeta().getPersistentDataContainer().get(readyKey, PersistentDataType.LONG);
        if (ready == null) return null;
        return (int) Math.max(0, Math.ceil((ready - System.currentTimeMillis()) / 1000.0));
    }

    void forget(UUID id) {
        readyAt.remove(id);
    }
}
