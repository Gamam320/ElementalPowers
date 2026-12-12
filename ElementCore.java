package com.example.elemental;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/**
 * Two items:
 *
 *  - Elemental Core: expensive to craft. Right-click to reroll your element (always a different, non-mythic one).
 *    Recipe (shaped):
 *      Diamond Block   Netherite Ingot   Diamond Block
 *      Heart of Sea    Nether Star       Totem of Undying
 *      Diamond Block   Netherite Ingot   Diamond Block
 *
 *  - Gold Core: MYTHIC. Cannot be crafted. An operator gives it out with /element givegold.
 *    Right-click to become the mythic Gold element.
 */
public final class ElementCore {

    private final JavaPlugin plugin;
    private final NamespacedKey itemKey;
    private final NamespacedKey goldKey;
    private final NamespacedKey recipeKey;

    public ElementCore(JavaPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "element_core");
        this.goldKey = new NamespacedKey(plugin, "gold_core");
        this.recipeKey = new NamespacedKey(plugin, "element_core_recipe");
    }

    public NamespacedKey recipeKey() {
        return recipeKey;
    }

    private static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    // ------------------------------------------------------------ Elemental Core

    public ItemStack create(int amount) {
        ItemStack item = new ItemStack(Material.ECHO_SHARD, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Elemental Core", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));

        // one coloured line listing every element that can come up (mythic ones stay secret)
        TextComponent.Builder elements = Component.text();
        Element[] rollable = Element.rollable();
        for (int i = 0; i < rollable.length; i++) {
            elements.append(Component.text(rollable[i].displayName() + (i < rollable.length - 1 ? "  " : ""), rollable[i].color()));
        }
        meta.lore(List.of(
                plain("A crystallised shard of raw elemental power.", NamedTextColor.GRAY),
                Component.text(" "),
                plain("Right-click to reroll your element.", NamedTextColor.GRAY),
                plain("You always land on a different one.", NamedTextColor.DARK_GRAY),
                Component.text(" "),
                elements.build().decoration(TextDecoration.ITALIC, false)
        ));
        applyModel(meta, "core-item-model");
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isCore(ItemStack item) {
        return item != null
                && item.getType() == Material.ECHO_SHARD
                && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    // ------------------------------------------------------------ Gold Core (mythic)

    public ItemStack createGold(int amount) {
        ItemStack item = new ItemStack(Material.GOLD_INGOT, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Gold Core", NamedTextColor.GOLD, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                plain("MYTHIC", NamedTextColor.GOLD),
                Component.text(" "),
                plain("Right-click to ascend and become Gold.", NamedTextColor.GRAY),
                plain("Gold can't be rolled or rerolled; only this", NamedTextColor.DARK_GRAY),
                plain("core can grant it, and only an operator can give it.", NamedTextColor.DARK_GRAY)
        ));
        applyModel(meta, "gold-core-item-model");
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(goldKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isGoldCore(ItemStack item) {
        return item != null
                && item.getType() == Material.GOLD_INGOT
                && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(goldKey, PersistentDataType.BYTE);
    }

    /** Optional custom texture: see the resource pack guide. Blank = the normal item texture. */
    private void applyModel(ItemMeta meta, String configKey) {
        String model = plugin.getConfig().getString(configKey, "");
        if (model != null && !model.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(model.trim());
            if (key != null) meta.setItemModel(key);
        }
    }

    // ------------------------------------------------------------ recipe (Elemental Core only)

    public void registerRecipe() {
        plugin.getServer().removeRecipe(recipeKey); // safe on /reload
        ShapedRecipe r = new ShapedRecipe(recipeKey, create(1));
        r.shape("DND", "HST", "DND");
        r.setIngredient('D', Material.DIAMOND_BLOCK);
        r.setIngredient('N', Material.NETHERITE_INGOT);
        r.setIngredient('H', Material.HEART_OF_THE_SEA);
        r.setIngredient('S', Material.NETHER_STAR);
        r.setIngredient('T', Material.TOTEM_OF_UNDYING);
        plugin.getServer().addRecipe(r);
    }
}
