package com.example.elemental;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;

/**
 * Extra (golden) hearts that actually show up.
 *
 * Since Minecraft 1.21.2 a player's absorption can never go above their MAX_ABSORPTION attribute, which is 0 by default,
 * so plain setAbsorptionAmount() silently does nothing. Everything that gives extra hearts (Worldroot, Gold's passive,
 * Gilded Barrier) goes through here: it raises the cap with a temporary modifier first, then fills it.
 */
final class Absorption {

    private Absorption() { }

    /** Raises the absorption cap by `amount` (half-hearts) under this key, without filling it. */
    static void ensure(Player p, NamespacedKey key, double amount) {
        AttributeInstance max = p.getAttribute(Attribute.MAX_ABSORPTION);
        if (max == null) return;
        AttributeModifier current = max.getModifier(key);
        if (current != null && current.getAmount() == amount) return;
        if (current != null) max.removeModifier(key);
        max.addTransientModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
    }

    /** Raises the cap AND fills the new hearts. */
    static void add(Player p, NamespacedKey key, double amount) {
        ensure(p, key, amount);
        AttributeInstance max = p.getAttribute(Attribute.MAX_ABSORPTION);
        double limit = max != null ? max.getValue() : amount;
        p.setAbsorptionAmount(Math.min(limit, p.getAbsorptionAmount() + amount));
    }

    /** Takes this key's hearts away again (anything above the new cap disappears; other sources are kept). */
    static void remove(Player p, NamespacedKey key) {
        AttributeInstance max = p.getAttribute(Attribute.MAX_ABSORPTION);
        if (max == null) return;
        max.removeModifier(key);
        p.setAbsorptionAmount(Math.min(p.getAbsorptionAmount(), max.getValue()));
    }
}
