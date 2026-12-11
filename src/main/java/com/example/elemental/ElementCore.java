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
 * The Elemental Core: an expensive craftable item. Right-click it to reroll your element
 * (you always land on a different element than the one you have).
 *
 * Recipe (shaped):
 *   Diamond Block   Netherite Ingot   Diamond Block
 *   Heart of Sea    Nether Star       Totem of Undying
 *   Diamond Block   Netherite Ingot   Diamond Block
 */
public final class ElementCore {

    private final JavaPlugin plugin;
    private final NamespacedKey itemKey;
    private final NamespacedKey recipeKey;

    public ElementCore(JavaPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "element_core");
        this.recipeKey = new NamespacedKey(plugin, "element_core_recipe");
    }

    public NamespacedKey recipeKey() {
        return recipeKey;
    }

    public ItemStack create(int amount) {
        ItemStack item = new ItemStack(Material.ECHO_SHARD, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Elemental Core", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        // one coloured line listing every element
        TextComponent.Builder elements = Component.text();
        Element[] all = Element.values();
        for (int i = 0; i < all.length; i++) {
            elements.append(Component.text(all[i].displayName() + (i < all.length - 1 ? "  " : ""), all[i].color()));
        }
        meta.lore(List.of(
                Component.text("A crystallised shard of raw elemental power.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text(" "),
                Component.text("Right-click to reroll your element.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("You always land on a different one.", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text(" "),
                elements.build().decoration(TextDecoration.ITALIC, false)
        ));
        // Optional custom texture: set core-item-model in config.yml (see the resource pack guide)
        String model = plugin.getConfig().getString("core-item-model", "");
        if (model != null && !model.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(model.trim());
            if (key != null) meta.setItemModel(key);
        }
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
